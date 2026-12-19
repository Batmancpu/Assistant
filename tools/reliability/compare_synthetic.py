#!/usr/bin/env python3
"""Host-only, fixed-segment synthetic smoke comparison. No microphone or actions.

Requires numpy==2.2.6, sherpa-onnx==2.0.3, vosk==0.3.45, libflite and the
flite slt/kal/rms/awb voices. Models must be extracted separately.
This measures phrase matching, not real-world action accuracy.
"""
import argparse
import ctypes
import json
from functools import lru_cache
import re
import tempfile
import time
import wave
from pathlib import Path

import numpy as np
import sherpa_onnx
from vosk import Model, KaldiRecognizer, SetLogLevel

# Each entry is a whole phrase and its typed target. Negatives must never act.
POSITIVE = [
    ("set a timer for ten minutes", "timer:600"),
    ("ten minute timer", "timer:600"),
    ("remind me in ten minutes", "timer:600"),
    ("set a timer for fifteen minutes", "timer:900"),
    ("set a timer for fifty minutes", "timer:3000"),
    ("increase brightness to one hundred percent", "brightness:100"),
    ("increase brightness by twenty percent", "brightness_up:20"),
    ("set volume to fifty percent", "volume:50"),
    ("pause the music", "media_pause"),
    ("continue playing", "media_play"),
    ("next track", "media_next"),
    ("previous song", "media_previous"),
    ("open whatsapp", "launch:whatsapp"),
    ("open wifi settings", "settings:wifi"),
    ("turn on flashlight", "torch_on"),
    ("turn off flashlight", "torch_off"),
]
NEGATIVE = [
    "do not set a timer for ten minutes",
    "set a timer for ten or twenty minutes",
    "set brightness to one hundred and fifty percent",
    "please tell me a story",
    "open whatsapp and send a message",
    "the timer is on the table",
    "hey friday",
    "set a timer for ten",
]

def normalize(s):
    return " ".join(re.sub(r"[^a-z0-9 ]", " ", s.lower()).split())

@lru_cache(maxsize=4)
def voice_handle(voice):
    flite = ctypes.CDLL("libflite.so.1", mode=ctypes.RTLD_GLOBAL)
    flite.flite_init()
    lib = ctypes.CDLL(f"libflite_cmu_us_{voice}.so.1", mode=ctypes.RTLD_GLOBAL)
    register = getattr(lib, f"register_cmu_us_{voice}")
    register.argtypes = [ctypes.c_char_p]
    register.restype = ctypes.c_void_p
    flite.flite_text_to_speech.argtypes = [ctypes.c_char_p, ctypes.c_void_p, ctypes.c_char_p]
    flite.flite_text_to_speech.restype = ctypes.c_float
    return flite, register(None)

def synth(text, voice, dest):
    flite, handle = voice_handle(voice)
    flite.flite_text_to_speech(text.encode(), handle, str(dest).encode())
    with wave.open(str(dest), "rb") as f:
        assert f.getnchannels() == 1 and f.getsampwidth() == 2
        rate = f.getframerate()
        samples = np.frombuffer(f.readframes(f.getnframes()), dtype="<i2")
    if rate != 16000:
        samples = np.interp(np.arange(round(len(samples) * 16000 / rate)) * rate / 16000,
                            np.arange(len(samples)), samples).astype("<i2")
    return np.concatenate([np.zeros(3200, dtype="<i2"), samples, np.zeros(16000, dtype="<i2")])

def main():
    p = argparse.ArgumentParser()
    p.add_argument("--sherpa", type=Path, required=True, help="directory with encoder/decoder/joiner.onnx and tokens.txt")
    p.add_argument("--vosk", type=Path, required=True)
    p.add_argument("--voices", default="slt,kal,rms,awb")
    p.add_argument("--vosk-open", action="store_true", help="also test unrestricted Vosk decoding")
    p.add_argument("--beam", action="store_true", help="also test Sherpa modified beam search")
    p.add_argument("--trace", type=Path, help="optional synthetic-only TSV for production parser scoring")
    args = p.parse_args()
    SetLogLevel(-1)
    config = {k: str(args.sherpa / (k + (".txt" if k == "tokens" else ".onnx")))
              for k in ("encoder", "decoder", "joiner", "tokens")}
    sherpa = sherpa_onnx.OnlineRecognizer.from_transducer(
        **config, model_type="zipformer2", num_threads=2, sample_rate=16000,
        feature_dim=80, decoding_method="greedy_search", enable_endpoint_detection=False)
    beam = sherpa_onnx.OnlineRecognizer.from_transducer(
        **config, model_type="zipformer2", num_threads=2, sample_rate=16000,
        feature_dim=80, decoding_method="modified_beam_search",
        max_active_paths=4, enable_endpoint_detection=False) if args.beam else None
    vosk = Model(str(args.vosk))
    targets = dict(POSITIVE)
    missing = sorted({word for phrase in targets for word in normalize(phrase).split()
                      if vosk.vosk_model_find_word(word) < 0})
    # Vosk silently drops unknown words when building a grammar. Exclude entire
    # phrases containing them and retain those trials in the denominator.
    grammar = json.dumps([phrase for phrase in targets
                          if not set(normalize(phrase).split()).intersection(missing)] + ["[unk]"])
    stats = {name: dict(positive=0, exact_target=0, negative=0, negative_phrase_hits=0,
                         elapsed_ms=0) for name in (["sherpa", "vosk_grammar"] + (["sherpa_beam"] if beam else []) + (["vosk_open"] if args.vosk_open else []))}
    traces = []
    with tempfile.TemporaryDirectory() as tmp:
        for voice in args.voices.split(","):
            for phrase, expected in POSITIVE + [(s, None) for s in NEGATIVE]:
                pcm = synth(phrase, voice, Path(tmp) / "sample.wav")
                start = time.perf_counter()
                stream = sherpa.create_stream()
                for offset in range(0, len(pcm), 320):
                    samples = pcm[offset:offset + 320].astype(np.float32) / 32768
                    stream.accept_waveform(16000, samples)
                    while sherpa.is_ready(stream):
                        sherpa.decode_stream(stream)
                stream.input_finished()
                while sherpa.is_ready(stream):
                    sherpa.decode_stream(stream)
                sherpa_text = sherpa.get_result(stream)
                stats["sherpa"]["elapsed_ms"] += round((time.perf_counter() - start) * 1000)
                start = time.perf_counter()
                rec = KaldiRecognizer(vosk, 16000, grammar)
                rec.AcceptWaveform(pcm.tobytes())
                vosk_text = json.loads(rec.FinalResult()).get("text", "")
                stats["vosk_grammar"]["elapsed_ms"] += round((time.perf_counter() - start) * 1000)
                decoded = [("sherpa", sherpa_text), ("vosk_grammar", vosk_text)]
                if args.vosk_open:
                    start = time.perf_counter()
                    rec_open = KaldiRecognizer(vosk, 16000)
                    rec_open.AcceptWaveform(pcm.tobytes())
                    decoded.append(("vosk_open", json.loads(rec_open.FinalResult()).get("text", "")))
                    stats["vosk_open"]["elapsed_ms"] += round((time.perf_counter() - start) * 1000)
                if beam:
                    start = time.perf_counter()
                    stream = beam.create_stream()
                    for offset in range(0, len(pcm), 320):
                        stream.accept_waveform(16000, pcm[offset:offset + 320].astype(np.float32) / 32768)
                        while beam.is_ready(stream):
                            beam.decode_stream(stream)
                    stream.input_finished()
                    while beam.is_ready(stream):
                        beam.decode_stream(stream)
                    decoded.append(("sherpa_beam", beam.get_result(stream)))
                    stats["sherpa_beam"]["elapsed_ms"] += round((time.perf_counter() - start) * 1000)
                for name, text in decoded:
                    if args.trace:
                        traces.append("\t".join((name, expected or "-", normalize(text))))
                    hit = targets.get(normalize(text))
                    row = stats[name]
                    if expected is None:
                        row["negative"] += 1
                        row["negative_phrase_hits"] += int(hit is not None)
                    else:
                        row["positive"] += 1
                        row["exact_target"] += int(hit == expected)
    if args.trace:
        args.trace.write_text("\n".join(traces) + "\n")
    print(json.dumps({"scope": "synthetic fixed segments; exact phrase lookup; host timings only",
                      "voices": args.voices, "vosk_oov": missing, "results": stats}, indent=2))

if __name__ == "__main__":
    main()

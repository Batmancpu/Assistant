"""Positive acoustic release gate: exact production packs, pinned host Sherpa.
Synthetic controls are generated locally on CI, not user audio or network TTS.
The selected PCM is also decoded by the Android runtime before live training.
"""
import os
import pathlib
import re
import subprocess
import tempfile
import wave
import zipfile
import numpy as np
import sherpa_onnx

ROOT = pathlib.Path("app/src/main/assets")
RATE = 16000
FRAME = 320

def config(path):
    return {name: str(path / filename) for name, filename in
            (("tokens", "tokens.txt"), ("encoder", "encoder.onnx"),
             ("decoder", "decoder.onnx"), ("joiner", "joiner.onnx"))}

def synth(path, engine, voice, phrase):
    if engine == "flite":
        subprocess.run(["flite", "-voice", voice, "-t", phrase, "-o", str(path)], check=True)
    else:
        subprocess.run(["espeak-ng", "-v", voice, "-s", "145", "-w", str(path), phrase], check=True)
    with wave.open(str(path), "rb") as f:
        assert f.getnchannels() == 1 and f.getsampwidth() == 2
        sr = f.getframerate()
        raw = np.frombuffer(f.readframes(f.getnframes()), dtype="<i2").astype(np.float32)
    if sr != RATE:
        raw = np.interp(np.arange(round(len(raw) * RATE / sr)) * sr / RATE, np.arange(len(raw)), raw)
    # Same 16 kHz PCM16 normalization and 20ms frames as the Android app.
    raw = np.clip(raw, -32768, 32767).astype("<i2")
    pcm = np.concatenate((np.zeros(3200, dtype="<i2"), raw, np.zeros(16000, dtype="<i2")))
    return np.pad(pcm, (0, (-len(pcm)) % FRAME)).astype("<i2")

def decode(pcm, asr, kws):
    a, k = asr.create_stream(), kws.create_stream()
    hit = False
    for start in range(0, len(pcm), FRAME):
        x = pcm[start:start+FRAME].astype(np.float32) / 32768.0
        a.accept_waveform(RATE, x)
        while asr.is_ready(a):
            asr.decode_stream(a)
        if not hit:
            k.accept_waveform(RATE, x)
            while kws.is_ready(k):
                kws.decode_stream(k)
                if kws.get_result(k) == "HEY_FRIDAY":
                    hit = True
                    break
    return re.sub(r"[^A-Z ]", "", asr.get_result(a).upper()).strip(), hit

def main():
    assert os.environ.get("BOOTSTRAP_MODELS", "1") == "1", "Acoustic gate needs exact model packs"
    with tempfile.TemporaryDirectory() as directory:
        tmp = pathlib.Path(directory)
        for name in ("asr", "kws"):
            with zipfile.ZipFile(ROOT / "bootstrap" / (name + ".zip")) as z:
                z.extractall(tmp / name)
        asr = sherpa_onnx.OnlineRecognizer.from_transducer(
            **config(tmp / "asr"), model_type="zipformer", num_threads=2,
            sample_rate=RATE, feature_dim=80, provider="cpu", decoding_method="greedy_search",
            enable_endpoint_detection=True, rule1_min_trailing_silence=3.0,
            rule2_min_trailing_silence=0.6, rule3_min_utterance_length=60.0)
        kws = sherpa_onnx.KeywordSpotter(
            **config(tmp / "kws"), keywords_file=str(tmp / "kws" / "keywords.txt"),
            num_threads=1, sample_rate=RATE, feature_dim=80, max_active_paths=4,
            keywords_score=1.5, keywords_threshold=0.25, num_trailing_blanks=2, provider="cpu")
        options = [("flite", "slt"), ("flite", "kal"), ("flite", "rms"), ("flite", "awb"),
                   ("espeak-ng", "en-us"), ("espeak-ng", "en-gb"), ("espeak-ng", "en-in")]
        chosen = None
        for engine, voice in options:
            pcm = synth(tmp / "control.wav", engine, voice, "Hey Friday")
            text, hit = decode(pcm, asr, kws)
            print("Synthetic positive", engine, voice, repr(text), "wake", hit, flush=True)
            if text == "HEY FRIDAY" and hit and chosen is None:
                chosen = pcm
        assert chosen is not None, "Neither model may be called functional without a passing positive speech control"
        silence = np.zeros(48000, dtype="<i2")
        text, hit = decode(silence, asr, kws)
        assert not text and not hit, "Silence produced recognition"
        for phrase in ("Friday", "Good morning", "Hey there"):
            pcm = synth(tmp / "control.wav", "flite", "slt", phrase)
            text, hit = decode(pcm, asr, kws)
            print("Synthetic negative", phrase, repr(text), "wake", hit, flush=True)
            assert not hit, "Unexpected wake on negative control"
        output = ROOT / "acoustic-control.pcm"
        output.write_bytes(chosen.tobytes())
        assert 0 < output.stat().st_size <= 160000
        print("Positive acoustic control passed; bytes:", output.stat().st_size)

if __name__ == "__main__":
    main()

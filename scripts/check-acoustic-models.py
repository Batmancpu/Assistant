"""Positive acoustic release gate: exact production packs, pinned host Sherpa.
Synthetic controls are generated locally on CI, not user audio or network TTS.
The selected PCM is also decoded by the Android runtime before live training.
"""
import os
import hashlib
import urllib.request
import time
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

def synth(path, engine, voice, phrase, lead=3200):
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
    pcm = np.concatenate((np.zeros(lead, dtype="<i2"), raw, np.zeros(16000, dtype="<i2")))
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

def recognizer(path, model_type="zipformer"):
    return sherpa_onnx.OnlineRecognizer.from_transducer(
        **config(path), model_type=model_type, num_threads=2,
        sample_rate=RATE, feature_dim=80, provider="cpu", decoding_method="greedy_search",
        enable_endpoint_detection=True, rule1_min_trailing_silence=3.0,
        rule2_min_trailing_silence=0.6, rule3_min_utterance_length=60.0)

def fetch(base, filename, output, digest=None):
    with urllib.request.urlopen(base + filename, timeout=60) as response:
        data = response.read(100_000_001)
    assert 0 < len(data) <= 100_000_000
    actual = hashlib.sha256(data).hexdigest()
    if digest is not None:
        assert actual == digest, filename
    output.write_bytes(data)
    print("Benchmark input", filename, actual, len(data), flush=True)

def read_reference(path):
    with wave.open(str(path), "rb") as f:
        assert f.getnchannels() == 1 and f.getsampwidth() == 2 and f.getframerate() == RATE
        raw = np.frombuffer(f.readframes(f.getnframes()), dtype="<i2")
    raw = np.concatenate((raw, np.zeros(RATE, dtype="<i2")))
    return np.pad(raw, (0, (-len(raw)) % FRAME)).astype("<i2")

def benchmark(tmp, kws, options):
    base = "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-20M-2023-02-17/resolve/d42f2d9f7ca24806fb667456a18a9f1b60f70d16/"
    fetch(base, "decoder-epoch-99-avg-1.onnx", tmp / "decoder-fp32.onnx",
          "45a7f940ecfb53d89fa270ad11b88b961e53a317203eb24b1c8e95ed208b0f30")
    fetch(base, "joiner-epoch-99-avg-1.onnx", tmp / "joiner-fp32.onnx",
          "343e17dffa4f386ca206e00d3c406908f68f473c3d35968d6c3cddd5b8559a94")
    fetch(base, "test_wavs/0.wav", tmp / "reference.wav")
    real = read_reference(tmp / "reference.wav")
    import shutil
    for label, fpdecoder, fpjoiner in (("all-int8", False, False), ("upstream-hybrid", True, False),
                                       ("fp32-decoder-joiner", True, True)):
        model = tmp / label
        shutil.copytree(tmp / "asr", model)
        if fpdecoder: shutil.copyfile(tmp / "decoder-fp32.onnx", model / "decoder.onnx")
        if fpjoiner: shutil.copyfile(tmp / "joiner-fp32.onnx", model / "joiner.onnx")
        a = recognizer(model)
        t0 = time.monotonic()
        transcript, hit = decode(real, a, kws)
        print("BENCH reference", label, repr(transcript), "elapsed", round(time.monotonic()-t0,3), flush=True)
        for lead in (3200, 16000, 32000):
            exact = 0
            for engine, voice in options:
                pcm = synth(tmp / "control.wav", engine, voice, "Hey Friday", lead)
                text, hit = decode(pcm, a, kws)
                exact += text == "HEY FRIDAY"
                print("BENCH wake", label, "lead", lead, engine, voice, repr(text), hit, flush=True)
            print("BENCH total", label, "lead", lead, exact, "/", len(options), flush=True)
        for phrase in ("set a timer for five minutes", "increase the brightness", "calculate twelve times fifty"):
            pcm = synth(tmp / "control.wav", "flite", "slt", phrase, 16000)
            text, hit = decode(pcm, a, kws)
            print("BENCH command", label, repr(phrase), repr(text), "wake", hit, flush=True)
        del a

    # Candidate only, not bundled: published Apache-2.0 English Zipformer2.
    newer = tmp / "zipformer2"
    newer.mkdir()
    base2 = "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/"
    for dest, source, digest in (
        ("encoder.onnx", "encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx", "563fde436d16cf7607cf408cd6b30909819d03162652ef389c2450ced3f45ac1"),
        ("decoder.onnx", "decoder-epoch-99-avg-1-chunk-16-left-128.onnx", "7bf787f90b194b307e5a4ad6a34fadb4e748304c35f78a8d66358a05b13ee6ef"),
        ("joiner.onnx", "joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx", "d944208d660d67c8d72cd2acaeac971fa5ceb8c80e76c1968148846fedd6e297"),
        ("tokens.txt", "tokens.txt", None)):
        fetch(base2, source, newer / dest, digest)
    a = recognizer(newer, "zipformer2")
    transcript, _ = decode(real, a, kws)
    print("BENCH reference zipformer2", repr(transcript), flush=True)
    for lead in (3200, 16000):
        exact = 0
        for engine, voice in options:
            pcm = synth(tmp / "control.wav", engine, voice, "Hey Friday", lead)
            text, hit = decode(pcm, a, kws)
            exact += text == "HEY FRIDAY"
            print("BENCH wake zipformer2", lead, engine, voice, repr(text), hit, flush=True)
        print("BENCH total zipformer2", lead, exact, "/", len(options), flush=True)
    for phrase in ("set a timer for five minutes", "increase the brightness", "calculate twelve times fifty"):
        for voice in ("slt", "kal", "rms"):
            pcm = synth(tmp / "control.wav", "flite", voice, phrase, 3200)
            t0 = time.monotonic()
            text, hit = decode(pcm, a, kws)
            print("BENCH command zipformer2", voice, repr(phrase), repr(text), "wake", hit, "elapsed", round(time.monotonic()-t0,3), flush=True)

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
        if os.environ.get("ACOUSTIC_BENCHMARK") == "1":
            benchmark(tmp, kws, options)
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

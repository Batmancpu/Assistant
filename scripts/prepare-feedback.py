#!/usr/bin/env python3
"""Generate five quiet, original additive-synthesis cues for Android SoundPool."""
import math
import struct
import wave
from pathlib import Path

RATE = 24000
ROOT = Path("app/src/main/res/raw")
ROOT.mkdir(parents=True, exist_ok=True)
CUES = {
    "activate": (0.105, 523.25, 783.99),
    "dismiss": (0.100, 659.25, 440.0),
    "success": (0.120, 587.33, 880.0),
    "cancel": (0.087, 392.0, 311.13),
    "error": (0.135, 293.66, 349.23),
}
for cue, (length, start, end) in CUES.items():
    samples = []
    for i in range(round(length * RATE)):
        t = i / RATE
        envelope = min(1, t / .008) * max(0, 1 - t / length) ** 2
        phase = math.tau * (start * t + (end - start) * t * t / (2 * length))
        wave_value = math.sin(phase) + .22 * math.sin(phase * 2.01)
        samples.append(round(4200 * envelope * wave_value))
    with wave.open(str(ROOT / f"friday_{cue}.wav"), "wb") as output:
        output.setparams((1, 2, RATE, len(samples), "NONE", "not compressed"))
        output.writeframes(struct.pack(f"<{len(samples)}h", *samples))

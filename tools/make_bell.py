#!/usr/bin/env python3
"""Makes the kitchen timer's bell (original sound, computed here: no recording, no licence).

    python3 tools/make_bell.py      needs numpy and ffmpeg

Writes app/src/main/res/raw/kitchen_bell.ogg (Android) and www/sounds/kitchen_bell.m4a (iPhone).
A small brass bell struck three times, a breath, and again: clear across a kitchen, never harsh.
"""
import os, subprocess, tempfile, wave
import numpy as np

RATE = 44100
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

def ding(f0, seconds, loud):
    t = np.arange(int(RATE * seconds)) / RATE
    # a small bell's partials: not a plain harmonic series, each dying away at its own speed, the pairs a hair apart so it shimmers
    parts = [(1.00, 1.00, 1.05), (1.003, 0.55, 0.95), (2.00, 0.42, 0.70), (2.76, 0.50, 0.55), (2.768, 0.28, 0.50), (4.07, 0.20, 0.30), (5.40, 0.17, 0.22), (8.93, 0.06, 0.10)]
    x = sum(a * np.sin(2 * np.pi * f0 * r * t + i * 0.7) * np.exp(-t / d) for i, (r, a, d) in enumerate(parts))
    strike = np.random.default_rng(3).normal(size=t.size) * np.exp(-t / 0.004) * 0.10          # the clapper
    return (x + strike) * np.minimum(t / 0.0018, 1) * np.exp(-np.maximum(t - seconds + 0.12, 0) / 0.03) * loud

def ring():
    out = np.zeros(int(RATE * 9.6))
    for group in range(4):
        for k in range(3):
            at = int(RATE * (group * 2.35 + k * 0.30)); d = ding(1318.5, 2.2, 0.78 + 0.11 * k); d = d[: out.size - at]; out[at:at + d.size] += d
    out /= np.abs(out).max() * 1.06
    fade = int(RATE * 0.25); out[-fade:] *= np.linspace(1, 0, fade)
    return out

pcm = (ring() * 32767).astype('<i2')
with tempfile.TemporaryDirectory() as d:
    raw = os.path.join(d, 'bell.wav')
    with wave.open(raw, 'wb') as w: w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(pcm.tobytes())
    for path, args in (('app/src/main/res/raw/kitchen_bell.ogg', ['-c:a', 'libvorbis', '-q:a', '3']), ('www/sounds/kitchen_bell.m4a', ['-c:a', 'aac', '-b:a', '64k', '-movflags', '+faststart'])):
        dest = os.path.join(ROOT, path); os.makedirs(os.path.dirname(dest), exist_ok=True)
        subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', raw, '-map_metadata', '-1', '-fflags', '+bitexact', *args, dest], check=True)
        print(path, os.path.getsize(dest), 'bytes')

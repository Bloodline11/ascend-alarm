#!/usr/bin/env python3
"""Synthesises Ascend's built-in alarm tones into app/src/main/res/raw (16-bit mono WAV, 22.05 kHz).

Everything is original and generated here (numpy + scipy). Tones are synthesised at 4x the output
rate and decimated so square and saw edges do not alias. Every tone is built from structures that are
periodic over the loop length, then decimated from three tiled copies so the loop seam is clean.
Prints RMS and an A-weighted level per tone so the loud ones can be checked against the rest.

Run: python3 tools/make_tones.py [output_dir]
"""
import sys
from pathlib import Path

import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly, butter, sosfilt

SR = 22050
HI = SR * 4
TAU = 2 * np.pi
rng = np.random.default_rng(7)


def tgrid(seconds):
    return np.arange(int(seconds * HI)) / HI


def phase(freq, loop_s):
    """Phase for a (possibly modulated) frequency track, nudged so it ends on a whole cycle (no seam click)."""
    p = np.cumsum(TAU * freq / HI)
    total = p[-1] + TAU * freq[-1] / HI
    p = p + (np.round(total / TAU) * TAU - total) * np.linspace(0, 1, len(p), endpoint=False)
    return p


def square(p):
    return np.sign(np.sin(p) + 1e-12)


def saw(p):
    return 2 * ((p / TAU) % 1.0) - 1


def gate(t, rate, duty, edge=0.05, shift=0.0):
    c = (t * rate + shift) % 1.0
    return np.clip((duty - c) / edge, 0, 1) * np.clip(c / edge, 0, 1)


def tri(x):
    return 2 * np.abs((x % 1.0) - 0.5)


def bandnoise(n, lo, hi):
    sos = butter(4, [lo, hi], btype="band", fs=HI, output="sos")
    return sosfilt(sos, rng.standard_normal(n))


def place(buf, start_s, sig):
    """Adds sig at start_s, wrapping round the end so decaying tails continue into the next loop."""
    idx = (int(start_s * HI) + np.arange(len(sig))) % len(buf)
    np.add.at(buf, idx, sig)


def softlimit(x, drive):
    return np.tanh(x * drive) / np.tanh(drive)


def to_wav(x, loop_s, peak_db):
    tiled = np.tile(x, 3)
    y = resample_poly(tiled, 1, 4)
    n = len(y) // 3
    y = y[n:2 * n]
    y = y - y.mean()
    y = y / np.max(np.abs(y)) * 10 ** (peak_db / 20)
    assert len(y) == int(loop_s * SR), (len(y), loop_s * SR)
    return y


def a_weight_db(f):
    f2 = f ** 2
    ra = (12194 ** 2 * f2 ** 2) / ((f2 + 20.6 ** 2) * np.sqrt((f2 + 107.7 ** 2) * (f2 + 737.9 ** 2)) * (f2 + 12194 ** 2))
    return 20 * np.log10(np.maximum(ra, 1e-12)) + 2.0


def levels(y):
    rms = np.sqrt(np.mean(y ** 2))
    spec = np.fft.rfft(y)
    f = np.fft.rfftfreq(len(y), 1 / SR)
    w = 10 ** (a_weight_db(np.maximum(f, 1.0)) / 20)
    wy = np.fft.irfft(spec * w, n=len(y))
    arms = np.sqrt(np.mean(wy ** 2))
    return 20 * np.log10(rms), 20 * np.log10(arms)


def band_share(y, lo, hi):
    p = np.abs(np.fft.rfft(y)) ** 2
    f = np.fft.rfftfreq(len(y), 1 / SR)
    return p[(f >= lo) & (f <= hi)].sum() / p.sum()


# ---------------------------------------------------------------- wake science family
# Evidence-informed designs, not medical claims. Melodic sounds are linked to less sleep inertia (RMIT, 2020);
# the ear is most sensitive at roughly 2 to 5 kHz; a low-frequency square wave is among the best signals for
# waking from deep sleep (Bruck et al., 2009); sounds that keep changing are harder to tune out.

def _bell_note(f, dur=2.4, decay=1.8):
    tt = tgrid(dur)
    env = (1 - np.exp(-tt * 70)) * np.exp(-tt * decay)
    return sum(a * np.sin(TAU * f * k * tt) for k, a in ((1, 1.0), (2, 0.35), (3, 0.14), (4, 0.06))) * env


def gentle_rise():
    """Pre-alarm. Slow rising chimes, soft, peak -6 dBFS."""
    L = 8.0
    buf = np.zeros(int(L * HI))
    notes = [523.25, 587.33, 659.25, 783.99, 880.0, 1046.5, 1318.5, 1567.98]
    for i, f in enumerate(notes):
        place(buf, i * 1.0, _bell_note(f, 3.0, 1.6) * (0.45 + 0.55 * i / (len(notes) - 1)))
    return to_wav(buf, L, -6.0)


PENT = [0, 2, 4, 7, 9]  # major pentatonic degrees


def _pent_freq(step, base=523.25):
    octave, deg = divmod(step, len(PENT))
    return base * 2 ** ((PENT[deg] + 12 * octave) / 12)


def sunrise_ramp():
    """Melodic climb: pitch and tempo rise for 40 s, then an 8 s steady tail that the app loops."""
    ramp_s, tail_s = 40.0, 8.0
    ramp = np.zeros(int((ramp_s + 3) * HI))
    t, step = 0.0, 0
    while t < ramp_s:
        u = t / ramp_s
        gap = 1.0 - 0.8 * u          # one note a second, rising to five a second
        base_step = int(u * 9)       # pitch drifts up through the pentatonic scale
        place_f = _pent_freq(base_step + (step % 5), 440.0)
        note = _bell_note(place_f, 1.2, 3.5) * (0.35 + 0.65 * u)
        idx = int(t * HI)
        end = min(idx + len(note), len(ramp))
        ramp[idx:end] += note[: end - idx]
        t += gap
        step += 1
    head_part = ramp[: int(ramp_s * HI)]
    spill = ramp[int(ramp_s * HI):]
    tail = np.zeros(int(tail_s * HI))
    n_notes = 32
    for i in range(n_notes):
        f = _pent_freq(9 + (i * 2) % 7, 440.0)
        place(tail, i * tail_s / n_notes, _bell_note(f, 1.0, 4.0))
    tail[: len(spill)] += spill[: len(tail)]
    full = np.concatenate([head_part, tail])
    y = resample_poly(full, 1, 4)
    y = y / np.max(np.abs(y)) * 10 ** (-2.0 / 20)
    return y


def arousal_pulse():
    """3 kHz pulses chopped at about 4 Hz, speeding up slowly across the loop."""
    L = 8.0
    t = tgrid(L)
    rate = 3.5 + 1.5 * (t / L)
    gp = phase(rate, L) / TAU
    g = np.clip((0.55 - (gp % 1)) / 0.06, 0, 1) * np.clip((gp % 1) / 0.06, 0, 1)
    carrier = 0.6 * square(phase(np.full_like(t, 3000.0), L)) + 0.4 * np.sin(phase(np.full_like(t, 2850.0), L))
    return to_wav(softlimit(carrier * g, 1.5), L, -2.0)


def cortex_sweep():
    """Repeating chirps 500 Hz to 4 kHz in four different lengths, so the pattern keeps shifting."""
    L = 8.0
    t = tgrid(L)
    x = np.zeros_like(t)
    pos = 0.0
    for dur in (0.5, 0.35, 0.65, 0.4, 0.5, 0.35, 0.65, 0.4, 0.5, 0.35, 0.65, 0.4):
        if pos + dur > L:
            break
        n = int(dur * HI)
        i0 = int(pos * HI)
        u = np.linspace(0, 1, n, endpoint=False)
        f = 500 * (8 ** u)          # 500 Hz to 4 kHz, exponential
        ph = np.cumsum(TAU * f / HI)
        env = np.minimum(u / 0.05, 1) * np.minimum((1 - u) / 0.08, 1)
        x[i0:i0 + n] = (0.55 * np.sin(ph) + 0.35 * square(ph) + 0.2 * saw(ph)) * env
        pos += dur + 0.12
    return to_wav(softlimit(x, 1.4), L, -7.0)


def deep_sleeper():
    """520 Hz square (best-studied wake-from-deep-sleep signal) plus detuned layers and a harmonic stack, irregular rhythm."""
    L = 8.0
    t = tgrid(L)
    hits = [0.0, 0.3, 0.45, 1.0, 1.25, 1.4, 2.0, 2.15, 2.7, 3.05, 3.2, 3.9, 4.0, 4.6, 4.85, 5.3, 5.5, 6.1, 6.4, 6.55, 7.2, 7.5]
    durs = [0.2, 0.12, 0.2, 0.3, 0.12, 0.2, 0.25, 0.12, 0.3, 0.12, 0.2, 0.3, 0.12, 0.2, 0.2, 0.25, 0.12, 0.2, 0.12, 0.2, 0.3, 0.2]
    gatesig = np.zeros_like(t)
    for h, d in zip(hits, durs):
        i0, n = int(h * HI), int(d * HI)
        env = np.minimum(np.linspace(0, 1, n) / 0.08, 1) * np.minimum(np.linspace(1, 0, n) / 0.15, 1)
        gatesig[i0:i0 + n] = np.maximum(gatesig[i0:i0 + n], env)
    base = 520.0
    layers = (square(phase(np.full_like(t, base), L))
              + 0.8 * square(phase(np.full_like(t, base * 1.012), L))
              + 0.8 * saw(phase(np.full_like(t, base * 0.988), L))
              + 0.6 * saw(phase(np.full_like(t, base * 3.02), L))
              + 0.5 * square(phase(np.full_like(t, base * 5.0), L))
              + 0.35 * np.sin(phase(np.full_like(t, 3100.0), L)))
    return to_wav(softlimit(layers * gatesig / 4.0, 4.0), L, -1.0)


# ---------------------------------------------------------------- extra loud

def overdrive():
    L = 4.0
    t = tgrid(L)
    fa = 2400 + 600 * (np.floor(t * 4) % 2)
    hi = 0.6 * square(phase(fa, L)) + 0.4 * saw(phase(np.full_like(t, 3300.0), L))
    lo = square(phase(np.full_like(t, 800.0), L))
    x = hi * gate(t, 12, 0.65, 0.06) + 0.55 * lo * gate(t, 12, 0.35, 0.06, shift=0.65)
    return to_wav(softlimit(x / 1.4, 5.0), L, -0.5)


def red_alert():
    L = 4.0
    t = tgrid(L)
    f = 1800 + 1800 * tri(t / 0.5)
    hi = 0.55 * square(phase(f, L)) + 0.45 * saw(phase(f * 1.013, L))
    blast = saw(phase(np.full_like(t, 1000.0), L)) * gate(t, 2, 0.5, 0.04, shift=0.5)
    noise = bandnoise(len(t), 2000, 5500)
    noise = noise / np.max(np.abs(noise))
    g = gate(t, 16, 0.72, 0.07)
    x = hi * g + 0.6 * blast * (1 - g * 0.5) + 0.3 * noise * g
    return to_wav(softlimit(x / 1.5, 8.0), L, -0.5)


def no_mercy():
    L = 4.0
    t = tgrid(L)
    carriers = [(2200.0, 1.0), (2900.0 + 7, 0.9), (3700.0, 0.8)]
    hi = sum(a * square(phase(np.full_like(t, f), L)) for f, a in carriers)
    mid = saw(phase(np.full_like(t, 1200.0), L)) + 0.7 * saw(phase(np.full_like(t, 1203.0), L))
    noise = bandnoise(len(t), 1500, 6500)
    noise = noise / np.max(np.abs(noise))
    g = np.maximum(gate(t, 20, 0.88, 0.05), gate(t, 1, 0.25, 0.02))
    x = hi * g + 0.5 * mid * np.maximum(g, 0.4) + 0.45 * noise * g
    return to_wav(softlimit(x / 3.0, 30.0), L, -0.5)


def air_raid():
    L = 8.0
    t = tgrid(L)
    f = 1250 + 600 * tri(t / 4.0)
    hi = 0.2 * square(phase(f, L)) + 0.9 * square(phase(f * 2.0, L)) + 0.5 * saw(phase(f * 2.4, L))
    g = gate(t, 14, 0.8, 0.05)
    noise = bandnoise(len(t), 2000, 5000)
    noise = noise / np.max(np.abs(noise))
    x = hi * g + 0.25 * noise * g + 0.25 * saw(phase(np.full_like(t, 700.0), L)) * (1 - g * 0.6)
    return to_wav(softlimit(x / 1.6, 7.0), L, -0.5)


TONES = [
    ("tone_gentle_rise", gentle_rise), ("tone_sunrise_ramp", sunrise_ramp), ("tone_arousal_pulse", arousal_pulse),
    ("tone_cortex_sweep", cortex_sweep), ("tone_deep_sleeper", deep_sleeper),
    ("tone_overdrive", overdrive), ("tone_red_alert", red_alert), ("tone_no_mercy", no_mercy), ("tone_air_raid", air_raid),
]


def main():
    out = Path(sys.argv[1] if len(sys.argv) > 1 else Path(__file__).resolve().parent.parent / "app/src/main/res/raw")
    out.mkdir(parents=True, exist_ok=True)
    print(f"{'tone':<18}{'secs':>5}{'peak dBFS':>10}{'RMS dBFS':>10}{'A-wtd dB':>10}{'2-4k share':>11}{'seam':>7}")
    for name, fn in TONES:
        y = fn()
        wavfile.write(out / f"{name}.wav", SR, np.round(y * 32767).astype(np.int16))
        rms, a = levels(y)
        seam = abs(y[0] - y[-1])
        typical = np.percentile(np.abs(np.diff(y)), 99.5)
        print(f"{name:<18}{len(y) / SR:>5.1f}{20 * np.log10(np.max(np.abs(y))):>10.1f}{rms:>10.1f}{a:>10.1f}"
              f"{band_share(y, 2000, 4000) * 100:>10.0f}%{'ok' if seam <= typical * 1.2 + 1e-3 else 'CHECK':>7}")


if __name__ == "__main__":
    main()

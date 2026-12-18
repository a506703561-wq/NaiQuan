"""Regenerate only the four short glove cues. No external audio or dependencies."""
from math import exp, pi, sin, tanh
from pathlib import Path
from random import Random
import struct
import wave


RATE = 24000
OUT = Path(__file__).resolve().parents[1] / "app/src/main/res/raw"
TAU = 2 * pi


def note(t, f, decay):
    if t < 0:
        return 0.0
    a = TAU * f * t
    return min(1, t * 500) * exp(-decay * t) * (
        sin(a) + .30 * sin(2.02 * a) + .14 * sin(3.98 * a))


def start(t, noise):
    # A soft rising fifth. Even on a small speaker the upper partial is audible.
    a = TAU * (390 * t + 880 * t * t)
    return (.78 * sin(a) + .33 * sin(2 * a)) * exp(-14 * t) + .22 * noise * exp(-90 * t)


def full(t, noise):
    # The higher, two-note answer leaves room for an immediate strike.
    return .88 * note(t, 784, 23) + 1.02 * note(t - .062, 1175, 18)


def blow(t, noise):
    # A fast downward knock and a dry, slightly delayed wooden slap.
    phase = TAU * (112 * t + 3.75 * (1 - exp(-75 * t)))
    return ((1.1 * sin(phase) + .44 * sin(2.4 * phase)) * exp(-21 * t)
            + .68 * note(t - .015, 493, 27) + 1.15 * noise * exp(-94 * t))


def release(t, noise):
    # A heavier attack with the gold chime falling back into the body of the hit.
    return (.91 * blow(t, noise) + .84 * note(t, 1175, 33)
            + .86 * note(t - .044, 784, 19) + .38 * note(t - .065, 392, 16))


def emit(name, seconds, sound):
    rng = Random(273)
    frames = bytearray()
    for i in range(round(RATE * seconds)):
        t = i / RATE
        fade = min(1, t * 1600, (seconds - t) * 95)
        v = tanh(sound(t, rng.uniform(-1, 1))) * fade
        frames.extend(struct.pack("<h", round(29600 * v)))
    with wave.open(str(OUT / f"ring_power_{name}.wav"), "wb") as wav:
        wav.setparams((1, 2, RATE, 0, "NONE", ""))
        wav.writeframes(frames)


if __name__ == "__main__":
    emit("start", .138, start)
    emit("full", .231, full)
    emit("heavy", .178, blow)
    emit("charged", .246, release)

"""Two original mono layers. The game supplies pitch and position from the glove."""

from math import sin, tanh, tau
from pathlib import Path
import struct
import wave


RAW = Path(__file__).resolve().parents[1] / "app/src/main/res/raw"
RATE = 24000
LENGTH = 1.32


def core(t):
    # G3/G4 with a gentle moving overtone. At the top of the sweep the
    # G4 partial resolves into the first note of the existing G5/D6 chime.
    a = tau * 196 * t
    breath = sin(tau * 4 * t)
    body = .56 * sin(a) + .77 * sin(2 * a + .19 * breath)
    current = .23 * sin(4 * a + .50 * sin(tau * 9 * t))
    return (.92 + .08 * breath) * (body + current)


def glint(t):
    # An airy fifth with two interleaved, soft metallic pulses. Its level
    # depends on the elevation of the fist and which way the head is turned.
    a = tau * 588 * t
    left = .5 + .5 * sin(tau * 7 * t)
    right = .5 + .5 * sin(tau * 11 * t)
    return (.68 * sin(a + .14 * sin(tau * 5 * t))
            + .43 * left * sin(2 * a + .24 * sin(tau * 13 * t))
            + .24 * right * sin(3 * a + .35 * sin(tau * 8 * t))
            + .08 * sin(4.012 * a))


def render(name, voice):
    frames = bytearray()
    for n in range(round(RATE * LENGTH)):
        t = n / RATE
        # Even a stalled game thread gets a short, finite tail.
        fade = min(1.0, t / .009, (LENGTH - t) / .048)
        frames.extend(struct.pack("<h", round(29000 * fade * tanh(voice(t)))))
    with wave.open(str(RAW / f"ring_power_{name}.wav"), "wb") as output:
        output.setparams((1, 2, RATE, 0, "NONE", ""))
        output.writeframes(frames)


if __name__ == "__main__":
    render("core", core)
    render("glint", glint)

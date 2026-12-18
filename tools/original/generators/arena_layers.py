"""Synthesize only the small 1.3 arena layers. No downloads or voice conversion.
Run once with Python 3.10+ to recreate the 24 kHz, 16-bit, mono SoundPool assets.
"""
import array
import math
from pathlib import Path
import random
import sys
import wave

OUTPUT = Path(__file__).resolve().parents[1] / 'app' / 'src' / 'main' / 'res' / 'raw'
HZ = 24000
TAU = math.tau


class Layer:
    def __init__(self, name, length):
        self.path = OUTPUT / ('ring_' + name + '.wav')
        self.rng = random.Random('NaiQuan/' + name)
        self.signal = [0.0] * round(length * HZ)

    def add(self, at, body, length):
        start = round(at * HZ)
        for i in range(min(round(length * HZ), len(self.signal) - start)):
            self.signal[start+i] += body(i / HZ)

    def strike(self, at, hz, amplitude, decay, bend=0, rise=.002):
        """The strike relaxes rapidly towards its final resonance."""
        def sample(t):
            phase = hz*t + bend*.025 * (1 - math.exp(-40*t))
            return amplitude * math.sin(TAU*phase) * min(1, t/rise) * math.exp(-t/decay)
        self.add(at, sample, decay * 6)

    def brush(self, at, amplitude, upper, lower, decay, rise=.001):
        """Difference of one-pole filters produces a tunable burst of friction."""
        x = y = 0
        k = 1 - math.exp(-TAU*upper / HZ)
        j = 1 - math.exp(-TAU*lower / HZ)
        def sample(t):
            nonlocal x, y
            value = self.rng.uniform(-1, 1)
            x += k*(value-x)
            y += j*(value-y)
            return (x-y)*amplitude * min(1, t/rise) * math.exp(-t/decay)
        self.add(at, sample, decay * 6)

    def snap(self, at, gain=1):
        self.brush(at, 2.6*gain, 6700, 1320, .018)
        self.strike(at, 225, .65*gain, .034, 420)
        self.strike(at, 960, .31*gain, .011, 610)

    def clang(self, at, fundamental, gain, decay=.18):
        for n, harmonic in enumerate((1, 1.298, 1.825, 2.454, 3.43, 5.11)):
            self.strike(at + .00037*n, fundamental*harmonic, gain / (1+.68*n),
                        decay / (1+.24*n), 9, .0012)

    def shatter(self, at, count, width):
        for i in range(count):
            t = self.rng.uniform(0, width)
            gain = (.34 + .18*self.rng.random()) * (1-t/width)**.6
            self.clang(at+t, self.rng.uniform(548, 1650), gain*.5, .04)
            self.brush(at+t, gain*2, 5500, 1500, .008)

    def gold(self, at, chord, delay, gain):
        for i, hz in enumerate(chord):
            t = at + i*delay
            self.strike(t, hz, gain, .118, -13, .003)
            self.strike(t, hz*2.01, gain*.36, .11, 14, .006)
            self.strike(t, hz*2.98, gain*.21, .095, -21, .004)

    def write(self):
        # Soft limiter with headroom for simultaneous left and right contacts.
        data = array.array('h')
        last = len(self.signal)-1
        for i, v in enumerate(self.signal):
            env = min(1, i/8, (last-i)/(HZ*.028))
            data.append(round(24600 * math.tanh(v) * env))
        if sys.byteorder != 'little':
            data.byteswap()
        with wave.open(str(self.path), 'wb') as out:
            out.setparams((1, 2, HZ, 0, 'NONE', ''))
            out.writeframes(data.tobytes())


def combat():
    s = Layer('critical', .46)
    s.snap(0)
    s.snap(.013, .53)
    s.brush(.014, 1.28, 2150, 184, .071)
    s.strike(.008, 67, 1.22, .092, 128)
    s.strike(.021, 125, .53, .057, 66)
    s.shatter(.026, 7, .134)
    s.write()

    s = Layer('perfect', .64)
    s.snap(.003, .54)
    s.strike(.002, 65, 1.49, .075, 104)
    s.clang(0, 455, .82, .155)
    s.clang(.022, 918, .24, .128)
    s.brush(.018, .82, 1600, 180, .082, .014)
    s.write()

    for i, label in enumerate(('plate', 'fissure', 'shatter')):
        s = Layer(label, (.33, .48, .68)[i])
        s.strike(0, 128-27*i, 1+.14*i, .047+.02*i, 86)
        s.clang(.001, 426-79*i, .59, .091-.018*i)
        s.snap(.009, .47+.14*i)
        if i:
            s.snap(.039, .56)
            s.shatter(.012, 3 if i==1 else 23, .138 if i==1 else .363)
        if i==2:
            s.brush(.011, 1.25, 2600, 225, .125)
            s.strike(.032, 61, .96, .103, 46)
        s.write()

    s = Layer('pulse', .605)
    for t, g in ((0, 1), (.168, .69)):
        s.strike(t, 63, g, .054, 38, .014)
        s.strike(t+.005, 101, g*.44, .056, 31, .01)
        s.brush(t, 1.25*g, 370, 56, .033, .007)
    s.write()

    s = Layer('takeoff', .54)
    s.brush(0, 1.5, 1620, 230, .15, .027)
    s.brush(.019, .46, 3720, 880, .111, .058)
    s.strike(.008, 76, .63, .138, 60)
    s.strike(.012, 142, .41, .086, -89)
    s.write()

    s = Layer('warning', .51)
    s.strike(.011, 196, .58, .063, 31)
    s.strike(.107, 294, .61, .08, 26)
    s.brush(.024, .95, 1760, 260, .16, .075)
    s.write()


def legend():
    s = Layer('gold_charge', .54)
    s.gold(0, (293.66, 440, 587.33), .098, .56)
    s.brush(.019, .86, 1620, 325, .218, .116)
    s.write()

    s = Layer('gold_ready', .54)
    s.gold(0, (880, 1174.66, 1760), .036, .48)
    s.clang(.021, 660, .23, .108)
    s.write()

    s = Layer('gold_hit', .36)
    s.clang(.005, 586, .4, .079)
    s.gold(.008, (439, 882), .017, .41)
    s.snap(0, .34)
    s.write()

    s = Layer('gold_launch', .79)
    s.gold(.005, (293.66, 440, 587.33, 880, 1174.66), .048, .4)
    s.brush(.018, 1.08, 2280, 170, .21, .06)
    s.strike(.018, 65, .66, .186, 125)
    s.write()

    s = Layer('nova', .97)
    s.brush(.0, 1.19, 2990, 173, .181, .025)
    s.strike(.004, 46, 1.15, .17, 188)
    s.clang(.006, 293.66, .51, .18)
    s.gold(.011, (587.33, 880, 1174.66, 1760), .033, .63)
    s.shatter(.108, 12, .30)
    s.write()

    # Initial contact, then the release when the squash hold ends at 300 ms.
    for gilded in (False, True):
        s = Layer('gold_finish' if gilded else 'finish', 1.48)
        s.snap(.001, .7)
        s.strike(.004, 58, .88, .052, 110)
        s.brush(.044, .64, 1290, 330, .21, .235)
        s.snap(.30, 1.08)
        s.strike(.305, 53, 1.6, .186, 143)
        s.strike(.307, 108, .77, .118, 68)
        s.brush(.303, 1.65, 2320, 127, .194)
        s.shatter(.33, 29, .479)
        if gilded:
            s.clang(.301, 370, .65)
            s.gold(.36, (293.66, 440, 587.33, 733.9, 880), .069, .7)
            s.gold(.60, (1174.66, 1468, 1760), .065, .25)
        s.write()


def crowd():
    # Independent crowd bed for the result card. Do not add another laugh sample.
    s = Layer('stands', 1.81)
    s.brush(0, 1.96, 1370, 145, .71, .167)
    s.brush(.12, .99, 2980, 490, .63, .24)
    for i in range(110):
        start = s.rng.uniform(0, .54)
        length = s.rng.uniform(.39, 1.07)
        pitch = s.rng.uniform(241, 718)
        lift = s.rng.uniform(.039, .135)
        gain = s.rng.uniform(.016, .045)
        def whoop(t):
            phase = TAU * pitch * t * (1+lift*math.sin(math.pi*t/length))
            return gain * math.sin(math.pi*t/length)**2 * (math.sin(phase)+.36*math.sin(2*phase))
        s.add(start, whoop, length)
    for i in range(138):
        start = s.rng.uniform(.10, 1.53)
        s.brush(start, .58*(1-start/1.86), 4300, 850, .024)
    s.write()


if __name__ == '__main__':
    OUTPUT.mkdir(parents=True, exist_ok=True)
    combat()
    legend()
    crowd()


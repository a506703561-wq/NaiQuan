"""Solid, single-draw timing marks for 奶拳. Run with Python 3.9+, no dependencies."""
import json
import math
from pathlib import Path
import struct


OUTPUT = Path(__file__).resolve().parents[1] / "app/src/main/assets/arena"
DARK = "19182b"
# The connector and the shadow side are darker than the front fillets.
GOLD = ("b85610", "ffb621", "ffe078", "fffbda")
RED = ("95213b", "fa213c", "ff4952", "ffbf83")
WHITE = ("38668b", "91e8fa", "ebfffa", "ffffff")


def linear(rgb):
    channels = (c / 255 for c in bytes.fromhex(rgb))
    return tuple(t / 12.92 if t <= .04045 else ((t + .055) / 1.055) ** 2.4 for t in channels)


def point(angle, radius, depth):
    return math.cos(angle) * radius, math.sin(angle) * radius, depth


class Solid:
    """Flat-shaded facets merged into one indexed, opaque GLB primitive."""

    def __init__(self):
        self.xyz, self.normal, self.colors, self.indices = [], [], [], []

    def face(self, color, *vertices):
        a, b, c = vertices[:3]
        x, y, z = (v - u for u, v in zip(a, b))
        i, j, k = (v - u for u, v in zip(a, c))
        n = (y*k-z*j, z*i-x*k, x*j-y*i)
        magnitude = math.hypot(*n)
        normal = tuple(t / magnitude for t in n)
        start = len(self.xyz)
        self.xyz.extend(vertices)
        self.normal.extend([normal] * len(vertices))
        self.colors.extend([linear(color) + (1.,)] * len(vertices))
        for j in range(2, len(vertices)):
            self.indices.extend((start, start+j-1, start+j))

    def save(self, name, prefix="rush_"):
        views, accessors = [], []
        data = bytearray()

        def add(values, stride, code, kind):
            start = len(data)
            fmt = struct.Struct(f"<{stride}{code}")
            for v in values:
                data.extend(fmt.pack(*v))
            views.append(dict(buffer=0, byteOffset=start, byteLength=len(data)-start))
            accessors.append(dict(bufferView=len(views)-1, count=len(values), type=kind,
                                  componentType=5123 if code == "H" else 5126))
            data.extend(bytes(-len(data) % 4))

        add(self.xyz, 3, "f", "VEC3")
        accessors[0].update(min=list(map(min, zip(*self.xyz))), max=list(map(max, zip(*self.xyz))))
        add(self.normal, 3, "f", "VEC3")
        add(self.colors, 4, "f", "VEC4")
        add([(i,) for i in self.indices], 1, "H", "SCALAR")
        ext = "KHR_materials_unlit"
        primitive = dict(attributes=dict(POSITION=0, NORMAL=1, COLOR_0=2), indices=3, material=0)
        scene = dict(asset=dict(version="2.0"), scene=0, scenes=[dict(nodes=[0])],
                     nodes=[dict(mesh=0)], meshes=[dict(primitives=[primitive])],
                     extensionsUsed=[ext], materials=[dict(doubleSided=True, extensions={ext: {}})],
                     buffers=[dict(byteLength=len(data))], bufferViews=views, accessors=accessors)
        spec = json.dumps(scene, separators=(",", ":")).encode()
        spec += b" " * (-len(spec) % 4)
        header = struct.pack("<4sIII4s", b"glTF", 2, 28+len(spec)+len(data), len(spec), b"JSON")
        (OUTPUT / f"{prefix}{name}.glb").write_bytes(
            header + spec + struct.pack("<I4s", len(data), b"BIN\0") + data)

    def gem(self, center, angle, length, width, depth, palette):
        """A solid cut crystal, elongated along the local radial axis."""
        def offset(x, y, z):
            c, s = math.cos(angle), math.sin(angle)
            return center[0]+x*c-y*s, center[1]+x*s+y*c, center[2]+z
        a, b = offset(0, 0, depth), offset(0, 0, -depth)
        belt = [offset(length, 0, 0), offset(0, width, 0),
                offset(-length, 0, 0), offset(0, -width, 0)]
        for i in range(4):
            self.face(palette[(3, 2, 1, 2)[i]], a, belt[i], belt[(i+1) % 4])
            self.face(palette[0], b, belt[(i+1) % 4], belt[i])

    def rail(self, path, palette):
        """Extrude a bevelled bar through left/right pairs, with front and back caps."""
        prev = None
        for left, right in path:
            ring = []
            for t, z in ((0, -.085), (1, -.085), (1, .012), (.83, .117), (.17, .117), (0, .012)):
                ring.append((left[0]*(1-t) + right[0]*t, left[1]*(1-t) + right[1]*t, z))
            if prev is not None:
                for i, color in enumerate((DARK, palette[0], palette[1], palette[2], palette[3], DARK)):
                    j = (i+1) % len(ring)
                    self.face(color, prev[i], ring[i], ring[j], prev[j])
            else:
                self.face(palette[0], *ring)
            prev = ring
        self.face(palette[-1], *reversed(prev))


def hoop(name, palette):
    # An undercut dark rim remains visible against the yellow torso and bright MR walls.
    shape = [(.877, -.079), (.877, .010), (.902, .048), (.940, .091),
             (1.027, .091), (1.067, .057), (1.093, .016), (1.093, -.079)]
    m = Solid()
    for i in range(48):
        start = math.tau * i / 48
        end = math.tau * (i+1) / 48
        colors = [palette[0], DARK, palette[0], palette[1],
                  palette[3] if i % 16 < 5 else palette[2], DARK, palette[0], DARK]
        for j, color in enumerate(colors):
            lo, hi = shape[j], shape[(j+1) % len(shape)]
            m.face(color, point(start, *lo), point(start, *hi), point(end, *hi), point(end, *lo))
    for k in range(3):
        a = math.tau*k/3 + math.pi/2
        m.gem(point(a, 1.07, .052), a, .153, .082, .105, palette)
    m.save(name)


def slices():
    """Twelve to two o'clock in a camera-facing frame, leaving a 6° gap per slot."""
    section = [(.840, -.078), (.840, .010), (.868, .046), (.906, .092),
               (1.046, .092), (1.090, .049), (1.119, .010), (1.119, -.078)]
    # Bright warm gold stands apart from both the red bevels and the yellow body.
    for name, colors in (
        ("red", ("8b1131", "ff1637", "ff5c57", "ff9170")),
        ("gold", ("c0710c", "ffce23", "ffe865", "fff9c4")),
        ("flash", ("ffad12", "fff8a8", "ffffeb", "ffffff")),
    ):
        m = Solid()
        first, last = math.radians(33), math.radians(87)
        for i in range(8):
            a = first+(last-first)*i/8
            b = first+(last-first)*(i+1)/8
            shade = [colors[0], DARK, colors[0], colors[1],
                     colors[3] if i > 4 else colors[2], DARK, colors[0], DARK]
            for j, color in enumerate(shade):
                lo, hi = section[j], section[(j+1) % len(section)]
                m.face(color, point(a, *lo), point(a, *hi), point(b, *hi), point(b, *lo))
        # Real end walls keep the bevel solid when viewed obliquely in stereo.
        m.face(DARK, *(point(first, *v) for v in reversed(section)))
        m.face(DARK, *(point(last, *v) for v in section))
        if name == "flash":
            m.gem(point(math.pi/3, 1.111, .075), math.pi/3, .120, .077, .097, GOLD)
        m.save("slice_" + name)


def orbit():
    # Three comet trails. Tangents and phase are baked so all particles rotate as one entity.
    m = Solid()
    for k in range(3):
        a = math.tau*k/3
        for i in range(9):
            r = 1 - i / 10
            b = a - i*.141
            pos = point(b, 1+.027*math.sin(3*b), .061*math.cos(3*b))
            m.gem(pos, b+math.pi/2, .078*r, .046*r, .052*r, GOLD if i > 2 else WHITE)
    m.save("orbit")


def lock():
    m = Solid()
    for k in range(4):
        a = (k+.5)*math.pi/2
        m.gem(point(a, .66, 0), a, .158, .077, .072, WHITE)
    # A central open diamond cues gaze capture without covering the actual aim point.
    for i in range(4):
        a = i * math.pi/2
        m.gem(point(a, .135, 0), a, .107, .062, .068, WHITE)
    m.save("lock")


def lift():
    m = Solid()
    for h in (-.48, .24):
        # Left/right pairs follow the chevron from its bottom-left to bottom-right.
        path = [((-.945, h-.16), (-.714, h-.444)), ((0, h+.527), (0, h+.095)),
                ((.945, h-.16), (.714, h-.444))]
        m.rail(path, GOLD if h < 0 else WHITE)
    m.save("lift")


def stroke():
    m = Solid()
    m.rail([((-.128, -.841), (.128, -.841)), ((-.21, .412), (.21, .412)),
            ((-.145, .704), (.145, .704))], GOLD)
    m.gem((0, .925, .025), math.pi/2, .167, .157, .13, WHITE)
    m.save("beat")


if __name__ == "__main__":
    hoop("red", RED)
    hoop("gold", GOLD)
    hoop("white", WHITE)
    slices()
    orbit()
    lock()
    lift()
    stroke()

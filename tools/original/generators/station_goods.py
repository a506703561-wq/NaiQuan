"""Handheld market miniatures. Run with Python 3.9+, no dependencies.

The meshes face +Z with Y up. Modelling units are millimetres. The pickup
pivot is the centre of the finished bounds, including the ornaments. All
parts of a miniature use one opaque vertex-colour draw, like rush_cues.
"""
from functools import lru_cache
from math import cos, sin, pi, tau, hypot, isfinite
from rush_cues import Solid, OUTPUT


# Deep shadow, shade, base, key light, polished bevel.
BRASS = ('743124', 'cc6722', 'f8ad39', 'ffda72', 'fff4ba')
IVORY = ('99613c', 'da9f60', 'ffe6af', 'fff4cd', 'fffcea')
LACQUER = ('580e30', '9f1136', 'df1b37', 'ff493d', 'ff9a66')
ROSE = ('710e54', 'bf2867', 'f05393', 'ff9eb0', 'ffe4d8')
JADE = ('07354b', '00696a', '0aa08e', '38e3b2', 'bbffe1')
OCEAN = ('142354', '194898', '3483d9', '64d6fa', 'd6ffff')
MIDNIGHT = ('0c1122', '132039', '263450', '385678', '648eb1')
STEEL = ('162238', '385168', '6891a6', 'afd6da', 'f4fdff')
WOOD = ('441936', '782e28', 'ae462a', 'db7335', 'ffb757')
AMETHYST = ('2c1350', '673298', '9055db', 'd98fff', 'ffe0ff')
FOAM = ('748cc2', '97cae8', 'd2f1ff', 'f7fcff', 'ffffff')
INK = ('0d132b',) * 5


def sub(a, b):
    return tuple(x-y for x, y in zip(a, b))


def cross(a, b):
    x, y, z = a
    u, v, w = b
    return y*w-z*v, z*u-x*w, x*v-y*u


def unit(a):
    d = hypot(*a)
    return tuple(x/d for x in a)


@lru_cache(None)
def paint(palette, level):
    # Baking a fixed key and rim light keeps silhouettes readable against
    # the bright passthrough feed, even on the underside of a held item.
    k = min(3, int(level))
    a, b = bytes.fromhex(palette[k]), bytes.fromhex(palette[k+1])
    return bytes(round(u+(v-u)*(level-k)) for u, v in zip(a, b)).hex()


class Mini(Solid):
    def surface(self, palette, *points):
        n = unit(cross(sub(points[1], points[0]), sub(points[2], points[0])))
        light = -.39*n[0]+.68*n[1]+.58*n[2]
        rim = max(0, .7*n[0]+.5*n[1]-.47*n[2]) ** 5
        intensity = min(4., max(0., 1.53 + 2.39*light + 1.61*rim))
        self.face(paint(palette, round(intensity*16)/16), *points)

    def compose(self, item, zturn=0., yturn=0., xturn=0., position=(0, 0, 0)):
        """Rotate a rigid cluster about its own origin, including its normals."""
        def transform(p):
            x, y, z = p
            y, z = y*cos(xturn)-z*sin(xturn), z*cos(xturn)+y*sin(xturn)
            x, z = x*cos(yturn)+z*sin(yturn), z*cos(yturn)-x*sin(yturn)
            return x*cos(zturn)-y*sin(zturn), y*cos(zturn)+x*sin(zturn), z
        start = len(self.xyz)
        self.xyz.extend(tuple(a+b for a, b in zip(transform(p), position)) for p in item.xyz)
        self.normal.extend(transform(n) for n in item.normal)
        self.colors.extend(item.colors)
        self.indices.extend(i+start for i in item.indices)

    def finish(self, name):
        bounds = [(min(v), max(v)) for v in zip(*self.xyz)]
        span = max(hi-lo for lo, hi in bounds)
        center = [(lo+hi)/2 for lo, hi in bounds]
        self.xyz = [tuple(.090*x/span for x in sub(p, center)) for p in self.xyz]
        assert len(self.xyz) < 65536 and max(self.indices) < len(self.xyz)
        assert all(isfinite(v) and abs(v) <= .04501 for p in self.xyz for v in p)
        assert len(self.indices) % 3 == 0
        for i in range(0, len(self.indices), 3):
            a, b, c = (self.xyz[j] for j in self.indices[i:i+3])
            assert hypot(*cross(sub(b, a), sub(c, a))) > 1e-13, (name, i)
        self.save(name, 'tt_goods_')
        print(f'{name:10} {len(self.indices)//3:4d} tris   ' +
              ' x '.join(f'{(hi-lo)*90/span:.1f}' for lo, hi in bounds) + ' mm')


def circular(m, p, profile, palette, n=16, front=False, aspect=1., hollow=False):
    """Turn an (axial coordinate, radius) profile around Y, or Z for badges.

    First ring is at bottom/back, winding counter-clockwise from +X.
    A hollow piece closes the inner wall by repeating the first ring.
    """
    x, y, z = p
    def vertex(t, r, angle):
        u, v = r*cos(angle), r*sin(angle)*aspect
        return (x+u, y+v, z+t) if front else (x+u, y+t, z-v)
    rings = [[vertex(t, r, i*tau/n) for i in range(n)] for t, r in profile]
    for start, end in zip(rings, rings[1:]):
        for i in range(n):
            m.surface(palette, start[i-1], start[i], end[i], end[i-1])
    if not hollow:
        m.surface(palette, *reversed(rings[0]))
        m.surface(palette, *rings[-1])


def disc(m, p, r, h, palette, front=False, n=16, aspect=1., edge=None):
    e = min(h*.26, r*.14) if edge is None else edge
    circular(m, p, [(-h/2, r-e), (-h/2+e, r), (h/2-e, r), (h/2, r-e)],
             palette, n, front, aspect)


def ball(m, p, rx, ry, rz, palette, n=12, layers=7):
    profile = [(ry*sin(a), rx*cos(a)) for a in
               (pi*(i/layers-.5)*.94 for i in range(layers+1))]
    circular(m, p, profile, palette, n, aspect=rz/rx)


def stick(m, a, b, r, palette, n=7):
    u = unit(sub(b, a))
    v = unit(cross(u, (0, 0, 1) if abs(u[2]) < .94 else (1, 0, 0)))
    w = cross(u, v)
    def ring(p):
        return [tuple(x+r*(y*cos(i*tau/n)+z*sin(i*tau/n))
                      for x, y, z in zip(p, v, w)) for i in range(n)]
    lo, hi = ring(a), ring(b)
    for i in range(n):
        m.surface(palette, lo[i-1], lo[i], hi[i], hi[i-1])
    m.surface(palette, *reversed(lo))
    m.surface(palette, *hi)


def cord(m, path, radius, palette):
    for a, b in zip(path, path[1:]):
        stick(m, a, b, radius, palette, 6)


def plate(m, shape, z, depth, palette, bevel=.12):
    """Bevel both faces of a convex or star-shaped plaque."""
    cx, cy = (sum(k)/len(k) for k in zip(*shape))
    def edge_loop(t, amount):
        return [(x+(cx-x)*amount, y+(cy-y)*amount, z+t*depth*.5) for x, y in shape]
    rings = [edge_loop(-1, bevel), edge_loop(-.53, 0), edge_loop(.53, 0), edge_loop(1, bevel)]
    for start, end in zip(rings, rings[1:]):
        for i in range(len(shape)):
            m.surface(palette, start[i-1], start[i], end[i], end[i-1])
    for i in range(len(shape)):
        m.surface(palette, (cx, cy, z+depth*.5), rings[3][i-1], rings[3][i])
        m.surface(palette, (cx, cy, z-depth*.5), rings[0][i], rings[0][i-1])


def box(m, x, y, z, width, height, depth, palette, corner=2):
    a, b = width*.5, height*.5
    d = min(a*.7, b*.7, corner)
    shape = [(a, b-d), (a-d, b), (-a+d, b), (-a, b-d),
             (-a, -b+d), (-a+d, -b), (a-d, -b), (a, -b+d)]
    plate(m, [(x+u, y+v) for u, v in shape], z, depth, palette, .08)


def points(x, y, r, sides=5):
    return [(x+cos(pi/2+i*pi/sides)*r*(.54 if i%2 else 1),
             y+sin(pi/2+i*pi/sides)*r*(.54 if i%2 else 1)) for i in range(2*sides)]


def gem(m, x, y, z, a, b, d, palette):
    m.gem((x, y, z), 0, a, b, d, palette[1:])


def glove(m):
    # Embroidered wrist and thumb inset under a rounded striking surface.
    g = Mini()
    box(g, 0, -26, 0, 48, 25, 37, MIDNIGHT, 6)
    for y in (-36, -17):
        box(g, 0, y, 0, 50, 5, 39, BRASS)
    for y in (-29, -23):
        box(g, 0, y, 19, 39, 2.4, 2, LACQUER)
    ball(g, (0, 8, 0), 32, 31, 25, LACQUER, 18, 11)
    ball(g, (-25, -3, 12), 12.5, 18, 13, LACQUER)
    ball(g, (-13, 26, 14), 7, 3, 4, IVORY, 8, 4)
    plate(g, points(4, 9, 15), 23.5, 4, BRASS)
    m.compose(g, zturn=-.18, yturn=.12)


def shield(m):
    outline = [(0, -43), (22, -27), (34, -7), (37, 26), (0, 43),
               (-37, 26), (-34, -7), (-22, -27)]
    for z, depth, width, color in ((-3, 15, 1, MIDNIGHT), (3, 9, .972, BRASS),
                                   (7, 5, .80, JADE), (10, 3, .66, MIDNIGHT)):
        plate(m, [(x*width, y*width) for x, y in outline], z, depth, color)
    for x in (-30, 30):
        disc(m, (x, 22, 8), 3.5, 3, IVORY, True, 8)
    gem(m, 0, 2, 11, 17, 25, 8, BRASS)
    gem(m, 0, 2, 16, 11, 17, 10, JADE)
    cord(m, [(-17, 0, -8), (-12, 0, -19), (12, 0, -19), (17, 0, -8)], 4, WOOD)


def charm(m):
    # Jade omamori, seam, cord, twin tassels and a raised lucky knot.
    cord(m, [(-8, 23, 0), (-8, 33, 0), (0, 40, 0), (8, 33, 0), (8, 23, 0)], 2.6, LACQUER)
    outline = [(-23, 16), (-23, -18), (-17, -24), (17, -24), (23, -18),
               (23, 16), (13, 26), (-13, 26)]
    plate(m, outline, 0, 17, BRASS)
    plate(m, [(x*.84, y*.84) for x, y in outline], 3, 15, JADE)
    for sign in (-1, 1):
        x = 9*sign
        circular(m, (x, 0, 0), [(-43, 5.8), (-40, 6), (-30, 3), (-24, 3)], LACQUER, 8)
        disc(m, (x, -29, 0), 5, 4, BRASS, n=8)
        cord(m, [(0, 9, 12), (x, 15, 12), (x*1.6, 10, 12),
                 (x, 6, 12), (0, 9, 12)], 1.8, IVORY)
    ball(m, (0, 9, 13), 4, 4, 4, LACQUER, 8, 5)
    gem(m, 0, -6, 12, 10, 11, 5, BRASS)


def blessing(m):
    # Two offset whorls of lotus petals surrounding a floating crystal.
    disc(m, (0, -23, 0), 21, 7, BRASS)
    for row in range(2):
        for i in range(7):
            petal = Mini()
            plate(petal, [(0, -8), (9, -3), (11, 6), (8, 14), (0, 26),
                          (-8, 14), (-11, 6), (-9, -3)], 0, 7,
                  ROSE if row == 0 else LACQUER, .26)
            a = tau*(i+.5*row)/7
            m.compose(petal, xturn=.89-row*.48, yturn=a,
                      position=(15*sin(a), -15+3*row, 15*cos(a)))
    gem(m, 0, 19, 0, 15, 24, 15, AMETHYST)
    for sign in (-1, 1):
        gem(m, 24*sign, 22+sign*5, 0, 4, 8, 4, BRASS)


def relic(m):
    # Hourglass. Open windows between the pillars make the sand visible in VR.
    for sign in (-1, 1):
        disc(m, (0, 38*sign, 0), 32, 8, MIDNIGHT)
        disc(m, (0, 33*sign, 0), 30, 4, BRASS)
        disc(m, (0, 42*sign, 0), 27, 4, JADE)
    for x in (-20, 20):
        for z in (-14, 14):
            stick(m, (x, -34, z), (x, 34, z), 3.3, BRASS, 8)
            disc(m, (x, 0, z), 4.6, 9, AMETHYST, n=8)
    circular(m, (0, 0, 0), [(-31, 19), (-26, 19), (-14, 1.3), (2, 1.3),
                            (12, 12), (22, 17), (24, 17)], BRASS)
    disc(m, (0, 0, 0), 6.5, 7, JADE)
    disc(m, (0, 28, 0), 19, 5, FOAM)


def tea(m):
    disc(m, (0, -26, 0), 38, 5, IVORY)
    disc(m, (0, -23, 0), 37, 3, BRASS)
    disc(m, (0, -20, 0), 18, 5, JADE)
    circular(m, (0, 0, 0), [(-18, 17), (-13, 24), (4, 29), (13, 30)], JADE, 22)
    disc(m, (0, 13, 0), 31.3, 4, BRASS, n=22)
    disc(m, (0, 15, 0), 26, 2, WOOD, n=22)
    cord(m, [(28, 10, 0), (41, 10, 0), (43, 2, 0), (38, -6, 0), (23, -10, 0)], 3, BRASS)
    for x in (-8, 5):
        cord(m, [(x, 15, 0), (x+5, 22, 0), (x, 28, 0), (x+2, 36+x*.45, 0)], 1.95, IVORY)
    plate(m, points(0, 2, 9, 4), 29, 4, IVORY)


def potion(m):
    circular(m, (0, 0, 0), [(-37, 20), (-31, 27), (-22, 31), (-1, 32),
                            (11, 25), (17, 14), (26, 13)], LACQUER, 20)
    disc(m, (0, -35, 0), 23, 7, BRASS)
    disc(m, (0, 22, 0), 18, 7, BRASS)
    disc(m, (0, 31, 0), 13, 14, WOOD)
    disc(m, (0, 36, 0), 14, 4, BRASS)
    disc(m, (0, -10, 30), 20, 5, BRASS, True)
    disc(m, (0, -10, 33), 17, 3, LACQUER, True)
    box(m, 0, -10, 35, 24, 8, 3, FOAM)
    box(m, 0, -10, 36, 8, 24, 3, FOAM)
    ball(m, (-14, 11, 19), 6, 3, 5, IVORY, 9, 5)


def coin(m):
    # Milled edge, recessed field and a real square hole.
    circular(m, (0, 0, 0), [(-6, 35), (-6, 39), (-4, 42), (4, 42), (6, 39),
                            (6, 35), (3, 34), (-3, 34), (-6, 35)], BRASS, 24, True, hollow=True)
    for i in range(24):
        def v(j, z, inner=False):
            a = tau*j/24
            r = 11/max(abs(cos(a)), abs(sin(a))) if inner else 36
            return r*cos(a), r*sin(a), z
        for z in (-3, 3):
            ring = [v(i, z, True), v(i, z), v(i+1, z), v(i+1, z, True)]
            m.surface(WOOD if i%6 in (0, 5) else BRASS, *(ring if z > 0 else reversed(ring)))
        m.surface(WOOD, v(i, -3, True), v(i, 3, True), v(i+1, 3, True), v(i+1, -3, True))
        a = tau*i/24
        stick(m, (41*cos(a), 41*sin(a), -3), (41*cos(a), 41*sin(a), 3), 1.25, IVORY, 5)
    for sign in (-1, 1):
        box(m, 0, 13*sign, 3, 30, 4, 4, IVORY)
        box(m, 13*sign, 0, 3, 4, 26, 4, IVORY)
        gem(m, 0, 25*sign, 3, 7, 6, 5, LACQUER)
        gem(m, 25*sign, 0, 3, 6, 7, 5, JADE)


def scroll(m):
    box(m, 0, 0, 0, 50, 67, 4, IVORY, 3)
    for s in (-1, 1):
        y = s*32
        stick(m, (-34, y, 1), (34, y, 1), 4, WOOD, 12)
        stick(m, (-26, y, 1), (26, y, 1), 7, IVORY, 14)
        for t in (-1, 1):
            stick(m, (26*t, y, 1), (30*t, y, 1), 6, BRASS, 10)
        box(m, s*21, 0, 2, 2, 55, 2, BRASS)
    for i, length in enumerate((29, 22, 29, 17)):
        box(m, length/2-15, 17-7*i, 2, length, 3, 2, MIDNIGHT)
    disc(m, (7, -15, 4), 8, 4, LACQUER, True, 10)
    gem(m, 7, -15, 6, 4, 5, 2, BRASS)


def hammer(m):
    h = Mini()
    disc(h, (0, -8, 0), 7, 68, WOOD, n=10)
    for y in (-40, -17, 4):
        disc(h, (0, y, 0), 9, 5, BRASS, n=10)
    for i in range(3):
        disc(h, (0, -34+6*i, 0), 8, 5, LACQUER, n=10)
    box(h, 0, 19, 0, 52, 26, 25, MIDNIGHT, 5)
    for s in (-1, 1):
        box(h, s*22, 19, 0, 7, 28, 27, BRASS)
        box(h, s*31, 19, 0, 12, 34, 31, STEEL, 4)
    gem(h, 0, 19, 13, 11, 11, 5, JADE)
    m.compose(h, zturn=-.57, yturn=-.16)


def ticket(m):
    t = Mini()
    box(t, 0, 0, 0, 80, 43, 5, LACQUER, 6)
    box(t, -9, 0, 3, 56, 35, 3, IVORY, 5)
    for y in range(-15, 16, 6):
        box(t, 23, y, 3, 2, 3, 2, IVORY)
    for y in (-9, 0, 9):
        box(t, 31, y, 3, 6, 4, 2, BRASS)
    plate(t, points(-19, 0, 15), 5, 4, LACQUER)
    for y, width in ((9, 16), (0, 12), (-9, 16)):
        box(t, 5, y, 5, width, 4, 2, JADE)
    m.compose(t, zturn=.21)


def parcel(m):
    box(m, 0, -11, 0, 62, 47, 53, JADE, 6)
    box(m, 0, 16, 0, 67, 13, 58, BRASS)
    box(m, 0, 19, 0, 67.5, 9, 59, JADE)
    box(m, 0, -6, 0, 12, 60, 60, LACQUER)
    box(m, 0, 21, 0, 68, 6, 12, LACQUER)
    for s in (-1, 1):
        cord(m, [(0, 24, 0), (s*14, 36, 0), (s*21, 33, 0),
                 (s*19, 26, 0), (0, 24, 0)], 3.8, LACQUER)
    ball(m, (0, 26, 0), 8, 8, 8, BRASS, 10, 6)
    gem(m, 0, -7, 30, 10, 12, 4, BRASS)


def camera(m):
    box(m, 0, -3, 0, 82, 53, 33, MIDNIGHT, 7)
    box(m, 0, 15, 0, 83, 13, 35, BRASS, 5)
    box(m, -29, -7, 13, 17, 34, 16, JADE, 4)
    box(m, 3, 24, 0, 26, 16, 24, MIDNIGHT, 5)
    box(m, 3, 25, 12, 15, 8, 3, FOAM)
    disc(m, (-26, 24, 0), 7, 7, LACQUER)
    for z, r, h, c in ((19, 23, 10, STEEL), (25, 20, 7, MIDNIGHT),
                         (29, 17, 3, BRASS), (32, 14, 4, INK), (34, 10, 3, OCEAN)):
        disc(m, (5, -6, z), r, h, c, True, 18)
    disc(m, (1, -2, 36), 4, 2, FOAM, True, 10)
    disc(m, (30, 14, 18), 4, 2, LACQUER, True, 8)


def fish(m):
    plate(m, [(15, 0), (39, -20), (34, 0), (39, 20)], 0, 9, LACQUER)
    plate(m, [(-16, 12), (13, 8), (8, 23), (-7, 28)], 0, 8, BRASS)
    ball(m, (-6, 0, 0), 32, 20, 16, LACQUER, 18, 9)
    ball(m, (-19, 1, 0), 20, 18, 16.7, IVORY, 16, 8)
    for sign in (-1, 1):
        ball(m, (-25, 4, sign*15), 6, 6, 3, INK, 10, 6)
        ball(m, (-27, 6, sign*18), 2, 2, 1, FOAM, 7, 4)
        plate(m, [(-8, -1), (13, -16), (12, -5), (6, 1)], 15*sign, 5, BRASS)
    ball(m, (-38, -5, 0), 4, 3, 5, LACQUER, 9, 4)


def drum(m):
    circular(m, (0, 0, 0), [(-26, 27), (-19, 30), (0, 34), (19, 30), (26, 27)], LACQUER)
    for sign in (-1, 1):
        disc(m, (0, 26*sign, 0), 32, 8, MIDNIGHT)
        disc(m, (0, 30*sign, 0), 31, 4, IVORY)
        disc(m, (0, 32*sign, 0), 13, 2, LACQUER)
    path = [(34*cos(tau*i/16), 22*(-1)**i, 34*sin(tau*i/16)) for i in range(17)]
    cord(m, path, 1.8, BRASS)
    for x, y, z in path[:-1]:
        ball(m, (x, y, z), 3, 3, 3, BRASS, 6, 4)
    stick(m, (-8, 36, -7), (39, 38, 14), 3, WOOD)
    ball(m, (-9, 38, -8), 7, 7, 7, BRASS, 8, 5)


def star(m):
    plate(m, points(0, 0, 43), -3, 17, JADE, .2)
    plate(m, points(0, 0, 39), 5, 15, BRASS, .19)
    for x in (-9, 9):
        ball(m, (x, 2, 13), 2.8, 4.8, 2.3, INK, 8, 5)
        ball(m, (x-1, 4, 15), 1, 1, 1, FOAM, 6, 4)
        ball(m, (1.5*x, -5, 12), 4, 2.5, 2, LACQUER, 8, 4)
    cord(m, [(-5, -5, 13), (-3, -8, 13), (2, -8, 13), (5, -5, 13)], 1.5, WOOD)


def cloud(m):
    ball(m, (0, -9, 0), 41, 15, 20, OCEAN)
    for x, y, r in ((-26, -3, 16), (25, -2, 17), (-5, 5, 23)):
        ball(m, (x, y, 0), r, r, r, FOAM, 14, 8)
    for x in (-10, 7):
        cord(m, [(x-4, 5, 21), (x, 2, 23), (x+4, 5, 21)], 1.65, MIDNIGHT)
    cord(m, [(20, 31, 0), (33, 31, 0), (20, 17, 0), (33, 17, 0)], 2.6, BRASS)


def pin(m):
    # An enamel frog medallion, with two lengths of pleated ribbon.
    for s in (-1, 1):
        cloth = Mini()
        plate(cloth, [(-10, -25), (0, -19), (10, -25), (10, 12), (-10, 12)], -8, 5, LACQUER)
        box(cloth, 0, -1, -5, 5, 31, 2, BRASS)
        m.compose(cloth, zturn=s*.34, position=(s*10, -17, 0))
    disc(m, (0, 8, 0), 32, 11, BRASS, True, 20)
    disc(m, (0, 8, 6), 27, 5, MIDNIGHT, True, 20)
    ball(m, (0, 6, 8), 21, 14, 8, JADE)
    for x in (-11, 11):
        ball(m, (x, 17, 10), 8.5, 8.5, 6, JADE, 10, 7)
        ball(m, (x, 18, 15), 5, 5, 3.5, IVORY, 10, 6)
        ball(m, (x, 18, 18), 3, 3, 2, INK, 8, 5)
    cord(m, [(-7, 5, 16), (-4, 2, 16), (4, 2, 16), (7, 5, 16)], 1.25, INK)


if __name__ == '__main__':
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for make in (glove, shield, charm, blessing, relic, tea, potion, coin, scroll,
                 hammer, ticket, parcel, camera, fish, drum, star, cloud, pin):
        item = Mini()
        make(item)
        item.finish(make.__name__)

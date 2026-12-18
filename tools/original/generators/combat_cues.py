"""Single-primitive, solid training and opponent cues. Run after rush_cues.py."""
from math import cos, sin, pi, tau

from rush_cues import DARK, GOLD, WHITE, Solid, point

ARMOUR = ("4b226a", "a839c8", "f55bb5", "ffe1f2")
TEAL = ("123b65", "0c97b7", "50e9eb", "daffff")


def arc(mesh, angle, sweep, radius, width, palette, steps=10, rise=0., tip=.40):
    """Closed, tapered rail. Lift the tip towards the player as the rail narrows."""
    last = None
    for i in range(steps + 1):
        t = i / steps
        a = angle + sweep*t
        w = width * (1 - t*(1-tip))
        z = t * rise
        face = [point(a, radius + w*r, z + w*d) for r, d in (
            (-.80, -.61), (.84, -.61), (1., .02), (.72, .53),
            (.44, .88), (-.43, .88), (-.71, .53), (-1., .11))]
        if last is None:
            mesh.face(DARK, *face)
        else:
            for j, color in enumerate((DARK, palette[0], DARK, palette[3],
                                       palette[1], palette[2], DARK, palette[0])):
                k = (j + 1) % len(face)
                mesh.face(color, last[j], face[j], face[k], last[k])
        last = face
    mesh.face(palette[3], *reversed(last))


def streak(mesh, angle, radius, size, palette, count=6, z=0.):
    """A stream of faceted sparks sharing one transform and one draw."""
    for i in range(count):
        a = angle - size * i * 1.71 / radius
        r = size * (1 - i/count)
        pos = point(a, radius + sin(i*2.2)*r*.57, z + r*cos(i*.91))
        mesh.gem(pos, a+pi/2, r, r*.49, r*.56, WHITE if i < 2 else palette)


def window():
    m = Solid()
    for k in range(4):
        a = k * pi/2
        arc(m, a, 1.42, .94, .111, GOLD, 11, .069, .52)
        streak(m, a+.73, 1.135, .070, GOLD, z=.048)
        m.gem(point(a-.08, .72, .062), a, .131, .057, .079, WHITE)
    return m


def weak():
    m = Solid()
    # The open diamond is the static weak point even when its glints pulse.
    corners = [(1., 0.), (0., 1.), (-1., 0.), (0., -1.), (1., 0.)]
    m.rail([((x, y), (.709*x, .709*y)) for x, y in corners], WHITE)
    for k in range(4):
        a = k * pi/2
        m.gem(point(a, 1.03, .076), a, .172, .115, .15, WHITE)
        m.gem(point(a, .31, .037), a, .138, .049, .082, TEAL)
    return m


def pair():
    m = Solid()
    for side in (-1, 1):
        m.rail([((1.10*side, -.44), (1.19*side, -.326)),
                ((.76*side, 0), (.984*side, 0)),
                ((1.10*side, .44), (1.19*side, .326))], GOLD)
        for i in range(3):
            m.gem(((1.178+i*.109)*side, 0, .093-i*.043), 0,
                  .065-i*.013, .053-i*.011, .062-i*.01, WHITE if not i else GOLD)
    return m


def core():
    m = Solid()
    # Raised inner jewel and a hollow sight, with a gap at each cardinal.
    for k in range(4):
        a = k*pi/2
        arc(m, a+.18, pi/2-.36, .925, .13, GOLD, 8, .091)
        m.gem(point(a, .75, .049), a, .266, .106, .152, WHITE)
    m.gem((0, 0, .031), 0, .223, .223, .219, GOLD)
    return m


def shell():
    m = Solid()
    for k in range(6):
        a = k*pi/3
        arc(m, a+.056, .893, .95, .041, ARMOUR, 8, .11)
        m.gem(point(a, .975, .041), a, .102, .045, .082, ARMOUR)
        streak(m, a+.94, 1.033, .041, ARMOUR, z=.075)
    return m


def ward():
    m = Solid()
    # A raised shield with two reinforcing ribs. No opaque panel over the face.
    edge = [(0., .941), (.839, .623), (.775, -.175), (.520, -.596),
            (0., -.996), (-.520, -.596), (-.775, -.175),
            (-.839, .623), (0., .941)]
    m.rail([((x, y), (x*.747, y*.747)) for x, y in edge], TEAL)
    for side in (-1, 1):
        m.gem((side*.219, .043, .056), pi/2, .463, .101, .154, WHITE)
    return m


def arrow():
    m = Solid()
    # Mesh points down. RingWorld rotates it onto the tangent of each punch.
    m.rail([((-.98, .219), (-.736, .48)), ((0, -.699), (0, -.173)),
            ((.98, .219), (.736, .48))], GOLD)
    for side in (-1, 1):
        for i in range(4):
            s = .124 - i*.024
            m.gem((side*(.272+.091*i), .359+.287*i, .11-.078*i),
                  pi/2, s*1.36, s*.69, s*.85, WHITE if not i else GOLD)
    return m


def spark():
    m = Solid()
    m.gem((0., 0., 0.), 0., 1., .97, .944, GOLD)
    return m


def sweep():
    m = Solid()
    arc(m, .09, 2.741, .828, .104, ARMOUR, 15, .157, .12)
    arc(m, .37, 1.886, .625, .057, WHITE, 11, .09, .18)
    streak(m, 2.89, .939, .074, ARMOUR, 12, .12)
    return m


if __name__ == "__main__":
    for cue in (window, weak, pair, core, shell, ward, arrow, spark, sweep):
        cue().save(cue.__name__, prefix="guide_")

"""Sleeves fitted to the arena gloves. One opaque primitive per sleeve or gauge."""
from math import cos, sin, pi, tau

from rush_cues import Solid, GOLD, WHITE

IRON = ("101c2e", "253451", "556889", "a7bdda")
MAGMA = ("5b182b", "bf3a23", "ff8c32", "ffe5a0")
STAR = ("461860", "763cc5", "d797ff", "fff5ff")
TIDE = ("0e316d", "1978bd", "5fd7fc", "e4fdff")
STEEL = ("15374c", "257171", "4ad1ac", "dcfff4")
WIND = ("144c54", "38af91", "98ffca", "f1ffef")
SHIELD = ("146372", "22a6b2", "67f4eb", "e3ffff")
CRACK = ("651d1b", "df5c1d", "ffb622", "fff2a3")


def face(x, y, z):
    # Local X across the glove, Y toward the knuckles, Z above the wrist.
    return x, .083 + .36*y + .933*z, .068 - .933*y + .36*z


def gauge(x, y, z):
    return x, .045 + .934*y + .357*z, .126 - .357*y + .934*z


def plain(x, y, z):
    return x, y, z


def enamel(m, outline, palette, base=0., relief=.006, plane=face):
    """Raised polygon, with a shaded bevel and a real return on the sides."""
    x = sum(p[0] for p in outline) / len(outline)
    y = sum(p[1] for p in outline) / len(outline)
    ring = [plane(a, b, base) for a, b in outline]
    rim = [plane(a*.78+x*.22, b*.78+y*.22, base+relief) for a, b in outline]
    peak = plane(x, y, base+1.27*relief)
    for i, (a, b) in enumerate(outline):
        m.face(palette[2 if b>y else 1], peak, rim[i-1], rim[i])
        m.face(palette[3 if b>y and a<x else (2 if a<x else 0)],
               rim[i-1], ring[i-1], ring[i], rim[i])
    m.face(palette[0], *reversed(ring))


def polygon(x, y, rx, ry, sides, turn=0.):
    return [(x + rx*cos(turn+i*tau/sides), y + ry*sin(turn+i*tau/sides))
            for i in range(sides)]


def bar(m, a, b, width, palette, base, relief=.004, plane=face):
    dx, dy = b[0]-a[0], b[1]-a[1]
    k = width*.5 / (dx*dx+dy*dy)**.5
    u, v = k*dy, -k*dx
    enamel(m, [(a[0]+u, a[1]+v), (b[0]+u, b[1]+v),
               (b[0]-u, b[1]-v), (a[0]-u, a[1]-v)], palette, base, relief, plane)


def band(m, palette):
    # Original glove has a 69 mm cuff, a raised seam, and a curved wrist cap.
    # The front lip surrounds the seam, not the striking face.
    previous = None
    for z, radius, colors in ((.036,.080,IRON), (.044,.090,palette), (.055,.087,IRON),
                              (.095,.082,IRON), (.100,.085,palette), (.109,.081,palette),
                              (.116,.068,IRON)):
        ring = [(radius*cos(i*tau/16), -.010+radius*sin(i*tau/16), z) for i in range(16)]
        if previous:
            for i in range(len(ring)):
                c = 3 if i in (6,7) else 2 if i in (3,4,5) else 1 if i<10 else 0
                m.face(colors[c], previous[i-1], previous[i], ring[i], ring[i-1])
        previous = ring
    enamel(m, polygon(0., .002, .073, .042, 8), IRON, -.013, .011)
    for side in (-1, 1):
        enamel(m, polygon(side*.061, 0., .008, .013, 6), palette, -.004, .007)
    enamel(m, polygon(0., 0., .066, .019, 8), IRON, -.008, .006, gauge)
    for i in range(-2, 3):
        enamel(m, polygon(i*.021, 0., .0101, .0107, 6), IRON, -.001, .0025, gauge)


def basalt(m):
    for i in (-1,0,1):
        enamel(m, polygon(.032*i, 0., .022, .039-.007*abs(i), 6, pi/2), IRON, -.005, .014)
        enamel(m, polygon(.032*i, .004, .008, .022-.005*abs(i), 4), MAGMA, .011, .006)


def wedge(m):
    for s in (-1,1):
        enamel(m, [(s*.012,-.025), (s*.05,-.012), (s*.055,.041), (s*.017,.019)],
               MAGMA, -.003, .012)
    enamel(m, [(0., .064),(.022,-.01),(0.,-.037),(-.022,-.01)], WHITE, -.004, .019)
    enamel(m, polygon(0.,0.,.008,.024,4), MAGMA, .017,.007)


def sync(m):
    for s in (-1,1):
        for x in (.022,.048):
            for t in (-1,1):
                bar(m, (s*x,t*.026), (s*(x-.017),0.), .015, STAR if x<.04 else WHITE, .002)


def rhythm(m):
    for i in (-1,0,1):
        r = .021 if i else .030
        x = i*.039
        enamel(m, polygon(x, .002, r*.99, r*.39, 4), STAR, 0., .009)
        enamel(m, polygon(x, .002, r*.46, r*1.35, 4), WHITE, .004, .011)
        enamel(m, polygon(x, .002, r*.28, r*.36, 4), STAR, .016, .005)


def padded(m):
    for i in (-1,1):
        enamel(m, polygon(i*.043, -.001,.016,.031,6,pi/2), IRON, -.004,.012)
    enamel(m, [(0.,-.039),(.033,-.014),(.035,.022),(0.,.036),(-.035,.022),(-.033,-.014)],
           STEEL, -.002,.012)
    for i in range(-1,2):
        bar(m, (.014*i,-.021+.009*abs(i)), (.014*i,.019), .008, WHITE, .011)


def foam(m):
    for s in (-1,1):
        for i in range(3):
            x = i*.019
            enamel(m, [(s*x,-.025), (s*(x+.019),-.015), (s*(x+.027),.031-i*.006),
                       (s*(x+.003),.014)], TIDE, -.003+i*.003, .009)
            enamel(m, polygon(s*(x+.018),.022-i*.007,.009,.009,6), WHITE, .008, .005)
    enamel(m, polygon(0.,.003,.012,.03,4), TIDE, .008,.008)


def anchor(m):
    for s in (-1,1):
        bar(m, (0.,-.031), (s*.04,-.014), .012, TIDE, .003)
        enamel(m, [(s*.025,-.012), (s*.051,.011), (s*.044,-.024)], WHITE, .004,.007)
    bar(m, (0.,-.031), (0.,.029), .013, TIDE, .006)
    bar(m, (-.026,.011), (.026,.011), .010, WHITE, .007)
    enamel(m, polygon(0.,.028,.012,.012,8), GOLD, .008,.006)


def feather(m):
    for s in (-1,1):
        for i in range(3):
            y = .018-i*.016
            enamel(m, [(s*.006,y-.014),(s*(.079-i*.012),y+.033),(s*(.042-i*.006),y-.003),
                       (s*.008,y-.019)], WHITE if i==1 else WIND, .001+i*.002,.007)
    enamel(m, polygon(0.,0.,.012,.033,4), WIND, .006,.011)


def swift(m):
    for s in (-1,1):
        enamel(m, [(0.,.017),(s*.082,.026),(s*.061,.003),(s*.008,-.011)], WIND, -.001,.009)
        enamel(m, [(0.,.004),(s*.039,-.037),(s*.005,-.019)], WHITE, .005,.008)
    enamel(m, polygon(0.,.013,.013,.031,4), WHITE, .011,.008)


def coin(m):
    for s in (-1,1):
        for i in range(3):
            y = i*.016-.024
            enamel(m, [(s*.029,y),(s*.059,y+.018),(s*.055,y+.004),(s*.032,y-.01)], GOLD, .001,.006)
    enamel(m, polygon(0.,.002,.033,.033,12), GOLD, -.002,.013)
    enamel(m, polygon(0.,.002,.017,.017,4,pi/4), IRON, .014,.003)
    enamel(m, polygon(0.,.002,.010,.010,4), GOLD, .018,.004)


def armour():
    # The centre stays open for the existing deformation and contact effects.
    m = Solid()
    for s in (-1,1):
        for t in (-1,1):
            bar(m, (s*.92, t*.41), (s*.92, t*.96), .11, WHITE, -.1, .16, plain)
            bar(m, (s*.92, t*.93), (s*.54, t*.93), .10, WHITE, -.1, .16, plain)
            m.gem((s*.88,t*.87,.04), pi/4, .11,.096,.11, IRON)
    m.save("rim","gear_")
    m = Solid()
    for s in (-1,1):
        points = [(.81*s,.81*s),(.52*s,.41*s),(.59*s,.22*s),
                  (.29*s,.19*s),(.17*s,-.039*s)]
        for a,b in zip(points,points[1:]):
            bar(m, a,b,.09,CRACK,-.03,.12,plain)
        bar(m,points[1],(.16*s,.72*s),.066,CRACK,-.07,.085,plain)
        m.gem((.81*s,.81*s,.011), .77, .224,.116,.146, CRACK)
    m.save("fault","gear_")


def rival():
    # Matching pairs share a primitive. The round cheek studs and small pearl
    # belong to the shield, not to a new eye on the fighter's face.
    for count in (1,2,3):
        m=Solid()
        for s in (-1,1):
            for i in range(count):
                r = (.046,.037,.031)[i]
                x,y = (.406-i*.017)*s,.086-i*.084
                outline = [(x+u*r,y+v*r) for u,v in
                           ((0.,-1.),(.68,-.56),(.92,.01),(.92,.49),(.61,.82),
                            (0.,1.),(-.61,.82),(-.92,.49),(-.92,.01),(-.68,-.56))]
                enamel(m,outline,TIDE,-.01,.018,plain)
                enamel(m,polygon(x,y+.05*r,.31*r,.36*r,8),SHIELD,.013,.009,plain)
                for a in (-1,1):
                    m.gem((x+a*.49*r,y+.37*r,.014),.36,.005,.005,.004,WHITE)
        m.save("ward"+str(count),"gear_")


def generate():
    for fn, palette in ((basalt, MAGMA),(wedge, MAGMA),(sync, STAR),(rhythm, STAR),
                        (padded, STEEL),(foam, TIDE),(anchor, TIDE),(feather, WIND),
                        (swift, WIND),(coin, GOLD)):
        m = Solid()
        band(m, palette)
        fn(m)
        m.save(fn.__name__, "gear_")
    for amount in range(1,6):
        m = Solid()
        for j in range(amount):
            enamel(m, polygon((j-2)*.021, 0., .0097,.0105,6), SHIELD, .002,.006,gauge)
        m.save("shield"+str(amount), "gear_")
    m = Solid()
    m.gem((0.,0.,0.), .34, 1.,.49,.44, SHIELD)
    m.save("shard","gear_")
    armour()
    rival()


if __name__=="__main__":
    generate()

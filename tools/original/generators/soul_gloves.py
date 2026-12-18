"""Bake all leather finishes with python -B tools/arena.py --soul-gloves.

The crest is part of the base glove's opaque primitive, leaving the wrist free
for expedition sleeves, armour gauges and the separate stamina readout.
"""
from math import pi, tau, cos, sin, hypot

CREAM = "fff1bb"
INK = "23172a"
METAL = "ffbd3a"
RIM = ("b4511e", METAL, "ffde73", CREAM)
FINISHES = {
    "pearl": ("fff6db", "131527", "acb6cf", "d7e2f3"),
    "red": ("ff2342", "391329", "ffa834", "ffbd3a"),
    "aqua": ("32e8fd", "0b2050", "e3ffff", "bbfbff"),
    "violet": ("a569ff", "251446", "ffb8fc", "fadaff"),
    "gold": ("ffc040", "661029", "ffed88", "ffce3d"),
    "dawn": ("ff783f", "4b1a36", "fff4c6", "ffce46"),
    "coin": ("c51d37", "470f27", METAL, CREAM),
    "jade": ("09c898", "073844", "fbe683", "e2fff3"),
}


def badge(g, name):
    # Inlay coordinates are mm on the tangent plane behind the knuckles. Its
    # lower rim penetrates the curved shell, so there is no gap from either eye.
    def point(x, y, h=3.):
        return x*.001, .090 + (.99*h-.14*y)*.001, -.046 - (.99*y+.14*h)*.001

    def face(color, *points):
        a, b, c = [point(*p) for p in points[:3]]
        x, y, z = (v-u for u, v in zip(a, b))
        i, j, k = (v-u for u, v in zip(a, c))
        n = (y*k-z*j, z*i-x*k, x*j-y*i)
        length = hypot(*n)
        offset = len(g.pos)
        for p in points:
            g.v(point(*p), tuple(t/length for t in n), color)
        for idx in range(2, len(points)):
            g.faces.extend([offset, offset+idx-1, offset+idx])

    def arc(i, radius, h):
        turn = i*tau/24
        return radius*cos(turn), radius*sin(turn), h

    def disc(radius, h, color):
        for i in range(24):
            face(color, (0,0,h), arc(i,radius,h), arc(i+1,radius,h))

    def ring(r0, h0, r1, h1, palette):
        for i in range(24):
            col = palette[int(1.98 + 1.95*cos((i-9)*tau/24))]
            face(col, arc(i,r0,h0), arc(i+1,r0,h0), arc(i+1,r1,h1), arc(i,r1,h1))

    rim = {"aqua": ("1255a3","32e8fd","9dffff","f5ffff"),
           "violet": ("561d8e","d685ff","ffd5ff","fffaff")}.get(name,RIM)
    ring(38,-13,38,1,(INK,)*4)
    ring(38,1,35,4,rim)
    ring(35,4,31,4,rim[::-1])
    ring(31,4,28,2,rim)
    if name == "aqua":
        disc(28,2,"112b64")
        for i in range(2,24,4):
            face("c9ffff",(0,0,4),arc(i-1,13,3),arc(i,26,4))
            face("46e6ff",(0,0,4),arc(i,26,4),arc(i+1,13,3))
        disc(6,4.2,"ffffff")
        return
    if name == "red":
        disc(28,2,"860c26")
        # Folded flame with a second, shorter tip.
        for outline, tone, h, center in [
            ([(-2,26),(11,11),(12,3),(18,11),(20,0),(15,-14),
              (5,-22),(-10,-20),(-19,-8),(-16,6),(-11,-2),(0,14)],
             "ff9b19",3,(1,-5)),
            ([(2,10),(10,-8),(4,-18),(-5,-18),(-10,-9)],CREAM,4,(1,-9))]:
            for i,pt in enumerate(outline):
                face(tone,(*center,h),(*pt,h),(*outline[i-1],h))
        return
    if name == "violet":
        disc(28,2,"4b1371")
        face("fffaff",(-19,-5),(-4,-5),(15,23),(-3,23))
        face("ffbefc",(-13,-5,3.1),(-12,-24,3.1),(19,5,3.1),(-3,5,3.1))
        return
    if name == "gold":
        disc(28,2,"851733")
        face(METAL,(-14,-11),(14,-11),(17,3),(-17,3))
        for x in (-14,0,14):
            face(CREAM,(x-5,2),(x+5,2),(x*1.42,13 if x else 23))
        face(CREAM,(-13,-17),(13,-17),(13,-13),(-13,-13))
        face("0ce4e0",(0,-9,3.1),(6,-4,3.1),(0,1,3.1),(-6,-4,3.1))
        return
    if name == "coin":
        disc(28,2,"f9a228")
        ring(26,2.1,24,2.8,(INK,)*4)
        ring(24,2.8,22,2.1,RIM)
        for s,h,c in [(14,2.6,CREAM),(10,2.8,INK),(7,3,"8f1826")]:
            face(c,(-s,-s,h),(s,-s,h),(s,s,h),(-s,s,h))
        return
    disc(28,2,"7f1430" if name=="dawn" else "063b41")
    if name == "dawn":
        for i in range(0,13,2):
            face(METAL,arc(i-.8,13,2.4),arc(i,26,3.5),arc(i+.8,13,2.4))
        disc(12,2.8,CREAM)
        for y,w,c in [(-14,22,INK),(-11,24,CREAM),(-20,15,METAL)]:
            face(c,(-w,y-2,3.1),(w,y-2,3.1),(w,y+2,3.1),(-w,y+2,3.1))
        return
    for i in range(0,24,3):
        apex = arc(i,34 if i%6==0 else 21,5)
        face(METAL, (0,0,9), arc(i-1.5,10,3), apex)
        face(CREAM, (0,0,9), apex, arc(i+1.5,10,3))
    disc(7,8.7,INK)
    disc(4,9.1,"46ffe2")


def bake_gloves(geometry):
    for name,(col,cuff,trim,clasp) in FINISHES.items():
        for side in (-1, 1):
            g=geometry()
            # Keep original arena dimensions and handedness for tracking and gear.
            g.ball(0,0,-.026,.096,.092,.118,col,26,15)
            g.ball(.009*side,-.035,-.037,.079,.062,.090,cuff)
            g.ball(.069*side,-.033,-.018,.043,.044,.073,col)
            g.ball(0,-.016,.074,.080,.070,.072,cuff)
            seam=len(g.faces)
            for k in range(3):
                g.hoop(0,-.011,.053+.021*k,.069,.008,trim if k==1 else col,m=26)
            g.hoop(0,.004,0,.091,.0028,trim,-.1,pi+.1,m=32)
            # Hoops loop over the cross section first. Winding must agree with
            # the outside normals or the lit renderer shades the piping black.
            for i in range(seam,len(g.faces),3):
                g.faces[i+1],g.faces[i+2]=g.faces[i+2],g.faces[i+1]
            g.box(0,.063,.071,.046,.009,.024,clasp)
            for i in (-1,0,1):
                g.box(.010*i,.068,.071,.004,.002,.012,cuff,rot=-.37)
            if name!="pearl":
                badge(g,name)
            g.save(f"glove{name}{side}")

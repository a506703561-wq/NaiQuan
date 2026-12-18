"""Volumetric, one-primitive tells for the fighter. Run from tools or the repo root."""
from math import cos, sin, pi, tau

from rush_cues import Solid


EMBER = ("7c1824", "ce2521", "ff4d1b", "ff9721")
CORE = ("eb452a", "ff8c2d", "ffd274", "fff4b0")
CRIMSON = ("5d1426", "b32722", "ff5737", "ffd9a2")
MINT = ("08605f", "0aa9a3", "36dfcc", "adfff2")
FOAM = ("2b898b", "72c7b5", "b5f1d8", "f1fff4")
GLINT = ("5edccd", "b1fff7", "f3fffa", "ffffff")


def loft(m, sections, colors, sides=10):
    """Join elliptical cross sections along Y. The first and last are points."""
    rows = []
    for y, x, z, width, depth in sections:
        if width:
            rows.append([(x+width*cos(i*tau/sides), y, z+depth*sin(i*tau/sides))
                         for i in range(sides)])
        else:
            rows.append([(x,y,z)]*sides)
    for k, (a,b) in enumerate(zip(rows, rows[1:])):
        for i in range(sides):
            j = (i+1) % sides
            # Hand-painted facet bands. Visible from both sides in room light.
            t = (i+.5)*tau/sides
            light = .81*sin(t)-.48*cos(t)+.22*k
            col = colors[0 if light < .14 else 1 if light < .68 else 2 if light < 1.42 else 3]
            if a[i]!=a[j]:
                m.face(col, a[i], b[i], a[j])
            if b[i]!=b[j]:
                m.face(col, b[i], b[j], a[j])


def bubble(m, center, axes, palette, sides=9):
    x,y,z = center
    rx,ry,rz = axes
    profile = [(y-ry,x,z,0.,0.)]
    for a in (-.93,-.34,.34,.93):
        profile.append((y+ry*sin(a),x,z,rx*cos(a),rz*cos(a)))
    profile.append((y+ry,x,z,0.,0.))
    loft(m,profile,palette,sides)


def flame():
    m = Solid()
    # The lower knot sits at the shoulder. Curved tips and detached cinders
    # have real depth. The luminous inset faces forward, never a flat decal.
    for x, z, w, h, bend, palette in (
            (0.,0.,.28,1.,.15,EMBER),(-.19,-.04,.15,.71,-.16,EMBER),
            (.19,.03,.13,.55,.15,EMBER),(-.03,.166,.145,.63,-.05,CORE)):
        loft(m,[(-.064*h,x,z,0.,0.),(.16*h,x,z,w,.74*w),
                (.36*h,x+bend*.24,z,w*.84,.64*w),(.60*h,x+bend,z-.027,w*.51,.43*w),
                (.78*h,x+bend*.67,z+.03,w*.31,.33*w),(h,x+bend*1.12,z,0.,0.)],palette,8)
    m.gem((-.21,.913,.046),1.33,.068,.026,.033,CORE)
    m.gem((.332,.789,-.07),1.83,.049,.02,.024,EMBER)
    m.save("heat","mood_")


def vein():
    # Four concave corners read as a comic anger vein, never a targeting X.
    m = Solid()
    for turn in range(4):
        a = turn*pi*.5
        def point(x,y):
            return (x*cos(a)-y*sin(a),x*sin(a)+y*cos(a))
        pairs = []
        for j in range(8):
            b = pi*j/14.
            width = .055+.104*sin(2*b)
            pairs.append(tuple(point(.94-r*cos(b),.94-r*sin(b))
                               for r in (.71-width,.71+width)))
        m.rail(pairs,CRIMSON)
    m.save("vein","mood_")


def sweat():
    m = Solid()
    # Round, heavy bottom; the tail catches the warm brow before it lets go.
    loft(m,[(-.52,0.,0.,0.,0.),(-.45,0.,0.,.141,.127),
            (-.31,0.,0.,.217,.188),(-.16,.006,0.,.208,.201),
            (.056,-.024,-.006,.119,.112),(.32,-.061,0.,.058,.053),
            (.57,-.042,.012,0.,0.)],MINT,12)
    bubble(m,(-.104,-.179,.169),(.047,.087,.033),GLINT,7)
    bubble(m,(-.047,-.047,.135),(.028,.032,.021),GLINT,6)
    m.save("drop","mood_")


def breath():
    m = Solid()
    # A cloud with a trailing pair of bubbles, elongated along the exhale.
    for x,y,z,r in ((-.59,-.083,-.02,.055),(-.417,-.02,-.074,.093),
                    (-.162,-.07,.02,.186),(.075,.052,-.028,.283),
                    (.309,-.016,.027,.206),(.041,-.077,.106,.139)):
        bubble(m,(x,y,z),(r*1.04,r,r*.87),FOAM,7)
    m.save("breath","mood_")


if __name__ == "__main__":
    flame()
    vein()
    sweat()
    breath()

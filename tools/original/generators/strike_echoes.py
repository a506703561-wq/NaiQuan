"""Small solid afterimages for the twelve schools. All paths are open."""
from math import cos, sin, pi

from rush_cues import Solid, WHITE, GOLD
from trail_gear import WIND, TIDE, STAR, MAGMA, IRON

ROSE = ("96255b", "f35487", "ffa5bc", "fff0e3")
PEACH = ("c04425", "ff8056", "ffd499", "fff9de")


def ribbon(m, pts, width, colors):
    pairs = []
    for i,(x,y) in enumerate(pts):
        a,b = pts[max(i-1,0)],pts[min(i+1,len(pts)-1)]
        vx,vy = b[0]-a[0],b[1]-a[1]
        # Always leave a tiny end facet, even on the needle tips.
        k = width*(.035+max(0.,sin(pi*i/(len(pts)-1)))**.72)/(vx*vx+vy*vy)**.5
        pairs.append(((x-vy*k,y+vx*k),(x+vy*k,y-vx*k)))
    m.rail(pairs,colors)


def make(k):
    m=Solid()
    if k==1:  # Clean jab, a quick lift off the glove seam.
        for i in range(2):
            ribbon(m,[(-.8+.24*i,-.21+.32*i),(-.39,.1+.24*i),(.18,.22+.22*i),(.91,.12+.23*i)],
                   .082-.028*i,WHITE)
        m.gem((.67,.46,.15),-.15,.24,.084,.14,WHITE)
    elif k==2:  # A bouncing bead train under the egg.
        ribbon(m,[(-.89,.46),(-.59,-.09),(-.32,-.28),(0.,-.35),(.34,-.16),(.77,.55)],.081,WIND)
        for i in range(4):
            a=i*.73-1.12
            m.gem((.78*sin(a),.32-.914*cos(a),.1*i-.21),a,.13,.165,.14,WHITE)
    elif k==3:  # Open helix. Vertical scaling follows the stored compression.
        for j in range(3):
            ribbon(m,[(.67*cos(i*.35),.36*j-.49+.22*sin(i*.35)+.015*i)
                      for i in range(11)],.077,WHITE if j==1 else TIDE)
    elif k==4:  # Three ground-skimming paw wakes.
        for i in range(3):
            ribbon(m,[(-.95+i*.17,-.8+i*.38),(-.51+i*.18,-.32+i*.4),
                      (.09+i*.137,.05+i*.37),(.86,.19+i*.34)],.102,WHITE if i!=1 else WIND)
    elif k==5:  # The heart comes apart just before the late sweep.
        for s in (-1,1):
            ribbon(m,[(.13*s,-.79),(.67*s,-.113),(.78*s,.29),(.59*s,.6),
                      (.27*s,.63),(.055*s,.24)],.099,ROSE)
            m.gem((.8*s,.72,.084),s*.6,.135,.067,.073,PEACH)
    elif k==6:  # Pressure petals move out from the heel of the palm.
        for i in range(6):
            a=(i-2.5)*.5
            m.gem((.64*cos(a),.74*sin(a),.15*cos(i)),a,.42,.118,.18,PEACH if i%2 else MAGMA)
    elif k==7:  # A shaded crescent, never a second timing ring.
        for r,w,p in ((.69,.16,IRON),(.9,.066,GOLD)):
            ribbon(m,[(r*cos(i*.238-1.65)-.33,r*sin(i*.238-1.65)) for i in range(15)],w,p)
        for i in range(5):
            a=i*.44-.88
            m.gem((1.11*cos(a)-.33,1.11*sin(a),.08),a,.23 if i==2 else .12,.057,.1,GOLD)
    elif k==8:  # Short primary feathers, gold quill.
        for i in range(4):
            ribbon(m,[(-.67,-.54),(-.43+.21*i,-.11),(-.44+.37*i,.36),(-.61+.53*i,.91-.16*i)],
                   .114,WHITE if i!=2 else GOLD)
    elif k==9:  # Three soft pollen petals.
        for i in (-1,0,1):
            a=1.57+.81*i
            m.gem((.63*cos(a),.63*sin(a)-.19,.06),a,.48,.178,.182,WIND)
            m.gem((.96*cos(a),.96*sin(a)-.19,.18),a,.147,.078,.113,WHITE)
        m.gem((0.,-.27,.1),0.,.19,.16,.11,GOLD)
    elif k==10:  # Inward hollow spiral, with two evaporating spray tips.
        for s in (-1,1):
            ribbon(m,[(s*(.17+.059*i)*cos(.262*i),s*(.17+.059*i)*sin(.262*i))
                      for i in range(14)],.095,TIDE)
            m.gem((.77*s,.55*s,.13),.81,.2,.066,.08,WHITE)
    elif k==11:  # Three stars linked with open facets.
        ribbon(m,[(-.9,-.37),(-.37,-.19),(.09,.18),(.48,.31),(.89,.34)],.048,STAR)
        for x,y,r in ((-.73,-.33,.17),(.01,.11,.41),(.72,.34,.218)):
            m.gem((x,y,.118),.18,r,r*.29,r*.35,STAR)
            m.gem((x,y,.132),1.75,r*1.15,r*.24,r*.43,WHITE)
    else:  # Paired folds outside the gathering elbows.
        for i in (0,1):
            ribbon(m,[(-.54,-.71+.41*i),(.16,-.51+.42*i),(.68,-.21+.36*i),
                      (.81,.28+.26*i),(.63,.63+.19*i)],.1,ROSE if i==0 else PEACH)
    m.save(str(k),"strike_")


if __name__=="__main__":
    for form in range(1,13):
        make(form)

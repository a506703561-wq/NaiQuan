"""Single-draw scenery behind the expedition counters. python tools/station_sets.py

Coordinates in mm relative to the station's viewing pivot, +Z towards the
player. Exported GLBs are Y-up in metres. Keep the near field unobstructed
for the movable shopkeeper, chest lid, tools and both hands.
"""
from functools import lru_cache
from math import cos, sin, tau, pi, hypot, atan2
from random import Random

from rush_cues import Solid, linear

INK, NIGHT, TEAL, JADE = "10192d", "1b304a", "15606e", "34beb0"
DARK, WOOD, RED, BRICK = "391f2e", "784032", "df393b", "98303b"
BRONZE, GOLD, SUN, MILK = "af6233", "ffb549", "ffe19b", "ffefc5"
STEEL, BLUE, STONE, IRON = "6b859c", "7ee1ff", "455270", "263448"


@lru_cache(None)
def tint(color, amount):
    return bytes(min(255, round(x * amount)) for x in bytes.fromhex(color)).hex()


class Stage(Solid):
    """Baked lighting on faceted solids. No alpha, textures or live lights."""
    def __init__(self):
        super().__init__()
        self.lights = []

    def light(self,x,y,z,radius,color):
        self.lights.append((x/1000,y/1000,z/1000,(radius/1000)**2,linear(color)))

    def bake(self):
        # Spill is local to each facade, so its identity survives MR lighting.
        # Reduce the contrast of the low apron so the active counter reads.
        for i,((x,y,z),rgba) in enumerate(zip(self.xyz,self.colors)):
            ambient = min(.92,max(.45,.72+.62*y))
            v = [ambient]*3
            for a,b,d,r2,c in self.lights:
                f = 1 - ((x-a)**2+(y-b)**2+(z-d)**2)/r2
                if f>0:
                    for j in range(3):
                        v[j] += c[j]*f*f*1.95
            self.colors[i] = tuple(min(1.,rgba[j]*v[j] + .028*max(0,v[j]-1))
                                   for j in range(3)) + (1.,)

    def face(self, color, *points):
        super().face(color, *(tuple(a*.001 for a in p) for p in points))

    def box(self, x, y, z, w, h, d, color, turn=0):
        a, b = cos(turn), sin(turn)
        loop = [(x+u*w*a-v*h*b, y+u*w*b+v*h*a)
                for u,v in ((-.5,-.5), (.5,-.5), (.5,.5), (-.5,.5))]
        self.panel(z, d, color, loop)

    def panel(self, z, d, color, loop):
        """Extrude a convex XY profile specified counterclockwise."""
        front = [(x,y,z+d/2) for x,y in loop]
        self.face(color, *front)
        if not d:
            return
        back = [(x,y,z-d/2) for x,y in loop]
        self.face(tint(color,.53), *back[::-1])
        for i, (x,y) in enumerate(loop):
            a,b = loop[i-1]
            k = .72 + (.35*(a-x)-.12*(y-b))/hypot(x-a,y-b)
            self.face(tint(color,round(k,2)), front[i-1],back[i-1],back[i],front[i])

    def bar(self, z, d, a, b, size, color):
        x,y = a
        dx,dy = b[0]-x, b[1]-y
        self.box(x+dx/2, y+dy/2, z, hypot(dx,dy), size, d, color, atan2(dy,dx))

    def ring(self, x,y,z,r,width,color,n=36,first=0,span=tau,aspect=1):
        for i in range(n+1):
            a = first+span*i/n
            xy = cos(a),sin(a)*aspect
            near,far = [(x+v*xy[0],y+v*xy[1],z) for v in (r-width,r)]
            if i:
                self.face(color,p,q,far,near)
            p,q = near,far

    def disc(self,x,y,z,r,color,n=32,aspect=1):
        self.panel(z,0,color,[(x+r*cos(tau*i/n),y+r*aspect*sin(tau*i/n)) for i in range(n)])

    def lathe(self, x,y,z, levels, n=10):
        """Levels are triples of height, radius and surface color below."""
        for i,(h,r,c) in enumerate(levels):
            belt = [(x+r*cos(j*tau/n),y+h,z+r*sin(j*tau/n)) for j in range(n)]
            if not i:
                self.face(tint(c,.47), *belt)
            else:
                for j in range(n):
                    a = (j-.5)*tau/n
                    k = .72+.32*sin(a-.38)
                    self.face(tint(c,round(k,2)),prev[j-1],belt[j-1],belt[j],prev[j])
            prev = belt
        self.face(tint(c,1.08), *prev[::-1])

    def cylinder(self,x,y,z,r,h,color,n=10):
        self.lathe(x,y,z,[(0,r,color),(h,r,color)],n)

    def star(self,x,y,z,r,c=SUN):
        self.face(c,(x,y-r,z),(x+.21*r,y,z),(x,y+r,z),(x-.21*r,y,z))
        self.face(c,(x,y-.16*r,z),(x+.79*r,y,z),(x,y+.16*r,z),(x-.79*r,y,z))

    def coin(self,x,y,z,r):
        self.disc(x,y,z,r,BRONZE,16)
        self.disc(x,y+2,z+1,r*.92,GOLD,16)
        self.disc(x,y,z+2,r*.72,"dc7d28",16)
        self.ring(x,y,z+3,r*.85,2,SUN,16,0,pi)
        self.box(x,y,z+4,.69*r,.69*r,0,SUN)
        self.box(x,y,z+5,.5*r,.5*r,0,DARK)

    def lantern(self,x,y,z,top,col,light):
        self.light(x,y,z,438,light)
        self.cylinder(x,y+65,z,3,top-y-65,BRONZE,5)
        self.lathe(x,y,z,[(-84,18,INK),(-71,26,INK),(-67,29,GOLD),(-59,31,INK),
                         (-48,49,col),(-27,60,col),(24,61,light),(46,50,col),
                         (57,32,col),(64,33,INK),(68,30,GOLD),(78,27,INK)],12)
        self.disc(x,y,z+62,16,SUN,8)
        self.box(x,y,z+63,14,14,0,col,pi/4)
        self.lathe(x,y,z,[(-161,12,col),(-114,5,col),(-104,9,GOLD),(-95,5,BRONZE),
                         (-89,8,SUN),(-80,3,GOLD)],6)

    def frame(self,accent,roof,tile,wall):
        # Platform, private rear wall, and a thick sled-like front lip.
        self.box(0,-875,-870,1492,50,1040,INK)
        self.box(0,-873,-350,1460,9,6,BRONZE)
        for i in range(-6,7):
            self.box(i*112,-845,-870,110,10,1038,tile if i%2==0 else tint(tile,.87))
        self.box(0,-215,-1272,1470,1250,48,wall)
        for side in (-1,1):
            # Pillars in front, secondary timber screen behind.
            for x in (362,716):
                self.box(side*x,-210,-1219,36,1230,48,tint(accent,.64))
                self.box(side*x,-210,-1193,6,1220,5,BRONZE)
            for i in range(7):
                self.box(side*(396+i*46),-214,-1238,8,1208,14,tint(accent,.52))
            x=side*667
            self.lathe(x,-840,-815,[(0,65,INK),(67,62,tile),(92,49,BRONZE),
                (106,42,GOLD),(125,36,INK),(238,36,tint(accent,.74)),
                (260,37,BRONZE),(266,37,GOLD),(274,36,INK),
                (1036,36,accent),(1049,37,GOLD),(1072,44,INK),(1123,43,accent)],10)
            self.box(x,300,-1008,78,64,445,accent)
            for i in range(3):
                self.box(x,246+i*31,-815,109+i*18,32,121+i*28,
                         (roof,BRONZE,accent)[i])
            self.bar(-878,43,(side*533,303),(side*665,173),26,accent)
            self.box(x,178,-778,26,26,18,GOLD,pi/4)
            # Finger-jointed bracket and a diamond tile on the pillar face.
            self.box(x,147,-786,22,4,3,SUN)
            self.box(x,130,-786,13,13,4,GOLD,pi/4)
            self.box(x,62,-779,3,87,3,BRONZE)
            self.box(x,2,-779,8,8,3,BRONZE,pi/4)

        # Upturned eaves. One long, layered beam with bronze knee braces.
        self.box(0,313,-839,1456,69,115,accent)
        self.box(0,288,-778,1441,6,9,GOLD)
        self.box(0,344,-779,1426,16,12,INK)
        self.box(0,351,-1024,1438,94,540,roof)
        self.box(0,394,-754,1421,14,9,tint(roof,1.4))
        for i in range(-7,8):
            self.box(i*88,314,-778,17,17,11,BRONZE,pi/4)
        for j in range(-11,12):
            x=j*64
            rise=round(102*(abs(j)/11)**4)
            self.box(x,390+rise*.5,-991,64,76+rise,529,roof)
            self.box(x,369+rise,-724,63,10,12,tint(roof,.52))
            self.box(x,414+rise,-986,12,37,549,tint(roof,1.29))
            self.disc(x,405+rise,-705,14,BRONZE,8)
            self.disc(x,405+rise,-704,9,GOLD if j%3==0 else roof,8)
            self.box(x,348,-751,35,16,33,tint(accent,.81))
            self.box(x,345,-733,19,5,3,BRONZE)


def timber_shelf(m,x,y,depth=188):
    m.box(x,y,-1102,323,23,depth,WOOD)
    m.box(x,y,-1101+depth/2,311,9,6,BRONZE)
    for s in (-1,1):
        m.box(x+143*s,y-20,-1080,17,33,80,DARK)


def jar(m,x,y,z,c,s=1):
    m.lathe(x,y,z,[(a*s,r*s,t) for a,r,t in [
        (0,31,INK),(8,34,DARK),(47,46,c),(79,43,c),(95,23,c),
        (103,23,BRONZE),(108,29,SUN),(117,28,RED),(121,16,BRICK)]])
    m.box(x,y+54*s,z+46*s,26*s,26*s,2,MILK,pi/4)
    m.box(x,y+54*s,z+48*s,13*s,13*s,2,RED,pi/4)


def shop(m):
    m.frame(BRICK,TEAL,"623444","291d32")
    m.light(0,80,-1180,569,"ff9934")
    # The bodice of the merchant sits in front of a gold coin and pulled-back silk.
    m.coin(0,36,-1215,218)
    m.ring(0,36,-1214,238,5,BRONZE)
    for i in range(11):
        x=(i-5)*105
        dip=20*cos(i*pi/5)
        m.panel(-944,8,(RED,BRICK)[i%2],[(x-51,222+dip),(x,206+dip),
                                        (x+51,222+dip),(x+51,338),(x-51,338)])
        m.box(x,237+dip,-937,98,5,0,GOLD)
        m.box(x,264+dip,-938,20,20,0,SUN,pi/4)
    for side in (-1,1):
        m.lantern(510*side,134,-800,293,"fd4634","ffad3c")
        x=532*side
        for y in (-75,-257,-439):
            timber_shelf(m,x,y)
        for i,c in enumerate((JADE,RED,GOLD)):
            jar(m,x+(i-1)*100,-63,-1097,c,(.95,1.2,.98)[i])
        for i,c in enumerate((RED,TEAL,"413367")):
            m.box(x-34*side,-231+i*33,-1096,182,29,104,c)
            m.box(x-35*side,-227+i*33,-1041,175,8,9,SUN)
        jar(m,x+91*side,-245,-1087,JADE)
        for i in range(3):
            for j in range(3-i):
                m.cylinder(x+(i-1)*82,-427+j*21,-1067,39,19,GOLD,8)
        m.coin(x+7,-366,-1003,41)
        # Drawers set low, so their rings remain visible over the counter edge.
        for i in range(4):
            yy=-793+i*98
            m.box(x,yy,-1083,301,93,233,WOOD)
            m.box(x,yy,-962,274,78,13,BRICK)
            m.ring(x,yy,-952,18,6,GOLD,12)
        m.bar(-928,34,(side*361,267),(side*267,-48),70,tint(RED,.86))
        m.bar(-950,42,(side*268,-47),(side*377,-368),91,BRICK)
        m.box(side*269,-44,-906,93,19,17,GOLD)


def rest(m):
    m.frame("29736f","286581","295268","112234")
    m.light(-32,38,-1160,535,"83daff")
    # Moon gate. The haze, moon, mountains and ripples sit on separate planes.
    m.disc(0,-84,-1220,376,"196994",48)
    m.disc(0,-57,-1215,333,"379eb1",48)
    m.disc(-36,60,-1206,150,"7bd7d3",40)
    m.disc(-36,60,-1202,134,"fff5ce",40)
    for s in (-1,1):
        for j in range(3):
            x=s*(186+j*23)
            m.box(x,96-33*j,-1176,201-41*j,7,5,"b7f1db")
        for i in range(3):
            x=s*(183+i*44)
            z=-1160+i*14
            c=("298b9a","12657b","16455b")[i]
            y=80-72*i-46*(s+1)
            m.face(c,(x-226,-172,z),(x,y,z),(x+197,-172,z))
            m.face(tint(c,.8),(x+33,-90,z+2),(x,y,z+2),(x+197,-172,z+2))
    for i in range(6):
        m.box(42*sin(i*4.4),-200-i*24,-1110,150+59*sin(i*7),4,4,"89e8dd")
    for r,w,z,c in [(398,51,-1095,WOOD),(393,10,-1093,BRONZE),(358,6,-1093,SUN)]:
        m.ring(0,-84,z,r,w,c,48)
    for side in (-1,1):
        # The garden recedes to a bamboo screen.
        x=504*side
        for i in range(3):
            b=x+side*(i-1)*73
            z=-1095+i*29
            m.cylinder(b,-570,z,16,874,TEAL,7)
            for j in range(5):
                h=204-j*149-i*24
                m.cylinder(b,h,z,20,9,"85c174",7)
                for l in (-1,1):
                    end=b+l*86
                    a=h+63+26*sin(i+j+l)
                    m.bar(z+1,4,(b,h),(end,a),6,"439479")
                    for k in range(3):
                        dx=l*(15+18*k)
                        dy=63-28*k
                        m.face(("95da77","60b687","379981")[k],
                               (end-43*l,a-26,z+10),(end-17*l-dy*.18,a+3,z+12),
                               (end+dx,a+dy,z+12))
        m.lathe(x,-840,-908,[(0,144,INK),(20,151,TEAL),(57,150,TEAL),
                            (80,86,IRON),(358,53,STONE),(380,112,IRON),
                            (415,100,STEEL),(435,68,STONE),(585,68,"ffe08e"),
                            (603,115,TEAL),(619,85,JADE),(656,24,TEAL),
                            (682,27,BRONZE),(700,6,SUN)],8)
        for j in (-43,43):
            m.box(x+j,-333,-852,10,156,11,INK)
        m.lantern(392*side,145,-816,300,"f88f52","ffe2a2")
    # A tiered palace cushion and a small tea service.
    m.box(0,-677,-1019,638,324,252,"236270")
    for x in range(-5,6):
        m.box(x*55,-676,-891,8,293,6,"347985")
    m.box(0,-582,-887,625,13,14,GOLD)
    m.box(0,-640,-874,86,86,17,BRONZE,pi/4)
    m.box(0,-640,-860,56,56,16,JADE,pi/4)
    for i,c in enumerate(("43888c",JADE,GOLD)):
        m.box(0,-492+i*44,-1020,596-i*70,40,235,c)
        m.box(0,-490+i*44,-901,594-i*70,8,4,SUN)
    for s in (-1,1):
        m.lathe(s*72,-383,-975,[(0,42,DARK),(8,63,BRONZE),(57,70,"e1e9c7"),
                               (61,71,SUN),(66,54,"7e4729")],12)


def forge(m):
    m.frame("774045","455774","3b3044","241e32")
    m.light(0,-106,-1028,730,"ff7229")
    # A kiln mouth, broken firebrick, and a hot orange lining with bright cut flames.
    m.disc(0,-133,-1204,390,"431f29",28)
    m.disc(0,-133,-1195,278,"9f2332",28)
    for r in (252,206,173):
        m.ring(0,-133,-1193+(252-r)*.25,r,3,"f5552c",28)
    for i in range(22):
        a=tau*i/22
        col=(IRON,STONE,"374363")[i%3]
        m.box(326*cos(a),-133+326*sin(a),-1085,82,108,196,col,a)
        m.box(335*cos(a),-133+335*sin(a),-984,22,22,10,BRONZE,a+pi/4)
    m.ring(0,-133,-964,290,31,BRONZE,28)
    m.ring(0,-133,-962,267,9,GOLD,28)
    m.ring(0,-133,-961,284,5,SUN,28,pi,pi)
    # Flame fans and rising embers. Depth changes are visible on head movement.
    rng=Random(173)
    for row,c in enumerate(("ea321f","ff8121","ffda49","fff8b1")):
        z=-1148+row*32
        for i in range(-3,4):
            x=i*(57-7*row)
            tip=42-41*row-abs(i)*26+rng.randint(-46,56)
            m.panel(z+i,0,c,[(x-80,-339),(x+76,-339),(x+57,(tip-296)/2),
                             (x-rng.randint(-6,41),tip)])
    for i in range(28):
        m.star(rng.randrange(-184,184),rng.randrange(-116,65),-990+i,5+rng.random()*12,SUN)
    for x in (-190,-104,-34,34,104,190):
        m.box(x,-218,-935,22,245,39,IRON)
        m.box(x-9,-204,-913,4,189,7,"ea7835")
    m.box(0,-550,-1084,762,580,263,IRON)
    for y in (-266,-339,-424):
        m.box(0,y,-941,681,21,48,STONE)
    for j in range(3):
        for s in (-1,1):
            m.box((53+j*101)*s,-631,-950,95,360,30,"303342")
            m.box((53+j*101)*s,-631,-930,13,249,4,"ce4d21")
    for side in (-1,1):
        x=502*side
        m.lantern(x,160,-765,288,"f52c22","ff9237")
        m.box(x,-137,-1180,231,303,28,BRONZE)
        m.box(x,-137,-1160,202,282,14,DARK)
        m.bar(-992,30,(x-62,-293),(x+23,-30),36,WOOD)
        m.box(x+23,-34,-992,185,85,74,STEEL,-.32)
        m.box(x+23,-34,-992,67,102,88,IRON,-.32)
        m.box(x+23,-34,-943,25,25,13,GOLD,-.32)
        m.lathe(x,-840,-944,[(0,97,INK),(74,106,IRON),(246,116,WOOD),
                           (279,122,BRONZE),(410,124,WOOD),(442,126,STEEL),
                           (446,113,BLUE)],12)
        for j in range(7):
            m.ring(415*side,271-31*j,-915+j,14,6,BRONZE if j%2 else STEEL,10,aspect=1.55)
    # Forge insignia and suspended anvil.
    m.box(0,211,-920,111,111,32,IRON,pi/4)
    m.box(0,211,-901,68,68,11,GOLD,pi/4)
    m.box(0,211,-890,46,46,18,"ff5633",pi/4)


def cache(m):
    m.frame("37577d","274b68","143a46","19284b")
    m.light(0,48,-1024,694,"58f2ff")
    # Faceted heraldic crystal framed by the wings of a river kingfisher.
    for r,w,c in [(311,21,TEAL),(284,7,GOLD),(222,2,SUN),(172,14,TEAL)]:
        m.ring(0,-47,-1220+(311-r)/5,r,w,c,40)
    for s in (-1,1):
        for i in range(5):
            contour = [(124*s,-23-35*i),((392-28*i)*s,102-66*i),
                       ((455-26*i)*s,236-76*i),(115*s,33-36*i)]
            m.panel(-1120+17*i,12,("31878a","45b8a8","88e9bb","f19f44","ffd05f")[i],
                    contour if s>0 else contour[::-1])
        # Small reliquary boxes down each side.
        x=522*s
        for j in range(3):
            y=-832+j*246
            m.box(x,y+125,-1048,286,235,272,WOOD)
            m.box(x,y+192,-1048,294,90,279,"985039")
            for o in (-91,91):
                m.box(x+o,y+126,-1046,27,244,300,BRONZE)
            for o in (16,140,225):
                m.box(x,y+o,-904,303,17,22,GOLD)
            m.box(x,y+137,-887,51,52,30,BRONZE)
            m.box(x,y+137,-867,39,39,11,SUN,pi/4)
            m.box(x,y+137,-859,21,21,6,TEAL,pi/4)
        for j in range(4):
            for k in range(j+1):
                m.cylinder(x-93+62*j,-94+k*13,-1051,31,12,GOLD,8)
        m.lantern(x,159,-812,296,"0695a2","5decd2")
    m.gem((0,64,-1023),pi/2,159,114,77,("212e57","108bb3","44dcda","beffeb"))
    for s in (-1,1):
        m.bar(-936,10,(0,231),(118*s,66),12,SUN)
        m.bar(-936,10,(118*s,66),(0,-101),12,GOLD)
        m.star(138*s,111,-919,36)
    m.star(-19,132,-943,35,MILK)
    m.box(0,-592,-1040,763,496,237,"21455c")
    for j in range(4):
        m.box(0,-688,-902+j*4,215-51*j,215-51*j,3,(TEAL,BRONZE,GOLD,INK)[j],pi/4)
    for j in range(3):
        m.box(0,-442+44*j,-1045,600-48*j,42,252,TEAL)
        m.box(0,-433+44*j,-916,600-48*j,8,5,GOLD)


def event(m):
    violet, orchid = "763584","ec8dff"
    m.frame("832f62","4b438c","3e2854","191a39")
    m.light(0,15,-1072,710,"cd74ff")
    # Fortune wheel with a floating moon and zodiac markers.
    m.disc(0,-51,-1207,348,"362157",44)
    for j,(r,w,c) in enumerate(((332,15,violet),(307,3,GOLD),(253,4,orchid),
                                 (208,6,"784ab7"),(154,7,SUN))):
        m.ring(0,-51,-1180+j*22,r,w,c,48)
    for i in range(12):
        a=tau*i/12
        x,y=281*cos(a),-51+281*sin(a)
        m.box(x,y,-1174,25,25,6,GOLD,a+pi/4)
        m.box(x,y,-1170,12,12,4,orchid,a+pi/4)
        m.bar(-1154,3,(x*.74,y*.74-13),(x*.9,y*.9-5),4,"bf85ff")
    m.disc(0,-51,-1079,144,"f6c4ff",44)
    m.disc(13,-27,-1076,116,"352057",44)
    for j in range(4):
        m.star(0,-47,-1033+j,105-j*22,(GOLD,INK,orchid,MILK)[j])
    for s in (-1,1):
        m.star(153*s,-44,-1102,32,BLUE)
        m.lantern(495*s,131,-811,296,"ac4ac0","ffc2fa")
        x=s*520
        m.box(x,-9,-1154,232,580,10,violet)
        m.box(x,-6,-1147,187,573,8,"653474")
        m.box(x,-289,-1140,229,16,15,GOLD)
        m.star(x,-99,-1134,80,orchid)
        for j in range(4):
            m.box(x,-206-j*18,-1132,85+30*cos(j),5,2,GOLD)
        m.lathe(x,-840,-1001,[(0,117,IRON),(93,140,"614175"),(125,124,GOLD),
                           (296,114,violet),(321,113,GOLD),(332,104,INK)],12)
        for i in range(-2,3):
            m.box(x+33*i,-468+18*cos(i),-995+43*(i%2),29,210,18,SUN,-.16*i)
            m.box(x+45*i,-398+18*cos(i),-981+43*(i%2),20,20,4,RED,-.16*i+pi/4)
    rng=Random(313)
    for i in range(36):
        a=rng.uniform(0,tau)
        r=rng.uniform(219,362)
        m.star(r*cos(a),r*sin(a)-79,-988+i,rng.uniform(4,13),MILK)


def verify(m):
    # The near field above floor height and below the canopy is reserved
    # for the interactive models. Test each triangle's bounding envelope.
    assert len(m.xyz) < 65536
    assert max(m.indices)<len(m.xyz)
    for i in range(0,len(m.indices),3):
        a,b,c=(m.xyz[index] for index in m.indices[i:i+3])
        x,y,z=zip(a,b,c)
        assert min(x)>.32 or max(x)<-.32 or min(y)>.22 or max(y)<-.40 or max(z)<=-.86,(a,b,c)
    lo = [round(min(v),4) for v in zip(*m.xyz)]
    hi = [round(max(v),4) for v in zip(*m.xyz)]
    assert lo[1] == -.9 and hi[1]<=.54 and lo[2]>=-1.4
    return lo,hi


if __name__=='__main__':
    for build in (shop, rest, forge, cache, event):
        stage = Stage()
        build(stage)
        stage.bake()
        bounds = verify(stage)
        stage.save(build.__name__,prefix="tt_set_")
        print(build.__name__,len(stage.indices)//3,"tris",bounds)

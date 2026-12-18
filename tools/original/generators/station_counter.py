"""Metre-authored counter, trays, action props and the shopkeeper's regalia.
The hat and glasses use frog/1.glb's eye-midpoint as their origin. +Z is front.
Generate from NaiQuan with python tools/station_counter.py (stdlib only).
"""
from math import sin,cos,sqrt,tau,pi
from rush_cues import Solid

BRASS=('8c421b','d9842f','f8be51','fff1a9')
CEDAR=('341834','622b34','9f443a','da7b4c')
RED=('690e25','9c192d','d24232','fa8360')
TEAL=('122635','113c44','237574','63bcb1')
MINT=('0d6976','44c8b6','86efd4','daffe4')
INK=('120e27','201733','353357','555075')
CREAM=('875342','db9e6d','ffe4ad','fff7d9')
RUBY=('592931','9b253e','f44a52','ff9588')


class Model(Solid):
    def write(self,name):
        assert len(self.xyz)<65535, (name,len(self.xyz))
        self.save(name,'tt_')
        print(name,len(self.indices)//3,'triangles',
              [tuple(round(v,4) for v in p) for p in (map(min,zip(*self.xyz)),map(max,zip(*self.xyz)))])

    def box(self,x,y,z,w,h,d,p,roll=0):
        def at(a,b,c):
            return (x+cos(roll)*a*w*.5-sin(roll)*b*h*.5,
                    y+sin(roll)*a*w*.5+cos(roll)*b*h*.5,z+c*d*.5)
        for i in range(3):
            for direction in (-1,1):
                points=[]
                for u,v in [(-1,-1),(1,-1),(1,1),(-1,1)]:
                    c=[0]*3
                    c[i]=direction
                    c[(i+1)%3]=direction*u
                    c[(i+2)%3]=v
                    points.append(at(*c))
                self.face(p[((2,1),(0,3),(0,2))[i][direction==1]],*points)

    def turn(self,x,y,z,profile,n=24,vertical=False):
        # A profile is a series of (radius, height, exposed edge material).
        def ring(r,h):
            for i in range(n):
                u=r*cos(tau*i/n)
                v=r*sin(tau*i/n)
                yield (x+u,y+v,z+h) if vertical else (x+u,y+h,z+v)
        old=None
        for r,h,p in profile:
            current=list(ring(r,h))
            if old is None:
                self.face(p[0],*current)
            else:
                for i in range(n):
                    a=(i-.5)*tau/n
                    shade=.5+(.3*sin(a)-.18*cos(a) if vertical else .33*sin(a)-.21*cos(a))
                    self.face(p[int(shade*4)],old[i-1],old[i],current[i],current[i-1])
            old=current
        self.face(p[3],*reversed(old))

    def scrollwork(self,path,p,n=8):
        # Tapered strokes in the frontal plane
        rim=None
        for j,(x,y,z,r) in enumerate(path):
            a=path[max(0,j-1)]
            b=path[min(j+1,len(path)-1)]
            dx,dy=b[0]-a[0],b[1]-a[1]
            k=r/sqrt(dx*dx+dy*dy)
            loop=[(x+dy*k*cos(i*tau/n),y-dx*k*cos(i*tau/n),z+r*sin(i*tau/n))
                  for i in range(n)]
            if rim:
                for i in range(n):
                    self.face(p[3 if i in (3,4) else 2 if i in (1,2) else 1 if i==5 else 0],
                              rim[i-1],rim[i],loop[i],loop[i-1])
            else:
                self.face(p[0],*loop)
            rim=loop
        self.face(p[1],*rim)

    def medallion(self,x,y,z,r):
        self.turn(x,y,z,[(r,0,INK),(r,.15*r,BRASS),(.82*r,.23*r,BRASS),
                         (.78*r,.235*r,TEAL),(.70*r,.245*r,TEAL)],16,True)
        self.gem((x,y,z+.28*r),.5*pi,.67*r,.41*r,.23*r,BRASS)


def counter():
    m=Model()
    # Four flared feet, gold ferrules, mortised frame and recessed lacquer front
    for x in (-.237,.237):
        for z in (-.487,-.30):
            m.box(x,-.64,z,.046,.51,.052,CEDAR)
            for h in (-.89,-.848,-.486):
                m.box(x,h,z,.057,.020,.061,BRASS)
    m.box(0,-.554,-.405,.493,.313,.211,INK)
    for x in (-.25,.25):
        m.box(x,-.532,-.39,.012,.303,.211,RED)
        for i in (0,1,2,3):
            m.box(x,-.52,-.446+.04*i,.017,.194,.008,CEDAR)
    for w,h,y,p,z in [(.54,.045,-.708,CEDAR,-.38),(.54,.012,-.698,BRASS,-.375),
                       (.536,.312,-.515,CEDAR,-.388),(.505,.287,-.518,BRASS,-.38),
                       (.495,.273,-.518,TEAL,-.377)]:
        m.box(0,y,z,w,h,.209,p)
    for s in (-1,1):
        for i in range(3):
            x=s*(.124+.039*i)
            m.box(x,-.515,-.27,.007,.166,.008,INK)
            m.box(x,-.515,-.26,.004,.154,.008,BRASS)
        for h in [-.63,-.405]:
            m.box(.164*s,h,-.259,.122,.005,.005,BRASS)
    m.medallion(0,-.522,-.263,.097)
    # Chamfered lip; a thin inset surface keeps the clear top exactly at y=-.315.
    m.box(0,-.366,-.40,.559,.034,.267,INK)
    m.box(0,-.346,-.40,.582,.008,.275,BRASS)
    m.box(0,-.331,-.40,.591,.022,.296,CEDAR)
    m.box(0,-.32,-.40,.573,.004,.286,BRASS)
    m.box(0,-.318,-.40,.565,.006,.28,TEAL)
    for s in (-1,1):
        for x in (.098,.117,.136,.155,.174,.193):
            for j in range(2):
                # Inlaid chevrons face the checkout dish.
                m.box(s*x,-.313,-.338-.013*j,.009,.002,.008,BRASS)
        m.box(s*.248,-.313,-.345,.006,.002,.10,BRASS)
        for x in (.258,.236):
            m.box(s*x,-.313,-.39,.026,.002,.005,BRASS)
    m.write('counter')
    m=Model()
    m.turn(0,0,0,[(.054,0,INK),(.054,.007,BRASS),(.049,.009,BRASS),
                  (.042,.013,TEAL),(.036,.046,TEAL),(.049,.05,BRASS),(.053,.058,BRASS),
                  (.046,.06,TEAL)],20)
    m.write('stand')
    m=Model()
    m.turn(0,0,0,[(.081,0,INK),(.081,.007,BRASS),(.074,.012,BRASS),
                  (.069,.0121,TEAL),(.064,.0125,TEAL),(.060,.0127,MINT),
                  (.056,.0128,TEAL)],28)
    # Raised sealing wax check mark
    for x,z,ang,l in [(-.018,.008,2.27,.035),(.011,.001,.78,.058)]:
        ps=[(x+i*l*cos(ang)+j*.013*sin(ang),.013,z-i*l*sin(ang)+j*.013*cos(ang))
            for i,j in [(-.5,-.5),(.5,-.5),(.5,.5),(-.5,.5)]]
        m.face(MINT[3],*ps)
    m.write('dish')


def strongbox():
    # A hinged curved lid whose origin is at the back of the counter.
    m=Model()
    for i in range(10):
        a=pi*i/10
        b=pi*(i+1)/10
        for x,w,r,p in [(0,.502,.066,TEAL),(-.234,.025,.069,BRASS),
                        (.234,.025,.069,BRASS),(0,.043,.069,BRASS)]:
            def point(angle,side):
                return (x+side*w*.5,r*sin(angle),.066-r*cos(angle))
            m.face(p[2 if i<6 else 1],point(a,-1),point(a,1),point(b,1),point(b,-1))
            if not x and w>.50:
                for s in (-1,1):
                    m.face(CEDAR[2],(s*w*.5,0,.066),point(a,s),point(b,s))
        if i in (0,4,8):
            m.box(0,.068*sin(a),.066-.068*cos(a),.514,.007,.007,BRASS)
    m.box(0,0,.066,.51,.01,.14,BRASS)
    m.box(0,-.006,.066,.47,.01,.11,RED)
    m.box(0,-.016,.139,.035,.043,.012,BRASS)
    m.medallion(0,-.025,.144,.018)
    m.write('lid')
    m=Model()
    m.box(0,-.025,-.49,.518,.05,.131,TEAL)
    for x in (-.242,.242,0):
        m.box(x,-.024,-.489,.029,.046,.14,BRASS)
    m.box(0,-.002,-.49,.518,.005,.135,BRASS)
    m.box(0,-.002,-.49,.502,.007,.123,RED)
    m.write('chest')


def anvil():
    m=Model()
    m.box(0,.007,0,.162,.014,.097,INK)
    m.box(0,.015,0,.15,.006,.089,BRASS)
    m.box(0,.026,0,.087,.025,.079,TEAL)
    m.box(0,.039,0,.161,.009,.095,INK)
    m.box(0,.046,0,.179,.007,.103,CREAM)
    m.box(0,.051,0,.17,.003,.093,TEAL)
    for x in (-.068,.068):
        for z in (-.033,.033):
            m.turn(x,0,z,[(.006,.05,BRASS),(.006,.054,BRASS)],8)
    m.write('anvil')


def face():
    # Relative to frog/1.glb EyeL/R midpoint (0,1.41185,0.174205).
    m=Model()
    m.turn(0,0,-.14,[(.241,.084,INK),(.254,.101,RED),(.239,.121,BRASS),
                      (.209,.122,INK),(.198,.173,TEAL),(.18,.218,TEAL),
                      (.142,.25,TEAL),(.091,.267,TEAL),(.030,.277,TEAL),
                      (.028,.303,BRASS),(.042,.319,RED),(.031,.344,RED),(.012,.353,RUBY)],32)
    for i in range(8):
        a=tau*i/8
        pv=None
        for r,y in [( .211,.121),(.201,.174),(.183,.218),(.146,.251),(.096,.268),(.024,.28)]:
            edge=[(r*cos(a+b),y,-.14+r*sin(a+b)) for b in (-.022,.022)]
            if pv:m.face(BRASS[2],*pv,*reversed(edge))
            pv=edge
    m.medallion(0,.158,.070,.038)
    for s in (-1,1):
        # upturned small black-and-ivory brows
        m.scrollwork([(s*.055,.054,.061,.009),(s*.082,.065,.078,.019),
                      (s*.14,.082,.055,.014),(s*.16,.096,.035,.004)],CREAM)
        # round brass pince-nez, clear aperture, lower than the pupils
        m.scrollwork([(s*(.105+.063*cos(a*pi/14)),.064*sin(a*pi/14)-.006,
                       .108-.036*cos(a*pi/14),.0044) for a in range(29)],BRASS)
        m.scrollwork([(s*.141,.013,.096,.004),(s*.159,.023,.086,.004),
                      (s*.163,.037,.079,.002)],CREAM)
        m.scrollwork([(s*.163,-.007,.068,.005),(s*.19,-.001,-.01,.007),
                      (s*.167,-.012,-.144,.007)],BRASS)
        # white moustache curls downward at the temples, leaving smile and eyes free
        m.scrollwork([(s*.005,-.061,.118,.004),(s*.035,-.062,.121,.019),
                      (s*.109,-.086,.086,.016),(s*.128,-.126,.078,.012),
                      (s*.119,-.153,.082,.005),(s*.10,-.155,.088,.001)],CREAM)
    m.scrollwork([(-.042,-.007,.146,.005),(0,.001,.15,.006),(.042,-.007,.146,.005)],BRASS)
    m.write('master')
    m=Model()
    m.box(0,0,-.02,.405,.258,.026,INK)
    for x in (-.2,.2):m.box(x,0,0,.021,.274,.04,CEDAR)
    for y in (-.125,.125,.036):
        m.box(0,y,0,.396,.019,.04,CEDAR)
        m.box(0,y,.021,.4,.005,.004,BRASS)
    for i in range(9):
        x=(i-4)*.04
        m.box(x,-.002,.003,.005,.239,.01,BRASS)
        for j in range(5):
            y=(.073+.021*(i%2) if j==4 else -.099+j*.026+.023*(i%3==1))
            m.turn(x,y,.015,[(.009,-.012,INK),(.019,-.004,BRASS),(.019,.003,BRASS),
                              (.011,.012,BRASS if i%3 else RED)],8)
    m.write('abacus')
    m=Model()
    # Sweep the cloth around the chest profile of form 01. Coordinates in
    # this table are model-space, the attachment socket is at (0,1.043,.249).
    def cloth(path,s):
        def edge(p,u,d):
            x,y,z,w=p
            return ((x+w*u)*s,y-1.043,z-.248701+d)
        for a,b in zip(path,path[1:]):
            for lo,hi,c in [(-1,-.84,RED[1]),(-.84,-.69,BRASS[3]),(-.69,.69,RED[2]),
                            (.69,.84,BRASS[2]),(.84,1,RED[1])]:
                m.face(c,edge(a,lo,0),edge(a,hi,0),edge(b,hi,0),edge(b,lo,0))
            for u in (-1,1):
                m.face(RED[0],edge(a,u,0),edge(b,u,0),edge(b,u,-.026),edge(a,u,-.026))
        for p in (path[0],path[-1]):
            m.face(RED[0],edge(p,-1,0),edge(p,1,0),edge(p,1,-.026),edge(p,-1,-.026))
    for s in (-1,1):
        cloth([(.167,1.24,-.013,.042),(.199,1.185,.132,.046),(.188,1.14,.193,.048),
               (.157,1.10,.221,.048),(.119,1.064,.254,.049),(.064,1.026,.289,.054),
               (.03,1.007,.313,.047)],s)
        cloth([(.027,1.004,.309,.037),(.054,.969,.343,.035),
               (.071,.921,.37,.032),(.091,.873,.403,.03)],s)
    start=len(m.xyz)
    m.medallion(0,0,0,.077)
    m.gem((0,0,.032),pi/2,.034,.019,.011,MINT)
    for i in range(start,len(m.xyz)):
        x,y,z=m.xyz[i]
        m.xyz[i]=(x,.8*y+.6*z-.035,.8*z-.6*y+.063)
        x,y,z=m.normal[i]
        m.normal[i]=(x,.8*y+.6*z,.8*z-.6*y)
    m.write('collar')


if __name__ == '__main__':
    counter()
    strongbox()
    face()
    anvil()

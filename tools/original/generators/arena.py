"""Build the moving parts, light trails and themed arena shells. Standard library only."""
from math import sin,cos,tau,pi,sqrt
import json,struct,random,pathlib,sys
fresh_only='--venues' in sys.argv
out=pathlib.Path(__file__).resolve().parents[1]/'app/src/main/assets/arena'
out.mkdir(parents=True,exist_ok=True)
gold='ffc040'; red='ff2342';cyan='32e8fd';white='fff6db'; navy='131527';dark='09091a'
class Geometry:
    def __init__(s):
        s.pos=[];s.normal=[];s.color=[];s.faces=[]
    def v(s,p,n,c):
        s.pos.append(p);s.normal.append(n)
        s.color.append([int(c[i:i+2],16)**2/65025 for i in (0,2,4)]+[1.])
    def quad(s,a,b,c,d):s.faces+= [a,b,c,a,c,d]
    def box(s,x,y,z,w,h,d,c,rot=0,tilt=0):
        def tr(a,b,k):
            a,b=a*cos(tilt)-b*sin(tilt),a*sin(tilt)+b*cos(tilt)
            return a*cos(rot)+k*sin(rot),b,k*cos(rot)-a*sin(rot)
        for ax in range(3):
            for sign in [-1,1]:
                o=len(s.pos)
                n=[0]*3;n[ax]=sign
                for i,j in [(-1,-1),(1,-1),(1,1),(-1,1)]:
                    v=n.copy();v[(ax+1)%3]=i*sign;v[(ax+2)%3]=j
                    a,b,k=tr(v[0]*w/2,v[1]*h/2,v[2]*d/2)
                    s.v([x+a,y+b,z+k],tr(*n),c)
                s.quad(o,o+1,o+2,o+3)
    def ball(s,x,y,z,w,h,d,c,m=16,l=10):
        for i in range(l+1):
            t=pi*i/l
            for j in range(m+1):
                a=tau*j/m;u=sin(t)*cos(a);v=cos(t);b=sin(t)*sin(a)
                o=len(s.pos)
                r=sqrt((u/w)**2+(v/h)**2+(b/d)**2)
                s.v((x+u*w,y+v*h,z+b*d),(u/w/r,v/h/r,b/d/r),c)
                if i*j:s.quad(o-m-2,o-m-1,o,o-1)
    def hoop(s,x,y,z,r,t,c,start=0,end=tau,flat=False,m=56,l=6):
        for i in range(m+1):
            a=start+(end-start)*i/m
            for j in range(l+1):
                b=j*tau/l
                u,v,k=cos(a)*cos(b),sin(a)*cos(b),sin(b)
                h,w,d=(r+t*cos(b))*cos(a),(r+t*cos(b))*sin(a),t*k
                if flat:v,k,w,d=-k,v,-d,w
                o=len(s.pos);s.v((x+h,y+w,z+d),(u,v,k),c)
                if i*j:s.quad(o-l-2,o-l-1,o,o-1)
    def save(s,name,lit=.66,alpha=1):
        # The finished halls are generated from the paintings in scenery/.
        # A prop rebuild must never replace these with the blockout versions.
        if name in ('venue1','venue2','venue3') and (out/(name+'.glb')).exists():return
        if fresh_only and name not in {'link','gap','walk','arc','boss','ink','flare','flareRed','chip','venue1','venue2','venue3','rain','point','hint','little','mirror','sign','veil'}:return
        buf=bytearray();acc=[];views=[]
        def add(data,n,typ):
            base=len(buf)
            for v in data:buf.extend(struct.pack('<'+typ*n,*v))
            views.append(dict(buffer=0,byteOffset=base,byteLength=len(buf)-base))
            a=dict(bufferView=len(views)-1,count=len(data),type={3:'VEC3',4:'VEC4',1:'SCALAR'}[n],componentType=5126 if typ=='f' else 5125)
            if not acc:a.update(min=list(map(min,zip(*data))),max=list(map(max,zip(*data))))
            acc.append(a)
        add(s.pos,3,'f');add(s.normal,3,'f');add(s.color,4,'f');add([(v,) for v in s.faces],1,'I')
        mat=dict(pbrMetallicRoughness=dict(metallicFactor=0,roughnessFactor=.43,baseColorFactor=[1,1,1,alpha]),doubleSided=True,alphaMode='BLEND' if alpha<1 else 'OPAQUE')
        if lit==0:mat['extensions']={'KHR_materials_unlit':{}}
        root=dict(asset={'version':'2.0'},scene=0,scenes=[dict(nodes=[0])],nodes=[dict(mesh=0)],meshes=[dict(primitives=[dict(attributes=dict(POSITION=0,NORMAL=1,COLOR_0=2),indices=3,material=0)])],buffers=[dict(byteLength=len(buf))],bufferViews=views,accessors=acc,materials=[mat])
        if lit==0:root['extensionsUsed']=['KHR_materials_unlit']
        js=json.dumps(root,separators=(',',':')).encode()
        js+=b' '*((-len(js))%4)
        with (out/(name+'.glb')).open('wb') as f:
            f.write(struct.pack('<4sIIII',b'glTF',2,len(js)+len(buf)+28,len(js),0x4e4f534a))
            f.write(js);f.write(struct.pack('<II',len(buf),0x004e4942));f.write(buf)
if not fresh_only:
    from soul_gloves import bake_gloves
    bake_gloves(Geometry)
if '--soul-gloves' in sys.argv:
    sys.exit(0)

for col,name in [(gold,'gold'),(cyan,'aqua'),(red,'red'),(white,'pearl'),('a569ff','violet')]:
    g=Geometry();g.hoop(0,0,0,1,.044,col)
    for j in range(4):
        a=pi*j/2
        g.box(1.14*cos(a),1.14*sin(a),0,.17,.067,.06,white,0,a)
    g.save(name,0)
    g=Geometry();g.box(0,0,0,.046,.046,1,col);g.save('ray'+name,0)
    g=Geometry()
    for side in (-1,1):
        g.box(side*.38,0,0,.99,.21,.07,col,0,side*.65)
    g.save('arrow'+name,0)
    g=Geometry();g.ball(0,0,0,.028,.028,.028,col);g.save('gem'+name,0)
g=Geometry()
for i in [-1,1]:
    g.hoop(0,0,0,1,.047,white,.21+i*pi/2,pi-.21+i*pi/2)
g.save('lock',0)
g=Geometry()
for i in range(4):
    a=i*pi/2
    g.box(.5*cos(a),.5*sin(a),0,.095,1.07,.046,white,0,a)
g.save('diamond',0)
g=Geometry()
for i in [-1,1]:
    g.box(i*.04,.001,0,.045,.007,.12,gold)
g.ball(0,0,-.015,.056,.038,.069,'955927')
for i in range(4):g.ball((i-1.5)*.023,0,-.061,.016,.019,.052-.008*abs(i-2),'ad6928')
g.save('paw')
# Ending props. Local +Z goes from the wrist to the index fingertip.
for token in ('point','hint','little'):
    skin='fff4c9' if token=='hint' else '88541e'
    finger='fff4c9' if token=='hint' else 'a97536'
    g=Geometry()
    g.ball(0,-.009,.025,.065,.053,.063,skin)
    g.ball(-.047,-.011,.062,.025,.027,.044,skin)
    for n in range(4):
        if n==1 and token!='little':
            g.ball(0,0,.119,.017,.017,.067,finger)
        else:
            g.ball((n-1.5)*.026,-.014,.073,.017,.034,.029-abs(n-1)*.003,finger)
    g.save(token,0 if token=='hint' else .6,.46 if token=='hint' else 1)
g=Geometry()
for d in [0,.018]:
    g.hoop(0,0,0,1+d,.008 if d==0 else .003,'ffeba8' if d==0 else '93e4ec',m=96)
for i in range(64):
    a=i*tau/64
    g.box(1.04*cos(a),1.04*sin(a),0,.081 if i%8==0 else .017,.009,.008,'ffdf96',0,a)
g.save('mirror',0)
g=Geometry()
g.hoop(0,0,0,.109,.004,'ffe4aa')
g.hoop(0,0,0,.123,.002,'ffd47a')
g.ball(.002,-.012,0,.056,.041,.006,'ffb544')
for k in range(4):
    g.ball((k-1.5)*.027,.031+.005*sin(k),.002,.012,.026,.006,'ffe7a5')
g.ball(-.039,-.009,.01,.035,.012,.005,'fff2c6')
g.save('sign',0)
g=Geometry()
g.box(0,0,0,1,1,.022,'191630')
for s in (-1,1):
    g.box(.487*s,0,-.019,.016,1,.017,'f3b462')
    for j in range(3):g.box(.32*s,.442-j*.036,-.023,.134,.007,.016,'76534a')
g.save('veil',0)
for hp in range(3):
    g=Geometry()
    for i in range(-2,3):
        if hp==2 and i in [-1,2]:continue
        g.box(i*.063,0,-i*i*.014,.058,.265-abs(i)*.023,.033,'263356',i*.38)
        for h in [-1,1]:g.box(i*.063,h*(.122-abs(i)*.012),.002-i*i*.014,.062,.014,.043,gold,i*.38)
    for j in range(hp*3):
        g.box(.045*(j-2),.052*sin(j),.026-.006*(j-2)**2,.011,.072,.012,'ff563b',0,(-1)**j*.52)
    g.save('armor'+str(hp))
g=Geometry()
for i in range(3):
    g.box(0,.49+i*.29,0,2,.026,.032,[cyan,white,red][i])
    for a in [-.66,.66]:g.box(a,.49+i*.29,0,.065,.03,.036,navy)
for i in [-1,1]:
    g.box(i*.5,.775,0,.015,.64,.028,'344667')
g.save('ropes')
g=Geometry()
g.box(0,.61,0,.114,1.22,.114,navy)
for i in range(3):
    g.box(0,.49+i*.29,0,.166,.197,.166,[cyan,'faf3de',red][i])
    g.box(0,.56+i*.29,0,.168,.012,.168,navy)
g.box(0,1.22,0,.158,.042,.158,gold);g.box(0,.018,0,.30,.03,.30,navy)
g.save('corner')
g=Geometry();g.ball(0,0,0,.36,.005,.23,dark);g.save('shadow',0,.32)
g=Geometry();g.hoop(0,0,0,1,.014,gold,flat=True);g.hoop(0,0,0,.94,.006,white,flat=True);g.save('floor',0)
g=Geometry()
for k in range(9):
    a=pi*(k/8-.5)
    g.box(.09*cos(a),.15*sin(a),0,.035,.06,.024,cyan,0,a)
g.save('shield',0,.87)
g=Geometry();g.box(0,0,0,1,1,.012,white);g.save('tile',0)

palette=['ffd993','ffc132','87faff','ff60a4','ff9a45','ffd5a1','70d4ff','db51ff','ff9abe','9b6eff','fff1bd','37d1ca','ffed7c','ffd441','46e5ff','ff839a','d0e9ff','89ffa0','ffd258','ff324c','2d95ff','c869ff','ffe09d','9061ff']
for level,c in enumerate(palette):
    g=Geometry();rng=random.Random(236+level)
    dusk=['15142c','072232','241529','090c20','242440'][level%5]
    sky='2b5273' if level in [0,2,5,10,13] else '080919'
    g.box(0,0,0,45,.04,45,dusk)
    g.box(0,11,0,40,38,40,sky)
    # Low tier, luminous crowd and architectural silhouettes.
    for i in range(36):
        a=i*tau/36; u=sin(a);v=cos(a)
        h=rng.uniform(1,6)
        g.box(u*10,h/2,v*10,1.73,h,1.6,dusk,a)
        if level in [0,1,4,6,7,8,9,14,15,17,18,19,22]:
            g.box(u*9,h-.06,v*9,1.54,.052,.13,c,a)
            if i%3==0:g.box(u*6.2,1.8,v*6.2,.08,4,.08,c,a,level*.03)
            for k in range(4):
                g.box(u*8.95,h*rng.random(),v*8.95,.28,.088,.12,white if k%2 else c,a)
        if level in [2,5,10,13,16]:
            g.ball(u*8,h*1.3,v*8,rng.uniform(1,2),.46,.8,'9abada',7,4)
        for j in range(4):
            a2=a+j*.039
            g.box(4.7*sin(a2),rng.uniform(.45,1.53),4.7*cos(a2),.035,.035,.039,rng.choice([white,c,c]),a)
        if level in [6,17,16]:
            for j in range(5):g.box(u*4,rng.random()*5,v*4,.01,.26,.01,'779bdb',a,.22)
        if level==13:
            for j in range(2):
                t=a+.1*j; x,z=sin(t)*(3.4+j),cos(t)*(3.4+j)
                h=rng.uniform(.65,1.75)
                g.box(x,h*.5,z,.034,h,.034,'5cb85b')
                g.ball(x,h,z,.185,.185,.185,c,10,6);g.ball(x*.968,h,z*.968,.112,.112,.112,'903f17',9,5)
        if level in [8,15,3,9] and i%2==0:
            g.box(u*4,2.3+u,v*4,.56,.69,.078,white,a,a*.19)
            g.box(u*3.95,2.3+u,v*3.95,.5,.54,.078,c,a,a*.19)
        if level in [19,20,21,22,23]:
            g.box(u*5,rng.random()*3,v*5,.27,1.75,.29,c,a,a)
    for k in range(4):
        r=2.5+.34*k
        g.hoop(0,.032,0,r,.016,c,flat=True)
        g.hoop(0,5+k*.21,0,3.9-k*.33,.027,c if k%2 else white,flat=True)
    if level in [4,7,11,20,21,23]:
        for j in range(13):
            g.hoop(0,1.6,-4.4-j*.24,1.1+j*.23,.028,c if j%3 else white,j*.95,j*.95+4)
    else:
        g.hoop(0,2.4,-6.4,1.87,.086,c)
        g.hoop(0,2.4,-6.4,2.1,.022,white)
        if level in [2,5,10,12,13,16,18,19,22]:g.ball(0,2.4,-6.4,1.74,1.74,.26,c if level!=12 else dark)
    g.save('stage'+str(level),0)
# Color-coded direction traces and the spectators sit in the distance, outside the ropes.
for i,col in enumerate([cyan,red]):
    g=Geometry()
    for j in range(9):
        x=(j-4)*.167;y=.32+sin(j*3)*.057
        g.ball(x,y,0,.075,.10,.074,col,9,6)
        g.ball(x,y-.15,0,.115,.14,.095,navy,9,6)
        for k in [-1,1]:
            g.box(x+k*.087,y-.05,0,.034,.213,.034,col,0,-k*.41)
            g.ball(x+k*.03,y+.01,.069,.012,.014,.015,white,6,3)
    g.box(0,.054,0,1.72,.068,.1,col);g.save('crowd'+str(i))

# Real walls use solid ropes. The preview distinguishes doorways from unseen space.
for title,accent,pieces in [('link',cyan,7),('gap','ffaa35',11)]:
    g=Geometry()
    for i in range(pieces):
        x=-1+(2*i+1)/pieces
        for j in range(3):
            g.box(x,.49+j*.29,0,1.43/pieces,.014,.014,accent if j!=1 else navy)
    g.save(title,0)
g=Geometry()
g.box(0,0,0,1.974,.008,.028,'5ef2d3')
g.box(-.07,.001,.022,.24,.007,.019,white)
g.save('walk',0)
def lance(g,p,q,start,end,c,tip):
    x,y,z=p;u,v,w=q
    d=sqrt((v-y)**2+(u-x)**2) or 1
    nx=-(v-y)/d;ny=(u-x)/d
    ix=len(g.pos)
    for t,s,r,col in [(0,1,start,c),(0,-1,start,c),(1,-1,end,tip),(1,1,end,tip)]:
        g.v((x+(u-x)*t+nx*s*r,y+(v-y)*t+ny*s*r,z+(w-z)*t),(0,0,1),col)
    g.quad(ix,ix+1,ix+2,ix+3)
def brush(g,r,a,d,w,col,col2,z=0.0):
    for j in range(24):
        def pt(s):
            angle=a+d*s
            q=r+.053*s+.015*sin(angle*6)
            return (q*cos(angle),q*sin(angle),z+.005*sin(angle*4))
        x=j/24;y=(j+1)/24
        lance(g,pt(x),pt(y),w*(1-x)**.7,w*(1-y)**.7+.00001,col if x<.63 else col2,col if y<.63 else col2)
for title,primary,second in [('arc','ffdf7a','ff7d27'),('boss','fb4476','a348ff')]:
    g=Geometry()
    for i in range(3 if title=='arc' else 6):
        a=tau*i/(3 if title=='arc' else 6)
        brush(g,.93,a,1.75 if title=='arc' else .91,.108,primary,second)
        brush(g,1.08,a+.067,.76,.028,white,primary)
        lance(g,(.72*cos(a),.72*sin(a),0),(.48*cos(a),.48*sin(a),0),.074,.01,white,primary)
    g.save(title,0)
for title,primary,second in [('ink','17101b','312044'),('flare','fff6cb','ff950f'),('flareRed','fff6df','ff3459')]:
    g=Geometry();rng=random.Random(918 if title=='ink' else 273)
    for i in range(26 if title=='ink' else 17):
        a=rng.uniform(0,tau)
        def polar(r):return cos(a)*r,sin(a)*r,rng.uniform(-.024,.024)
        d=rng.uniform(.32,1.15)
        lance(g,polar(.067 if i%2 else .23),polar(d),rng.uniform(.016,.065),.003,primary,second)
        if i%2:g.ball(*polar(d+.075),.019,.025,.012,second,6,3)
    brush(g,.49,.3,2.8,.086,primary,second,.015)
    brush(g,.54,3.7,1.79,.067,primary,second,.015)
    g.save(title,0)
g=Geometry();g.box(0,0,0,.036,.041,.014,'37416d',0,.51);g.box(-.006,.012,.009,.026,.005,.003,gold,0,.51)
g.save('chip')

# Closed sky and ground, continuous horizon, authored in metres. Background
# scenery is unlit for stable colour under the various MR lighting estimates.
def canopy(g,horizon,zenith,ground):
    g.box(0,-.18,0,73,.34,73,ground)
    n=56
    for i in range(n):
        one,two=i*tau/n,(i+1)*tau/n
        ix=len(g.pos)
        for angle,y,col in [(one,-.65,horizon),(two,-.65,horizon),(two,20,zenith),(one,20,zenith)]:
            g.v((26*sin(angle),y,26*cos(angle)),(-sin(angle),0,-cos(angle)),col)
        g.quad(ix,ix+1,ix+2,ix+3)
    g.box(0,20.1,0,57,.3,57,zenith)
def arch(g,x,y,z,theta,r,h,b,color):
    for s in (-1,1):
        g.box(x+cos(theta)*s*r,y+h*.5,z-sin(theta)*s*r,b,h,b,color,theta)
    for n in range(20):
        a=(n+.5)*pi/20
        g.box(x+cos(theta)*r*cos(a),y+h+r*sin(a),z-sin(theta)*r*cos(a),r*.173,b,b,color,theta,pi/2+a)
def floor_medal(g,tone):
    for r in [2.65,2.76,4.83]:g.hoop(0,.012,0,r,.011,tone,flat=True,m=96)
    for j in range(40):
        a=tau*j/40;g.box(2.49*sin(a),.006,2.49*cos(a),.062,.009,.17 if j%5==0 else .057,tone,a)
def box_at(g,a,r,y,w,h,d,tone):g.box(sin(a)*r,y,cos(a)*r,w,h,d,tone,a)
def inlay(g,a,b,r0,r1,h,start,end):
    ix=len(g.pos)
    for phi,r,tint in ((a,r0,start),(a,r1,end),(b,r1,end),(b,r0,start)):
        g.v((r*sin(phi),h,r*cos(phi)),(0,1,0),tint)
    g.quad(ix,ix+1,ix+2,ix+3)
g=Geometry();canopy(g,'553023','100d19','211a26');floor_medal(g,'ad7634')
rng=random.Random(773)
for j in range(24):
    a=j*tau/24
    inlay(g,a,a+tau/24,.001,5.7,-.005,'39303a','141224')
    box_at(g,a,9,3.3,2.42,7,.2,'221720' if j%2 else '2c1d26')
    box_at(g,a,8.73,3.67,.08,6.1,.077,'996340')
    box_at(g,a,8.48,5.38,2.19,.08,.06,gold)
    box_at(g,a,8.06,4.35,2.12,1.02,.18,'59312b')
    box_at(g,a,7.93,4.27,.27,.27,.12,'ffe692')
    if j%3==0:
        for i in range(3):
            box_at(g,a,3.69+i*.4,4.85,1.02,.23,.31,'2d2735')
            box_at(g,a,3.69+i*.4,4.71,.87,.026,.198,white if i!=2 else 'ffba58')
        box_at(g,a,4.61,6.18,.065,2.6,.066,'885334')
    for i in range(3):
        phi=a+(i-1)*.084
        g.box(8.4*sin(phi),5.82,8.4*cos(phi),.917,.062,.071,'78413a',phi,.58*(-1)**(j*3+i))
        box_at(g,phi,8.26,5.82,.083,.082,.082,'fff8ca')
    for seat in range(3):
        r=5.77+seat*.8; y=.33+seat*.66
        box_at(g,a,r,y,r*.282,y*2,.78,'49303a' if seat!=1 else '6b4439')
        box_at(g,a,r-.40,y*2,.28*r,.041,.035,'b27546')
        led='ea4939' if (j//6)%2 else '26afd3'
        box_at(g,a,r-.402,y*2-.081,.258*r,.028,.021,led)
        if seat==0:
            for chevron in (-1,0,1):
                b=a+.039*chevron
                for side in (-1,1):
                    g.box(5.355*sin(b),.303+.07*side,5.355*cos(b),.048,.192,.049,'f3b74d',b,.82*side)
        for k in range(4):
            phi=a+.061*(k-1.5);row=y*2+.43+rng.uniform(-.08,.09)
            box_at(g,phi,r,row-.20,.266,.437,.19,'161628')
            g.ball(r*sin(phi),row+.104,r*cos(phi),.109,.13,.106,'111221',8,5)
            if (k+2*j+seat)%3==0:
                s=(-1)**(k+j+seat);b=phi+s*.164/r
                g.box(r*sin(b),row+.016,r*cos(b),.075,.388,.069,'111221',phi,-s*.46)
                box_at(g,phi+s*.225/r,r-.03,row+.32,.04,.28,.04,led if k%2 else 'ffd374')
            elif (k+j+seat)%4==1:
                box_at(g,phi,r-.105,row+.038,.115,.053,.064,'fff0d2')
for r,col in [(1.46,'ffc655'),(1.82,'fff3c4'),(4.98,'fb993e'),(5.27,'ffbc6e')]:
    g.hoop(0,5.88,0,r,.032,col,flat=True,m=80)
g.box(0,7.9,0,20,.18,20,'1a1320')
g.save('venue1',0)
g=Geometry();canopy(g,'45366c','0b112c','111531');floor_medal(g,'333670')
rng=random.Random(989)
for side in (-1,1):
    for j in range(-6,7):
        z=j*3.25;h=rng.uniform(6,14)
        shade=rng.choice(['211c43','241939','0e1431'])
        g.box(8*side,h*.5,z,2.53,h,3.295,shade)
        g.box(side*6.55,3.3,z,.85,.144,3.24,'393568')
        tone=rng.choice(['70e6ff','ff5185','c066ff','42a9ff'])
        g.box(6.07*side,3.26,z,.052,.072,3.125,tone)
        g.box(6.56*side,1.52,z,.16,2.89,2.78,'0c0e26')
        for i in range(10):g.box(6.46*side,1.52,z+(i-4.5)*.262,.062,2.89,.014,'354076')
        for i in range(3):
            for n in range(3):
                g.box(6.705*side,4.39+i*1.72,z+(n-1)*.79,.12,.75,.43,'303467' if rng.random()<.68 else tone)
        if j%2==0:
            g.box(side*5.77,4.78,z,.74,2.5,.123,'17172c')
            for row in range(4):
                g.hoop(side*5.77,3.951+row*.55,z+.09,.184,.028,tone,.05,5.19)
                g.box(side*5.78,3.95+row*.55,z+.09,.135,.042,.024,white,0,.62)
        for i in range(14):
            d=rng.uniform(.28,6)
            g.box(side*d,rng.uniform(.0,.006),z+rng.uniform(-1.71,1.71),rng.uniform(.013,.066),.005,rng.uniform(.18,1.07),tone if i%8==0 else '25335e')
    for line in range(4):
        for n in range(18):
            x=(n-8.5)*.774
            g.box(x,5+line+.015*x*x,(8+line*3)*side,.825,.037,.032,'12112c',0,.03*x)
    # The roofs behind the avenue break up the horizon under the moon.
    for n in range(14):
        x=(n-6.5)*1.41;h=1.34+3.79*(abs(x)/10)+rng.uniform(.09,1.66)
        g.box(x,h*.5,side*22,1.44,h,2.66,'282550' if n%2 else '191c3b')
        for k in range(8):
            g.box(x+.33*(-1)**k,h-.3-(k//2)*.395,side*20.61,.21,.1,.035,rng.choice(['403b68','354273','9560ac','f286ab']))
        if n%3==1:g.box(x,h+.6,side*22,.05,1.23,.05,'211d38')
    g.box(0,3.85,side*15,12,.09,.14,'421e51')
    for n in range(-6,7):
        x=n*.88;y=3.54+.057*(n%3)
        g.box(x,y+.16,side*15,.028,.26,.028,'2b143a')
        g.ball(x,y,side*15,.14,.201,.14,'fe6e6b' if n%2 else 'ffb75a',8,6)
        g.box(x,y-.24,side*15,.023,.12,.023,'da386a')
        for i in range(3):
            g.box(x,.003+i*.001,side*rng.uniform(7.9,14),.075,.003,rng.uniform(.44,.84),'9c3d6f' if n%2 else '774464')
    for i in range(85):
        d=rng.uniform(1.25,5.81)
        g.box(side*d,.004,rng.uniform(-8,8),rng.uniform(.008,.045),.006,rng.uniform(.12,.6),rng.choice(['44336f','2d3167','224a6f']))
g.ball(0,6.8,-20,2.17,2.17,.12,'deb9ff',42,14)
g.save('venue2',0)
g=Geometry()
# Small repeating rain volumes are translated as a unit, never per particle.
for i in range(270):
    a=rng.random()*tau;r=rng.uniform(3.1,8.21)
    g.box(sin(a)*r,rng.uniform(.0,3.73),cos(a)*r,.008,rng.uniform(.11,.37),.008,rng.choice(['3c4374','5b639c','445588']),0,-.14)
g.save('rain',0)
g=Geometry();canopy(g,'ffdfba','4472c0','455890');floor_medal(g,'deb660')
rng=random.Random(317)
for j in range(48):
    a=j*tau/48
    for k in range(3):
        r=rng.uniform(10,22)
        g.ball(sin(a)*r,rng.uniform(-.71,2.32),cos(a)*r,rng.uniform(1.6,4),rng.uniform(.62,2.22),rng.uniform(1.5,3.23),['abc8ed','ffe5d1','fff2e0'][k],12,6)
    inlay(g,a,a+tau/48,.001,7.2,-.004,'95b2d8','5e7ba6' if j%2 else '6685ad')
    inlay(g,a-.001,a+.001,2.74,6.65,-.001,'e8d19f','fff1df')
    for s in (-1,1):
        b=a+.026*s
        g.box(sin(b)*5.71,.002,cos(b)*5.71,.803,.007,.032,'efcf9f',b-.39*s+pi*.5)
    box_at(g,a,6.70,.04,.92,.135,.26,'f6ce99')
for j in range(12):
    a=j*tau/12
    arch(g,sin(a)*7.94,0,cos(a)*7.94,a,2.06,4.26,.41,'f3dfc8')
    arch(g,sin(a)*7.75,0,cos(a)*7.75,a,1.879,4.26,.081,'ddaf78')
    box_at(g,a,7.631,6.18,.39,.57,.38,'e8b767')
    box_at(g,a,7.42,6.16,.211,.354,.099,'fff4bd')
    x,z=7.26*sin(a+.263),7.26*cos(a+.263)
    a+=.263
    for w,h,y,tone in [(1.09,.34,.168,'ddbf97'),(.776,.27,.436,'fff1d9'),(.64,5.71,3.377,'b4c9e1'),(.792,.154,5.87,'d9b479'),(1.12,.27,6.15,'ffe3c1')]:
        g.box(x,y,z,w,h,w,tone,a)
    for d in [-.253,-.13,0,.13,.253]:
        b=a+d/6.9
        box_at(g,b,6.929,3.13,.049,4.89,.033,'f9e7cd' if abs(d)>.24 else 'dce3ef')
    for y in [.71,1.01,5.52,5.69]:
        box_at(g,a,7.26,y,.725,.057,.744,'deae5f')
    g.box(sin(a)*6.889,2.98,cos(a)*6.889,.41,.41,.081,'f1bd6e',a,pi*.25)
    g.box(sin(a)*6.836,2.98,cos(a)*6.836,.274,.274,.08,'ffefbd',a,pi*.25)
for k in range(4):
    g.hoop(0,7.3+k*.29,0,6.62-k*.71,.061,'fff0dc',flat=True,m=92)
g.ball(0,7.6,-21.9,3.35,3.35,.21,'fff2c6',48,18)
g.save('venue3',0)


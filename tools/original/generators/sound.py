"""Seeded percussion and arena effects. Voice clips are imported separately."""
from math import sin,pi,exp,tanh
import array,wave,random,pathlib
rate=24000
r=random.Random(504)
out=pathlib.Path(__file__).resolve().parents[1]/'app/src/main/res/raw'
out.mkdir(parents=True,exist_ok=True)
def emit(name,seconds,fn):
    phase=0; noise=0; a=array.array('h')
    for i in range(int(rate*seconds)):
        t=i/rate;noise=.63*noise+.37*r.uniform(-1,1)
        v=fn(t,noise)
        a.append(int(29000*tanh(v)*min(1,t*1300,(seconds-t)*140)))
    with wave.open(str(out/(name+'.wav')),'wb') as f:
        f.setparams((1,2,rate,0,'NONE',''));f.writeframes(a.tobytes())
def drum(t,n,p=1):
    return (sin(2*pi*(47*t+3*(1-exp(-t*38)))*p)*1.9*exp(-t*14)+n*exp(-t*57)*6)
def boing(t,n):
    a=2*pi*t
    return .8*sin(213*a+10*sin(11*a)*exp(-t*6))*exp(-t*9)
def metal(t,n,p):
    return sum(.33*sin(2*pi*f*t*p)*exp(-t*(4+j*2)) for j,f in enumerate([760,1100,1130,1940,2660]))
# Keep the original percussion noise sequence stable across rebuilds.
for _ in range(int(rate*1.1)):
    r.random()
emit("hit",.34,lambda t,n:drum(t,n,1.3)+.42*boing(t,n))
emit("boom",.59,lambda t,n:drum(t,n,.86)+boing(t,n)+n*1.2*exp(-7*t))
emit("crack",.78,lambda t,n:drum(t,n,.74)*1.7+n*2*exp(-4*t)+metal(t,n,.65))
emit("block",.38,lambda t,n:drum(t,n)+metal(t,n,1.25))
emit("chime",.48,lambda t,n:metal(t,n,1.72))
emit("boing",.55,boing)
emit("bell",1.1,lambda t,n:metal(t,n,.86))
emit("air",.18,lambda t,n:n*.98*sin(t*17.4)**2)
emit("tick",.14,lambda t,n:.42*sin(2*pi*632*t)*exp(-32*t))
emit("bass",.32,lambda t,n:drum(t,n,1.02)*.56)
emit("snare",.23,lambda t,n:1.8*n*exp(-17*t)+.3*sin(1170*t)*exp(-21*t))
emit("arp",.36,lambda t,n:(.35*sin(2*pi*220*t)+.12*sin(2*pi*660*t))*exp(-10*t))
for name,notes in [("win",[330,415,495,660]),("loss",[330,294,247,165])]:
    emit(name,1.46,lambda t,n:sum(.41*sin(2*pi*f*(t-i*.174))*exp(-4*(t-i*.174)) for i,f in enumerate(notes) if t>i*.174))


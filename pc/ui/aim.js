const labels={HEAD:'脸颊',CHEST:'胸口',BELLY:'肚皮',LEFT:'左侧腹',RIGHT:'右侧腹'}
const PI2=2*Math.PI
const GOLD='#ffda50', RED='#ff423d', MINT='#53ffe3', PEARL='#fffbe8'

export class Sight {
  constructor(canvas,camera) {
    this.canvas=canvas;this.camera=camera;this.ctx=canvas.getContext('2d')
    this.x=innerWidth/2;this.y=innerHeight*.55
    this.nodes={}
  }
  resize(){
    this.w=innerWidth; this.h=innerHeight
    const d=Math.min(2,devicePixelRatio)
    this.canvas.width=Math.round(this.w*d);this.canvas.height=Math.round(this.h*d)
    this.ctx.setTransform(d,0,0,d,0,0)
    this.u=Math.max(.68,Math.min(this.h/900,this.w/1360))
  }
  point(e) {this.x=e.clientX;this.y=e.clientY}
  project(s){
    this.s=s
    for(const [part,vec] of Object.entries(s.targets)){
      const p=vec.clone().project(this.camera)
      this.nodes[part]=[(1+p.x)*this.w/2,(1-p.y)*this.h/2]
    }
    const {LEFT,RIGHT}=this.nodes
    this.r=Math.max(42*this.u,Math.min(this.h*.115, Math.hypot(LEFT[0]-RIGHT[0],LEFT[1]-RIGHT[1])*.35))
    this.moving=null
    if(s.follow==='TARGET' && s.ring){
      const a=this.nodes[s.targetFrom], b=this.nodes[s.targetTo]
      this.moving=[a[0]+(b[0]-a[0])*s.targetT,a[1]+(b[1]-a[1])*s.targetT]
    }
    this.primary=s.readPart || s.ring || (s.readRing ? null : s.opening)
  }
  find(x=this.x,y=this.y){
    const s=this.s
    if(!s)return ''
    if(s.surge?.kind==='ECHO' && s.surge.releaseAge>=0 &&
        Math.hypot(x-this.w/2,y-this.h/2)<this.h*.22)return 'CHEST'
    if(this.moving) return Math.hypot(x-this.moving[0],y-this.moving[1])<this.r*.9?s.ring:''
    if(this.primary){
      const p=this.nodes[this.primary]
      if(p && Math.hypot(x-p[0],y-p[1])<this.r*.65)return this.primary
    }
    let best=1, name=''
    for(const [part,p] of Object.entries(this.nodes)){
      const dx=(x-p[0])/this.r,dy=(y-p[1])/this.r
      const d=part==='HEAD'?Math.hypot(dx/1.6,dy/1.38)
        :part==='CHEST'?Math.hypot(dx/1.65,dy/1.25)
        :part==='BELLY'?Math.hypot(dx/1.28,dy/1.62)
        :Math.hypot(dx/1.06,dy/1.2)
      if(d<best) {best=d; name=part}
    }
    return name
  }
  draw(s){
    const c=this.ctx,u=this.u
    c.clearRect(0,0,this.w,this.h)
    c.lineJoin=c.lineCap='round'
    function circle([x,y],r,color,width=3,progress=1,fill=''){
      if(progress<=0 || r<=0)return
      c.beginPath();c.arc(x,y,r,-Math.PI/2,-Math.PI/2+PI2*Math.min(1,progress))
      if(fill){c.fillStyle=fill;c.fill()}
      if(width>0){
        c.strokeStyle='#0a101a9c';c.lineWidth=(width+3)*u;c.stroke()
        c.strokeStyle=color;c.lineWidth=width*u;c.stroke()
      }
    }
    function label(x,y,text,color){
      c.textAlign='center';c.textBaseline='middle'
      c.font='bold '+Math.round(15*u)+'px "Microsoft YaHei UI"'
      c.lineWidth=4*u;c.strokeStyle='#101321ef';c.strokeText(text,x,y)
      c.fillStyle=color;c.fillText(text,x,y)
    }
    const play=s.phase==='FIGHT' && !s.surge && !s.resuming && s.flight<=0
    const target=this.primary || s.rushPreview || s.barragePreview
    if(play && s.follow==='NONE' && !s.readRing && s.guardPart!==s.weak && s.weak && !target){
      const [x,y]=this.nodes[s.weak]
      c.save();c.translate(x,y);c.rotate(.7854)
      c.fillStyle='#df67194a';c.fillRect(-9*u,-9*u,18*u,18*u)
      c.strokeStyle='#7e4207';c.lineWidth=u*5;c.strokeRect(-9*u,-9*u,18*u,18*u)
      c.strokeStyle=GOLD;c.lineWidth=u*2.7;c.strokeRect(-9*u,-9*u,18*u,18*u);c.restore()
    }
    if(play && s.guardPart && !s.readRing && !target){
      const [x,y]=this.nodes[s.guardPart]
      label(x,y,'防',MINT)
    }
    if(play && s.readRing==='EVADE'){
      const p=[this.w/2,this.h*.445],r=52*u
      circle(p,r,GOLD,4,1,'#1611227c')
      circle(p,r+60*u*s.readRemaining,GOLD,2.5)
      label(p[0],p[1],s.dodge==='DUCK'?'↓  S':'A  ↔  D',PEARL)
    } else if((play || s.phase==='BARRAGE') && target && this.nodes[target]){
      const p=this.moving || this.nodes[target]
      const red=s.readRing==='HIT'||s.phase==='BARRAGE'&&!s.barrageRising||s.follow==='RUSH'&&s.followReady
      const color=red?RED:GOLD
      const radius=Math.min(this.r*.61,42*u)
      const fraction=s.readRemaining || s.ringTimeFraction || s.openingFraction || 0
      circle(p,radius,color,5,1,color+'44')
      if(fraction)circle(p,radius+fraction*38*u,PEARL,2)
      circle(p,4*u,PEARL,1.6,1,color)
    }
    const [x,y]=[this.x,this.y], hold=Math.max(s.holdL,s.holdR)
    const color=hold>=.3?GOLD:s.aim?PEARL:'#c5d7dc'
    const p=[x,y]
    circle(p,11*u,color,1.8)
    circle(p,2.3*u,color,1,1,color)
    if(hold>0)circle(p,17*u,hold>=.3?GOLD:MINT,3.8,hold/.3)
    const punch=hold>=.18?((s.keys.includes('W')||s.rising)?'上勾':'勾拳'):''
    const text=[labels[s.aim],hold>=.3?'蓄力'+punch:punch].filter(Boolean).join(' · ')
    if(text && (!s.surge || s.surge.kind==='ECHO'))label(x,y+32*u,text,color)
  }
}

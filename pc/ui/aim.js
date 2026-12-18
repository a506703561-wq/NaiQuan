import { fightPrompt } from './hud.js'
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
    // Share the exact screen-space target with the HUD, including moving rings.
    s.sight={nodes:this.nodes,x:this.x,y:this.y,
      focus:s.readRing==='EVADE' ? [this.w/2,this.h*.445]
        : this.moving || this.nodes[this.primary || s.rushPreview || s.barragePreview || s.weak]}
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
    if(s.phase==='IMPACT' || s.phase==='VICTORY')return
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
    let ring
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
      const ready=s.slippingNow || s.guardingNow
      circle(p,r,ready?MINT:GOLD,4,1,ready?'#035754b3':'#1611227c')
      circle(p,r+60*u*s.readRemaining,GOLD,2.5)
      label(p[0],p[1],s.dodge==='DUCK'?'↓  S':'A  ↔  D',ready?MINT:PEARL)
    } else if((play || s.phase==='BARRAGE') && target && this.nodes[target]){
      const p=this.moving || this.nodes[target]
      const red=s.readRing==='HIT'||s.phase==='BARRAGE'&&!s.barrageRising||s.follow==='RUSH'&&s.followReady
      const color=red?RED:GOLD
      const radius=Math.min(this.r*.61,42*u)
      const fraction=s.readRemaining || s.ringTimeFraction || s.openingFraction || 0
      ring={x:p[0],y:p[1],outer:radius+38*u*fraction}
      circle(p,radius,color,5,1,color+'44')
      if(fraction)circle(p,radius+fraction*38*u,PEARL,2)
      // The six wedges follow accepted hits. Keep the outer ring red so the
      // target still reads as a strike prompt while the last wedge lights.
      if(play && s.follow==='RUSH' && s.followReady && s.followGoal>0){
        const step=PI2/s.followGoal
        if(this.lit!==s.followHits || this.fight!==s.fightId){
          this.fight=s.fightId;this.lit=s.followHits;this.litAt=s.anim
        }
        for(let i=0;i<s.followGoal;i++){
          const a=i*step-Math.PI/2
          const pulse=i===this.lit-1 && s.anim-this.litAt<.13
          c.beginPath();c.arc(p[0],p[1],radius*.77,a+.1,a+step-.1)
          c.strokeStyle='#442324d9';c.lineWidth=7*u;c.stroke()
          c.strokeStyle=pulse?PEARL:i<this.lit?GOLD:'#a53931';c.lineWidth=(pulse?6:4.5)*u;c.stroke()
        }
      }
      circle(p,4*u,PEARL,1.6,1,color)
    }
    // Share the exact operation with both cards. The reticle is a measure
    // of *this* punch, not the separate countdown to lose a combo.
    const [x,y]=[this.x,this.y]
    s.punchPrompt=fightPrompt(s)
    const cue=s.punchPrompt[4]
    const hold=cue?.hand==='R'?s.holdR:cue?.hand==='L'?s.holdL:Math.max(s.holdL,s.holdR)
    const release=cue?.stage==='release'
    const color=release?GOLD:s.aim?PEARL:'#c5d7dc'
    const p=[x,y]
    // Guide the player from the press position, independently of the locked hit.
    if(cue?.swipe && (cue.stage==='hold' || cue.stage==='draw')){
      const d=s['drag'+cue.hand]
      const ox=x-(d?.x||0)*this.h/1080,oy=y-(d?.y||0)*this.h/1080
      c.save()
      c.translate(ox,oy)
      c.scale(u,u)
      c.rotate(cue.swipe==='up'?-Math.PI/2:cue.swipe==='left'?Math.PI:0)
      c.beginPath()
      c.moveTo(16,0);c.lineTo(78,0)
      c.moveTo(63,-9);c.lineTo(78,0);c.lineTo(63,9)
      c.strokeStyle='#101427';c.lineWidth=9;c.stroke()
      c.strokeStyle=GOLD;c.lineWidth=5;c.stroke()
      c.beginPath();c.arc(17+(performance.now()%640)/640*51,0,4,0,PI2)
      c.fillStyle=PEARL;c.fill()
      c.restore()
      if(d)circle([ox,oy],8*u,cue.hand==='L'?RED:'#16beff',3)
    }
    circle(p,11*u,color,1.8)
    circle(p,2.3*u,color,1,1,color)
    if(hold>0 && cue?.limit)circle(p,17*u,release?GOLD:MINT,3.8,cue.fill)
    const hint=release?'松开！':cue?.stage==='charging'?'蓄力中':
      cue?.stage==='draw'?s.punchPrompt[1]:cue?.stage==='cancel'?'按 F 取消':
      cue?.stage==='aim'?cue.sub:''
    const text=[cue?.auto||cue?.swipe?'':labels[s.aim],hint].filter(Boolean).join(' · ')
    if(text && s.readRing!=='EVADE' && (!s.surge || s.surge.kind==='ECHO')){
      let baseline=y+32*u
      // Allow space for the shrinking halo plus the text outline.
      if(ring && Math.abs(x-ring.x)<ring.outer+65*u && Math.abs(baseline-ring.y)<ring.outer+14*u){
        baseline=ring.y+ring.outer+17*u
        if(baseline>this.h*.8)baseline=ring.y-ring.outer-15*u
      }
      if(baseline>this.h-15*u)baseline=y-25*u
      label(x,baseline,text,color)
    }
  }
}

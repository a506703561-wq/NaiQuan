// This overlay is a sibling of the WebGL canvas. It only sees landmarks.
// MediaPipe's odd limb indices are the player's left side. Mirror X once.
const blue='#38caff', red='#ff6456', gold='#ffda67', ivory='#fff8dd'
const visible=p=>p && p.visibility>=.45 && p.x>0 && p.x<1 && p.y>0 && p.y<1

function advice({points,center},partial) {
  const seen=i=>visible(points[i])
  if(partial){
    if(!seen(0) && !(seen(7) && seen(8)))return '头部未入镜，请稍退后'
    if(!seen(27) || !seen(28))return '请退后，让双脚入镜'
    if(!seen(25) || !seen(26))return '请露出双膝，避免遮挡'
    return '面向镜头，站到画面中央'
  }
  if(!seen(15) && !seen(16))return '双手被挡，请稍微张开手臂'
  if(!seen(15) || !seen(13))return '请让左臂完整入镜'
  if(!seen(16) || !seen(14))return '请让右臂完整入镜'
  return center?'站姿已校准，试着抬腿':'可直接跟随，按 V 校准'
}

export class BodyGuide {
  constructor(el,help){
    this.el=el
    this.help=help
    this.ctx=el.querySelector('canvas').getContext('2d')
  }
  reset(state,text){
    this.state=state
    this.sample=null
    this.help.textContent=text
    this.el.hidden=!['searching','partial','tracking'].includes(state)
    this.ctx.clearRect(0,0,480,300)
    if(!this.el.hidden)this.draw(null)
  }
  update(body){
    if(this.el.hidden || body===this.sample)return
    this.sample=body
    this.draw(body)
    if(body){
      const text=advice(body,this.state==='partial')
      if(this.help.textContent!==text)this.help.textContent=text
    }
  }
  draw(body){
    const c=this.ctx
    const aspect=body?.aspect || 4/3
    const w=Math.min(406,242*aspect),h=w/aspect
    const x=240-w/2, y=150-h/2
    c.clearRect(0,0,480,300)
    c.lineCap=c.lineJoin='round'
    function line(a,b,color,width=10,dashed=false){
      c.strokeStyle=color
      c.lineWidth=width
      c.setLineDash(dashed?[9,13]:[])
      c.beginPath()
      c.moveTo(a[0],a[1])
      c.lineTo(b[0],b[1])
      c.stroke()
    }
    function dot([px,py],color,r=7){
      c.fillStyle=color
      c.beginPath()
      c.arc(px,py,r,0,Math.PI*2)
      c.fill()
    }
    for(const i of [-1,1])for(const j of [-1,1]){
      const l=240+i*w/2,t=150+j*h/2
      line([l,t],[l-30*i,t],gold,5)
      line([l,t],[l,t-24*j],gold,5)
    }
    if(!body){
      // A ghost in the centre shows where to stand before acquisition.
      c.save()
      c.globalAlpha=.48
      dot([240,52],ivory,20)
      line([240,86],[240,160],ivory,25)
      for(const d of [-1,1]){
        line([240,90],[240+30*d,90],ivory,15)
        line([240+30*d,90],[240+64*d,158],ivory,15)
        line([240+10*d,160],[240+31*d,252],ivory,17)
      }
      c.restore()
      return
    }
    const points=body.points
    const map=p=>[x+w*(1-p.x),y+h*p.y]
    const pos=points.map(p=>visible(p)?map(p):null)
    const mid=(a,b)=>a && b ? [(a[0]+b[0])/2,(a[1]+b[1])/2] : a || b
    const shoulders=mid(pos[11],pos[12]),hips=mid(pos[23],pos[24])
    const head=pos[0] || mid(pos[7],pos[8])
    if(shoulders && hips)line(shoulders,hips,ivory,12)
    if(shoulders && head)line(shoulders,head,ivory,7)
    if(head)dot(head,ivory,15)
    for(const offset of [0,1]){
      const color=offset?red:blue
      for(const [a,b] of [[11,13],[13,15],[11,23],[23,25],[25,27],[27,31]]){
        const p=pos[a+offset],q=pos[b+offset]
        if(p && q)line(p,q,color)
        else if(p && b!==31){
          // An estimated point may lie far outside the frame. Show only
          // a short gold stub to avoid implying that it is being tracked.
          const dx=offset?18:-18
          line(p,[p[0]+dx,p[1]+38],gold,7,true)
        }
      }
      if(shoulders && pos[11+offset])line(shoulders,pos[11+offset],color)
      if(hips && pos[23+offset])line(hips,pos[23+offset],color)
      for(const joint of [11,13,15,23,25,27]){
        const p=pos[joint+offset]
        if(p){
          dot(p,color,9)
          dot(p,ivory,4)
        }
      }
    }
  }
}

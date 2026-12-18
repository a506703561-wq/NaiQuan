import * as THREE from 'three'
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js'

function el(parent, type, cls='', text='') {
  const node=document.createElement(type)
  node.className=cls
  if(text) node.textContent=text
  parent.append(node)
  return node
}
const bossForm={rift:6,orbit:10,echo:8}

export class Menu {
  constructor(root,scene,action,sound) {
    this.root=root
    this.scene=scene
    this.action=action
    this.sound=sound
    this.loader=new GLTFLoader()
    this.cache=new Map()
    this.loading=new Set()
    this.preview=new THREE.Group()
    scene.add(this.preview)
  }
  highlight(art='') {
    clearTimeout(this.timer)
    this.timer=setTimeout(()=>{ this.art=art || this.defaultArt },100)
  }
  model(s,dt) {
    this.preview.visible=false
    if(!s.menu || s.fightId || !this.art) return
    const match=this.art.match(/^frog\/(?:trail\/)?(\w+)\.glb$/)
    if(match) {
      const token=match[1]
      if(+token || bossForm[token]) {
        s.foe=+token || bossForm[token]
        s.boss=bossForm[token]? token.toUpperCase() : null
      }
      return
    }
    if(!/^arena\/[\w-]+\.glb$/.test(this.art))return
    s.hideFighter=true
    const file=this.art
    const model=this.cache.get(file)
    if(model) {
      if(this.preview.children[0]!==model){
        this.preview.clear()
        this.preview.add(model)
      }
      this.preview.visible=true
      this.preview.position.set(0,.94,0)
      this.preview.rotation.y+=dt*.62
    } else if(!this.loading.has(file)) {
      this.loading.add(file)
      this.loader.loadAsync('../assets/'+file).then(({scene})=>{
        const box=new THREE.Box3().setFromObject(scene)
        const extent=box.getSize(new THREE.Vector3())
        const center=box.getCenter(new THREE.Vector3())
        const scale=1.03/Math.max(.01,extent.x,extent.y,extent.z)
        scene.position.sub(center).multiplyScalar(scale)
        scene.scale.multiplyScalar(scale)
        this.cache.set(file,scene)
      }).catch(()=>{if(this.art===file)this.art=''})
    }
  }
  show(s){
    const m=s.menu, root=this.root
    clearTimeout(this.timer)
    this.art=this.defaultArt=m?.art || ''
    root.hidden=!m
    this.cards=[]
    this.index=-1
    if(!m){root.replaceChildren();this.title=null;return}
    const oldTop=this.title===m.title ? this.list?.scrollTop || 0 : 0
    this.title=m.title
    root.replaceChildren()
    const home=s.page==='HOME'
    root.className=home?'home':'inner'
    const wide=m.columns===2 && m.items.length>=12 && innerWidth/innerHeight>1.42 && !m.items.some(it=>it.desc.length>30)
    this.columns=home?2:wide?3:m.columns
    const shelf=el(root,'section',home?'shelf':'panel'+(this.columns>2?' wide':''))
    if(home) {
      const logo=el(shelf,'img','brand')
      logo.src='../assets/ink_marquee.png'
      logo.alt='奶拳'
      const tag=el(shelf,'div','tag')
      el(tag,'i')
      el(tag,'span','',m.subtitle || '第一人称拳击')
    } else {
      const head=el(shelf,'header','head')
      el(head,'h1','',m.title)
      if(m.back){
        const back=el(head,'button','nav',s.page==='PAUSE'?'Esc  继续':'Esc  返回')
        back.onclick=()=>this.action(m.back)
      }
      if(m.subtitle) el(shelf,'div','sub',m.subtitle)
      if(m.detail) {
        const detail=el(shelf,'div','detail',m.detail)
        detail.tabIndex=0
      }
    }
    const list=this.list=el(shelf,'div','list')
    list.classList.toggle('dense',this.columns>2)
    list.style.setProperty('--cols',this.columns)
    for(const [index,it] of m.items.entries()){
      const b=el(list,'button','card '+(it.accent||''))
      b.disabled=!it.enabled
      b.dataset.id=it.id
      b.setAttribute('aria-description',it.desc||'')
      el(b,'span','label',it.label)
      if(it.desc)el(b,'span','desc',it.desc)
      b.onclick=()=>this.action(it.id)
      b.onfocus=b.onpointerenter=()=>{
        this.highlight(it.art)
        if(!it.enabled)return
        this.index=index
        this.sound.play('hover')
        if(document.activeElement!==b && document.activeElement?.matches('button')) document.activeElement.blur()
      }
      this.cards.push(b)
    }
    list.onpointerleave=()=>this.highlight()
    list.scrollTop=oldTop
    if(home){
      const foot=el(shelf,'footer','foot')
      if(s.mirrorUnlocked)el(foot,'button','','奶镜').onclick=()=>this.action('mirror')
      const full=el(foot,'button','','F11　全屏')
      full.onclick=()=>this.action('fullscreen')
      const quit=el(foot,'button','','退出游戏')
      quit.onclick=()=>this.action('quit')
      el(foot,'span','',s.warning || (s.mirrorUnlocked?'Enter 确认':'方向键选择　Enter 确认'))
    }else{
      el(shelf,'div','hint',s.warning || '方向键选择　 /　 Enter 确认　 /　 Esc 返回')
    }
    el(root,'div','edition',s.testProfile?'全解锁测试版　 /　 PC 1.8.3':'NAIQUAN　 /　 PC 1.8.3')
  }
  key(e) {
    if(e.key==='Enter' && !e.repeat){
      const selected=document.activeElement
      if(selected?.matches('button'))selected.click()
      else (this.cards[this.index] || this.cards.find(b=>!b.disabled))?.click()
      return true
    }
    const offset={ArrowUp:-this.columns,ArrowDown:this.columns,ArrowLeft:-1,ArrowRight:1}[e.key]
    if(!offset)return false
    const n=this.cards.length
    let i=this.index<0 ? 0 : this.index+offset
    for(let j=0;j<n;j++,i+=Math.sign(offset)){
      i=(i+n)%n
      if(!this.cards[i].disabled){
        this.cards[i].focus({preventScroll:true})
        this.cards[i].scrollIntoView({block:'nearest'})
        break
      }
    }
    return true
  }
}

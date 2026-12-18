const forms = ['本体奶蛙','蛋形奶蛙','盘卷奶蛙','四足奶蛙','比心奶蛙','反转·赫','奶龙模式','天使奶蛙','温柔奶蛙','顺转·苍','虚式·茈','慈爱奶蛙']
const stages = ['黑金拳馆','雨夜巷口','云上礼堂','新宿街头']
const poses = ['idle','wave','laugh','wink','dance']
const names = ['自然','招手','大笑','眨眼','起舞']
const clock = n => Math.floor(n / 60) + ':' + String(Math.floor(n % 60)).padStart(2, '0')

export class Mirror {
  constructor(canvas, exit) {
    this.canvas = canvas
    this.exit = exit
    this.keys = new Set()
    this.form = this.stage = this.pose = 0
    const panel = this.panel = document.createElement('section')
    panel.hidden = true
    panel.className = 'nqm'
    panel.innerHTML = `
      <style>
      .nqm{position:fixed;inset:0;pointer-events:none;z-index:3;color:#fff6db;font-weight:700;
        background:linear-gradient(#04131c77,transparent 15%,transparent 82%,#04131c99)}
      .nqm section{display:flex;align-items:center;gap:.45rem}
      .nqm .nqm-top{position:absolute;left:3%;right:3%;top:3%;justify-content:space-between}
      .nqm .nqm-title{font-size:1.6rem;letter-spacing:.15em;text-shadow:0 2px 6px #000}
      .nqm button{font:inherit;cursor:pointer;pointer-events:auto;color:inherit;background:#081928e8;border:1px solid #5b778e;
        padding:.55em .95em;border-radius:5px;transition:color .15s,border-color .15s}
      .nqm button:hover,.nqm button:focus-visible{border-color:var(--gold);color:var(--gold);outline:0}
      .nqm .nqm-pose{position:absolute;top:50%;left:3%;transform:translateY(-50%);flex-direction:column}
      .nqm .nqm-pose button{display:flex;align-items:center;gap:1em}
      .nqm kbd{font:bold .85rem Arial;opacity:.7}
      .nqm button[aria-pressed=true],.nqm button[data-do=photo]{color:#161b1c;background:var(--gold);border-color:#ffe9a0}
      .nqm button[data-do=record]{color:#ff9276;min-width:8.3em}
      .nqm button[data-do=record][aria-pressed=true]{color:white;background:#bb3d3d;border-color:#ff9c89}
      .nqm .nqm-tools{position:absolute;bottom:3%;left:3%;right:3%;justify-content:center;gap:1rem}
      .nqm .nqm-switch{border:1px solid #50718677;background:#071729ea;border-radius:5px}
      .nqm .nqm-switch button{border-color:transparent;font-size:1.1rem;padding:.45rem .72rem}
      .nqm .nqm-switch span{min-width:5.7em;text-align:center}
      .nqm .nqm-tip{font-size:.9rem;letter-spacing:.03em;text-shadow:0 1px 4px #000}
      .nqm output{position:absolute;left:50%;transform:translateX(-50%);top:11%;color:var(--aqua);background:#071929df;
        border-radius:4px;padding:.4rem .9rem}
      .nqm output:empty{display:none}
      </style>
      <section class="nqm-top"><b class="nqm-title">奶镜</b><span class="nqm-tip">移动鼠标转头　·　左右键出拳　·　A S D 闪避　·　Q E 防守</span>
        <button data-do="exit">Esc　返回</button></section>
      <section class="nqm-pose"></section>
      <section class="nqm-tools">
        <section class="nqm-switch"><button data-do="form-" aria-label="上个造型">‹</button><span></span><button data-do="form+" aria-label="下个造型">›</button></section>
        <section class="nqm-switch"><button data-do="stage-" aria-label="上个场景">‹</button><span></span><button data-do="stage+" aria-label="下个场景">›</button></section>
        <button data-do="photo">P　拍照</button><button data-do="record" title="无声录像，最长 90 秒">R　● 录像</button>
      </section><output aria-live="polite"></output>`
    const poseBar = panel.querySelector('.nqm-pose')
    this.choices = names.map((name,i) => {
      const button = document.createElement('button')
      button.innerHTML = '<kbd>'+(i+1)+'</kbd>'+name
      button.onclick = () => { this.pose = i; this.refresh() }
      poseBar.append(button)
      return button
    })
    this.recordButton = panel.querySelector('[data-do="record"]')
    panel.onclick = event => {
      const action = event.target.closest('button')?.dataset.do
      if (action) this.select(action)
    }
    document.body.append(panel)
  }
  refresh(){
    const [a,b] = this.panel.querySelectorAll('.nqm-switch span')
    a.textContent = forms[this.form]
    b.textContent = stages[this.stage]
    this.choices.forEach((btn,i) => btn.setAttribute('aria-pressed', i===this.pose))
  }
  open(){
    this.close()
    this.panel.hidden = false
    this.x = this.y = 0
    this.left = this.right = 99
    this.message('')
    this.refresh()
    this.events = new AbortController()
    const listen = (type, fn) => window.addEventListener(type,fn,{signal:this.events.signal})
    listen('mousemove', e => {
      if (this.panel.contains(e.target)) return
      this.x = e.clientX / innerWidth * 2 - 1
      this.y = e.clientY / innerHeight * 2 - 1
    })
    listen('mousedown', e => {
      if (this.panel.contains(e.target)) return
      if (e.button===0) this.left = 0
      if (e.button===2) this.right = 0
    })
    listen('blur', () => this.keys.clear())
    listen('keyup', e => this.keys.delete(e.code.slice(3)))
    listen('keydown', e => {
      if (e.repeat || e.ctrlKey || e.altKey || e.metaKey) return
      if (e.code==='F11') window.ring.window('fullscreen')
      else if (/^Key[ASDQE]$/.test(e.code)) this.keys.add(e.code.slice(3))
      else if (/^Digit[1-5]$/.test(e.code)) this.choices[Number(e.code.slice(-1))-1].click()
      else {
        const action = {Escape:'exit',KeyP:'photo',KeyR:'record',ArrowLeft:'form-',ArrowRight:'form+',ArrowUp:'stage-',ArrowDown:'stage+'}[e.code]
        if (!action) return
        this.select(action)
      }
      e.preventDefault()
    })
  }
  select(action){
    if (action==='exit') {
      if (this.recording) this.stop(true)
      else this.exit()
      return
    }
    if (action==='photo') this.shot = true
    if (action==='record') {
      if (this.recording) this.stop(true)
      else this.start()
    }
    const delta = action.endsWith('+') ? 1 : -1
    if (action.startsWith('form')) this.form = (this.form + delta + forms.length)%forms.length
    if (action.startsWith('stage')) this.stage = (this.stage + delta + stages.length)%stages.length
    this.refresh()
  }
  update(s,dt,time){
    if (this.panel.hidden) return
    s.foe = this.form+1
    s.scene = this.stage+1
    s.keys = [...this.keys].join('')
    s.mirror = {x:this.x,y:this.y,left:this.left,right:this.right,pose:poses[this.pose]}
    this.left += dt
    this.right += dt
    if (this.recording){
      const elapsed = (performance.now()-this.recording.start)/1000
      const text = 'R　■ '+clock(elapsed)
      if (this.recordButton.textContent!==text) this.recordButton.textContent = text
      if (elapsed>=90) this.stop(true)
    }
  }
  message(value){
    clearTimeout(this.notice)
    const output = this.panel.querySelector('output')
    output.textContent = value
    if (value) this.notice = setTimeout(()=>{output.textContent=''},2700)
  }
  async save(format,blob){
    if (!blob?.size) return this.message('未收到画面，请稍后重试')
    try {
      const ok = await window.ring.save(format,await blob.arrayBuffer())
      this.message(ok ? '已保存' : '已取消保存')
    } catch { this.message('保存失败，请检查磁盘空间或目录权限') }
  }
  start(){
    let stream
    try {
      // Keep a fixed video format across window resizes and full-screen changes.
      const frame = document.createElement('canvas')
      frame.width = 1920
      frame.height = 1080
      const ctx = frame.getContext('2d',{alpha:false})
      stream = frame.captureStream(30)
      const writer = new MediaRecorder(stream,{mimeType:'video/webm;codecs=vp8',videoBitsPerSecond:7500000})
      const chunks = []
      const rec = {writer,stream,ctx,lastFrame:-100,start:performance.now(),save:false}
      let size = 0
      writer.ondataavailable = ({data}) => {
        if (data.size) chunks.push(data)
        size += data.size
        if (size>=112*1024*1024 && this.recording===rec) this.stop(true)
      }
      writer.onerror = () => {
        if (this.recording===rec) this.stop(false)
        this.message('录制发生错误')
      }
      writer.onstop = () => {
        stream.getTracks().forEach(track => track.stop())
        if (rec.save) this.save('webm',new Blob(chunks,{type:'video/webm'}))
      }
      writer.start(1000)
      this.recording = rec
      this.recordButton.setAttribute('aria-pressed',true)
      this.message('仅录制游戏画面，最长 90 秒。按 R 停止并保存')
    } catch {
      stream?.getTracks().forEach(t => t.stop())
      this.message('当前系统无法录制，可按 P 拍照')
    }
  }
  stop(save){
    const rec = this.recording
    if (!rec) return
    this.recording = null
    rec.save = save
    if (rec.writer.state!=='inactive') rec.writer.stop()
    this.recordButton.setAttribute('aria-pressed',false)
    this.recordButton.textContent = 'R　● 录像'
  }
  // WebGL clears its default framebuffer after presenting a frame.
  afterRender(){
    const rec = this.recording
    const now = performance.now()
    if (rec && now-rec.lastFrame>=30) {
      rec.lastFrame = now
      const {width:w,height:h} = this.canvas
      if (w && h) {
        const k = Math.min(1920/w, 1080/h)
        rec.ctx.fillStyle='#071929'
        rec.ctx.fillRect(0,0,1920,1080)
        rec.ctx.drawImage(this.canvas,(1920-w*k)/2,(1080-h*k)/2,w*k,h*k)
      }
    }
    if (!this.shot || this.panel.hidden) return
    this.shot = false
    this.canvas.toBlob(blob=>this.save('png',blob),'image/png')
  }
  close(){
    this.stop(false)
    this.shot = false
    this.keys.clear()
    this.events?.abort()
    this.panel.hidden = true
    clearTimeout(this.notice)
  }
}

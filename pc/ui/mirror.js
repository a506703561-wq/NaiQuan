import { BodyCapture } from './body.js'
import { BodyGuide } from './mirror-body.js'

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
      <header>
        <strong><i class="nqm-icon nqm-frog"></i>奶镜</strong>
        <div class="nqm-tip"><span>移动鼠标转头</span><span>左右键出拳</span><span><kbd>A S D</kbd> 闪避</span><span><kbd>Q E</kbd> 防守</span></div>
        <div class="nqm-tip nqm-live" hidden><span>全身动捕</span><span>举手、下蹲或抬腿试试</span><span><kbd>1</kbd> 恢复自然动作</span></div>
        <button data-do="exit"><kbd>Esc</kbd> 返回</button>
      </header>
      <div class="nqm-pose" role="group" aria-label="动作"></div>
      <div class="nqm-tools">
        <div class="nqm-track">
          <button data-do="camera" aria-pressed="false">
            <i class="nqm-icon nqm-camera"></i><b>全身动捕</b><kbd>C</kbd>
          </button>
          <div class="nqm-guide" hidden>
            <canvas width="480" height="300" aria-label="全身动作镜像，蓝色左侧，红色右侧，黄色虚线代表未识别"></canvas>
            <span>左</span><span>右</span>
          </div>
          <div class="nqm-state" role="status"></div>
          <div class="nqm-help"></div>
          <button data-do="calibrate" title="按下后有 3 秒时间退回镜头前"><kbd>V</kbd> <span>站姿校准</span></button>
          <small>本机处理 · 不保存真人画面</small>
        </div>
        <button data-do="photo" title="仅拍摄奶蛙，不含界面">
          <i class="nqm-icon nqm-photo"></i><b>拍照</b><kbd>P</kbd>
        </button>
        <button data-do="record" title="无声录像，最长 90 秒" aria-pressed="false">
          <i class="nqm-icon nqm-record"></i><b>录像</b><kbd>R</kbd>
        </button>
      </div>
      <footer>
        <div class="nqm-switch"><button data-do="form-" aria-label="上个造型">‹</button><span></span><button data-do="form+" aria-label="下个造型">›</button></div>
        <div class="nqm-switch"><button data-do="stage-" aria-label="上个场景">‹</button><span></span><button data-do="stage+" aria-label="下个场景">›</button></div>
      </footer>
      <output aria-live="polite"></output>`
    const poseBar = panel.querySelector('.nqm-pose')
    this.choices = names.map((name,i) => {
      const button = document.createElement('button')
      button.innerHTML = `<i class="nqm-icon nqm-pose-${i}"></i><b>${name}</b><kbd>${i+1}</kbd>`
      button.onclick = () => { this.pose = i; this.refresh() }
      poseBar.append(button)
      return button
    })
    this.recordButton = panel.querySelector('[data-do="record"]')
    this.recordText = this.recordButton.querySelector('b')
    this.camera = panel.querySelector('[data-do="camera"]')
    this.calibration = panel.querySelector('[data-do="calibrate"]')
    this.guide = new BodyGuide(panel.querySelector('.nqm-guide'),panel.querySelector('.nqm-help'))
    this.capture = new BodyCapture((state,message)=>this.bodyState(state,message))
    this.bodyState('off')
    panel.onclick = event => {
      const action = event.target.closest('button')?.dataset.do
      if (action) this.select(action)
    }
    document.body.append(panel)
  }
  bodyState(state, message=''){
    const active = ['starting','searching','partial','tracking'].includes(state)
    const following = state==='tracking' || state==='partial'
    const title = {
      off:'摄像头已关闭', starting:'正在开启摄像头', searching:'等待入镜',
      partial:'部分动作跟随中', tracking:'正在跟随全身动作', error:'动捕暂不可用'
    }
    const help = {
      off:'按 C 开启，让头和双脚入镜',
      starting:'正对镜头，让头和双脚入镜',
      searching:'正对镜头，让头和双脚入镜',
      partial:'请站到画面中央，露出双脚',
      tracking:'可直接跟随，按 V 校准',
      error:message || '请检查摄像头和系统权限'
    }
    this.panel.dataset.body = state
    this.camera.setAttribute('aria-pressed',String(active))
    this.camera.querySelector('b').textContent = active ? '关闭动捕' : state==='error' ? '重试动捕' : '全身动捕'
    this.calibration.disabled = !active
    if(!active && this.countdown)this.endCalibration('')
    this.panel.querySelector('.nqm-state').textContent = title[state]
    this.guide.reset(state,help[state])
    this.panel.querySelector('.nqm-tip').hidden = following
    this.panel.querySelector('.nqm-live').hidden = !following
  }
  cameraOff(){
    this.capture.stop()
    this.bodyState('off')
  }
  toggleCalibration(){
    if(this.countdown)return this.endCalibration('已取消校准')
    if(!this.capture.active)return this.message('按 C 开启全身动捕')
    this.countdown={readyAt:performance.now()+3000,visibleSince:null}
    this.calibration.querySelector('span').textContent='取消校准'
    this.calibration.title='再按一次 V 取消'
    clearTimeout(this.notice)
  }
  endCalibration(text){
    this.countdown=null
    this.calibration.querySelector('span').textContent='站姿校准'
    this.calibration.title='按下后有 3 秒时间退回镜头前'
    this.message(text)
  }
  updateCalibration(body){
    const timer=this.countdown,now=performance.now()
    const left=timer.readyAt-now
    if(left<=-7000)return this.endCalibration('未拍到全身，请按 V 重试')
    const full=body && this.capture.state==='tracking'
    timer.visibleSince=full ? timer.visibleSince ?? now : null
    if(left<=0 && full && now-timer.visibleSince>=420 && this.capture.calibrate()){
      return this.endCalibration('站姿已校准')
    }
    const text=left>0 ? '正对镜头站直　'+Math.ceil(left/1000) :
      (full?'保持站姿':'请后退到全身入镜')+'　'+Math.ceil(7+left/1000)
    const output=this.panel.querySelector('output')
    if(output.textContent!==text)output.textContent=text
  }
  toggleCamera(){
    if (this.capture.active) return this.cameraOff()
    this.capture.start().catch(()=>{
      this.cameraOff()
      this.bodyState('error')
    })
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
    const listen = (type,fn) => window.addEventListener(type,fn,{signal:this.events.signal})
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
    const suspend = ()=>{
      this.keys.clear()
      if (this.capture.active) {
        this.cameraOff()
        this.message('摄像头已关闭，按 C 重新开启')
      }
    }
    listen('blur',suspend)
    listen('pagehide',suspend)
    document.addEventListener('visibilitychange',()=>{if(document.hidden)suspend()},{signal:this.events.signal})
    listen('keyup', e => this.keys.delete(e.code.slice(3)))
    listen('keydown', e => {
      if (e.repeat || e.ctrlKey || e.altKey || e.metaKey) return
      if (e.code==='F11') window.ring.window('fullscreen')
      else if (/^Key[ASDQE]$/.test(e.code)) this.keys.add(e.code.slice(3))
      else if (/^Digit[1-5]$/.test(e.code)) this.choices[Number(e.code.slice(-1))-1].click()
      else {
        const action = {Escape:'exit',KeyP:'photo',KeyR:'record',KeyC:'camera',KeyV:'calibrate',
          ArrowLeft:'form-',ArrowRight:'form+',ArrowUp:'stage-',ArrowDown:'stage+'}[e.code]
        if (!action) return
        this.select(action)
      }
      e.preventDefault()
    })
  }
  select(action){
    if (action==='camera') return this.toggleCamera()
    if (action==='calibrate') return this.toggleCalibration()
    if (action==='exit') {
      this.cameraOff()
      if (this.recording) this.stop(true)
      this.exit()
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
    const body = this.capture.sample()
    if(this.countdown)this.updateCalibration(body)
    this.guide.update(body)
    s.mirror = {x:this.x,y:this.y,left:this.left,right:this.right,pose:poses[this.pose],body,capturing:this.capture.active}
    this.left += dt
    this.right += dt
    if (this.recording){
      const elapsed = (performance.now()-this.recording.start)/1000
      const text = '■ '+clock(elapsed)
      if (this.recordText.textContent!==text) this.recordText.textContent = text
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
    this.recordText.textContent = '录像'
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
    this.cameraOff()
    this.stop(false)
    this.shot = false
    this.keys.clear()
    this.events?.abort()
    this.panel.hidden = true
    clearTimeout(this.notice)
  }
}

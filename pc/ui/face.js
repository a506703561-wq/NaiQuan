// The video never enters the scene graph, DOM, photo canvas or recording stream.
// Only a single transferred frame can be in flight. A slow detector skips frames.
const deviceErrors = {
  NotAllowedError: '摄像头被拒绝，请在 Windows 隐私设置中允许桌面应用访问',
  SecurityError: '系统已禁止摄像头访问',
  NotFoundError: '未找到摄像头，请连接后重试',
  NotReadableError: '摄像头不可用，请关闭占用它的应用再试',
  AbortError: '摄像头已断开，请重新开启'
}
const unavailable = '面捕组件无法启动，请完整解压游戏后重试'
const bound = x => Math.max(0, Math.min(1, x))
const axis = (value, range) => Math.sign(value) * bound((Math.abs(value) - .015) / range)
const flex = (value, neutral, max) => bound((value - neutral) / (max - neutral))

function normalize(raw, center) {
  return {
    x: axis(raw.x - (center.x || 0), .55),
    y: axis(raw.y - (center.y || 0), .43),
    roll: axis(raw.roll - (center.roll || 0), .47),
    gazeX: axis(raw.gazeX - (center.gazeX || 0), .55),
    gazeY: axis(raw.gazeY - (center.gazeY || 0), .55),
    blinkL: flex(raw.blinkL, Math.min(.42, (center.blinkL ?? .12) + .08), .77),
    blinkR: flex(raw.blinkR, Math.min(.42, (center.blinkR ?? .12) + .08), .77),
    jaw: flex(raw.jaw, Math.min(.18, (center.jaw || 0) + .04), .52),
    smile: flex(raw.smile, Math.min(.32, (center.smile || 0) + .10), .81)
  }
}

export class FaceCapture {
  constructor(onState) {
    this.onState = onState
    this.state = 'off'
    this.session = null
  }
  get active() { return this.session !== null }
  setState(state, message='') {
    if (this.state === state) return
    this.state = state
    this.onState(state, message)
  }
  async start() {
    if (this.active) return
    const session = this.session = { center:{}, busy:false, lastFace:0, lastTime:-100 }
    this.setState('starting')
    const fail = reason => {
      if (this.session === session) this.stop(reason)
    }
    const media = navigator.mediaDevices
    if (!media?.getUserMedia) return fail('此电脑无法使用摄像头')
    const video = session.video = document.createElement('video')
    video.muted = true
    video.playsInline = true
    session.timeout = setTimeout(() => fail('面捕启动超时，请检查摄像头后重试'), 18000)
    session.abort = new AbortController()
    const {signal} = session.abort
    window.addEventListener('pagehide', () => this.stop(), {signal})
    document.addEventListener('visibilitychange', () => {
      if (document.hidden) this.stop()
    }, {signal})
    try {
      if (!await window.ring.camera(true)) return fail('摄像头未获授权')
      if (this.session !== session) return
      const stream = await media.getUserMedia({
        video: {width:{ideal:640}, height:{ideal:480}, frameRate:{ideal:24}},
        audio: false
      })
      // The user may have closed the mirror while the OS permission dialog was open.
      if (this.session !== session) {
        stream.getTracks().forEach(t => t.stop())
        return
      }
      session.stream = stream
      const track = stream.getVideoTracks()[0]
      if (!track || track.readyState === 'ended') return fail(deviceErrors.AbortError)
      track.addEventListener('ended', () => fail(deviceErrors.AbortError), {signal})
      video.srcObject = stream
      await video.play()
    } catch (error) {
      return fail(deviceErrors[error.name] || '无法开启摄像头，请检查设备和权限')
    }
    if (this.session !== session) return
    try {
      const worker = session.worker = new Worker(new URL('./face-worker.js',import.meta.url), {type:'module'})
      worker.onerror = worker.onmessageerror = () => fail(unavailable)
      worker.onmessage = ({data}) => {
        if (this.session !== session) return
        if (data.type === 'ready') {
          clearTimeout(session.timeout)
          this.setState('searching')
          session.progress = performance.now()
          session.watch = setInterval(() => {
            const now = performance.now()
            if (now - session.progress > 5500) fail('摄像头或面捕已停止，请重试')
            else if (now - session.lastFace > 260) this.lost(session)
          }, 500)
          const next = async (time) => {
            if (this.session !== session) return
            session.request = video.requestVideoFrameCallback(next)
            if (session.busy || video.readyState < 2 || time - session.lastTime < 29) return
            session.busy = true
            session.lastTime = time
            try {
              const frame = await createImageBitmap(video)
              if (this.session !== session) return frame.close()
              try { worker.postMessage({time,frame}, [frame]) }
              catch (err) { frame.close(); throw err }
            } catch {
              fail('摄像头画面不可用，请重新开启')
            }
          }
          session.request = video.requestVideoFrameCallback(next)
        } else if (data.type === 'sample') {
          session.busy = false
          const now = session.progress = performance.now()
          if (data.pose && Object.values(data.pose).every(Number.isFinite)) {
            session.raw = data.pose
            session.lastFace = now
            session.pose = normalize(data.pose, session.center)
            this.setState('tracking')
          } else if (now - session.lastFace > 260) {
            this.lost(session)
          }
        } else fail(unavailable)
      }
    } catch {
      fail(unavailable)
    }
  }
  lost(session) {
    if (session !== this.session) return
    session.pose = session.raw = null
    this.setState('searching')
  }
  sample() {
    return this.session?.pose || null
  }
  calibrate() {
    const s = this.session
    if (!s?.raw || performance.now() - s.lastFace > 260) return false
    s.center = s.raw
    s.pose = normalize(s.raw, s.center)
    return true
  }
  stop(reason='') {
    const s = this.session
    this.session = null
    if (s) {
      clearTimeout(s.timeout)
      clearInterval(s.watch)
      s.abort?.abort()
      if (s.request != null) s.video.cancelVideoFrameCallback(s.request)
      s.worker?.terminate()
      s.stream?.getTracks().forEach(t => t.stop())
      if (s.video) {
        s.video.pause()
        s.video.srcObject = null
      }
      window.ring.camera(false).catch(() => {})
    }
    this.setState(reason ? 'error' : 'off', reason)
  }
}

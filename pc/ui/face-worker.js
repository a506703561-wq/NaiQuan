import { FaceLandmarker, FilesetResolver } from '../node_modules/@mediapipe/tasks-vision/vision_bundle.mjs'

// The SDK normally schedules a metrics submission. In this dedicated worker,
// allow only local file reads, in addition to the app's network deny rule.
const readLocal = self.fetch.bind(self)
self.fetch = (resource, options) => {
  const url = new URL(resource instanceof Request ? resource.url : resource, self.location.href)
  if (url.protocol !== 'file:') return Promise.reject(new TypeError('Offline face tracker'))
  return readLocal(resource, options)
}

// Camera frames are raw (not mirrored). A positive turn is rightward in the
// mirror, positive pitch points down, and a positive roll tilts clockwise.
function pose(result) {
  const m = result.facialTransformationMatrixes?.[0]?.data
  const list = result.faceBlendshapes?.[0]?.categories
  if (!m || !list) return null
  const b = Object.fromEntries(list.map(item => [item.categoryName, item.score]))
  return {
    x: Math.atan2(-m[8],m[10]),
    y: Math.atan2(-m[9],Math.hypot(m[8],m[10])),
    roll: Math.atan2(m[1],m[0]),
    // MediaPipe names the eyes from the subject's point of view.
    blinkL: b.eyeBlinkLeft, blinkR: b.eyeBlinkRight,
    jaw: b.jawOpen,
    smile: (b.mouthSmileLeft + b.mouthSmileRight) * .5,
    gazeX: (b.eyeLookInLeft + b.eyeLookOutRight - b.eyeLookOutLeft - b.eyeLookInRight) * .5,
    gazeY: (b.eyeLookDownLeft + b.eyeLookDownRight - b.eyeLookUpLeft - b.eyeLookUpRight) * .5
  }
}

async function prepare() {
  const dir = new URL('../node_modules/@mediapipe/tasks-vision/wasm', import.meta.url)
  const wasm = await FilesetResolver.forVisionTasks(dir.href, true)
  const tracker = await FaceLandmarker.createFromOptions(wasm, {
    baseOptions: {
      modelAssetPath: new URL('../face/face_landmarker.task', import.meta.url).href,
      delegate: 'CPU'
    },
    runningMode: 'VIDEO',
    numFaces: 1,
    outputFaceBlendshapes: true,
    outputFacialTransformationMatrixes: true
  })
  onmessage = ({data: {frame, time}}) => {
    try {
      const result = tracker.detectForVideo(frame, time)
      postMessage({type:'sample', pose:pose(result)})
    } catch (error) {
      console.error('Face detection failed', error.message)
      postMessage({type:'error'})
    } finally {
      frame.close()
    }
  }
  postMessage({type:'ready'})
}

prepare().catch(error => {
  console.error('Face model unavailable', error.message)
  postMessage({type:'error'})
})

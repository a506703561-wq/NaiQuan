package dev.naiquan

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Range
import android.util.Size
import android.view.Display
import java.io.Closeable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Only an outward-facing colour stream exposed to this APK through the public Camera2 API.
 * A mixed Stage, scene render texture and tracking/depth cameras do not qualify as RGB input.
 * Keep a square preview in RAM only. The user can see the exact crop before committing it.
 */
internal class MirrorCamera(private val context: Context) : Closeable {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("NaiMirror-Room").apply { start() }
    private val io = Handler(thread.looper)
    @Volatile private var closed = false
    @Volatile private var framePending = false
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private lateinit var frame: (Bitmap) -> Unit
    private lateinit var error: (String) -> Unit
    private var previewShown = false
    private val stale = Runnable { fail(if (previewShown) "实景预览已中断" else "未收到实景画面") }
    private var previousFrame = 0L
    private var pixels = IntArray(0)

    private data class Input(
        val id: String, val size: Size, val rotation: Int, val fps: Range<Int>?
    )

    private fun permitted() = context.checkSelfPermission(Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

    fun start(frame: (Bitmap) -> Unit, error: (String) -> Unit) {
        this.frame = frame
        this.error = error
        main.postDelayed(stale, 4_500L)
        io.post {
            if (closed) return@post
            val manager = context.getSystemService(CameraManager::class.java)
            val source = if (manager != null && permitted()) {
                runCatching { chooseInput(manager) }.getOrNull()
            } else null
            main.post {
                if (!closed) {
                    if (source == null || manager == null) {
                        fail("没有可用的实景相机")
                    } else open(manager, source)
                }
            }
        }
    }

    private fun chooseInput(manager: CameraManager): Input? {
        val rotation = context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: 0
        return manager.cameraIdList.mapNotNull { id ->
            val info = runCatching { manager.getCameraCharacteristics(id) }.getOrNull()
                ?: return@mapNotNull null
            if (info[CameraCharacteristics.LENS_FACING] != CameraMetadata.LENS_FACING_BACK)
                return@mapNotNull null
            val capabilities = info[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES]
                ?: return@mapNotNull null
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE !in capabilities ||
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MONOCHROME in capabilities)
                return@mapNotNull null
            val filter = info[CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT]
            if (filter == CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_MONO ||
                filter == CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_NIR)
                return@mapNotNull null
            val map = info[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]
            val size = map?.getOutputSizes(ImageFormat.YUV_420_888)
                ?.filter { min(it.width, it.height) >= 240 && it.width.toLong() * it.height <= 4_200_000 }
                ?.minByOrNull { abs(min(it.width, it.height) - 640) + abs(it.width - it.height) / 4 }
                ?: return@mapNotNull null
            val sensor = info[CameraCharacteristics.SENSOR_ORIENTATION] ?: 0
            val fps = info[CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES]
                ?.filter { it.upper in 8..24 }?.minByOrNull { abs(it.upper - 15) }
            Input(id, size, (sensor - rotation * 90 + 360) % 360, fps)
        }.minByOrNull { abs(min(it.size.width, it.size.height) - 640) }
    }

    @SuppressLint("MissingPermission")
    private fun open(manager: CameraManager, source: Input) {
        if (!permitted()) {
            fail("相机权限已关闭")
            return
        }
        try {
            manager.openCamera(source.id, context.mainExecutor, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (closed) {
                        camera.close()
                        return
                    }
                    device = camera
                    setup(camera, source)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    fail("相机已断开")
                }

                override fun onError(camera: CameraDevice, code: Int) {
                    camera.close()
                    fail(when (code) {
                        CameraDevice.StateCallback.ERROR_CAMERA_IN_USE,
                        CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE -> "相机正忙"
                        CameraDevice.StateCallback.ERROR_CAMERA_DISABLED -> "系统已停用相机"
                        else -> "相机暂时不可用"
                    })
                }
            })
        } catch (_: SecurityException) {
            fail("系统未允许使用相机")
        } catch (e: CameraAccessException) {
            fail(when (e.reason) {
                CameraAccessException.CAMERA_IN_USE, CameraAccessException.MAX_CAMERAS_IN_USE -> "相机正忙"
                CameraAccessException.CAMERA_DISABLED -> "系统已停用相机"
                CameraAccessException.CAMERA_DISCONNECTED -> "相机已断开"
                else -> "相机暂时不可用"
            })
        } catch (_: Exception) {
            fail("相机未能开启")
        }
    }

    private fun setup(camera: CameraDevice, source: Input) {
        try {
            val stream = ImageReader.newInstance(
                source.size.width, source.size.height, ImageFormat.YUV_420_888, 3
            )
            reader = stream
            stream.setOnImageAvailableListener({ incoming -> receive(incoming, source.rotation) }, io)
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(stream.surface)
                source.fps?.let { set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
            }.build()
            val listener = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(value: CameraCaptureSession) {
                    if (closed) {
                        value.close()
                        return
                    }
                    session = value
                    try {
                        value.setRepeatingRequest(request, null, null)
                    } catch (_: Exception) {
                        fail("实景预览未能启动")
                    }
                }

                override fun onConfigureFailed(value: CameraCaptureSession) {
                    value.close()
                    fail("无法显示实景预览")
                }
            }
            camera.createCaptureSession(
                SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(stream.surface)),
                    context.mainExecutor, listener
                )
            )
        } catch (_: Exception) {
            fail("实景预览未能启动")
        }
    }

    private fun receive(incoming: ImageReader, rotation: Int) {
        if (closed) return
        try {
            val now = SystemClock.elapsedRealtime()
            incoming.acquireLatestImage()?.use { image ->
                if (closed || framePending || now - previousFrame < 160L) return
                previousFrame = now
                if (!permitted()) {
                    main.post { fail("相机权限已关闭") }
                    return
                }
                val bitmap = crop(image, rotation) ?: return
                framePending = true
                main.post {
                    framePending = false
                    if (!closed && SystemClock.elapsedRealtime() - now < 700L) {
                        main.removeCallbacks(stale)
                        main.postDelayed(stale, 1_850L)
                        previewShown = true
                        frame(bitmap)
                    }
                }
            }
        } catch (_: RuntimeException) {
            if (!closed) main.post { fail("无法读取相机画面") }
        }
    }

    /** Conform to independent row/pixel strides, including NV12/NV21 shared planar buffers. */
    private fun crop(image: Image, rotation: Int): Bitmap? {
        if (image.format != ImageFormat.YUV_420_888) return null
        val region = image.cropRect
        val side = min(region.width(), region.height())
        if (side < 2) return null
        val size = min(640, side)
        val x0 = region.left + (region.width() - side) / 2
        val y0 = region.top + (region.height() - side) / 2
        val y = image.planes[0]
        val u = image.planes[1]
        val v = image.planes[2]
        val yb = y.buffer
        val ub = u.buffer
        val vb = v.buffer
        val yStep = y.pixelStride
        val uStep = u.pixelStride
        val vStep = v.pixelStride
        if (pixels.size != size * size) pixels = IntArray(size * size)
        var low = 255
        var high = 0
        for (row in 0 until size) {
            if (closed) return null
            val sy = y0 + row * side / size
            val yy = yb.position() + sy * y.rowStride
            val uv = ub.position() + (sy / 2) * u.rowStride
            val vv = vb.position() + (sy / 2) * v.rowStride
            var target = when (rotation) {
                90 -> size - row - 1
                180 -> size * size - row * size - 1
                270 -> (size - 1) * size + row
                else -> row * size
            }
            val stride = when (rotation) { 90 -> size; 180 -> -1; 270 -> -size; else -> 1 }
            for (col in 0 until size) {
                val sx = x0 + col * side / size
                val luminance = yb.get(yy + sx * yStep).toInt() and 255
                low = min(low, luminance)
                high = max(high, luminance)
                val light = 298 * max(0, luminance - 16)
                val blue = (ub.get(uv + (sx / 2) * uStep).toInt() and 255) - 128
                val red = (vb.get(vv + (sx / 2) * vStep).toInt() and 255) - 128
                val r = ((light + 409 * red + 128) shr 8).coerceIn(0, 255)
                val g = ((light - 100 * blue - 208 * red + 128) shr 8).coerceIn(0, 255)
                val b = ((light + 516 * blue + 128) shr 8).coerceIn(0, 255)
                pixels[target] = -0x1000000 or (r shl 16) or (g shl 8) or b
                target += stride
            }
        }
        // Uniform black/white is also returned by privacy filters. Never offer it as a room.
        if (high - low < 3 || high <= 16) return null
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun fail(message: String) {
        if (!closed) {
            close()
            error(message)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        main.removeCallbacks(stale)
        val stream = reader
        reader = null
        runCatching { stream?.setOnImageAvailableListener(null, null) }
        runCatching { session?.close() }
        runCatching { device?.close() }
        session = null
        device = null
        // Release after the outstanding acquireLatestImage() block has relinquished its planes.
        io.post {
            runCatching { stream?.close() }
            pixels = IntArray(0)
        }
        thread.quitSafely()
    }
}

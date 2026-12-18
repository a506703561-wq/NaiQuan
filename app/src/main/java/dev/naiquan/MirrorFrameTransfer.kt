package dev.naiquan

import android.os.SharedMemory
import android.system.OsConstants
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** In-process and cross-process callers close their own handles. Only puppet poses cross over. */
internal object MirrorFrameTransfer {
    private const val MAGIC = 0x4e514d46 // NQMF
    private const val VERSION = 1
    private const val MAX_FRAMES = 450
    private const val HEADER_BYTES = 5 * 4
    // Flags, both hands, body including time/depth, both legs, expression.
    private const val FRAME_BYTES = (1 + 6 + 7 + 6 + 16) * 4
    private const val TRANSFORM_FLOATS = 16 * 10
    private const val DIGITS_BYTES = (3 + TRANSFORM_FLOATS) * 4
    private const val MAX_BYTES = HEADER_BYTES + MAX_FRAMES * (FRAME_BYTES + 2 * DIGITS_BYTES)
    private const val LEFT_CLOSED = 1
    private const val RIGHT_CLOSED = 2
    private const val FACE_VALID = 4
    private const val LEFT_DIGITS = 8
    private const val RIGHT_DIGITS = 16
    private val knownFlags = LEFT_CLOSED or RIGHT_CLOSED or FACE_VALID or LEFT_DIGITS or RIGHT_DIGITS

    private fun valid(kind: Int, fps: Int, count: Int): Boolean = count in 1..MAX_FRAMES && when (kind) {
        MIRROR_PHOTO -> fps == 1
        MIRROR_LOOP -> fps == 12
        MIRROR_VIDEO -> fps == 30
        else -> false
    }

    fun encode(clip: MirrorClip): SharedMemory {
        val frames = clip.frames
        require(clip.audio == null && valid(clip.kind, clip.fps, frames.size))
        val hands = frames.count { it.leftDigits != null } + frames.count { it.rightDigits != null }
        val size = HEADER_BYTES + frames.size * FRAME_BYTES + hands * DIGITS_BYTES
        val memory = SharedMemory.create("NaiQuanMirror", size)
        try {
            val buffer = memory.mapReadWrite()
            try {
                buffer.order(ByteOrder.LITTLE_ENDIAN)
                buffer.putInt(MAGIC).putInt(VERSION).putInt(clip.kind).putInt(clip.fps).putInt(frames.size)
                for (frame in frames) buffer.writeFrame(frame)
                check(!buffer.hasRemaining())
            } finally {
                SharedMemory.unmap(buffer)
            }
            // Remove the writable mapping before sealing all future mappings.
            check(memory.setProtect(OsConstants.PROT_READ))
            return memory
        } catch (failure: Throwable) {
            memory.close()
            throw failure
        }
    }

    fun decode(memory: SharedMemory): MirrorClip? = runCatching {
        require(memory.size in (HEADER_BYTES + FRAME_BYTES)..MAX_BYTES)
        val buffer = memory.mapReadOnly()
        try {
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            require(buffer.getInt() == MAGIC && buffer.getInt() == VERSION)
            val kind = buffer.getInt()
            val fps = buffer.getInt()
            val count = buffer.getInt()
            require(valid(kind, fps, count))
            val extra = buffer.remaining() - count * FRAME_BYTES
            require(extra in 0..(count * 2 * DIGITS_BYTES) && extra % DIGITS_BYTES == 0)
            val frames = List(count) { buffer.readFrame() }
            require(!buffer.hasRemaining())
            MirrorClip(kind, fps, frames, null)
        } finally {
            SharedMemory.unmap(buffer)
        }
    }.getOrNull()

    private fun ByteBuffer.write(value: Float) {
        require(value.isFinite())
        putFloat(value)
    }

    private fun ByteBuffer.read(): Float = getFloat().also { require(it.isFinite()) }

    private fun ByteBuffer.writeFrame(frame: MirrorFrame) {
        var flags = 0
        if (frame.leftClosed) flags = flags or LEFT_CLOSED
        if (frame.rightClosed) flags = flags or RIGHT_CLOSED
        if (frame.expression.valid) flags = flags or FACE_VALID
        if (frame.leftDigits != null) flags = flags or LEFT_DIGITS
        if (frame.rightDigits != null) flags = flags or RIGHT_DIGITS
        putInt(flags)
        writeHand(frame.left)
        writeHand(frame.right)
        write(frame.yaw)
        write(frame.pitch)
        write(frame.roll)
        write(frame.lean)
        write(frame.squat)
        write(frame.time)
        write(frame.depth)
        writeLeg(frame.legs.left)
        writeLeg(frame.legs.right)
        val e = frame.expression
        write(e.blinkLeft)
        write(e.blinkRight)
        write(e.smile)
        write(e.jawOpen)
        write(e.surprise)
        write(e.anger)
        write(e.laugh)
        write(e.confusion)
        write(e.gazeX)
        write(e.gazeY)
        write(e.gazeRightX)
        write(e.gazeRightY)
        write(e.lidLeft)
        write(e.lidRight)
        write(e.browTilt)
        write(e.lipTilt)
        writeDigits(frame.leftDigits)
        writeDigits(frame.rightDigits)
    }

    private fun ByteBuffer.readFrame(): MirrorFrame {
        val flags = getInt()
        require(flags and knownFlags.inv() == 0)
        val left = Vector3(read(), read(), read())
        val right = Vector3(read(), read(), read())
        val yaw = read()
        val pitch = read()
        val roll = read()
        val lean = read()
        val squat = read()
        val time = read()
        val depth = read()
        val legs = MirrorLegs(readLeg(), readLeg())
        val expression = MirrorExpression(
            valid = flags and FACE_VALID != 0,
            blinkLeft = read(), blinkRight = read(), smile = read(), jawOpen = read(),
            surprise = read(), anger = read(), laugh = read(), confusion = read(),
            gazeX = read(), gazeY = read(), gazeRightX = read(), gazeRightY = read(),
            lidLeft = read(), lidRight = read(), browTilt = read(), lipTilt = read()
        )
        return MirrorFrame(
            left, right, flags and LEFT_CLOSED != 0, flags and RIGHT_CLOSED != 0,
            yaw, pitch, roll, lean, squat, legs, expression, time,
            leftDigits = if (flags and LEFT_DIGITS != 0) readDigits() else null,
            rightDigits = if (flags and RIGHT_DIGITS != 0) readDigits() else null,
            depth = depth
        )
    }

    private fun ByteBuffer.writeHand(hand: Vector3) {
        write(hand.x)
        write(hand.y)
        write(hand.z)
    }

    private fun ByteBuffer.writeLeg(leg: MirrorLeg) {
        write(leg.pitch)
        write(leg.roll)
        write(leg.length)
    }

    private fun ByteBuffer.readLeg() = MirrorLeg(read(), read(), read())

    private fun ByteBuffer.writeDigits(digits: MirrorDigits?) {
        if (digits == null) return
        require(digits.transforms.size == TRANSFORM_FLOATS)
        write(digits.wristX)
        write(digits.wristY)
        write(digits.wristZ)
        for (value in digits.transforms) write(value)
    }

    private fun ByteBuffer.readDigits(): MirrorDigits {
        val digits = MirrorDigits()
        require(digits.transforms.size == TRANSFORM_FLOATS)
        digits.restoreWrist(read(), read(), read())
        for (i in digits.transforms.indices) digits.transforms[i] = read()
        return digits
    }
}

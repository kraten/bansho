package app.bansho.model

import kotlin.math.roundToInt

/** Thrown when stored stroke bytes are truncated, oversized or not a known version. */
class MalformedStrokeException(message: String) : IllegalArgumentException(message)

/**
 * Binary encoding of [StrokePoints], version 1.
 *
 * The format is specified in `docs/spec/stroke-format.md` and is implemented
 * identically on every platform. In short:
 *
 * ```
 * byte    version            always 1
 * byte    flags              bit0 pressure, bit1 tilt, bit2 orientation,
 *                            bits 4-5 input tool (0 unknown, 1 mouse, 2 touch, 3 stylus)
 * varint  count
 * count times:
 *   zigzag varint  x delta          1/100 of a point
 *   zigzag varint  y delta          1/100 of a point
 *   varint         time delta       milliseconds, never negative
 *   zigzag varint  pressure delta   1/1023 steps          (only if bit0)
 *   zigzag varint  tilt delta       1/1000 of a radian    (only if bit1)
 *   zigzag varint  orientation delta, 1/1000 of a radian  (only if bit2)
 * ```
 *
 * Deltas are against the previous sample, and the first sample is a delta
 * against zero. Handwriting moves a little between samples, so most values fit
 * in one or two bytes: roughly a quarter of the size of raw floats.
 */
object StrokeCodec {
    const val VERSION = 1

    /** Quantisation steps per unit for each channel. */
    const val POSITION_STEPS = 100f
    const val PRESSURE_STEPS = 1023f
    const val ANGLE_STEPS = 1000f

    /** Upper bound on samples in one stroke. Decoding refuses anything larger. */
    const val MAX_POINTS = 1_000_000

    private const val FLAG_PRESSURE = 1
    private const val FLAG_TILT = 2
    private const val FLAG_ORIENTATION = 4
    private const val TOOL_SHIFT = 4
    private const val TOOL_MASK = 0x3
    private const val KNOWN_FLAGS =
        FLAG_PRESSURE or FLAG_TILT or FLAG_ORIENTATION or (TOOL_MASK shl TOOL_SHIFT)

    fun encode(points: StrokePoints): ByteArray {
        val count = points.size
        require(count <= MAX_POINTS) { "stroke has $count samples, the limit is $MAX_POINTS" }
        val pressure = points.pressure
        val tilt = points.tilt
        val orientation = points.orientation
        var flags = 0
        if (pressure != null) flags = flags or FLAG_PRESSURE
        if (tilt != null) flags = flags or FLAG_TILT
        if (orientation != null) flags = flags or FLAG_ORIENTATION
        flags = flags or ((points.tool.id and TOOL_MASK) shl TOOL_SHIFT)

        val out = ByteWriter(8 + count * 6)
        out.byte(VERSION)
        out.byte(flags)
        out.varint(count)

        var prevX = 0
        var prevY = 0
        var prevT = 0
        var prevP = 0
        var prevTilt = 0
        var prevOrientation = 0
        for (i in 0 until count) {
            val qx = (points.x[i] * POSITION_STEPS).roundToInt()
            val qy = (points.y[i] * POSITION_STEPS).roundToInt()
            val time = points.t[i]
            require(time >= prevT) { "sample times must never decrease" }
            out.zigzag(qx - prevX)
            out.zigzag(qy - prevY)
            out.varint(time - prevT)
            prevX = qx
            prevY = qy
            prevT = time
            if (pressure != null) {
                val q = (pressure[i].coerceIn(0f, 1f) * PRESSURE_STEPS).roundToInt()
                out.zigzag(q - prevP)
                prevP = q
            }
            if (tilt != null) {
                val q = (tilt[i] * ANGLE_STEPS).roundToInt()
                out.zigzag(q - prevTilt)
                prevTilt = q
            }
            if (orientation != null) {
                val q = (orientation[i] * ANGLE_STEPS).roundToInt()
                out.zigzag(q - prevOrientation)
                prevOrientation = q
            }
        }
        return out.toByteArray()
    }

    /** @throws MalformedStrokeException when [bytes] is not a valid version 1 stroke. */
    fun decode(bytes: ByteArray): StrokePoints {
        val input = ByteReader(bytes)
        val version = input.byte()
        if (version != VERSION) throw MalformedStrokeException("unknown stroke version $version")
        val flags = input.byte()
        if (flags and KNOWN_FLAGS.inv() != 0) {
            throw MalformedStrokeException("unknown stroke flags $flags")
        }
        val count = input.varint()
        if (count < 0 || count > MAX_POINTS) {
            throw MalformedStrokeException("sample count $count is out of range")
        }
        // Each sample is at least three bytes, so a count larger than the
        // remaining bytes allow is corrupt. Checking first keeps a forged
        // header from making us allocate a huge array.
        if (count.toLong() * 3 > input.remaining) {
            throw MalformedStrokeException("sample count $count exceeds the data present")
        }

        val x = FloatArray(count)
        val y = FloatArray(count)
        val t = IntArray(count)
        val pressure = if (flags and FLAG_PRESSURE != 0) FloatArray(count) else null
        val tilt = if (flags and FLAG_TILT != 0) FloatArray(count) else null
        val orientation = if (flags and FLAG_ORIENTATION != 0) FloatArray(count) else null

        var qx = 0
        var qy = 0
        var time = 0
        var qp = 0
        var qTilt = 0
        var qOrientation = 0
        for (i in 0 until count) {
            qx += input.zigzag()
            qy += input.zigzag()
            val delta = input.varint()
            if (delta < 0 || time + delta < time) {
                throw MalformedStrokeException("sample time overflow")
            }
            time += delta
            x[i] = qx / POSITION_STEPS
            y[i] = qy / POSITION_STEPS
            t[i] = time
            if (pressure != null) {
                qp += input.zigzag()
                pressure[i] = (qp / PRESSURE_STEPS).coerceIn(0f, 1f)
            }
            if (tilt != null) {
                qTilt += input.zigzag()
                tilt[i] = qTilt / ANGLE_STEPS
            }
            if (orientation != null) {
                qOrientation += input.zigzag()
                orientation[i] = qOrientation / ANGLE_STEPS
            }
        }
        if (input.remaining != 0) {
            throw MalformedStrokeException("${input.remaining} unexpected trailing bytes")
        }
        val tool = InputTool.fromId((flags ushr TOOL_SHIFT) and TOOL_MASK)
        return StrokePoints(x, y, t, pressure, tilt, orientation, tool)
    }

    private class ByteWriter(capacity: Int) {
        private var buffer = ByteArray(capacity)
        private var length = 0

        fun byte(value: Int) {
            if (length == buffer.size) buffer = buffer.copyOf(buffer.size * 2 + 8)
            buffer[length++] = value.toByte()
        }

        /** Unsigned LEB128. Negative ints are written as their 32-bit pattern. */
        fun varint(value: Int) {
            var v = value
            while (v and 0x7f.inv() != 0) {
                byte((v and 0x7f) or 0x80)
                v = v ushr 7
            }
            byte(v)
        }

        fun zigzag(value: Int) = varint((value shl 1) xor (value shr 31))

        fun toByteArray(): ByteArray = buffer.copyOf(length)
    }

    private class ByteReader(private val bytes: ByteArray) {
        private var position = 0

        val remaining: Int get() = bytes.size - position

        fun byte(): Int {
            if (position >= bytes.size) throw MalformedStrokeException("unexpected end of stroke data")
            return bytes[position++].toInt() and 0xff
        }

        fun varint(): Int {
            var result = 0
            var shift = 0
            while (true) {
                val b = byte()
                // The fifth byte may only carry the top four bits of an int.
                if (shift == 28 && b and 0xf0 != 0) {
                    throw MalformedStrokeException("varint is longer than 32 bits")
                }
                result = result or ((b and 0x7f) shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                if (shift > 28) throw MalformedStrokeException("varint is longer than 32 bits")
            }
        }

        fun zigzag(): Int {
            val v = varint()
            return (v ushr 1) xor -(v and 1)
        }
    }
}

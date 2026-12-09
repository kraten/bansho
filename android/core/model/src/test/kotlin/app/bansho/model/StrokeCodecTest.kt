package app.bansho.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class StrokeCodecTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun `encodes the documented golden vector without channels`() {
        val points = StrokePoints(
            x = floatArrayOf(0f, 1.5f),
            y = floatArrayOf(0f, -0.25f),
            t = intArrayOf(0, 8),
        )

        // version, flags, count, then (x, y, dt) per sample. See docs/spec/stroke-format.md.
        assertThat(StrokeCodec.encode(points))
            .isEqualTo(bytes(0x01, 0x00, 0x02, 0x00, 0x00, 0x00, 0xAC, 0x02, 0x31, 0x08))
    }

    @Test
    fun `encodes the documented golden vector with pressure`() {
        val points = StrokePoints(
            x = floatArrayOf(2f),
            y = floatArrayOf(3f),
            t = intArrayOf(0),
            pressure = floatArrayOf(1f),
        )

        assertThat(StrokeCodec.encode(points))
            .isEqualTo(bytes(0x01, 0x01, 0x01, 0x90, 0x03, 0xD8, 0x04, 0x00, 0xFE, 0x0F))
    }

    @Test
    fun `the input tool is stored in the flag byte`() {
        val points = StrokePoints(
            x = floatArrayOf(2f),
            y = floatArrayOf(3f),
            t = intArrayOf(0),
            pressure = floatArrayOf(1f),
            tool = InputTool.STYLUS,
        )

        val encoded = StrokeCodec.encode(points)

        // Same as the pressure vector, with the stylus bits (3 shl 4) set in the flags.
        assertThat(encoded)
            .isEqualTo(bytes(0x01, 0x31, 0x01, 0x90, 0x03, 0xD8, 0x04, 0x00, 0xFE, 0x0F))
        assertThat(StrokeCodec.decode(encoded).tool).isEqualTo(InputTool.STYLUS)
        for (tool in InputTool.entries) {
            val copy = StrokePoints(points.x, points.y, points.t, tool = tool)
            assertThat(StrokeCodec.decode(StrokeCodec.encode(copy)).tool).isEqualTo(tool)
        }
    }

    @Test
    fun `round trip keeps every channel within one quantisation step`() {
        val n = 500
        val points = StrokePoints(
            x = FloatArray(n) { 120f + it * 0.37f },
            y = FloatArray(n) { 640f - it * 0.91f + (it % 7) * 0.013f },
            t = IntArray(n) { it * 4 + it / 9 },
            pressure = FloatArray(n) { (it % 100) / 100f },
            tilt = FloatArray(n) { 0.2f + (it % 50) * 0.01f },
            orientation = FloatArray(n) { (it % 628) / 100f },
        )

        val decoded = StrokeCodec.decode(StrokeCodec.encode(points))

        assertThat(decoded.size).isEqualTo(n)
        assertThat(decoded.t).isEqualTo(points.t)
        for (i in 0 until n) {
            assertThat(decoded.x[i]).isWithin(0.0051f).of(points.x[i])
            assertThat(decoded.y[i]).isWithin(0.0051f).of(points.y[i])
            assertThat(decoded.pressure!![i]).isWithin(0.0006f).of(points.pressure!![i])
            assertThat(decoded.tilt!![i]).isWithin(0.0006f).of(points.tilt!![i])
            assertThat(decoded.orientation!![i]).isWithin(0.0006f).of(points.orientation!![i])
        }
    }

    @Test
    fun `decoding then encoding again is byte identical`() {
        val points = StrokePoints(
            x = floatArrayOf(10.123f, 11.987f, 9.5f, -3.25f),
            y = floatArrayOf(-4.4f, 0f, 2.75f, 900.01f),
            t = intArrayOf(0, 3, 3, 40),
            pressure = floatArrayOf(0f, 0.33f, 0.9f, 1f),
        )
        val first = StrokeCodec.encode(points)

        val second = StrokeCodec.encode(StrokeCodec.decode(first))

        assertThat(second).isEqualTo(first)
    }

    @Test
    fun `an empty stroke round trips`() {
        val empty = StrokePoints(FloatArray(0), FloatArray(0), IntArray(0))

        val decoded = StrokeCodec.decode(StrokeCodec.encode(empty))

        assertThat(decoded.size).isEqualTo(0)
        assertThat(decoded.pressure).isNull()
    }

    @Test
    fun `absent channels stay absent`() {
        val points = StrokePoints(floatArrayOf(1f), floatArrayOf(2f), intArrayOf(0), tilt = floatArrayOf(0.5f))

        val decoded = StrokeCodec.decode(StrokeCodec.encode(points))

        assertThat(decoded.pressure).isNull()
        assertThat(decoded.tilt).isNotNull()
        assertThat(decoded.orientation).isNull()
    }

    @Test
    fun `pressure outside zero to one is clamped on encode`() {
        val points = StrokePoints(
            floatArrayOf(0f, 1f),
            floatArrayOf(0f, 1f),
            intArrayOf(0, 1),
            pressure = floatArrayOf(-0.4f, 1.7f),
        )

        val pressure = StrokeCodec.decode(StrokeCodec.encode(points)).pressure!!

        assertThat(pressure[0]).isEqualTo(0f)
        assertThat(pressure[1]).isEqualTo(1f)
    }

    @Test
    fun `encoding rejects time that runs backwards`() {
        val points = StrokePoints(floatArrayOf(0f, 1f), floatArrayOf(0f, 1f), intArrayOf(5, 4))

        assertThrows(IllegalArgumentException::class.java) { StrokeCodec.encode(points) }
    }

    @Test
    fun `decoding rejects an unknown version`() {
        assertThrows(MalformedStrokeException::class.java) {
            StrokeCodec.decode(bytes(0x02, 0x00, 0x00))
        }
    }

    @Test
    fun `decoding rejects unknown flag bits`() {
        assertThrows(MalformedStrokeException::class.java) {
            StrokeCodec.decode(bytes(0x01, 0x08, 0x00))
        }
    }

    @Test
    fun `decoding rejects empty input`() {
        assertThrows(MalformedStrokeException::class.java) { StrokeCodec.decode(ByteArray(0)) }
    }

    @Test
    fun `decoding rejects truncated samples`() {
        val whole = StrokeCodec.encode(
            StrokePoints(floatArrayOf(5f, 6f, 7f), floatArrayOf(1f, 2f, 3f), intArrayOf(0, 4, 8)),
        )

        assertThrows(MalformedStrokeException::class.java) {
            StrokeCodec.decode(whole.copyOf(whole.size - 2))
        }
    }

    @Test
    fun `decoding rejects trailing bytes`() {
        val whole = StrokeCodec.encode(StrokePoints(floatArrayOf(5f), floatArrayOf(1f), intArrayOf(0)))

        assertThrows(MalformedStrokeException::class.java) {
            StrokeCodec.decode(whole + byteArrayOf(0))
        }
    }

    @Test
    fun `a forged sample count cannot trigger a huge allocation`() {
        // Claims 500 000 samples but carries none.
        val forged = bytes(0x01, 0x00, 0xA0, 0xC2, 0x1E)

        assertThrows(MalformedStrokeException::class.java) { StrokeCodec.decode(forged) }
    }

    @Test
    fun `a sample count above the limit is refused`() {
        // 0x7FFFFFFF as a varint.
        val forged = bytes(0x01, 0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0x07)

        assertThrows(MalformedStrokeException::class.java) { StrokeCodec.decode(forged) }
    }

    @Test
    fun `an over-long varint is refused`() {
        val forged = bytes(0x01, 0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01)

        assertThrows(MalformedStrokeException::class.java) { StrokeCodec.decode(forged) }
    }
}

package app.bansho.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class TextAndImageCodecTest {
    @Test
    fun `typed words come back exactly, in any script`() {
        val words = "Lecture 4: entropy → S = k ln W\nNotes 漢字 🙂"
        val bytes = TextCodec.encode(words, 320f, 61.5f, 16f)
        assertThat(bytes[0].toInt()).isEqualTo(TextCodec.VERSION)
        val back = TextCodec.decode(bytes)
        assertThat(back.text).isEqualTo(words)
        assertThat(back.width).isEqualTo(320f)
        assertThat(back.height).isEqualTo(61.5f)
        assertThat(back.fontSize).isEqualTo(16f)
    }

    @Test
    fun `stored words that are cut short, too long, from the future or out of shape are refused`() {
        val good = TextCodec.encode("Hello", 100f, 20f, 12f)
        assertThrows(MalformedElementException::class.java) { TextCodec.decode(good.copyOf(8)) }
        assertThrows(MalformedElementException::class.java) {
            TextCodec.decode(good.copyOf(13 + TextElement.MAX_TEXT_BYTES + 1))
        }
        assertThrows(MalformedElementException::class.java) { TextCodec.decode(good.copyOf().also { it[0] = 2 }) }
        val noWidth = TextCodec.encode("Hello", 100f, 20f, 12f).also { Bytes.putInt(it, 1, Float.NaN.toRawBits()) }
        assertThrows(MalformedElementException::class.java) { TextCodec.decode(noWidth) }
        assertThrows(IllegalArgumentException::class.java) {
            TextCodec.encode("x".repeat(TextElement.MAX_TEXT_BYTES + 1), 100f, 20f, 12f)
        }
    }

    @Test
    fun `the test vectors in the format spec hold`() {
        fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
        assertThat(hex(TextCodec.encode("Hi", 100f, 20f, 12f))).isEqualTo("0142c8000041a00000414000004869")
        assertThat(hex(ImageCodec.encode("ab".repeat(32), 200f, 150f)))
            .isEqualTo("014348000043160000" + "6162".repeat(32))
    }

    @Test
    fun `a picture keeps its file's name and its box`() {
        val hash = "0123456789abcdef".repeat(4)
        val back = ImageCodec.decode(ImageCodec.encode(hash, 240f, 180.5f))
        assertThat(back.blob).isEqualTo(hash)
        assertThat(back.width).isEqualTo(240f)
        assertThat(back.height).isEqualTo(180.5f)
    }

    @Test
    fun `a picture whose file name could reach outside the store is refused`() {
        val hash = "0123456789abcdef".repeat(4)
        val bytes = ImageCodec.encode(hash, 10f, 10f)
        // "../" where the name begins.
        bytes[9] = '.'.code.toByte()
        bytes[10] = '.'.code.toByte()
        bytes[11] = '/'.code.toByte()
        assertThrows(MalformedElementException::class.java) { ImageCodec.decode(bytes) }
        assertThrows(MalformedElementException::class.java) { ImageCodec.decode(bytes.copyOf(40)) }
        assertThrows(IllegalArgumentException::class.java) { ImageCodec.encode("ABC", 10f, 10f) }
        assertThat(ImageElement.isValidHash(hash.uppercase())).isFalse()
    }
}

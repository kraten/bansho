package app.bansho.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class TextAndImageCodecTest {
    @Test
    fun `typed words come back exactly, in any script`() {
        val words = "Lecture 4: entropy → S = k ln W\nNotes 漢字 🙂"
        val bytes = TextCodec.encode(words, 320f, 61.5f, 16f)
        // Words in the plain sans are written as they always were, so any reader of version 1 still reads them.
        assertThat(bytes[0].toInt()).isEqualTo(1)
        val back = TextCodec.decode(bytes)
        assertThat(back.font).isEqualTo(TextFonts.DEFAULT)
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
        assertThrows(MalformedElementException::class.java) { TextCodec.decode(good.copyOf().also { it[0] = 3 }) }
        val noWidth = TextCodec.encode("Hello", 100f, 20f, 12f).also { Bytes.putInt(it, 1, Float.NaN.toRawBits()) }
        assertThrows(MalformedElementException::class.java) { TextCodec.decode(noWidth) }
        assertThrows(IllegalArgumentException::class.java) {
            TextCodec.encode("x".repeat(TextElement.MAX_TEXT_BYTES + 1), 100f, 20f, 12f)
        }
    }

    @Test
    fun `words in a chosen font keep it, written as version 2`() {
        val bytes = TextCodec.encode("Dear diary", 200f, 30f, 18f, "caveat")
        assertThat(bytes[0].toInt()).isEqualTo(TextCodec.VERSION)
        val back = TextCodec.decode(bytes)
        assertThat(back.font).isEqualTo("caveat")
        assertThat(back.text).isEqualTo("Dear diary")
        assertThat(back.fontSize).isEqualTo(18f)
        // A font id that is too long, cut short or not printable is refused.
        assertThrows(MalformedElementException::class.java) { TextCodec.decode(bytes.copyOf().also { it[15] = 41 }) }
        assertThrows(MalformedElementException::class.java) { TextCodec.decode(bytes.copyOf(18)) }
        assertThrows(MalformedElementException::class.java) { TextCodec.decode(bytes.copyOf().also { it[16] = 0x07 }) }
        assertThrows(IllegalArgumentException::class.java) { TextCodec.encode("x", 10f, 10f, 10f, "a".repeat(41)) }
    }

    @Test
    fun `a box's look and a width that follows its words come back as they went`() {
        val look = TextLook(bold = true, italic = false, underline = true, strike = true, align = TextAlign.CENTER)
        val back = TextCodec.decode(TextCodec.encode("Note", 60f, 20f, 16f, look = look, autoWidth = true))
        assertThat(back.look).isEqualTo(look)
        assertThat(back.autoWidth).isTrue()
        assertThat(back.font).isEqualTo(TextFonts.DEFAULT)
        // An alignment or a flag from a newer app is passed over: the words are still read.
        val later = TextCodec.encode("Note", 60f, 20f, 16f, look = look).also { it[13] = (it[13].toInt() or 0x80).toByte(); it[14] = 9 }
        val read = TextCodec.decode(later)
        assertThat(read.text).isEqualTo("Note")
        assertThat(read.look.align).isEqualTo(TextAlign.START)
    }

    @Test
    fun `every font offered has its own id and name, and is found by its name`() {
        assertThat(TextFonts.ALL.map { it.id }).containsNoDuplicates()
        assertThat(TextFonts.ALL.map { it.name }).containsNoDuplicates()
        assertThat(TextFonts.ALL.map { it.group }.toSet()).containsExactlyElementsIn(FontGroup.entries)
        assertThat(TextFonts.named("indie flower")?.id).isEqualTo("indie-flower")
        assertThat(TextFonts.named("EBGaramond")?.id).isEqualTo("eb-garamond")
        assertThat(TextFonts.known("a-font-from-later")).isEqualTo(TextFonts.DEFAULT)
    }

    @Test
    fun `the test vectors in the format spec hold`() {
        fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
        assertThat(hex(TextCodec.encode("Hi", 100f, 20f, 12f))).isEqualTo("0142c8000041a00000414000004869")
        assertThat(hex(TextCodec.encode("Hi", 100f, 20f, 12f, "lora"))).isEqualTo("0242c8000041a00000414000000000046c6f72614869")
        assertThat(hex(TextCodec.encode("Hi", 100f, 20f, 12f, look = TextLook(bold = true), autoWidth = true)))
            .isEqualTo("0242c8000041a0000041400000030000" + "4869")
        assertThat(hex(ImageCodec.encode("ab".repeat(32), 200f, 150f)))
            .isEqualTo("014348000043160000" + "6162".repeat(32))
        // The same picture with a dot at (10, 20) erased, 5 to either side.
        assertThat(hex(ImageCodec.encode("ab".repeat(32), 200f, 150f, listOf(Erasure(floatArrayOf(10f, 20f), 5f)))))
            .isEqualTo("024348000043160000" + "6162".repeat(32) + "00000001" + "40a00000" + "00000001" + "41200000" + "41a00000")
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

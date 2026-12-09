package app.bansho.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class StickerCodecTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun `encodes the documented golden vector`() {
        // version, width 120.0, height 90.5, then the name. See docs/spec/sticker-format.md.
        assertThat(StickerCodec.encode("paper/star", 120f, 90.5f)).isEqualTo(
            bytes(
                0x01,
                0x42, 0xF0, 0x00, 0x00,
                0x42, 0xB5, 0x00, 0x00,
                0x70, 0x61, 0x70, 0x65, 0x72, 0x2F, 0x73, 0x74, 0x61, 0x72,
            ),
        )
    }

    @Test
    fun `what is encoded is read back exactly`() {
        val decoded = StickerCodec.decode(StickerCodec.encode("cheeky-piggies/thumbs-up", 118.25f, 0.5f))
        assertThat(decoded.sticker).isEqualTo("cheeky-piggies/thumbs-up")
        assertThat(decoded.width).isEqualTo(118.25f)
        assertThat(decoded.height).isEqualTo(0.5f)
    }

    @Test
    fun `bytes that are not a sticker are refused`() {
        val good = StickerCodec.encode("paper/star", 120f, 90f)
        fun refused(bytes: ByteArray) = assertThrows(MalformedStickerException::class.java) { StickerCodec.decode(bytes) }
        refused(ByteArray(0))
        // Cut off before the name.
        refused(good.copyOf(9))
        // A version from the future.
        refused(good.copyOf().also { it[0] = 2 })
        // A box with no width, and one that is not a number.
        refused(StickerCodec.encode("paper/star", 1f, 1f).also { it[1] = 0; it[2] = 0 })
        refused(good.copyOf().also { it[1] = 0x7F; it[2] = 0xC0.toByte() })
        // A name that would climb out of the sticker folder.
        refused(good.copyOf(9) + "../../x".toByteArray())
        // Far too long to be a name.
        refused(good.copyOf(9) + ByteArray(200) { 'a'.code.toByte() })
    }

    @Test
    fun `a name is two plain words joined by a slash and nothing else`() {
        for (name in listOf("paper/star", "arrows/arrow-12", "cheeky-piggies/me-really", "a/b")) {
            assertThat(StickerElement.isValidKey(name)).isTrue()
        }
        val bad = listOf(
            "", "star", "paper/", "/star", "paper/star/x", "Paper/star", "paper/star.svg", "../star",
            "paper/../star", "paper//star", "paper/-star", "paper/star-", "paper/st--ar", "paper/sta r",
            "a".repeat(60) + "/" + "b".repeat(60),
        )
        for (name in bad) assertThat(StickerElement.isValidKey(name)).isFalse()
        assertThrows(IllegalArgumentException::class.java) { StickerCodec.encode("../x", 1f, 1f) }
    }

    @Test
    fun `a sticker covers its box wherever it has been moved and sized`() {
        val placed = StickerElement("s", "p", 1, "paper/star", 100f, 50f, Affine.translation(20f, 30f))
        assertThat(placed.bounds).isEqualTo(Bounds(20f, 30f, 120f, 80f))
        val doubled = placed.copy(transform = placed.transform.then(Affine.scale(2f, 2f, 20f, 30f)))
        assertThat(doubled.bounds).isEqualTo(Bounds(20f, 30f, 220f, 130f))
    }
}

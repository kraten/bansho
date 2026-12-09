package app.bansho.stickers

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import kotlin.math.ceil
import kotlin.math.min
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The stickers that ship with the app: every one of them is read and drawn
 * here, and each pack is captured as a sheet so a person can look it over.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class StickerShelfTest {
    private val shelf = StickerShelf(ApplicationProvider.getApplicationContext<Application>().assets)

    @Test
    fun theShelfHoldsThePacksInTheOrderTheyAreShown() {
        assertThat(shelf.packs.map { it.id to it.stickers.size }).containsExactly(
            "cheeky-piggies" to 15,
            "contorted" to 14,
            "paper" to 15,
            "arrows" to 185,
        ).inOrder()
        assertThat(shelf.packs.first().stickers.first().key).isEqualTo("cheeky-piggies/crybaby")
        assertThat(shelf.packs.last().stickers.map { it.name }.take(3)).containsExactly("Arrow 1", "Arrow 2", "Arrow 3").inOrder()
    }

    @Test
    fun eachPackHasTheCoverItsIndexNames() {
        assertThat(shelf.packs.map { it.id to it.cover?.key }).containsExactly(
            "cheeky-piggies" to "cheeky-piggies/swag",
            "contorted" to "contorted/cat",
            "paper" to "paper/medal",
            "arrows" to "arrows/arrow-28",
        ).inOrder()
        // Each cover is one of the pack's own stickers, and can be drawn.
        for (pack in shelf.packs) {
            assertThat(pack.stickers).contains(pack.cover)
            assertThat(shelf.art(pack.cover!!.key)).isNotNull()
        }
    }

    @Test
    fun everyStickerIsReadAndDrawsSomething() {
        for (pack in shelf.packs) {
            val columns = if (pack.stickers.size > 40) 16 else 5
            val cell = if (pack.stickers.size > 40) 72 else 200
            val rows = ceil(pack.stickers.size / columns.toFloat()).toInt()
            val sheet = Bitmap.createBitmap(columns * cell, rows * cell, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(sheet)
            canvas.drawColor(Color.WHITE)
            pack.stickers.forEachIndexed { index, sticker ->
                val art = shelf.art(sticker.key)
                assertThat(art).isNotNull()
                art!!
                assertThat(art.width).isGreaterThan(0f)
                assertThat(art.height).isGreaterThan(0f)

                // Drawn alone on nothing, it must leave a mark.
                val alone = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                Canvas(alone).drawPicture(art.picture, RectF(0f, 0f, 64f, 64f))
                val pixels = IntArray(64 * 64)
                alone.getPixels(pixels, 0, 64, 0, 0, 64, 64)
                assertThat(pixels.count { Color.alpha(it) > 0 }).isGreaterThan(20)

                val scale = min((cell - 12) / art.width, (cell - 12) / art.height)
                val left = (index % columns) * cell + (cell - art.width * scale) / 2f
                val top = (index / columns) * cell + (cell - art.height * scale) / 2f
                canvas.drawPicture(art.picture, RectF(left, top, left + art.width * scale, top + art.height * scale))
            }
            sheet.captureRoboImage("build/outputs/roborazzi/stickers-${pack.id}.png")
        }
    }

    @Test
    fun aStickerIsPlacedAtASizeThatSuitsHandwriting() {
        val pig = shelf.art("cheeky-piggies/ok")!!
        val (width, height) = shelf.placedSize("cheeky-piggies/ok", pig)
        assertThat(width).isWithin(1f).of(120f)
        assertThat(height).isWithin(1f).of(120f)
    }

    /** The colours a drawing leaves on a clear sheet, ignoring its soft edges. */
    private fun solidColours(art: StickerArt): Set<Int> {
        val sheet = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        Canvas(sheet).drawPicture(art.picture, RectF(0f, 0f, 96f, 96f))
        val pixels = IntArray(96 * 96)
        sheet.getPixels(pixels, 0, 96, 0, 0, 96, 96)
        return pixels.filter { Color.alpha(it) == 255 }.toSet()
    }

    @Test
    fun anArrowIsDrawnInTheColourAskedForAndAPictureNeverIs() {
        val red = 0xFFC2382E.toInt()
        assertThat(shelf.isTintable("arrows/arrow-1")).isTrue()
        assertThat(shelf.isTintable("cheeky-piggies/ok")).isFalse()
        assertThat(shelf.isTintable("nowhere/nothing")).isFalse()

        val asDrawn = shelf.art("arrows/arrow-1")!!
        val inRed = shelf.art("arrows/arrow-1", red)!!
        assertThat(inRed).isNotSameInstanceAs(asDrawn)
        assertThat(inRed.width).isEqualTo(asDrawn.width)
        assertThat(solidColours(asDrawn)).containsExactly(0xFFBFC0BF.toInt())
        assertThat(solidColours(inRed)).containsExactly(red)
        // Asked for again, it is the same drawing: read once and kept.
        assertThat(shelf.art("arrows/arrow-1", red)).isSameInstanceAs(inRed)
        assertThat(shelf.cached("arrows/arrow-1", red)).isSameInstanceAs(inRed)
        assertThat(shelf.cached("arrows/arrow-2", red)).isNull()

        // A pig has colours of its own. A tint stored for it changes nothing.
        val pig = shelf.art("cheeky-piggies/ok")!!
        assertThat(shelf.art("cheeky-piggies/ok", red)).isSameInstanceAs(pig)
        assertThat(solidColours(pig).size).isGreaterThan(3)
    }

    @Test
    fun aNameTheShelfDoesNotListIsNeverTurnedIntoAFile() {
        assertThat(shelf.art("cheeky-piggies/no-such-pig")).isNull()
        assertThat(shelf.art("../../index")).isNull()
        assertThat(shelf.art("")).isNull()
        assertThat(shelf.cached("paper/star")).isNull()
        assertThat(shelf.art("paper/star")).isSameInstanceAs(shelf.cached("paper/star"))
    }

    @Test
    fun aDrawingOutsideWhatTheReaderKnowsIsRefusedNotGuessedAt() {
        fun read(svg: String) = SvgArtReader.read(ByteArrayInputStream(svg.toByteArray()))
        assertThrows(UnreadableStickerException::class.java) { read("<html/>") }
        assertThrows(UnreadableStickerException::class.java) { read("""<svg viewBox="0 0 0 10"/>""") }
        assertThrows(UnreadableStickerException::class.java) {
            read("""<svg viewBox="0 0 10 10"><path d="M0 0H10V10Z" fill="papayawhip"/></svg>""")
        }
        val plain = read("""<svg viewBox="0 0 10 20"><rect width="10" height="20" fill="#f00"/></svg>""")
        assertThat(plain.width).isEqualTo(10f)
        assertThat(plain.height).isEqualTo(20f)
    }
}

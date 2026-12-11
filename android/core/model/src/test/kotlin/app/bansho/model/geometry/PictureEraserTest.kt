package app.bansho.model.geometry

import app.bansho.model.Affine
import app.bansho.model.Erasure
import app.bansho.model.ImageCodec
import app.bansho.model.ImageElement
import app.bansho.model.Ids
import app.bansho.model.MalformedElementException
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/** The eraser clears what it passes over on a picture, kept beside the picture, never in its file. */
class PictureEraserTest {
    private val hash = "a".repeat(64)
    private val picture = ImageElement(Ids.next(), "p", 2L, hash, 200f, 100f, Affine.translation(50f, 40f))

    @Test
    fun aRubAcrossAPictureIsKeptInItsOwnBox() {
        val erased = PictureEraser.erase(picture, listOf(Eraser.Sweep(60f, 60f, 90f, 60f, 5f), Eraser.Sweep(90f, 60f, 120f, 70f, 5f)))!!

        assertThat(erased.erased).containsExactly(Erasure(floatArrayOf(10f, 20f, 40f, 20f, 70f, 30f), 5f))
        assertThat(erased.blob).isEqualTo(hash)
    }

    @Test
    fun theNextFramesOfTheSameRubExtendIt() {
        val first = PictureEraser.erase(picture, listOf(Eraser.Sweep(60f, 60f, 90f, 60f, 5f)))!!
        val second = PictureEraser.erase(first, listOf(Eraser.Sweep(90f, 60f, 120f, 60f, 5f)))!!

        assertThat(second.erased).hasSize(1)
        assertThat(second.erased.single().pointCount).isEqualTo(3)
    }

    @Test
    fun aRunThatNeverReachesThePictureChangesNothing() {
        assertThat(PictureEraser.erase(picture, listOf(Eraser.Sweep(0f, 0f, 10f, 0f, 3f)))).isNull()
    }

    @Test
    fun aScaledPictureTakesTheEraserAtItsOwnScale() {
        val doubled = picture.copy(transform = Affine.scale(2f, 2f, 0f, 0f))
        val erased = PictureEraser.erase(doubled, listOf(Eraser.Sweep(40f, 40f, 60f, 40f, 6f)))!!

        assertThat(erased.erased.single().radius).isEqualTo(3f)
        assertThat(erased.erased.single().points.toList()).containsExactly(20f, 20f, 30f, 20f).inOrder()
    }

    @Test
    fun erasuresSurviveBeingStoredAndAPlainPictureStaysVersionOne() {
        val erased = PictureEraser.erase(picture, listOf(Eraser.Sweep(60f, 60f, 90f, 60f, 5f)))!!
        val bytes = ImageCodec.encode(erased.blob, erased.width, erased.height, erased.erased)
        val back = ImageCodec.decode(bytes)

        assertThat(bytes[0].toInt()).isEqualTo(2)
        assertThat(back.erased).isEqualTo(erased.erased)
        assertThat(ImageCodec.encode(hash, 200f, 100f)[0].toInt()).isEqualTo(1)
        assertThat(ImageCodec.decode(ImageCodec.encode(hash, 200f, 100f)).erased).isEmpty()
    }

    @Test
    fun damagedErasingIsRefused() {
        val bytes = ImageCodec.encode(hash, 200f, 100f, listOf(Erasure(floatArrayOf(1f, 2f), 3f)))
        assertThrows(MalformedElementException::class.java) { ImageCodec.decode(bytes.copyOf(bytes.size - 3)) }
    }
}

package app.bansho.ink

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import app.bansho.model.Affine
import app.bansho.model.FillStyle
import app.bansho.model.Ids
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.StrokeStyle
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class VectorItemTest {
    private val ink = 0xFF1C2120.toInt()

    private fun box(kind: VectorKind, style: VectorStyle = VectorStyle(ink)) =
        VectorElement(Ids.next(), "p", 0L, kind, style, seed = 42, width = 100f, height = 60f, transform = Affine.translation(20f, 30f))

    @Test
    fun stretchingAShapeChangesItsBoxNotItsOutline() {
        val shape = box(VectorKind.RECTANGLE)
        val stretched = VectorItem(shape).withTransform(shape.transform.then(Affine.scale(2f, 3f, 20f, 30f))).model
        assertThat(stretched.width).isWithin(1e-3f).of(200f)
        assertThat(stretched.height).isWithin(1e-3f).of(180f)
        assertThat(stretched.transform).isEqualTo(Affine.translation(20f, 30f))
        assertThat(stretched.style.strokeWidth).isEqualTo(shape.style.strokeWidth)
    }

    @Test
    fun stretchingALineMovesItsPointsAndItsHeadKeepsItsSize() {
        val line = VectorElement(
            Ids.next(), "p", 0L, VectorKind.LINE, VectorStyle(ink), seed = 1,
            points = floatArrayOf(0f, 0f, 50f, 10f), endHead = LineHead.ARROW,
        )
        val turned = Affine.scale(4f, 4f).then(Affine.rotation(0.5f)).then(Affine.translation(5f, 6f))
        val stretched = VectorItem(line).withTransform(turned).model
        assertThat(stretched.points.toList()).containsExactly(0f, 0f, 200f, 40f).inOrder()
        assertThat(kotlin.math.atan2(stretched.transform.b, stretched.transform.a)).isWithin(1e-4f).of(0.5f)
        assertThat(kotlin.math.hypot(stretched.transform.a, stretched.transform.b)).isWithin(1e-4f).of(1f)
    }

    @Test
    fun shapesDrawOnAnAndroidCanvas() {
        val bitmap = Bitmap.createBitmap(560, 200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val painter = VectorPainter()
        val items = listOf(
            box(VectorKind.RECTANGLE, VectorStyle(ink, roundEdges = true)),
            box(VectorKind.DIAMOND, VectorStyle(0xFF1971C2.toInt(), fillColor = 0xFFA5D8FF.toInt(), fillStyle = FillStyle.HACHURE)).copy(transform = Affine.translation(140f, 30f)),
            box(VectorKind.ELLIPSE, VectorStyle(ink, strokeStyle = StrokeStyle.DASHED, roughness = 2)).copy(transform = Affine.translation(260f, 30f)),
            VectorElement(
                Ids.next(), "p", 0L, VectorKind.LINE, VectorStyle(ink, strokeWidth = 2f), seed = 9,
                points = floatArrayOf(0f, 60f, 60f, 0f, 120f, 60f), lineType = LineType.CURVED, endHead = LineHead.ARROW,
                transform = Affine.translation(400f, 40f),
            ),
        ).map(::VectorItem)
        for (item in items) {
            canvas.save()
            item.matrix?.let { canvas.concat(it) }
            painter.draw(canvas, item)
            canvas.restore()
        }
        val out = File("build/outputs/roborazzi").apply { mkdirs() }
        File(out, "vector-items.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // Ink landed where the rectangle's left edge runs.
        val dark = (40..80).count { y -> Color.red(bitmap.getPixel(20, y)) < 120 || Color.red(bitmap.getPixel(21, y)) < 120 }
        assertThat(dark).isGreaterThan(10)
    }
}

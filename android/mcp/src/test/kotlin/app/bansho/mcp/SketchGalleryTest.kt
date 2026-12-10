package app.bansho.mcp

import app.bansho.model.Affine
import app.bansho.model.Element
import app.bansho.model.FillStyle
import app.bansho.model.Ids
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.OrderKey
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.StrokeStyle
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

/** Every shape at every roughness and style, drawn for a person to look at. */
class SketchGalleryTest {
    private val page = Page(Ids.next(), Ids.next(), OrderKey.FIRST, PageSize(760f, 620f), Paper(PaperTemplate.BLANK, PaperTone.WHITE), null)
    private val ink = 0xFF1E1E1E.toInt()
    private var z = 0L

    private fun box(kind: VectorKind, x: Float, y: Float, style: VectorStyle, w: Float = 90f, h: Float = 64f) =
        VectorElement(Ids.next(), page.id, z++, kind, style, seed = 1000 + z.toInt() * 7, width = w, height = h, transform = Affine.translation(x, y))

    private fun line(x: Float, y: Float, points: FloatArray, type: LineType, style: VectorStyle, start: LineHead = LineHead.NONE, end: LineHead = LineHead.ARROW) =
        VectorElement(Ids.next(), page.id, z++, VectorKind.LINE, style, seed = 77 + z.toInt(), points = points, lineType = type, startHead = start, endHead = end, transform = Affine.translation(x, y))

    @Test
    fun gallery() {
        val elements = ArrayList<Element>()
        for (roughness in 0..2) {
            val y = 20f + roughness * 100f
            val plain = VectorStyle(ink, roughness = roughness)
            elements += box(VectorKind.RECTANGLE, 20f, y, plain)
            elements += box(VectorKind.RECTANGLE, 130f, y, plain.copy(roundEdges = true))
            elements += box(VectorKind.DIAMOND, 240f, y, plain.copy(roundEdges = roughness == 1))
            elements += box(VectorKind.ELLIPSE, 350f, y, plain)
            elements += box(VectorKind.TRIANGLE, 460f, y, plain)
            elements += box(VectorKind.RECTANGLE, 570f, y, plain.copy(fillColor = 0xFFFFC9C9.toInt(), strokeColor = 0xFFE03131.toInt()))
            elements += box(VectorKind.ELLIPSE, 660f, y, plain.copy(fillColor = 0xFFA5D8FF.toInt(), fillStyle = FillStyle.HACHURE, strokeColor = 0xFF1971C2.toInt()), w = 80f)
        }
        val y = 330f
        elements += box(VectorKind.RECTANGLE, 20f, y, VectorStyle(ink, strokeStyle = StrokeStyle.DASHED, strokeWidth = 2f))
        elements += box(VectorKind.ELLIPSE, 130f, y, VectorStyle(ink, strokeStyle = StrokeStyle.DOTTED, strokeWidth = 2f))
        elements += box(VectorKind.DIAMOND, 240f, y, VectorStyle(0xFF2F9E44.toInt(), fillColor = 0xFFB2F2BB.toInt(), fillStyle = FillStyle.CROSS_HATCH, strokeWidth = 1f))
        elements += box(VectorKind.RECTANGLE, 350f, y, VectorStyle(ink, strokeWidth = 4f, roundEdges = true, roughness = 2))
        elements += box(VectorKind.RECTANGLE, 460f, y, VectorStyle(0xFFF08C00.toInt(), fillColor = 0xFFFFEC99.toInt(), opacity = 50, strokeWidth = 2f))

        val l = 450f
        elements += line(20f, l, floatArrayOf(0f, 60f, 160f, 0f), LineType.STRAIGHT, VectorStyle(ink, strokeWidth = 2f))
        elements += line(200f, l, floatArrayOf(0f, 60f, 80f, 0f, 160f, 60f), LineType.CURVED, VectorStyle(ink, strokeWidth = 2f))
        elements += line(380f, l, floatArrayOf(0f, 0f, 150f, 80f), LineType.ELBOW, VectorStyle(ink, strokeWidth = 2f), start = LineHead.DOT)
        elements += line(560f, l, floatArrayOf(0f, 70f, 170f, 70f), LineType.STRAIGHT, VectorStyle(ink, strokeWidth = 1f, strokeStyle = StrokeStyle.DASHED), start = LineHead.BAR, end = LineHead.TRIANGLE)
        // The same arrow, short and long: its head stays the same size.
        elements += line(20f, 560f, floatArrayOf(0f, 0f, 60f, 0f), LineType.STRAIGHT, VectorStyle(ink, strokeWidth = 2f))
        elements += line(120f, 560f, floatArrayOf(0f, 0f, 600f, 0f), LineType.STRAIGHT, VectorStyle(ink, strokeWidth = 2f, roughness = 0))

        val png = PageRenderer { null }.render(page, elements, 1.5f, rulers = false)
        val out = File("build/outputs/connector").apply { mkdirs() }
        File(out, "sketch-gallery.png").writeBytes(png)
        assertThat(png.size).isGreaterThan(1000)
    }
}

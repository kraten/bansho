package app.bansho.model

import app.bansho.model.folder.ElementRecord
import app.bansho.model.folder.FolderFormat
import app.bansho.model.geometry.Sketcher
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class VectorTest {
    private val page = Ids.next()

    private val box = VectorElement(
        id = Ids.next(),
        pageId = page,
        z = 4L,
        kind = VectorKind.DIAMOND,
        style = VectorStyle(
            strokeColor = 0xFF1E1E1E.toInt(),
            fillColor = 0xFFA5D8FF.toInt(),
            fillStyle = FillStyle.CROSS_HATCH,
            strokeWidth = 4f,
            strokeStyle = StrokeStyle.DASHED,
            roughness = 2,
            roundEdges = true,
            opacity = 60,
        ),
        seed = 123_456,
        width = 120f,
        height = 80f,
        transform = Affine.rotation(0.3f, 10f, 10f).then(Affine.translation(40f, 50f)),
    )

    private fun arrow(length: Float, type: LineType = LineType.STRAIGHT, points: FloatArray = floatArrayOf(0f, 0f, length, 0f)) =
        VectorElement(
            id = Ids.next(),
            pageId = page,
            z = 5L,
            kind = VectorKind.LINE,
            style = VectorStyle(strokeColor = 0xFF1E1E1E.toInt(), strokeWidth = 2f, roughness = 0),
            seed = 7,
            points = points,
            lineType = type,
            startHead = LineHead.DOT,
            endHead = LineHead.ARROW,
        )

    @Test
    fun theBytesHoldEverything() {
        val back = VectorCodec.decode(VectorCodec.encode(box), box.id, page, box.z, box.transform)
        assertThat(back).isEqualTo(box)
        val line = arrow(100f, LineType.CURVED, floatArrayOf(0f, 0f, 50f, -30f, 100f, 0f))
        assertThat(VectorCodec.decode(VectorCodec.encode(line), line.id, page, line.z, line.transform)).isEqualTo(line)
    }

    @Test
    fun badBytesAreRefused() {
        val bytes = VectorCodec.encode(box)
        assertThrows(MalformedElementException::class.java) {
            VectorCodec.decode(bytes.copyOf(10), box.id, page, 0L, Affine.IDENTITY)
        }
        assertThrows(MalformedElementException::class.java) {
            VectorCodec.decode(bytes.copyOf().also { it[0] = 9 }, box.id, page, 0L, Affine.IDENTITY)
        }
        // A line of one point is not a line.
        val one = VectorCodec.encode(arrow(10f)).let { it.copyOf(it.size - 8).also { b -> b[35] = 1 } }
        assertThrows(MalformedElementException::class.java) { VectorCodec.decode(one, box.id, page, 0L, Affine.IDENTITY) }
    }

    @Test
    fun theFolderFormatHoldsShapesInWords() {
        val line = arrow(100f, LineType.ELBOW)
        val records = listOf(ElementRecord(box.id, page, 3L, box), ElementRecord(line.id, page, 4L, line))
        val json = FolderFormat.encodePage(FolderFormat.PageFile(page, records))
        val text = json.toString(Charsets.UTF_8)
        assertThat(text).contains("\"type\": \"shape\"")
        assertThat(text).contains("\"fillStyle\": \"cross-hatch\"")
        assertThat(text).contains("\"lineType\": \"elbow\"")
        val back = FolderFormat.decodePage(json).elements.map { it.element }
        assertThat(back[0]).isEqualTo(box)
        assertThat(back[1]).isEqualTo(line)
    }

    @Test
    fun theSketchIsTheSameEveryTime() {
        val a = Sketcher.sketch(box).outline
        val b = Sketcher.sketch(box.copy()).outline
        assertThat(a.coords.copyOf(a.coordCount)).isEqualTo(b.coords.copyOf(b.coordCount))
        // Another seed, another hand.
        val c = Sketcher.sketch(box.copy(seed = 99)).outline
        assertThat(c.coords.copyOf(c.coordCount)).isNotEqualTo(a.coords.copyOf(a.coordCount))
    }

    @Test
    fun aRuledRectangleIsExact() {
        val ruled = VectorElement(Ids.next(), page, 0L, VectorKind.RECTANGLE, VectorStyle(0xFF000000.toInt(), roughness = 0), 1, width = 30f, height = 20f)
        val points = Sketcher.flatten(Sketcher.sketch(ruled).outline)
        assertThat(points).containsExactly(0f to 0f, 30f to 0f, 30f to 20f, 0f to 20f).inOrder()
    }

    @Test
    fun anArrowheadIsTheSameSizeHoweverLongTheArrow() {
        fun headSpan(element: VectorElement): Float {
            val head = Sketcher.flatten(Sketcher.sketch(element).heads!!)
            return head.maxOf { it.first } - head.minOf { it.first }
        }
        val short = headSpan(arrow(80f))
        val long = headSpan(arrow(800f))
        assertThat(short).isWithin(0.01f).of(long)
        assertThat(short).isWithin(1f).of(VectorElement.headLength(2f) * kotlin.math.cos(Math.toRadians(25.0)).toFloat())
    }

    @Test
    fun anElbowGoesAcrossThenDownThenAcross() {
        val elbow = arrow(0f, LineType.ELBOW, floatArrayOf(0f, 0f, 100f, 60f))
        assertThat(Sketcher.route(elbow)).containsExactly(0f to 0f, 50f to 0f, 50f to 60f, 100f to 60f).inOrder()
        // Its middle point says where it turns.
        val moved = elbow.copy(points = floatArrayOf(0f, 0f, 20f, 999f, 100f, 60f))
        assertThat(Sketcher.route(moved)).containsExactly(0f to 0f, 20f to 0f, 20f to 60f, 100f to 60f).inOrder()
    }

    @Test
    fun theEraserFindsTheOutlineAndAFilledInside() {
        val ruled = VectorElement(
            Ids.next(), page, 0L, VectorKind.RECTANGLE, VectorStyle(0xFF000000.toInt(), roughness = 0), 1,
            width = 100f, height = 60f, transform = Affine.translation(200f, 100f),
        )
        assertThat(Sketcher.touches(ruled, 190f, 130f, 205f, 130f, 2f)).isTrue()
        // Hollow, its middle is paper: the eraser passes.
        assertThat(Sketcher.touches(ruled, 240f, 125f, 260f, 135f, 2f)).isFalse()
        val filled = ruled.copy(style = ruled.style.copy(fillColor = 0xFFFFEC99.toInt()))
        assertThat(Sketcher.touches(filled, 240f, 125f, 260f, 135f, 2f)).isTrue()
    }

    @Test
    fun pullingAStraightArrowByItsMiddleBendsItIntoACurve() {
        val straight = arrow(100f)
        val bent = app.bansho.model.geometry.LineEdits.moveHandle(straight, app.bansho.model.geometry.LineEdits.MIDDLE, 50f, -40f)
        assertThat(bent.lineType).isEqualTo(LineType.CURVED)
        assertThat(bent.points.toList()).containsExactly(0f, 0f, 50f, -40f, 100f, 0f).inOrder()
        // The curve runs through the point it was pulled to, and turns smoothly there: no corner.
        val path = Sketcher.hitOutline(bent).single()
        val top = path.minBy { it.second }
        assertThat(top.second).isWithin(0.5f).of(-40f)
        val i = path.indexOf(top)
        val before = kotlin.math.atan2(top.second - path[i - 1].second, top.first - path[i - 1].first)
        val after = kotlin.math.atan2(path[i + 1].second - top.second, path[i + 1].first - top.first)
        // Between neighbouring samples a curve turns a little; the corner this used to make turned 77 degrees.
        assertThat(kotlin.math.abs(after - before)).isLessThan(0.5f)
        // Pulled again, the same middle point moves; the line stays curved.
        val again = app.bansho.model.geometry.LineEdits.moveHandle(bent, app.bansho.model.geometry.LineEdits.MIDDLE, 60f, 30f)
        assertThat(again.points.toList()).containsExactly(0f, 0f, 60f, 30f, 100f, 0f).inOrder()
        assertThat(again.lineType).isEqualTo(LineType.CURVED)
    }

    @Test
    fun anElbowKeepsItsRightAnglesAndTheEndsGoWherePut() {
        val elbow = arrow(0f, LineType.ELBOW, floatArrayOf(0f, 0f, 100f, 60f))
        val moved = app.bansho.model.geometry.LineEdits.moveHandle(elbow, app.bansho.model.geometry.LineEdits.MIDDLE, 30f, 30f)
        assertThat(moved.lineType).isEqualTo(LineType.ELBOW)
        assertThat(Sketcher.route(moved)).containsExactly(0f to 0f, 30f to 0f, 30f to 60f, 100f to 60f).inOrder()
        val stretched = app.bansho.model.geometry.LineEdits.moveHandle(moved, app.bansho.model.geometry.LineEdits.END, 200f, 90f)
        assertThat(stretched.points.toList().takeLast(2)).containsExactly(200f, 90f).inOrder()
    }
}

package app.bansho.model.layout

import app.bansho.model.Affine
import app.bansho.model.Bounds
import app.bansho.model.PageSize
import app.bansho.model.PaperTemplate
import app.bansho.model.Ruling
import com.google.common.truth.Truth.assertThat
import kotlin.math.PI
import kotlin.math.abs
import org.junit.Test

class LayoutAndPaperTest {

    private val a4 = PageSize.A4
    private val layout = PageLayout(listOf(a4, a4, PageSize(400f, 300f)), gap = 10f)

    @Test
    fun `pages stack with gaps and centre on the axis`() {
        assertThat(layout.top(0)).isEqualTo(0f)
        assertThat(layout.top(1)).isEqualTo(852f)
        assertThat(layout.top(2)).isEqualTo(1704f)
        assertThat(layout.totalHeight).isEqualTo(2004f)
        assertThat(layout.maxWidth).isEqualTo(595f)
        assertThat(layout.left(0)).isEqualTo(-297.5f)
        assertThat(layout.left(2)).isEqualTo(-200f)
        assertThat(layout.bounds).isEqualTo(Bounds(-297.5f, 0f, 297.5f, 2004f))
    }

    @Test
    fun `page lookup ignores gaps and the space beside a narrow page`() {
        assertThat(layout.pageAt(0f, 100f)).isEqualTo(0)
        assertThat(layout.pageAt(0f, 846f)).isEqualTo(-1)
        assertThat(layout.pageAt(0f, 900f)).isEqualTo(1)
        assertThat(layout.pageAt(0f, 1800f)).isEqualTo(2)
        assertThat(layout.pageAt(250f, 1800f)).isEqualTo(-1)
        assertThat(layout.pageAt(0f, -5f)).isEqualTo(-1)
        assertThat(layout.pageAt(0f, 5000f)).isEqualTo(-1)
    }

    @Test
    fun `nearest page resolves a point in a gap to the closer page`() {
        assertThat(layout.nearestPage(844f)).isEqualTo(0)
        assertThat(layout.nearestPage(850f)).isEqualTo(1)
        assertThat(layout.nearestPage(-100f)).isEqualTo(0)
        assertThat(layout.nearestPage(9000f)).isEqualTo(2)
    }

    @Test
    fun `visible pages covers exactly what overlaps the span`() {
        assertThat(layout.visiblePages(0f, 500f)).isEqualTo(0..0)
        assertThat(layout.visiblePages(800f, 900f)).isEqualTo(0..1)
        assertThat(layout.visiblePages(843f, 851f)).isEqualTo(IntRange.EMPTY)
        assertThat(layout.visiblePages(848f, 3000f)).isEqualTo(1..2)
        assertThat(layout.visiblePages(-50f, 5000f)).isEqualTo(0..2)
        assertThat(layout.visiblePages(2500f, 2600f)).isEqualTo(IntRange.EMPTY)
    }

    @Test
    fun `an empty layout is safe to query`() {
        val empty = PageLayout(emptyList())

        assertThat(empty.pageCount).isEqualTo(0)
        assertThat(empty.pageAt(0f, 0f)).isEqualTo(-1)
        assertThat(empty.visiblePages(0f, 100f)).isEqualTo(IntRange.EMPTY)
        assertThat(empty.bounds.isEmpty).isTrue()
    }

    @Test
    fun `camera maps between document and view both ways`() {
        val camera = Camera(scale = 2f, offsetX = 100f, offsetY = -40f)

        assertThat(camera.toViewX(50f)).isEqualTo(200f)
        assertThat(camera.toViewY(50f)).isEqualTo(60f)
        assertThat(camera.toDocX(200f)).isEqualTo(50f)
        assertThat(camera.toDocY(60f)).isEqualTo(50f)
    }

    @Test
    fun `zoom keeps the document point under the focus fixed`() {
        val camera = Camera(scale = 1.5f, offsetX = 30f, offsetY = -200f)
        val docX = camera.toDocX(640f)
        val docY = camera.toDocY(400f)

        val zoomed = camera.zoomedTo(4f, 640f, 400f)

        assertThat(zoomed.scale).isEqualTo(4f)
        assertThat(zoomed.toViewX(docX)).isWithin(0.01f).of(640f)
        assertThat(zoomed.toViewY(docY)).isWithin(0.01f).of(400f)
    }

    @Test
    fun `content narrower than the view is centred and pinned to the top inset`() {
        val content = Bounds(-100f, 0f, 100f, 300f)

        val clamped = Camera(1f, 999f, 999f).clamped(content, 1000f, 800f, insetTop = 60f)

        assertThat(clamped.offsetX).isEqualTo(500f)
        assertThat(clamped.offsetY).isEqualTo(60f)
    }

    @Test
    fun `content larger than the view stops at its edges`() {
        val content = Bounds(-300f, 0f, 300f, 2000f)

        // Scale 2: content is 1200 by 4000 on a 1000 by 800 view.
        val pulledPastTopLeft = Camera(2f, 5000f, 5000f)
            .clamped(content, 1000f, 800f, insetTop = 60f, insetBottom = 20f, insetSide = 10f)
        val pulledPastBottomRight = Camera(2f, -9000f, -9000f)
            .clamped(content, 1000f, 800f, insetTop = 60f, insetBottom = 20f, insetSide = 10f)

        assertThat(pulledPastTopLeft.toViewX(-300f)).isEqualTo(10f)
        assertThat(pulledPastTopLeft.toViewY(0f)).isEqualTo(60f)
        assertThat(pulledPastBottomRight.toViewX(300f)).isEqualTo(990f)
        assertThat(pulledPastBottomRight.toViewY(2000f)).isEqualTo(780f)
    }

    @Test
    fun `fit width scale fills the space between the side insets`() {
        assertThat(Camera.fitWidthScale(595f, 1210f, insetSide = 10f)).isEqualTo(2f)
        assertThat(Camera.fitWidthScale(0f, 1000f)).isEqualTo(1f)
    }

    @Test
    fun `ruled paper spaces its lines evenly inside the margins`() {
        val ruling = Ruling.of(PaperTemplate.RULED, a4)

        val count = ruling.lines.size / 4
        assertThat(count).isEqualTo(31)
        assertThat(ruling.lines[1]).isEqualTo(Ruling.RULED_TOP_MARGIN)
        assertThat(ruling.lines[5] - ruling.lines[1]).isEqualTo(Ruling.RULE_SPACING)
        assertThat(ruling.lines[(count - 1) * 4 + 1]).isAtMost(a4.height - Ruling.RULED_BOTTOM_MARGIN)
        assertThat(ruling.lines[0]).isEqualTo(0f)
        assertThat(ruling.lines[2]).isEqualTo(a4.width)
    }

    @Test
    fun `grid and dots are centred so both margins match`() {
        val grid = Ruling.of(PaperTemplate.GRID, a4)
        val dots = Ruling.of(PaperTemplate.DOTS, a4)

        val firstX = grid.lines[0]
        val columns = (0 until grid.lines.size / 4).count { grid.lines[it * 4] == grid.lines[it * 4 + 2] }
        val lastX = firstX + (columns - 1) * Ruling.GRID_SPACING
        assertThat(a4.width - lastX).isWithin(0.01f).of(firstX)
        assertThat(dots.dotSpacing).isEqualTo(Ruling.GRID_SPACING)
        assertThat(dots.dotOriginX).isWithin(0.001f).of(firstX)
        assertThat(dots.lines).isEmpty()
    }

    @Test
    fun `cornell paper has a title band, a cue column and a summary, and its strong lines meet`() {
        for (size in listOf(a4, a4.rotated(), PageSize.LETTER)) {
            val ruling = Ruling.of(PaperTemplate.CORNELL, size)
            val strong = ruling.accentLines
            assertThat(strong.size).isEqualTo(12)
            // The head line, across the whole page.
            val head = Ruling.CORNELL_HEAD_HEIGHT
            assertThat(strong.copyOfRange(0, 4).toList()).containsExactly(0f, head, size.width, head).inOrder()
            // The summary line, across the whole page.
            val summaryY = size.height - Ruling.CORNELL_SUMMARY_HEIGHT
            assertThat(strong.copyOfRange(8, 12).toList()).containsExactly(0f, summaryY, size.width, summaryY).inOrder()
            // The column line runs from the one to the other and no further.
            val cueX = size.width * Ruling.CORNELL_CUE_FRACTION
            assertThat(strong.copyOfRange(4, 8).toList()).containsExactly(cueX, head, cueX, summaryY).inOrder()
            // Both parts are ruled, and no rule ever sits within half a line of a strong one.
            val rules = (0 until ruling.lines.size / 4).map { ruling.lines[it * 4 + 1] }
            assertThat(rules.count { it in head..summaryY }).isGreaterThan(10)
            assertThat(rules.count { it > summaryY }).isAtLeast(3)
            for (y in rules) {
                assertThat(abs(y - head)).isAtLeast(Ruling.RULE_SPACING / 2f)
                assertThat(abs(y - summaryY)).isAtLeast(Ruling.RULE_SPACING / 2f)
                assertThat(y).isLessThan(size.height)
            }
        }
    }

    @Test
    fun `across, pages stand side by side from the left, each centred on the tallest`() {
        val layout = PageLayout(listOf(a4, a4.rotated(), a4), gap = 10f, horizontal = true)
        assertThat(layout.left(0)).isEqualTo(0f)
        assertThat(layout.left(1)).isEqualTo(a4.width + 10f)
        assertThat(layout.left(2)).isEqualTo(a4.width + 10f + a4.height + 10f)
        assertThat(layout.totalWidth).isEqualTo(a4.width * 2f + a4.height + 20f)
        assertThat(layout.totalHeight).isEqualTo(a4.height)
        // The page on its side is shorter: it stands in the middle of the row's height.
        assertThat(layout.top(0)).isEqualTo(0f)
        assertThat(layout.top(1)).isEqualTo((a4.height - a4.width) / 2f)
        // A point is found by where it is across, and a gap between pages holds no page.
        assertThat(layout.pageAt(a4.width + 20f, a4.height / 2f)).isEqualTo(1)
        assertThat(layout.pageAt(a4.width + 5f, a4.height / 2f)).isEqualTo(-1)
        assertThat(layout.nearestPageAt(a4.width + 6f, 0f)).isEqualTo(1)
        assertThat(layout.visiblePages(a4.width - 5f, a4.width + 40f)).isEqualTo(0..1)
        assertThat(layout.bounds.right).isEqualTo(layout.totalWidth)
    }

    @Test
    fun `a swipe across turns the page when pulled far enough or flicked, and never past either end`() {
        fun turn(page: Int, over: Float, velocity: Float = 0f) =
            turnAfterSwipe(page, pageCount = 3, over = over, far = 200f, slop = 10f, velocity = velocity, flick = 1000f)
        // Pulled far enough, either way.
        assertThat(turn(1, over = -250f)).isEqualTo(2)
        assertThat(turn(1, over = 250f)).isEqualTo(0)
        // Not far enough, and slowly: it stays.
        assertThat(turn(1, over = -120f, velocity = -300f)).isEqualTo(1)
        // Not far, but flicked the same way: it turns.
        assertThat(turn(1, over = -40f, velocity = -1500f)).isEqualTo(2)
        // Flicked back against the pull: it stays.
        assertThat(turn(1, over = -40f, velocity = 1500f)).isEqualTo(1)
        // A shaky finger turns nothing, however fast.
        assertThat(turn(1, over = -5f, velocity = -3000f)).isEqualTo(1)
        // There is nothing before the first page or after the last.
        assertThat(turn(0, over = 400f)).isEqualTo(0)
        assertThat(turn(2, over = -400f)).isEqualTo(2)
    }

    @Test
    fun `blank paper has no ruling`() {
        assertThat(Ruling.of(PaperTemplate.BLANK, a4).isBlank).isTrue()
        assertThat(Ruling.of(PaperTemplate.RULED, a4).isBlank).isFalse()
    }

    @Test
    fun `affine composition applies the first transform first`() {
        val moveThenScale = Affine.translation(10f, 0f).then(Affine.scale(2f, 2f))

        assertThat(moveThenScale.mapX(1f, 1f)).isEqualTo(22f)
        assertThat(moveThenScale.mapY(1f, 1f)).isEqualTo(2f)
    }

    @Test
    fun `affine inverse undoes the transform`() {
        val transform = Affine.rotation((PI / 5).toFloat(), 30f, 40f)
            .then(Affine.scale(1.7f, 0.6f, 5f, 5f))
            .then(Affine.translation(-12f, 8f))
        val inverse = transform.inverse()!!

        val x = transform.mapX(17f, -3f)
        val y = transform.mapY(17f, -3f)

        assertThat(inverse.mapX(x, y)).isWithin(0.001f).of(17f)
        assertThat(inverse.mapY(x, y)).isWithin(0.001f).of(-3f)
    }

    @Test
    fun `scale and rotation hold their pivot still`() {
        val scale = Affine.scale(3f, 3f, 20f, 30f)
        val rotation = Affine.rotation(1.1f, 20f, 30f)

        assertThat(scale.mapX(20f, 30f)).isWithin(0.001f).of(20f)
        assertThat(scale.mapY(20f, 30f)).isWithin(0.001f).of(30f)
        assertThat(rotation.mapX(20f, 30f)).isWithin(0.001f).of(20f)
        assertThat(rotation.mapY(20f, 30f)).isWithin(0.001f).of(30f)
        assertThat(scale.scaleFactor).isWithin(0.001f).of(3f)
    }

    @Test
    fun `a collapsed transform has no inverse`() {
        assertThat(Affine.scale(0f, 1f).inverse()).isNull()
    }

    @Test
    fun `bounds transform takes the box around the moved corners`() {
        val quarterTurn = Affine.rotation((PI / 2).toFloat())

        val turned = Bounds(0f, 0f, 10f, 4f).transformed(quarterTurn)

        assertThat(turned.left).isWithin(0.001f).of(-4f)
        assertThat(turned.right).isWithin(0.001f).of(0f)
        assertThat(turned.top).isWithin(0.001f).of(0f)
        assertThat(turned.bottom).isWithin(0.001f).of(10f)
    }

    @Test
    fun `empty bounds is the identity for union and never intersects`() {
        val box = Bounds(1f, 2f, 3f, 4f)

        assertThat(Bounds.EMPTY.union(box)).isEqualTo(box)
        assertThat(box.union(Bounds.EMPTY)).isEqualTo(box)
        assertThat(Bounds.EMPTY.intersects(box)).isFalse()
        assertThat(Bounds.EMPTY.inflate(5f).isEmpty).isTrue()
    }
}

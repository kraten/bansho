package app.bansho.editor

import app.bansho.model.FillStyle
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.StrokeStyle
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StyleEditsTest {
    private val ink = 0xFF1C2120.toInt()
    private val box = VectorElement("b", "p", 1L, VectorKind.RECTANGLE, VectorStyle(ink), seed = 3, width = 80f, height = 40f)
    private val arrow = VectorElement(
        "a", "p", 2L, VectorKind.LINE, VectorStyle(ink), seed = 4,
        points = floatArrayOf(0f, 0f, 100f, 0f), endHead = LineHead.ARROW,
    )

    @Test
    fun aShapeChangesItsKindInTheSameBox() {
        val ellipse = box.restyled(StyleEdit.Kind(VectorKind.ELLIPSE))
        assertThat(ellipse.kind).isEqualTo(VectorKind.ELLIPSE)
        assertThat(ellipse.width to ellipse.height).isEqualTo(80f to 40f)
        // A shape cannot become a line, nor a line a shape.
        assertThat(arrow.restyled(StyleEdit.Kind(VectorKind.RECTANGLE))).isEqualTo(arrow)
    }

    @Test
    fun aStraightArrowTurnedCurvedBowsAndTurnedBackRunsStraight() {
        val curved = arrow.restyled(StyleEdit.Type(LineType.CURVED))
        assertThat(curved.lineType).isEqualTo(LineType.CURVED)
        assertThat(curved.pointCount).isEqualTo(3)
        // Bowed to the left of the way it runs: up the page, for an arrow running right.
        assertThat(curved.points[3]).isLessThan(0f)
        val straight = curved.restyled(StyleEdit.Type(LineType.STRAIGHT))
        assertThat(straight.points.toList()).containsExactly(0f, 0f, 100f, 0f).inOrder()
        val elbow = curved.restyled(StyleEdit.Type(LineType.ELBOW))
        assertThat(elbow.lineType).isEqualTo(LineType.ELBOW)
        assertThat(elbow.pointCount).isEqualTo(2)
    }

    @Test
    fun eachChangeGoesOnlyWhereItApplies() {
        assertThat(arrow.restyled(StyleEdit.Background(0xFFFFC9C9.toInt()))).isEqualTo(arrow)
        assertThat(box.restyled(StyleEdit.EndHead(LineHead.DOT))).isEqualTo(box)
        assertThat(box.copy(kind = VectorKind.ELLIPSE).restyled(StyleEdit.Edges(true)).style.roundEdges).isFalse()
        val styled = box
            .restyled(StyleEdit.Background(0xFFA5D8FF.toInt()))
            .restyled(StyleEdit.Fill(FillStyle.HACHURE))
            .restyled(StyleEdit.Line(StrokeStyle.DOTTED))
            .restyled(StyleEdit.Sloppiness(2))
            .restyled(StyleEdit.Width(4f))
            .restyled(StyleEdit.Opacity(40))
            .restyled(StyleEdit.Stroke(0xFFC2382E.toInt()))
        assertThat(styled.style).isEqualTo(
            VectorStyle(0xFFC2382E.toInt(), 0xFFA5D8FF.toInt(), FillStyle.HACHURE, 4f, StrokeStyle.DOTTED, 2, false, 40),
        )
        assertThat(arrow.restyled(StyleEdit.StartHead(LineHead.BAR)).startHead).isEqualTo(LineHead.BAR)
    }
}

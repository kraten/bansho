package app.bansho.ui.editor.tray

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The shapes in the tray's slot rise when picked, but never up to the tray's edge. */
class ShapeStandTest {
    @Test
    fun raisedShapesStayClearOfTheTraysTopEdge() {
        // The slot is the tray's height, 64, and the shapes are placed from its middle.
        val edge = -32f
        val clearance = 6f
        assertThat(ShapeStand.squareTop(1f)).isAtLeast(edge + clearance)
        assertThat(ShapeStand.circleTop(1f)).isAtLeast(edge + clearance)
        assertThat(ShapeStand.triangleTop(1f)).isAtLeast(edge + clearance)
        // Each still visibly rises when picked.
        assertThat(ShapeStand.squareTop(0f) - ShapeStand.squareTop(1f)).isAtLeast(8f)
        // Where the square is named for a screen reader, a tap picks it, even with the circle raised in front.
        assertThat(ShapeStand.shapeAt(0f, -9f, floatArrayOf(0f, 0f, 0f), -1)).isEqualTo(SHAPE_SQUARE)
        assertThat(ShapeStand.shapeAt(0f, -9f, floatArrayOf(0f, 1f, 0f), SHAPE_CIRCLE)).isEqualTo(SHAPE_SQUARE)
        assertThat(ShapeStand.shapeAt(0f, -9f, floatArrayOf(0f, 0f, 1f), SHAPE_TRIANGLE)).isEqualTo(SHAPE_SQUARE)
    }
}

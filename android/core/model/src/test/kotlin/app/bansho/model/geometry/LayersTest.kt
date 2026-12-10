package app.bansho.model.geometry

import app.bansho.model.Affine
import app.bansho.model.Element
import app.bansho.model.StickerElement
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LayersTest {
    /** A square at ([x], [y]), 10 across, stacked at [z]. */
    private fun at(id: String, z: Long, x: Float, y: Float = 0f): Element =
        StickerElement(id, "p", z, "faces/one", 10f, 10f, Affine.translation(x, y))

    private fun order(elements: List<Element>, changes: Map<String, Long>): List<String> =
        elements.sortedWith(compareBy({ changes[it.id] ?: it.z }, { it.id })).map { it.id }

    // a, b and c overlap one another; far is somewhere else on the page.
    private val page = listOf(at("a", 1000, 0f), at("far", 2000, 500f), at("b", 3000, 4f), at("c", 4000, 8f))

    @Test
    fun toFrontAndToBackGoAllTheWay() {
        val front = Layers.arrange(page, setOf("a"), Arrange.TO_FRONT)
        assertThat(order(page, front)).containsExactly("far", "b", "c", "a").inOrder()
        assertThat(front.keys).containsExactly("a")
        val back = Layers.arrange(page, setOf("c"), Arrange.TO_BACK)
        assertThat(order(page, back)).containsExactly("c", "a", "far", "b").inOrder()
    }

    @Test
    fun forwardStepsPastTheNextThingItOverlapsNotPastSomethingElsewhere() {
        val forward = Layers.arrange(page, setOf("a"), Arrange.FORWARD)
        // Past b, which it overlaps; far, in between in the stack, is not a step anyone could see.
        assertThat(order(page, forward)).containsExactly("far", "b", "a", "c").inOrder()
        assertThat(forward.keys).containsExactly("a")
        val backward = Layers.arrange(page, setOf("c"), Arrange.BACKWARD)
        assertThat(order(page, backward)).containsExactly("a", "far", "c", "b").inOrder()
    }

    @Test
    fun nothingMovesWhenItIsAlreadyThere() {
        assertThat(Layers.arrange(page, setOf("c"), Arrange.TO_FRONT)).isEmpty()
        assertThat(Layers.arrange(page, setOf("c"), Arrange.FORWARD)).isEmpty()
        assertThat(Layers.arrange(page, setOf("a"), Arrange.TO_BACK)).isEmpty()
        assertThat(Layers.arrange(page, page.map { it.id }.toSet(), Arrange.TO_FRONT)).isEmpty()
    }

    @Test
    fun aSelectionMovesAsOneBlockKeepingItsOrder() {
        val front = Layers.arrange(page, setOf("a", "b"), Arrange.TO_FRONT)
        assertThat(order(page, front)).containsExactly("far", "c", "a", "b").inOrder()
    }

    @Test
    fun withNoRoomBetweenNeighboursThePageIsNumberedAfresh() {
        // Two pieces of one erased stroke share a value; going between them needs new numbers.
        val tied = listOf(at("p1", 5000, 0f), at("p2", 5000, 2f), at("x", 9000, 4f))
        val changes = Layers.arrange(tied, setOf("x"), Arrange.BACKWARD)
        assertThat(order(tied, changes)).containsExactly("p1", "x", "p2").inOrder()
        assertThat(changes.values.toSet()).hasSize(changes.size)
    }
}

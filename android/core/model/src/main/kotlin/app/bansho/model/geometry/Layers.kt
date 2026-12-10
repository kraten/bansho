package app.bansho.model.geometry

import app.bansho.model.Bounds
import app.bansho.model.Element

/** Where a selection goes in the stack of what is on a page. */
enum class Arrange {
    /** Above everything. */
    TO_FRONT,

    /** Above the next thing above it that it overlaps. */
    FORWARD,

    /** Below the next thing below it that it overlaps. */
    BACKWARD,

    /** Below everything. */
    TO_BACK,
}

/**
 * Stacking on a page. Everything on a page has a stacking value, [Element.z],
 * and is drawn from the lowest up; ties go by id. Moving things in the stack
 * changes their values, and as few others as it can.
 */
object Layers {
    /** The gap left between stacking values that are made afresh: a millisecond's worth, as new ink gets. */
    const val STEP = 1L shl 16

    /**
     * The new stacking values after [selected] is moved by [action].
     *
     * The selection moves as one block, keeping its own order. Forward and
     * backward step past the nearest thing that overlaps it, not past
     * whatever happens to be next in the stack, so on a page of many strokes
     * the step is always one that can be seen. With nothing overlapping in that
     * direction, it goes all the way.
     *
     * @param elements everything on the page, lowest first.
     * @return the new value of each element whose value changes; empty when nothing moves.
     */
    fun arrange(elements: List<Element>, selected: Set<String>, action: Arrange): Map<String, Long> {
        val chosen = elements.filter { it.id in selected }
        if (chosen.isEmpty() || chosen.size == elements.size) return emptyMap()
        val rest = elements.filter { it.id !in selected }
        var area = Bounds.EMPTY
        for (element in chosen) area = area.union(element.bounds)

        // Where the block goes: before rest[at].
        val at = when (action) {
            Arrange.TO_FRONT -> rest.size
            Arrange.TO_BACK -> 0
            Arrange.FORWARD -> {
                val top = elements.indexOfLast { it.id in selected }
                val over = elements.subList(top + 1, elements.size).firstOrNull { it.bounds.intersects(area) }
                if (over == null) rest.size else rest.indexOf(over) + 1
            }
            Arrange.BACKWARD -> {
                val bottom = elements.indexOfFirst { it.id in selected }
                val under = elements.subList(0, bottom).lastOrNull { it.bounds.intersects(area) }
                if (under == null) 0 else rest.indexOf(under)
            }
        }
        val order = rest.subList(0, at) + chosen + rest.subList(at, rest.size)
        if (order.indices.all { order[it].id == elements[it].id }) return emptyMap()

        val k = chosen.size
        val below = rest.getOrNull(at - 1)?.z
        val above = rest.getOrNull(at)?.z
        val fresh: List<Long>? = when {
            below == null && above == null -> null
            above == null -> List(k) { below!! + STEP * (it + 1) }
            below == null -> List(k) { above - STEP * (k - it) }
            // Room between the two neighbours: spread the block evenly in it.
            above - below > k -> {
                val gap = (above - below) / (k + 1)
                List(k) { below + gap * (it + 1) }
            }
            else -> null
        }
        if (fresh != null) return chosen.indices.associate { chosen[it].id to fresh[it] }

        // No room (neighbours that share a value, as the pieces of an erased stroke do): number the page afresh.
        val base = elements.minOf { it.z }
        val out = HashMap<String, Long>()
        order.forEachIndexed { index, element ->
            val z = base + STEP * index
            if (z != element.z) out[element.id] = z
        }
        return out
    }
}

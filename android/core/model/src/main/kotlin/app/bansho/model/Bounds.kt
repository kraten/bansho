package app.bansho.model

import kotlin.math.max
import kotlin.math.min

/** An axis-aligned rectangle in page units. */
data class Bounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    /** True when the rectangle encloses no area and no point. */
    val isEmpty: Boolean get() = left > right || top > bottom

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    fun intersects(other: Bounds): Boolean =
        !isEmpty && !other.isEmpty &&
            left <= other.right && other.left <= right &&
            top <= other.bottom && other.top <= bottom

    fun union(other: Bounds): Bounds = when {
        isEmpty -> other
        other.isEmpty -> this
        else -> Bounds(
            min(left, other.left),
            min(top, other.top),
            max(right, other.right),
            max(bottom, other.bottom),
        )
    }

    /** Grows every edge outward by [amount] (a negative amount shrinks). */
    fun inflate(amount: Float): Bounds =
        if (isEmpty) this else Bounds(left - amount, top - amount, right + amount, bottom + amount)

    /** The bounding box of this rectangle after [transform] is applied. */
    fun transformed(transform: Affine): Bounds {
        if (isEmpty || transform.isIdentity) return this
        val x0 = transform.mapX(left, top)
        val y0 = transform.mapY(left, top)
        val x1 = transform.mapX(right, top)
        val y1 = transform.mapY(right, top)
        val x2 = transform.mapX(right, bottom)
        val y2 = transform.mapY(right, bottom)
        val x3 = transform.mapX(left, bottom)
        val y3 = transform.mapY(left, bottom)
        return Bounds(
            min(min(x0, x1), min(x2, x3)),
            min(min(y0, y1), min(y2, y3)),
            max(max(x0, x1), max(x2, x3)),
            max(max(y0, y1), max(y2, y3)),
        )
    }

    companion object {
        /** The identity for [union]: contains nothing. */
        val EMPTY = Bounds(
            Float.POSITIVE_INFINITY,
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
        )
    }
}

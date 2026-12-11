package app.bansho.model

/**
 * A path the eraser took across a picture, in the picture's own box (0 to
 * its width across, 0 to its height down): the picture is cleared along it,
 * [radius] to either side, with round ends. The picture's file is never
 * changed, so erasing can be undone and a copy of the picture elsewhere is
 * untouched.
 *
 * @property points x and y in turn; one point clears a dot.
 */
class Erasure(val points: FloatArray, val radius: Float) {
    init {
        require(points.size >= 2 && points.size % 2 == 0) { "an erasure needs whole points" }
        require(radius > 0f && radius.isFinite()) { "an erasure needs a width" }
    }

    val pointCount: Int get() = points.size / 2

    override fun equals(other: Any?): Boolean =
        other is Erasure && other.radius == radius && other.points.contentEquals(points)

    override fun hashCode(): Int = 31 * points.contentHashCode() + radius.hashCode()

    override fun toString(): String = "Erasure(${pointCount} points, radius $radius)"
}

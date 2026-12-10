package app.bansho.ink

import app.bansho.model.Affine
import app.bansho.model.Bounds
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The box round a selection: its centre, half its width and height, and how
 * far it has turned, in radians, in page points or in view pixels. It turns
 * with what it holds, so after a turn the handles stay on its corners instead
 * of on a wider upright box round it.
 */
internal data class SelectionFrame(
    val cx: Float,
    val cy: Float,
    val halfW: Float,
    val halfH: Float,
    val angle: Float,
) {
    /** The frame carried by [delta]: a move, a turn about a point, or an even enlargement. */
    fun after(delta: Affine): SelectionFrame {
        if (delta.isIdentity) return this
        // The frame's own axes, carried: their new lengths stretch it, the first one's new direction turns it.
        val ax = delta.a * cos(angle) + delta.c * sin(angle)
        val ay = delta.b * cos(angle) + delta.d * sin(angle)
        val bx = -delta.a * sin(angle) + delta.c * cos(angle)
        val by = -delta.b * sin(angle) + delta.d * cos(angle)
        return SelectionFrame(
            delta.mapX(cx, cy),
            delta.mapY(cx, cy),
            halfW * hypot(ax, ay),
            halfH * hypot(bx, by),
            atan2(ay, ax),
        )
    }

    /**
     * Stretches the frame to put its bottom-right corner at ([x], [y]), its
     * top-left corner staying put, along its own axes: the change, and the
     * frame it makes. Never smaller than [least] either way.
     */
    fun stretchTo(x: Float, y: Float, least: Float): Affine {
        val anchorX = pointX(-halfW, -halfH)
        val anchorY = pointY(-halfW, -halfH)
        val dx = x - anchorX
        val dy = y - anchorY
        val along = dx * cos(angle) + dy * sin(angle)
        val across = -dx * sin(angle) + dy * cos(angle)
        val sx = (along / (2f * halfW).coerceAtLeast(1e-3f)).coerceAtLeast(least / (2f * halfW).coerceAtLeast(1e-3f))
        val sy = (across / (2f * halfH).coerceAtLeast(1e-3f)).coerceAtLeast(least / (2f * halfH).coerceAtLeast(1e-3f))
        return Affine.translation(-anchorX, -anchorY)
            .then(Affine.rotation(-angle))
            .then(Affine.scale(sx, sy))
            .then(Affine.rotation(angle))
            .then(Affine.translation(anchorX, anchorY))
    }

    /** Where the point ([lx], [ly]) along the frame's own axes from its centre stands. */
    fun pointX(lx: Float, ly: Float): Float = cx + lx * cos(angle) - ly * sin(angle)

    fun pointY(lx: Float, ly: Float): Float = cy + lx * sin(angle) + ly * cos(angle)

    fun contains(x: Float, y: Float): Boolean {
        val dx = x - cx
        val dy = y - cy
        val along = dx * cos(angle) + dy * sin(angle)
        val across = -dx * sin(angle) + dy * cos(angle)
        return abs(along) <= halfW && abs(across) <= halfH
    }

    /** The turn in whole degrees, from -179 to 180. */
    val degrees: Int
        get() {
            var d = Math.toDegrees(angle.toDouble()).roundToInt() % 360
            if (d > 180) d -= 360
            if (d <= -180) d += 360
            return d
        }

    companion object {
        /** A box's corners, in drawing order, as signs along its two axes. */
        val CORNERS = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)

        /** A turn settles on every eighth of a circle, upright and square among them, when it comes this close (4 degrees). */
        const val SNAP = 0.07f
        const val STEP = (PI / 4).toFloat()

        /** The frame that hugs a box of [width] by [height] placed by [transform], turned with it. */
        fun hugging(width: Float, height: Float, transform: Affine) = SelectionFrame(
            transform.mapX(width / 2f, height / 2f),
            transform.mapY(width / 2f, height / 2f),
            width / 2f * hypot(transform.a, transform.b),
            height / 2f * hypot(transform.c, transform.d),
            atan2(transform.b, transform.a),
        )

        fun around(bounds: Bounds) = SelectionFrame(
            (bounds.left + bounds.right) / 2f,
            (bounds.top + bounds.bottom) / 2f,
            bounds.width / 2f,
            bounds.height / 2f,
            0f,
        )

        /** [angle], settled on the nearest eighth of a turn when it is within [SNAP] of one. */
        fun snapped(angle: Float): Float {
            val nearest = (angle / STEP).roundToInt() * STEP
            return if (abs(angle - nearest) <= SNAP) nearest else angle
        }
    }
}

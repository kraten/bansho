package app.bansho.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A 2D affine transform, stored the way the canvas and SVG store one:
 *
 * ```
 * x' = a * x + c * y + e
 * y' = b * x + d * y + f
 * ```
 *
 * Elements keep their own transform so that moving or resizing a selection is a
 * six-number update instead of a rewrite of every point.
 */
data class Affine(
    val a: Float = 1f,
    val b: Float = 0f,
    val c: Float = 0f,
    val d: Float = 1f,
    val e: Float = 0f,
    val f: Float = 0f,
) {
    val determinant: Float get() = a * d - b * c

    val isIdentity: Boolean get() = this == IDENTITY

    /** The uniform scale that preserves the same area change as this transform. */
    val scaleFactor: Float get() = sqrt(abs(determinant))

    fun mapX(x: Float, y: Float): Float = a * x + c * y + e

    fun mapY(x: Float, y: Float): Float = b * x + d * y + f

    /** The transform that applies this one first and [next] second. */
    fun then(next: Affine): Affine = Affine(
        a = next.a * a + next.c * b,
        b = next.b * a + next.d * b,
        c = next.a * c + next.c * d,
        d = next.b * c + next.d * d,
        e = next.a * e + next.c * f + next.e,
        f = next.b * e + next.d * f + next.f,
    )

    /** The inverse transform, or null when this one collapses the plane. */
    fun inverse(): Affine? {
        val det = determinant
        if (abs(det) < MIN_DETERMINANT) return null
        return Affine(
            a = d / det,
            b = -b / det,
            c = -c / det,
            d = a / det,
            e = (c * f - d * e) / det,
            f = (b * e - a * f) / det,
        )
    }

    fun toFloatArray(): FloatArray = floatArrayOf(a, b, c, d, e, f)

    companion object {
        private const val MIN_DETERMINANT = 1e-12f

        val IDENTITY = Affine()

        fun translation(dx: Float, dy: Float): Affine = Affine(e = dx, f = dy)

        /** Scales by ([sx], [sy]) while keeping the pivot point fixed. */
        fun scale(sx: Float, sy: Float, pivotX: Float = 0f, pivotY: Float = 0f): Affine =
            Affine(a = sx, d = sy, e = pivotX - sx * pivotX, f = pivotY - sy * pivotY)

        /** Rotates by [radians] (clockwise on a y-down canvas) around the pivot. */
        fun rotation(radians: Float, pivotX: Float = 0f, pivotY: Float = 0f): Affine {
            val cosine = cos(radians)
            val sine = sin(radians)
            return Affine(
                a = cosine,
                b = sine,
                c = -sine,
                d = cosine,
                e = pivotX - cosine * pivotX + sine * pivotY,
                f = pivotY - sine * pivotX - cosine * pivotY,
            )
        }

        fun fromFloatArray(values: FloatArray): Affine {
            require(values.size == 6) { "an affine transform has 6 values, got ${values.size}" }
            return Affine(values[0], values[1], values[2], values[3], values[4], values[5])
        }
    }
}

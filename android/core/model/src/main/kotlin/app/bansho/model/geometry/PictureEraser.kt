package app.bansho.model.geometry

import app.bansho.model.Erasure
import app.bansho.model.ImageElement
import kotlin.math.max
import kotlin.math.min

/**
 * The eraser on a picture: where it passes, the picture is cleared. What it
 * clears is kept with the picture as [Erasure]s, in the picture's own box, so
 * the file itself is never changed. One rub of the eraser is one erasure,
 * however many frames it is gathered over: a run that carries on from where
 * the last erasure ended extends it.
 */
object PictureEraser {
    /**
     * [picture] with the run of [sweeps] (page points) cleared from it, or
     * null when the run never reached it. Erasing past the most a picture
     * keeps ([ImageElement.MAX_ERASED_POINTS]) is left out.
     */
    fun erase(picture: ImageElement, sweeps: List<Eraser.Sweep>): ImageElement? {
        val inverse = picture.transform.inverse() ?: return null
        val local = if (picture.transform.isIdentity) sweeps else sweeps.map { it.toLocal(inverse) }
        val erased = picture.erased.toMutableList()
        var total = erased.sumOf { it.pointCount }
        var touched = false
        var run = ArrayList<Float>()
        var radius = 0f

        fun keep() {
            if (run.isEmpty()) return
            val points = run.toFloatArray()
            run = ArrayList()
            val last = erased.lastOrNull()
            // Carrying on from where the last erasure stopped: the same rub, gathered over another frame.
            if (last != null && last.radius == radius &&
                last.points[last.points.size - 2] == points[0] && last.points[last.points.size - 1] == points[1]
            ) {
                val added = points.size / 2 - 1
                if (added <= 0 || total + added > ImageElement.MAX_ERASED_POINTS) return
                erased[erased.size - 1] = Erasure(last.points + points.copyOfRange(2, points.size), radius)
                total += added
            } else {
                if (total + points.size / 2 > ImageElement.MAX_ERASED_POINTS) return
                erased += Erasure(points, radius)
                total += points.size / 2
            }
        }

        for (sweep in local) {
            if (!reaches(sweep, picture.width, picture.height)) {
                keep()
                continue
            }
            touched = true
            val follows = run.size >= 2 && radius == sweep.radius &&
                run[run.size - 2] == sweep.x0 && run[run.size - 1] == sweep.y0
            if (!follows) {
                keep()
                radius = sweep.radius
                run += sweep.x0
                run += sweep.y0
            }
            if (sweep.x1 != sweep.x0 || sweep.y1 != sweep.y0) {
                run += sweep.x1
                run += sweep.y1
            }
        }
        keep()
        return if (touched) picture.copy(erased = erased) else null
    }

    /** True when the sweep's capsule reaches into the box from (0, 0) to ([width], [height]). */
    private fun reaches(sweep: Eraser.Sweep, width: Float, height: Float): Boolean {
        val left = min(sweep.x0, sweep.x1) - sweep.radius
        val right = max(sweep.x0, sweep.x1) + sweep.radius
        val top = min(sweep.y0, sweep.y1) - sweep.radius
        val bottom = max(sweep.y0, sweep.y1) + sweep.radius
        return right >= 0f && left <= width && bottom >= 0f && top <= height
    }
}

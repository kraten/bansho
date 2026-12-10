package app.bansho.model.geometry

import app.bansho.model.LineType
import app.bansho.model.VectorElement

/** Changes to a line by its handles: its start, its middle and its end. */
object LineEdits {
    const val START = 0
    const val MIDDLE = 1
    const val END = 2

    /**
     * The line with one of its handles moved to ([x], [y]), in the line's own
     * space. An end goes where it is put. The middle bends the line: a straight
     * line of two points becomes a curve through the point it is pulled to, as
     * a bent arrow is drawn by hand; a curve or an elbow moves its middle; a
     * line already drawn through more points moves its middle point.
     */
    fun moveHandle(line: VectorElement, handle: Int, x: Float, y: Float): VectorElement {
        val p = line.points
        val n = line.pointCount
        if (n < 2) return line
        return when (handle) {
            START -> line.copy(points = p.copyOf().also {
                it[0] = x
                it[1] = y
            })
            END -> line.copy(points = p.copyOf().also {
                it[2 * n - 2] = x
                it[2 * n - 1] = y
            })
            else -> if (n == 2) {
                line.copy(
                    points = floatArrayOf(p[0], p[1], x, y, p[2], p[3]),
                    lineType = if (line.lineType == LineType.STRAIGHT) LineType.CURVED else line.lineType,
                )
            } else {
                line.copy(points = p.copyOf().also {
                    it[2 * (n / 2)] = x
                    it[2 * (n / 2) + 1] = y
                })
            }
        }
    }
}

package app.bansho.ink

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.withRotation
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * What is drawn round a selection, in view pixels: a dashed box turned with
 * what it holds, a resize handle on its bottom-right corner, and a turning
 * knob on a short stalk above the middle of its top edge. While it turns, the
 * angle stands above the knob.
 */
internal class SelectionChrome(private val density: Float) {
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dashes = DashPathEffect(floatArrayOf(7f * density, 5f * density), 0f)
    private val path = Path()
    private val head = Path()
    private val box = RectF()
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 13f * density
        typeface = Typeface.DEFAULT_BOLD
    }

    /**
     * @param resizable draws the resize handle: a lone line is sized by its ends instead.
     * @param sides draws a handle in the middle of the left and right sides, to set a box of words' width by.
     */
    fun draw(
        canvas: Canvas,
        frame: SelectionFrame,
        color: Int,
        darkPaper: Boolean,
        turning: Boolean,
        resizable: Boolean = true,
        sides: Boolean = false,
    ) {
        outline.color = color
        outline.strokeWidth = 1.5f * density
        outline.pathEffect = dashes
        path.rewind()
        SelectionFrame.CORNERS.forEachIndexed { i, (sx, sy) ->
            val x = frame.pointX(sx * frame.halfW, sy * frame.halfH)
            val y = frame.pointY(sx * frame.halfW, sy * frame.halfH)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, outline)
        outline.pathEffect = null

        // The resize handle, square to the box.
        val half = HANDLE_SIZE * density / 2f
        val handleX = frame.pointX(frame.halfW, frame.halfH)
        val handleY = frame.pointY(frame.halfW, frame.halfH)
        fill.color = color
        if (resizable) {
            canvas.withRotation(Math.toDegrees(frame.angle.toDouble()).toFloat(), handleX, handleY) {
                drawRect(handleX - half, handleY - half, handleX + half, handleY + half, fill)
            }
        }

        // The side handles: short upright bars with round ends, set on the middle of each side.
        if (sides) {
            val angle = Math.toDegrees(frame.angle.toDouble()).toFloat()
            val barHalfW = SIDE_WIDTH * density / 2f
            val barHalfH = SIDE_LENGTH * density / 2f
            for (side in intArrayOf(-1, 1)) {
                val x = frame.pointX(side * frame.halfW, 0f)
                val y = frame.pointY(side * frame.halfW, 0f)
                canvas.withRotation(angle, x, y) {
                    fill.color = if (darkPaper) KNOB_ON_DARK else KNOB_ON_LIGHT
                    drawRoundRect(x - barHalfW, y - barHalfH, x + barHalfW, y + barHalfH, barHalfW, barHalfW, fill)
                    outline.strokeWidth = 1.5f * density
                    drawRoundRect(x - barHalfW, y - barHalfH, x + barHalfW, y + barHalfH, barHalfW, barHalfW, outline)
                }
            }
            fill.color = color
        }

        drawKnob(canvas, frame, color, darkPaper)
        if (turning) drawAngle(canvas, frame, color, darkPaper)
    }

    private fun drawKnob(canvas: Canvas, frame: SelectionFrame, color: Int, darkPaper: Boolean) {
        val knob = knob(frame, density)
        val radius = KNOB_RADIUS * density
        val edgeX = frame.pointX(0f, -frame.halfH)
        val edgeY = frame.pointY(0f, -frame.halfH)
        val stalk = hypot(knob.x - edgeX, knob.y - edgeY).coerceAtLeast(1f)
        outline.color = color
        outline.strokeWidth = 1.5f * density
        outline.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(
            edgeX,
            edgeY,
            knob.x - (knob.x - edgeX) / stalk * radius,
            knob.y - (knob.y - edgeY) / stalk * radius,
            outline,
        )
        fill.color = if (darkPaper) KNOB_ON_DARK else KNOB_ON_LIGHT
        canvas.drawCircle(knob.x, knob.y, radius, fill)
        canvas.drawCircle(knob.x, knob.y, radius, outline)

        // Inside, an arrow going clockwise most of the way round: turn me. It is drawn about
        // the knob's centre and turned with the box, so it reads the same at any angle.
        canvas.withRotation(Math.toDegrees(frame.angle.toDouble()).toFloat(), knob.x, knob.y) {
            val round = radius * ARROW_SHARE
            box.set(knob.x - round, knob.y - round, knob.x + round, knob.y + round)
            drawArc(box, ARROW_START, ARROW_SWEEP, false, outline)
            val end = Math.toRadians((ARROW_START + ARROW_SWEEP).toDouble()).toFloat()
            val endX = knob.x + round * cos(end)
            val endY = knob.y + round * sin(end)
            // Going clockwise, the arc leaves its end along (tx, ty); (nx, ny) points out from the centre.
            val tx = -sin(end)
            val ty = cos(end)
            val nx = cos(end)
            val ny = sin(end)
            val length = round * HEAD_LENGTH
            val wing = round * HEAD_WING
            head.rewind()
            head.moveTo(endX + tx * length, endY + ty * length)
            head.lineTo(endX - tx * length * 0.25f + nx * wing, endY - ty * length * 0.25f + ny * wing)
            head.lineTo(endX - tx * length * 0.25f - nx * wing, endY - ty * length * 0.25f - ny * wing)
            head.close()
            fill.color = color
            drawPath(head, fill)
        }
        outline.strokeCap = Paint.Cap.BUTT
    }

    /** The handles of a lone line: round, white, ringed, where its ends and its middle are. */
    fun drawPoints(canvas: Canvas, points: List<PointF>, color: Int, darkPaper: Boolean) {
        val radius = POINT_RADIUS * density
        fill.color = if (darkPaper) KNOB_ON_DARK else KNOB_ON_LIGHT
        outline.color = color
        outline.strokeWidth = 1.5f * density
        outline.pathEffect = null
        for (point in points) {
            canvas.drawCircle(point.x, point.y, radius, fill)
            canvas.drawCircle(point.x, point.y, radius, outline)
        }
    }

    /** How far the selection has turned, in degrees, in a small label above the knob. */
    private fun drawAngle(canvas: Canvas, frame: SelectionFrame, color: Int, darkPaper: Boolean) {
        val label = "${frame.degrees}°"
        val knob = knob(frame, density)
        val width = words.measureText(label) + 18f * density
        val height = 24f * density
        val centreY = knob.y - KNOB_RADIUS * density - 10f * density - height / 2f
        box.set(knob.x - width / 2f, centreY - height / 2f, knob.x + width / 2f, centreY + height / 2f)
        fill.color = if (darkPaper) KNOB_ON_DARK else KNOB_ON_LIGHT
        canvas.drawRoundRect(box, height / 2f, height / 2f, fill)
        outline.color = color
        outline.strokeWidth = 1f * density
        canvas.drawRoundRect(box, height / 2f, height / 2f, outline)
        words.color = color
        val metrics = words.fontMetrics
        canvas.drawText(label, knob.x, centreY - (metrics.ascent + metrics.descent) / 2f, words)
    }

    companion object {
        const val HANDLE_SIZE = 12f

        /** The side handles of a box of words: this wide and this tall. */
        const val SIDE_WIDTH = 8f
        const val SIDE_LENGTH = 22f
        const val HANDLE_REACH = 22f

        /** A line's end and middle handles, in dp. */
        const val POINT_RADIUS = 8f

        /** The turning knob: its radius, and how far above the box's top edge its centre stands, in dp. */
        const val KNOB_RADIUS = 13f

        /** How far past the frame the reach goes, in dp. */
        const val REACH_ROOM = 10f
        const val KNOB_OFFSET = 30f

        private const val ARROW_SHARE = 0.45f
        private const val ARROW_START = -30f
        private const val ARROW_SWEEP = 250f
        private const val HEAD_LENGTH = 0.62f
        private const val HEAD_WING = 0.5f
        private const val KNOB_ON_LIGHT = 0xFFFFFFFF.toInt()
        private const val KNOB_ON_DARK = 0xFF26302C.toInt()

        /** Where the turning knob stands: above the middle of the box's top edge, turned with the box. */
        fun knob(frame: SelectionFrame, density: Float): PointF {
            val along = -frame.halfH - KNOB_OFFSET * density
            return PointF(frame.pointX(0f, along), frame.pointY(0f, along))
        }

        fun onKnob(frame: SelectionFrame, x: Float, y: Float, density: Float): Boolean {
            val knob = knob(frame, density)
            return hypot(x - knob.x, y - knob.y) <= HANDLE_REACH * density
        }

        /** Which side handle of a box of words ([x], [y]) is on: -1 the left, 1 the right, 0 neither. */
        fun onSide(frame: SelectionFrame, x: Float, y: Float, density: Float): Int {
            val reach = HANDLE_REACH * density
            for (side in intArrayOf(1, -1)) {
                val hx = frame.pointX(side * frame.halfW, 0f)
                val hy = frame.pointY(side * frame.halfW, 0f)
                if (hypot(x - hx, y - hy) <= reach) return side
            }
            return 0
        }

        /** On the resize handle, at the box's bottom-right corner. */
        fun onHandle(frame: SelectionFrame, x: Float, y: Float, density: Float): Boolean {
            val reach = HANDLE_REACH * density
            return abs(x - frame.pointX(frame.halfW, frame.halfH)) <= reach &&
                abs(y - frame.pointY(frame.halfW, frame.halfH)) <= reach
        }

        /**
         * The upright box that holds the frame, its handles and its knob, with
         * a little room round them: what the editor's bar keeps clear of.
         */
        fun reach(frame: SelectionFrame, density: Float): RectF {
            var left = Float.MAX_VALUE
            var top = Float.MAX_VALUE
            var right = -Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            for ((sx, sy) in SelectionFrame.CORNERS) {
                val x = frame.pointX(sx * frame.halfW, sy * frame.halfH)
                val y = frame.pointY(sx * frame.halfW, sy * frame.halfH)
                left = min(left, x)
                top = min(top, y)
                right = max(right, x)
                bottom = max(bottom, y)
            }
            // The resize handle stands half out of the corner, further when turned, and a line's end
            // handles reach about as far: room for all of them, and a little more.
            val room = REACH_ROOM * density
            val knob = knob(frame, density)
            // The knob's own ring is drawn a little outside its radius.
            val radius = (KNOB_RADIUS + 2f) * density
            return RectF(
                min(left - room, knob.x - radius),
                min(top - room, knob.y - radius),
                max(right + room, knob.x + radius),
                max(bottom + room, knob.y + radius),
            )
        }
    }
}

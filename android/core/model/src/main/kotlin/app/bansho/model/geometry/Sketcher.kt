package app.bansho.model.geometry

import app.bansho.model.FillStyle
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.StrokeStyle
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A path of straight and cubic pieces, in an element's own space: what every
 * platform turns into its own path type to draw.
 */
class SketchPath {
    /** One of [MOVE], [LINE], [CUBIC] or [CLOSE] per command. */
    var verbs = ByteArray(16)
        private set
    var verbCount = 0
        private set

    /** Two numbers for a move or a line, six for a cubic, none for a close. */
    var coords = FloatArray(64)
        private set
    var coordCount = 0
        private set

    fun moveTo(x: Float, y: Float) = add(MOVE, x, y)

    fun lineTo(x: Float, y: Float) = add(LINE, x, y)

    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = add(CUBIC, x1, y1, x2, y2, x, y)

    fun close() = add(CLOSE)

    val isEmpty: Boolean get() = verbCount == 0

    private fun add(verb: Byte, vararg values: Float) {
        if (verbCount == verbs.size) verbs = verbs.copyOf(verbs.size * 2)
        verbs[verbCount++] = verb
        if (coordCount + values.size > coords.size) coords = coords.copyOf(max(coords.size * 2, coordCount + values.size))
        for (v in values) coords[coordCount++] = v
    }

    /** Walks the commands in order. */
    inline fun forEach(
        move: (Float, Float) -> Unit,
        line: (Float, Float) -> Unit,
        cubic: (Float, Float, Float, Float, Float, Float) -> Unit,
        close: () -> Unit,
    ) {
        var c = 0
        for (i in 0 until verbCount) {
            when (verbs[i]) {
                MOVE -> {
                    move(coords[c], coords[c + 1])
                    c += 2
                }
                LINE -> {
                    line(coords[c], coords[c + 1])
                    c += 2
                }
                CUBIC -> {
                    cubic(coords[c], coords[c + 1], coords[c + 2], coords[c + 3], coords[c + 4], coords[c + 5])
                    c += 6
                }
                else -> close()
            }
        }
    }

    companion object {
        const val MOVE: Byte = 0
        const val LINE: Byte = 1
        const val CUBIC: Byte = 2
        const val CLOSE: Byte = 3
    }
}

/**
 * How a [VectorElement] is drawn: what to fill, what to stroke, and with what.
 *
 * - [fill]: filled with the fill colour (a solid background).
 * - [hatches]: stroked with the fill colour, [hatchWidth] wide (a hachure background).
 * - [outline]: stroked with the stroke colour, the outline's width, dashed or dotted as styled.
 * - [heads]: stroked with the stroke colour, the outline's width, never dashed.
 * - [solidHeads]: filled with the stroke colour.
 */
class Sketch(
    val fill: SketchPath?,
    val hatches: SketchPath?,
    val hatchWidth: Float,
    val outline: SketchPath,
    val heads: SketchPath?,
    val solidHeads: SketchPath?,
)

/**
 * Draws [VectorElement]s by hand, the way the rough.js library behind
 * Excalidraw does it: each stroke is a gently bowed curve with its ends a
 * little off, drawn twice, so the shape looks sketched rather than ruled.
 * The wobble comes from the element's seed, so a shape looks the same every
 * time and on every device. With a roughness of 0 the geometry is exact.
 */
object Sketcher {
    private const val MAX_OFFSET = 2f
    private const val BOWING = 1f
    private const val CURVE_FITTING = 0.95f
    private const val CURVE_STEPS = 9f
    private const val HACHURE_ANGLE = 49f
    private const val HEAD_ANGLE = 25.0

    fun sketch(element: VectorElement): Sketch {
        val style = element.style
        val pen = Pen(element.seed, adjustedRoughness(element), single = style.strokeStyle != StrokeStyle.SOLID)
        return if (element.kind.isBox) box(element, pen) else line(element, pen)
    }

    /** Small shapes wobble less, or a hand-drawn box the size of a letter is a scribble. */
    private fun adjustedRoughness(element: VectorElement): Float {
        val roughness = element.style.roughness.toFloat()
        val extent = element.localBounds()
        val maxSize = max(extent.width, extent.height)
        val minSize = min(extent.width, extent.height)
        if ((minSize >= 20f && maxSize >= 50f) || minSize >= 15f || (element.kind == VectorKind.LINE && maxSize >= 50f)) {
            return roughness
        }
        return min(roughness / if (maxSize < 10f) 3f else 2f, 2.5f)
    }

    // ---- Shapes -------------------------------------------------------------------------

    private fun box(element: VectorElement, pen: Pen): Sketch {
        val w = element.width
        val h = element.height
        val style = element.style
        val outline = SketchPath()
        val area: List<Pair<Float, Float>>
        when (element.kind) {
            VectorKind.ELLIPSE -> {
                pen.ellipse(outline, w / 2f, h / 2f, w, h)
                area = ellipsePoints(w / 2f, h / 2f, w / 2f, h / 2f, 72)
            }
            else -> {
                val corners = when (element.kind) {
                    VectorKind.RECTANGLE -> listOf(0f to 0f, w to 0f, w to h, 0f to h)
                    VectorKind.DIAMOND -> listOf(w / 2f to 0f, w to h / 2f, w / 2f to h, 0f to h / 2f)
                    else -> listOf(w / 2f to 0f, w to h, 0f to h)
                }
                val radius = if (style.roundEdges) cornerRadius(element) else 0f
                pen.polygon(outline, corners, radius)
                area = roundedOutline(corners, radius)
            }
        }
        var fill: SketchPath? = null
        var hatches: SketchPath? = null
        if (style.hasFill) {
            when (style.fillStyle) {
                FillStyle.SOLID -> fill = SketchPath().also { path ->
                    area.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
                    path.close()
                }
                FillStyle.HACHURE, FillStyle.CROSS_HATCH -> {
                    val gap = max(style.strokeWidth * 4f, 3f)
                    val hatchPen = pen.forFill()
                    hatches = SketchPath()
                    hatch(hatchPen, hatches, area, HACHURE_ANGLE, gap)
                    if (style.fillStyle == FillStyle.CROSS_HATCH) hatch(hatchPen, hatches, area, HACHURE_ANGLE + 90f, gap)
                }
            }
        }
        return Sketch(fill, hatches, max(style.strokeWidth / 2f, 0.5f), outline, null, null)
    }

    /** How round a shape's corners are: a quarter of its short side, up to 32 points. */
    private fun cornerRadius(element: VectorElement): Float {
        val side = when (element.kind) {
            VectorKind.DIAMOND, VectorKind.TRIANGLE -> min(element.width, element.height) / 2f
            else -> min(element.width, element.height)
        }
        return if (side <= 128f) side * 0.25f else 32f
    }

    // ---- Lines --------------------------------------------------------------------------

    private fun line(element: VectorElement, pen: Pen): Sketch {
        val route = route(element)
        val outline = SketchPath()
        if (element.lineType == LineType.CURVED && route.size > 2) pen.curve(outline, route) else pen.polyline(outline, route)

        val heads = SketchPath()
        val solid = SketchPath()
        val headPen = pen.forHeads()
        val length = VectorElement.headLength(element.style.strokeWidth)
        val ends = endDirections(element, route)
        head(headPen, heads, solid, element.endHead, route.last(), ends.second, length, element.style.strokeWidth)
        head(headPen, heads, solid, element.startHead, route.first(), ends.first, length, element.style.strokeWidth)
        return Sketch(
            null,
            null,
            0f,
            outline,
            heads.takeIf { !it.isEmpty },
            solid.takeIf { !it.isEmpty },
        )
    }

    /**
     * The points the line actually runs through: its own points, or for an
     * elbow line the corners of the right-angled path from its first point to
     * its last, turning where its middle point says.
     */
    fun route(element: VectorElement): List<Pair<Float, Float>> {
        val p = element.points
        val count = element.pointCount
        val all = List(count) { p[2 * it] to p[2 * it + 1] }
        if (element.lineType != LineType.ELBOW || count < 2) return all
        val (sx, sy) = all.first()
        val (ex, ey) = all.last()
        val across = abs(ex - sx) >= abs(ey - sy)
        return if (across) {
            val bend = if (count > 2) all[1].first else (sx + ex) / 2f
            listOf(sx to sy, bend to sy, bend to ey, ex to ey)
        } else {
            val bend = if (count > 2) all[1].second else (sy + ey) / 2f
            listOf(sx to sy, sx to bend, ex to bend, ex to ey)
        }
    }

    /** Which way the line arrives at its start and at its end, as unit vectors pointing out of the line. */
    private fun endDirections(element: VectorElement, route: List<Pair<Float, Float>>): Pair<Pair<Float, Float>, Pair<Float, Float>> {
        val path = if (element.lineType == LineType.CURVED && route.size > 2) flatten(cleanCurve(route)) else route
        fun away(from: Pair<Float, Float>, others: List<Pair<Float, Float>>): Pair<Float, Float> {
            // The first point a little way along, so a tiny last piece does not set the direction.
            val reach = 6f
            var target = others.lastOrNull() ?: return 1f to 0f
            for (point in others) {
                if (hypot(point.first - from.first, point.second - from.second) >= reach) {
                    target = point
                    break
                }
            }
            val dx = from.first - target.first
            val dy = from.second - target.second
            val length = hypot(dx, dy)
            return if (length < 1e-3f) 1f to 0f else (dx / length) to (dy / length)
        }
        val start = away(path.first(), path.drop(1))
        val end = away(path.last(), path.dropLast(1).asReversed())
        return start to end
    }

    private fun head(
        pen: Pen,
        strokes: SketchPath,
        solid: SketchPath,
        head: LineHead,
        tip: Pair<Float, Float>,
        direction: Pair<Float, Float>,
        length: Float,
        width: Float,
    ) {
        if (head == LineHead.NONE) return
        val (tx, ty) = tip
        val (dx, dy) = direction
        val spread = Math.toRadians(HEAD_ANGLE).toFloat()
        fun barb(sign: Float): Pair<Float, Float> {
            val a = sign * spread
            // Back along the line from the tip, turned to either side.
            val bx = -(dx * cos(a) - dy * sin(a))
            val by = -(dx * sin(a) + dy * cos(a))
            return (tx + bx * length) to (ty + by * length)
        }
        when (head) {
            LineHead.ARROW -> {
                val (lx, ly) = barb(1f)
                val (rx, ry) = barb(-1f)
                pen.segment(strokes, lx, ly, tx, ty)
                pen.segment(strokes, rx, ry, tx, ty)
            }
            LineHead.TRIANGLE -> {
                val (lx, ly) = barb(1f)
                val (rx, ry) = barb(-1f)
                solid.moveTo(tx, ty)
                solid.lineTo(lx, ly)
                solid.lineTo(rx, ry)
                solid.close()
                pen.segment(strokes, tx, ty, lx, ly)
                pen.segment(strokes, lx, ly, rx, ry)
                pen.segment(strokes, rx, ry, tx, ty)
            }
            LineHead.DOT -> {
                val r = max(length * 0.32f, width * 1.5f)
                for ((i, point) in ellipsePoints(tx, ty, r, r, 24).withIndex()) {
                    if (i == 0) solid.moveTo(point.first, point.second) else solid.lineTo(point.first, point.second)
                }
                solid.close()
            }
            LineHead.BAR -> {
                val half = length * 0.5f
                pen.segment(strokes, tx - dy * half, ty + dx * half, tx + dy * half, ty - dx * half)
            }
            LineHead.NONE -> Unit
        }
    }

    // ---- Fills --------------------------------------------------------------------------

    /** Parallel strokes across [area], [gap] apart, at [degrees] to the horizontal. */
    private fun hatch(pen: Pen, into: SketchPath, area: List<Pair<Float, Float>>, degrees: Float, gap: Float) {
        if (area.size < 3) return
        val angle = Math.toRadians(degrees.toDouble()).toFloat()
        val c = cos(angle)
        val s = sin(angle)
        // Turn the area so the strokes run level, cut it with level lines, and turn the cuts back.
        val turned = area.map { (x, y) -> (x * c + y * s) to (-x * s + y * c) }
        val top = turned.minOf { it.second }
        val bottom = turned.maxOf { it.second }
        var y = top + gap / 2f
        var lines = 0
        while (y < bottom && lines < MAX_HATCHES) {
            val crossings = ArrayList<Float>()
            for (i in turned.indices) {
                val (x1, y1) = turned[i]
                val (x2, y2) = turned[(i + 1) % turned.size]
                if ((y1 <= y && y2 > y) || (y2 <= y && y1 > y)) crossings += x1 + (y - y1) / (y2 - y1) * (x2 - x1)
            }
            crossings.sort()
            var k = 0
            while (k + 1 < crossings.size) {
                val ax = crossings[k]
                val bx = crossings[k + 1]
                pen.segment(into, ax * c - y * s, ax * s + y * c, bx * c - y * s, bx * s + y * c)
                k += 2
            }
            y += gap
            lines++
        }
    }

    // ---- Geometry, exact ----------------------------------------------------------------

    /** Points round an ellipse, evenly in angle, starting at the top. */
    private fun ellipsePoints(cx: Float, cy: Float, rx: Float, ry: Float, steps: Int): List<Pair<Float, Float>> =
        List(steps) { i ->
            val a = (2 * PI * i / steps - PI / 2).toFloat()
            (cx + rx * cos(a)) to (cy + ry * sin(a))
        }

    /** The outline of a polygon with its corners rounded by [radius], as points close together. */
    private fun roundedOutline(corners: List<Pair<Float, Float>>, radius: Float): List<Pair<Float, Float>> {
        if (radius <= 0f) return corners
        val out = ArrayList<Pair<Float, Float>>()
        for (i in corners.indices) {
            val (a, v, b) = cornerCut(corners, i, radius)
            for (step in 0..6) {
                val t = step / 6f
                val u = 1f - t
                out += (u * u * a.first + 2 * u * t * v.first + t * t * b.first) to (u * u * a.second + 2 * u * t * v.second + t * t * b.second)
            }
        }
        return out
    }

    /** At corner [i]: where the rounding starts, the corner itself, and where it ends. */
    private fun cornerCut(corners: List<Pair<Float, Float>>, i: Int, radius: Float): Triple<Pair<Float, Float>, Pair<Float, Float>, Pair<Float, Float>> {
        val v = corners[i]
        val prev = corners[(i - 1 + corners.size) % corners.size]
        val next = corners[(i + 1) % corners.size]
        val toPrev = hypot(prev.first - v.first, prev.second - v.second).coerceAtLeast(1e-3f)
        val toNext = hypot(next.first - v.first, next.second - v.second).coerceAtLeast(1e-3f)
        val r = min(radius, min(toPrev, toNext) / 2f)
        val a = (v.first + (prev.first - v.first) * r / toPrev) to (v.second + (prev.second - v.second) * r / toPrev)
        val b = (v.first + (next.first - v.first) * r / toNext) to (v.second + (next.second - v.second) * r / toNext)
        return Triple(a, v, b)
    }

    /** A smooth curve through [points], as Catmull-Rom pieces turned into cubics. */
    private fun cleanCurve(points: List<Pair<Float, Float>>): SketchPath {
        val path = SketchPath()
        catmull(path, listOf(points.first()) + points + listOf(points.last()))
        return path
    }

    /** rough.js's curve: [points] carries a lead-in point before the first and one after the last. */
    private fun catmull(path: SketchPath, points: List<Pair<Float, Float>>) {
        val n = points.size
        if (n < 3) return
        path.moveTo(points[1].first, points[1].second)
        if (n == 3) {
            path.cubicTo(points[1].first, points[1].second, points[2].first, points[2].second, points[2].first, points[2].second)
            return
        }
        for (i in 1 until n - 2) {
            val (x0, y0) = points[i - 1]
            val (x1, y1) = points[i]
            val (x2, y2) = points[i + 1]
            val (x3, y3) = points[i + 2]
            path.cubicTo(x1 + (x2 - x0) / 6f, y1 + (y2 - y0) / 6f, x2 - (x3 - x1) / 6f, y2 - (y3 - y1) / 6f, x2, y2)
        }
    }

    /** The path as a run of points close enough together to measure and hit. */
    fun flatten(path: SketchPath): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>()
        var x = 0f
        var y = 0f
        path.forEach(
            move = { px, py ->
                x = px
                y = py
                out += px to py
            },
            line = { px, py ->
                x = px
                y = py
                out += px to py
            },
            cubic = { x1, y1, x2, y2, px, py ->
                val steps = 12
                for (i in 1..steps) {
                    val t = i / steps.toFloat()
                    val u = 1 - t
                    out += (u * u * u * x + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * px) to
                        (u * u * u * y + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * py)
                }
                x = px
                y = py
            },
            close = {},
        )
        return out
    }

    /**
     * The exact outline of an element, as runs of points in its own space, for
     * finding it under a finger or an eraser. A closed shape's run ends where it began.
     */
    fun hitOutline(element: VectorElement): List<List<Pair<Float, Float>>> {
        if (element.kind == VectorKind.LINE) {
            val route = route(element)
            return listOf(if (element.lineType == LineType.CURVED && route.size > 2) flatten(cleanCurve(route)) else route)
        }
        val w = element.width
        val h = element.height
        val area = when (element.kind) {
            VectorKind.ELLIPSE -> ellipsePoints(w / 2f, h / 2f, w / 2f, h / 2f, 48)
            VectorKind.RECTANGLE -> listOf(0f to 0f, w to 0f, w to h, 0f to h)
            VectorKind.DIAMOND -> listOf(w / 2f to 0f, w to h / 2f, w / 2f to h, 0f to h / 2f)
            else -> listOf(w / 2f to 0f, w to h, 0f to h)
        }
        return listOf(area + area.first())
    }

    /** How far ([x], [y]) in the element's own space is from its outline. */
    fun distanceTo(element: VectorElement, x: Float, y: Float): Float {
        var best = Float.MAX_VALUE
        for (run in hitOutline(element)) {
            for (i in 1 until run.size) {
                best = min(best, segmentDistance(x, y, run[i - 1], run[i]))
            }
            if (run.size == 1) best = min(best, hypot(x - run[0].first, y - run[0].second))
        }
        return best
    }

    /** True when ([x], [y]) is inside a shape with a background, which can be picked up by its middle. */
    fun insideFilled(element: VectorElement, x: Float, y: Float): Boolean {
        if (!element.kind.isBox || !element.style.hasFill) return false
        val area = hitOutline(element).first()
        var inside = false
        var j = area.size - 1
        for (i in area.indices) {
            val (xi, yi) = area[i]
            val (xj, yj) = area[j]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }

    /**
     * True when the eraser, sweeping from ([x0], [y0]) to ([x1], [y1]) on the
     * page with [radius], touches the element: its outline, or the inside of a
     * shape with a background. A shape is never cut; it goes whole.
     */
    fun touches(element: VectorElement, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): Boolean =
        touches(element, x0, y0, x1, y1, radius, inside = true)

    /**
     * True when the sweep crosses the shape's lines, not merely its filled
     * inside: what the precise eraser cuts.
     */
    fun touchesLines(element: VectorElement, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): Boolean =
        touches(element, x0, y0, x1, y1, radius, inside = false)

    private fun touches(
        element: VectorElement,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        radius: Float,
        inside: Boolean,
    ): Boolean {
        val inverse = element.transform.inverse() ?: return false
        val reach = radius + element.style.strokeWidth / 2f
        val steps = max(1, ceil(hypot(x1 - x0, y1 - y0) / max(radius * 0.5f, 0.5f)).toInt()).coerceAtMost(200)
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val px = x0 + (x1 - x0) * t
            val py = y0 + (y1 - y0) * t
            val lx = inverse.mapX(px, py)
            val ly = inverse.mapY(px, py)
            if (distanceTo(element, lx, ly) <= reach || (inside && insideFilled(element, lx, ly))) return true
        }
        return false
    }

    /** True when ([x], [y]) on the page lies on the element's outline, within [slop], or inside its background. */
    fun hit(element: VectorElement, x: Float, y: Float, slop: Float): Boolean = touches(element, x, y, x, y, slop)

    private fun segmentDistance(x: Float, y: Float, a: Pair<Float, Float>, b: Pair<Float, Float>): Float {
        val dx = b.first - a.first
        val dy = b.second - a.second
        val lengthSq = dx * dx + dy * dy
        val t = if (lengthSq < 1e-6f) 0f else (((x - a.first) * dx + (y - a.second) * dy) / lengthSq).coerceIn(0f, 1f)
        return hypot(x - (a.first + t * dx), y - (a.second + t * dy))
    }

    private const val MAX_HATCHES = 400

    // ---- The hand ------------------------------------------------------------------------

    /**
     * Draws strokes with a steady or a shaky hand. With [roughness] 0 every
     * stroke is exact; above it each is bowed and set a little off, twice over
     * unless [single] (a dashed or dotted outline is drawn once, as two dashed
     * passes would blur into a solid line).
     */
    private class Pen(private val seed: Int, val roughness: Float, private val single: Boolean) {
        private var state = if (seed == 0) 1 else seed

        /** rough.js's random numbers: a Lehmer generator, so the wobble is the same on every platform. */
        fun random(): Float {
            state *= 48271
            return (Int.MAX_VALUE and state).toFloat() / 2147483648f
        }

        fun forFill(): Pen = Pen(seed * 31 + 7, roughness, single = true)

        fun forHeads(): Pen = Pen(seed * 17 + 3, roughness, single = false)

        private fun offset(min: Float, max: Float, gain: Float = 1f): Float = roughness * gain * (random() * (max - min) + min)

        private fun offsetOpt(x: Float, gain: Float = 1f): Float = offset(-x, x, gain)

        /** A straight stroke from one point to another, sketched. */
        fun segment(path: SketchPath, x1: Float, y1: Float, x2: Float, y2: Float) {
            if (roughness == 0f) {
                path.moveTo(x1, y1)
                path.lineTo(x2, y2)
                return
            }
            bowed(path, x1, y1, x2, y2, overlay = false)
            if (!single) bowed(path, x1, y1, x2, y2, overlay = true)
        }

        /** rough.js's line: a cubic from end to end with its middle pulled aside and its ends moved a little. */
        private fun bowed(path: SketchPath, x1: Float, y1: Float, x2: Float, y2: Float, overlay: Boolean) {
            val lengthSq = (x1 - x2) * (x1 - x2) + (y1 - y2) * (y1 - y2)
            val length = sqrt(lengthSq)
            val gain = when {
                length < 200f -> 1f
                length > 500f -> 0.4f
                else -> -0.0016668f * length + 1.233334f
            }
            var off = MAX_OFFSET
            if (off * off * 100f > lengthSq) off = length / 10f
            val reach = if (overlay) off / 2f else off
            val diverge = 0.2f + random() * 0.2f
            val midX = offsetOpt(BOWING * MAX_OFFSET * (y2 - y1) / 200f, gain)
            val midY = offsetOpt(BOWING * MAX_OFFSET * (x1 - x2) / 200f, gain)
            path.moveTo(x1 + offsetOpt(reach, gain), y1 + offsetOpt(reach, gain))
            path.cubicTo(
                midX + x1 + (x2 - x1) * diverge + offsetOpt(reach, gain),
                midY + y1 + (y2 - y1) * diverge + offsetOpt(reach, gain),
                midX + x1 + 2f * (x2 - x1) * diverge + offsetOpt(reach, gain),
                midY + y1 + 2f * (y2 - y1) * diverge + offsetOpt(reach, gain),
                x2 + offsetOpt(reach, gain),
                y2 + offsetOpt(reach, gain),
            )
        }

        /** Straight strokes from point to point. */
        fun polyline(path: SketchPath, points: List<Pair<Float, Float>>) {
            if (roughness == 0f) {
                points.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
                return
            }
            for (i in 1 until points.size) {
                val (x1, y1) = points[i - 1]
                val (x2, y2) = points[i]
                segment(path, x1, y1, x2, y2)
            }
        }

        /** A closed polygon, its corners rounded by [radius] when above 0. */
        fun polygon(path: SketchPath, corners: List<Pair<Float, Float>>, radius: Float) {
            if (radius <= 0f) {
                if (roughness == 0f) {
                    corners.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
                    path.close()
                } else {
                    for (i in corners.indices) {
                        val (x1, y1) = corners[i]
                        val (x2, y2) = corners[(i + 1) % corners.size]
                        segment(path, x1, y1, x2, y2)
                    }
                }
                return
            }
            val cuts = corners.indices.map { cornerCut(corners, it, radius) }
            if (roughness == 0f) {
                for (i in cuts.indices) {
                    val (_, _, leave) = cuts[i]
                    val (arrive, corner, out) = cuts[(i + 1) % cuts.size]
                    if (i == 0) path.moveTo(leave.first, leave.second)
                    path.lineTo(arrive.first, arrive.second)
                    path.cubicTo(
                        arrive.first + 2f / 3f * (corner.first - arrive.first),
                        arrive.second + 2f / 3f * (corner.second - arrive.second),
                        out.first + 2f / 3f * (corner.first - out.first),
                        out.second + 2f / 3f * (corner.second - out.second),
                        out.first,
                        out.second,
                    )
                }
                path.close()
                return
            }
            // By hand: each pass goes round in one unbroken stroke, edge, corner, edge, and
            // ends a little past or short of where it began, as a pen does.
            val passes = if (single) 1 else 2
            for (pass in 0 until passes) {
                val jitter = if (pass == 0) MAX_OFFSET * 0.5f else MAX_OFFSET * 0.25f
                val first = cuts[0].third
                var x = first.first + offsetOpt(jitter)
                var y = first.second + offsetOpt(jitter)
                path.moveTo(x, y)
                for (i in cuts.indices) {
                    val (arrive, corner, out) = cuts[(i + 1) % cuts.size]
                    val ax = arrive.first + offsetOpt(jitter)
                    val ay = arrive.second + offsetOpt(jitter)
                    bowedTo(path, x, y, ax, ay, overlay = pass == 1)
                    val ox = out.first + offsetOpt(jitter)
                    val oy = out.second + offsetOpt(jitter)
                    path.cubicTo(
                        ax + 2f / 3f * (corner.first - ax),
                        ay + 2f / 3f * (corner.second - ay),
                        ox + 2f / 3f * (corner.first - ox),
                        oy + 2f / 3f * (corner.second - oy),
                        ox,
                        oy,
                    )
                    x = ox
                    y = oy
                }
            }
        }

        /** A bowed edge from where the pen is to ([x2], [y2]), its ends left where they are. */
        private fun bowedTo(path: SketchPath, x1: Float, y1: Float, x2: Float, y2: Float, overlay: Boolean) {
            val length = hypot(x2 - x1, y2 - y1)
            val gain = when {
                length < 200f -> 1f
                length > 500f -> 0.4f
                else -> -0.0016668f * length + 1.233334f
            }
            var off = MAX_OFFSET
            if (off * off * 100f > length * length) off = length / 10f
            val reach = if (overlay) off / 2f else off
            val diverge = 0.2f + random() * 0.2f
            val midX = offsetOpt(BOWING * MAX_OFFSET * (y2 - y1) / 200f, gain)
            val midY = offsetOpt(BOWING * MAX_OFFSET * (x1 - x2) / 200f, gain)
            path.cubicTo(
                midX + x1 + (x2 - x1) * diverge + offsetOpt(reach, gain),
                midY + y1 + (y2 - y1) * diverge + offsetOpt(reach, gain),
                midX + x1 + 2f * (x2 - x1) * diverge + offsetOpt(reach, gain),
                midY + y1 + 2f * (y2 - y1) * diverge + offsetOpt(reach, gain),
                x2,
                y2,
            )
        }

        /** rough.js's ellipse: points round it, each a little off, joined in a curve, twice. */
        fun ellipse(path: SketchPath, cx: Float, cy: Float, width: Float, height: Float) {
            if (roughness == 0f) {
                // Four cubic quarters: exact to a fraction of a point.
                val rx = width / 2f
                val ry = height / 2f
                val k = 0.5522848f
                path.moveTo(cx + rx, cy)
                path.cubicTo(cx + rx, cy + ry * k, cx + rx * k, cy + ry, cx, cy + ry)
                path.cubicTo(cx - rx * k, cy + ry, cx - rx, cy + ry * k, cx - rx, cy)
                path.cubicTo(cx - rx, cy - ry * k, cx - rx * k, cy - ry, cx, cy - ry)
                path.cubicTo(cx + rx * k, cy - ry, cx + rx, cy - ry * k, cx + rx, cy)
                path.close()
                return
            }
            val psq = sqrt(PI * 2 * sqrt((Math.pow(width / 2.0, 2.0) + Math.pow(height / 2.0, 2.0)) / 2)).toFloat()
            val steps = ceil(max(CURVE_STEPS, CURVE_STEPS / sqrt(200f) * psq)).toInt().coerceAtMost(96)
            val increment = (2 * PI / steps).toFloat()
            var rx = abs(width / 2f)
            var ry = abs(height / 2f)
            val fit = 1f - CURVE_FITTING
            rx += offsetOpt(rx * fit)
            ry += offsetOpt(ry * fit)
            catmull(path, ellipseRun(increment, cx, cy, rx, ry, 1f, increment * offset(0.1f, offset(0.4f, 1f))))
            if (!single) catmull(path, ellipseRun(increment, cx, cy, rx, ry, 1.5f, 0f))
        }

        private fun ellipseRun(increment: Float, cx: Float, cy: Float, rx: Float, ry: Float, off: Float, overlap: Float): List<Pair<Float, Float>> {
            val points = ArrayList<Pair<Float, Float>>()
            val start = offsetOpt(0.5f) - (PI / 2).toFloat()
            points += (offsetOpt(off) + cx + 0.9f * rx * cos(start - increment)) to (offsetOpt(off) + cy + 0.9f * ry * sin(start - increment))
            val end = (PI * 2).toFloat() + start - 0.01f
            var angle = start
            while (angle < end) {
                points += (offsetOpt(off) + cx + rx * cos(angle)) to (offsetOpt(off) + cy + ry * sin(angle))
                angle += increment
            }
            points += (offsetOpt(off) + cx + rx * cos(start + (PI * 2).toFloat() + overlap * 0.5f)) to
                (offsetOpt(off) + cy + ry * sin(start + (PI * 2).toFloat() + overlap * 0.5f))
            points += (offsetOpt(off) + cx + 0.98f * rx * cos(start + overlap)) to (offsetOpt(off) + cy + 0.98f * ry * sin(start + overlap))
            points += (offsetOpt(off) + cx + 0.9f * rx * cos(start + overlap * 0.5f)) to
                (offsetOpt(off) + cy + 0.9f * ry * sin(start + overlap * 0.5f))
            return points
        }

        /** A smooth curve through [points], each a little off, twice. */
        fun curve(path: SketchPath, points: List<Pair<Float, Float>>) {
            if (roughness == 0f) {
                catmull(path, listOf(points.first()) + points + listOf(points.last()))
                return
            }
            catmull(path, shaken(points, 1f * (1f + roughness * 0.2f)))
            if (!single) catmull(path, shaken(points, 1.5f * (1f + roughness * 0.22f)))
        }

        private fun shaken(points: List<Pair<Float, Float>>, off: Float): List<Pair<Float, Float>> {
            val out = ArrayList<Pair<Float, Float>>()
            out += (points[0].first + offsetOpt(off)) to (points[0].second + offsetOpt(off))
            out += (points[0].first + offsetOpt(off)) to (points[0].second + offsetOpt(off))
            for (i in 1 until points.size) {
                out += (points[i].first + offsetOpt(off)) to (points[i].second + offsetOpt(off))
                if (i == points.size - 1) out += (points[i].first + offsetOpt(off)) to (points[i].second + offsetOpt(off))
            }
            return out
        }
    }

}

package app.bansho.stickers

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.Shader
import android.util.Xml
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import java.io.InputStream
import kotlin.math.ceil
import org.xmlpull.v1.XmlPullParser

/** Thrown when a sticker's file is not the kind of drawing this reader understands. */
class UnreadableStickerException(message: String) : IllegalArgumentException(message)

/**
 * Reads sticker art and records it as a [StickerArt].
 *
 * The art is SVG as a design tool writes it, and uses only a small part of
 * that format. This reader understands exactly that part and nothing more:
 *
 * - `path`, `rect` (with round corners) and `circle`, grouped by `g`;
 * - solid fills and strokes, straight-line gradients, round caps and joins,
 *   and the even-odd fill rule, each inherited from the enclosing group;
 * - a `mask` used the one way the art uses it: a white box with shapes
 *   punched out of it in black, which keeps an outline to the outside of a
 *   shape;
 * - a `filter` that is a drop shadow, drawn as the blurred outline of
 *   everything in its group. Other filters are left out.
 *
 * Nothing here moves or scales shapes, because the art has no transforms.
 * Reading is safe off the main thread, and each call stands alone.
 */
internal object SvgArtReader {
    /**
     * @param tint when not zero, every fill and stroke is done in this colour
     *   instead of its own. Meant for art of a single colour; shadows keep theirs.
     */
    fun read(input: InputStream, tint: Int = 0): StickerArt {
        val root = parse(input)
        if (root.name != "svg") throw UnreadableStickerException("not an svg drawing")
        val box = root.attrs["viewBox"]?.trim()?.split(Regex("[\\s,]+"))?.mapNotNull { it.toFloatOrNull() }
        val width = box?.getOrNull(2) ?: root.number("width")
        val height = box?.getOrNull(3) ?: root.number("height")
        if (!(width > 0f && height > 0f) || width > MAX_SIDE || height > MAX_SIDE) {
            throw UnreadableStickerException("a drawing of $width by $height")
        }
        val picture = Picture()
        val canvas = picture.beginRecording(ceil(width).toInt(), ceil(height).toInt())
        try {
            if (box != null) canvas.translate(-box[0], -box[1])
            Drawing(root, tint).draw(canvas)
        } finally {
            picture.endRecording()
        }
        return StickerArt(width, height, picture)
    }

    // ---- Reading the file ------------------------------------------------------------

    private class Node(val name: String, val attrs: Map<String, String>) {
        val children = ArrayList<Node>()

        fun number(name: String, fallback: Float = 0f): Float = attrs[name]?.toFloatOrNull() ?: fallback
    }

    private fun parse(input: InputStream): Node {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        val open = ArrayList<Node>()
        var root: Node? = null
        var count = 0
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                if (++count > MAX_NODES) throw UnreadableStickerException("too many parts")
                val attrs = HashMap<String, String>(parser.attributeCount * 2)
                for (i in 0 until parser.attributeCount) attrs[parser.getAttributeName(i)] = parser.getAttributeValue(i)
                val node = Node(parser.name, attrs)
                if (open.isEmpty()) root = node else open.last().children += node
                open += node
            } else if (event == XmlPullParser.END_TAG) {
                open.removeAt(open.lastIndex)
            }
            event = parser.next()
        }
        return root ?: throw UnreadableStickerException("an empty file")
    }

    // ---- Drawing it ------------------------------------------------------------------

    /** How a shape is painted. Each value is the nearest one set on the shape or on a group around it. */
    private class Style(
        val fill: String = "black",
        val stroke: String = "none",
        val strokeWidth: Float = 1f,
        val cap: Paint.Cap = Paint.Cap.BUTT,
        val join: Paint.Join = Paint.Join.MITER,
        val miter: Float = 4f,
        val evenOdd: Boolean = false,
    ) {
        fun under(node: Node): Style {
            val attrs = node.attrs
            return Style(
                fill = attrs["fill"] ?: fill,
                stroke = attrs["stroke"] ?: stroke,
                strokeWidth = attrs["stroke-width"]?.toFloatOrNull() ?: strokeWidth,
                cap = when (attrs["stroke-linecap"]) {
                    "round" -> Paint.Cap.ROUND
                    "square" -> Paint.Cap.SQUARE
                    "butt" -> Paint.Cap.BUTT
                    else -> cap
                },
                join = when (attrs["stroke-linejoin"]) {
                    "round" -> Paint.Join.ROUND
                    "bevel" -> Paint.Join.BEVEL
                    "miter" -> Paint.Join.MITER
                    else -> join
                },
                miter = attrs["stroke-miterlimit"]?.toFloatOrNull() ?: miter,
                evenOdd = when (attrs["fill-rule"]) {
                    "evenodd" -> true
                    "nonzero" -> false
                    else -> evenOdd
                },
            )
        }

        val hasStroke: Boolean get() = stroke != "none" && strokeWidth > 0f
    }

    private class Shadow(val dx: Float, val dy: Float, val radius: Float, val color: Int)

    private class Drawing(private val root: Node, private val tint: Int) {
        /** Everything with a name: gradients, masks and filters are found here when a shape points at them. */
        private val named = HashMap<String, Node>()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val scratch = Path()

        init {
            index(root)
        }

        private fun index(node: Node) {
            node.attrs["id"]?.let { named[it] = node }
            node.children.forEach(::index)
        }

        fun draw(canvas: Canvas) = group(canvas, root, Style().under(root))

        private fun group(canvas: Canvas, node: Node, style: Style) {
            shadowOf(node)?.let { shadow ->
                val outline = Path()
                outlineOf(node, style, outline)
                if (!outline.isEmpty) {
                    shadowPaint.color = shadow.color
                    shadowPaint.maskFilter =
                        if (shadow.radius > 0f) BlurMaskFilter(shadow.radius, BlurMaskFilter.Blur.NORMAL) else null
                    canvas.withTranslation(shadow.dx, shadow.dy) { drawPath(outline, shadowPaint) }
                }
            }
            for (child in node.children) {
                when (child.name) {
                    "g" -> group(canvas, child, style.under(child))
                    "path", "rect", "circle" -> shape(canvas, child, style.under(child))
                    // Gradients, masks and filters draw nothing where they are written.
                }
            }
        }

        private fun shape(canvas: Canvas, node: Node, style: Style) {
            val path = geometry(node, style) ?: return
            val mask = node.attrs["mask"]?.let(::pointedAt)
            canvas.withSave {
                if (mask != null) clipTo(this, mask)
                if (fillWith(style.fill)) drawPath(path, fillPaint)
                if (style.hasStroke && strokeWith(style)) drawPath(path, strokePaint)
            }
        }

        private fun geometry(node: Node, style: Style): Path? {
            val path = when (node.name) {
                "path" -> {
                    val data = node.attrs["d"] ?: return null
                    try {
                        PathParser().parsePathString(data).toPath().asAndroidPath()
                    } catch (unreadable: RuntimeException) {
                        throw UnreadableStickerException("a path that cannot be read: ${unreadable.message}")
                    }
                }
                "rect" -> Path().apply {
                    val x = node.number("x")
                    val y = node.number("y")
                    val round = node.number("rx", node.number("ry"))
                    addRoundRect(
                        x, y, x + node.number("width"), y + node.number("height"),
                        round, node.number("ry", round), Path.Direction.CW,
                    )
                }
                "circle" -> Path().apply {
                    addCircle(node.number("cx"), node.number("cy"), node.number("r"), Path.Direction.CW)
                }
                else -> return null
            }
            path.fillType = if (style.evenOdd) Path.FillType.EVEN_ODD else Path.FillType.WINDING
            return path
        }

        /** Sets [fillPaint] up for a fill. False when there is nothing to fill with. */
        private fun fillWith(fill: String): Boolean {
            if (fill == "none") return false
            fillPaint.shader = null
            if (tint != 0) {
                fillPaint.color = tint
            } else if (fill.startsWith("url(")) {
                fillPaint.color = Color.BLACK
                fillPaint.shader = gradient(pointedAt(fill) ?: return false) ?: return false
            } else {
                fillPaint.color = color(fill) ?: return false
            }
            return true
        }

        private fun strokeWith(style: Style): Boolean {
            strokePaint.color = if (tint != 0) tint else color(style.stroke) ?: return false
            strokePaint.strokeWidth = style.strokeWidth
            strokePaint.strokeCap = style.cap
            strokePaint.strokeJoin = style.join
            strokePaint.strokeMiter = style.miter
            return true
        }

        private fun gradient(node: Node): Shader? {
            if (node.name != "linearGradient") return null
            val stops = node.children.filter { it.name == "stop" }
            if (stops.isEmpty()) return null
            val colors = IntArray(stops.size)
            val places = FloatArray(stops.size)
            stops.forEachIndexed { i, stop ->
                val base = color(stop.attrs["stop-color"] ?: "black") ?: Color.BLACK
                val opacity = stop.number("stop-opacity", 1f).coerceIn(0f, 1f)
                colors[i] = Color.argb((Color.alpha(base) * opacity).toInt(), Color.red(base), Color.green(base), Color.blue(base))
                places[i] = stop.number("offset").coerceIn(0f, 1f)
            }
            return LinearGradient(
                node.number("x1"), node.number("y1"), node.number("x2"), node.number("y2"),
                colors, places, Shader.TileMode.CLAMP,
            )
        }

        /**
         * Narrows the canvas to where a mask lets paint through. The art's
         * masks are black and white only: white parts keep, black parts cut.
         */
        private fun clipTo(canvas: Canvas, mask: Node) {
            val base = Style().under(mask)
            for (child in mask.children) {
                val style = base.under(child)
                val path = geometry(child, style) ?: continue
                when (color(style.fill)) {
                    Color.WHITE -> canvas.clipPath(path)
                    Color.BLACK -> canvas.clipOutPath(path)
                    else -> throw UnreadableStickerException("a mask in shades this reader does not draw")
                }
            }
        }

        /**
         * The shadow a group casts, when its filter is a drop shadow as a
         * design tool writes one: blur the group's outline, cut the group
         * itself out of the blur ("out"), tint what is left.
         */
        private fun shadowOf(node: Node): Shadow? {
            val filter = node.attrs["filter"]?.let(::pointedAt) ?: return null
            val steps = filter.children
            if (steps.none { it.name == "feComposite" && it.attrs["operator"] == "out" }) return null
            val offset = steps.firstOrNull { it.name == "feOffset" }
            val blur = steps.firstOrNull { it.name == "feGaussianBlur" }?.number("stdDeviation") ?: 0f
            val tint = steps.lastOrNull { it.name == "feColorMatrix" }
                ?.attrs?.get("values")?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toFloatOrNull() }
            if (tint == null || tint.size != 20) return null
            fun channel(value: Float) = (value.coerceIn(0f, 1f) * 255f).toInt()
            // The platform's blur takes a radius where the file gives a spread; this is the platform's own conversion.
            val radius = ((blur - 0.5f) / 0.57735f).coerceAtLeast(0f)
            return Shadow(
                dx = offset?.number("dx") ?: 0f,
                dy = offset?.number("dy") ?: 0f,
                radius = radius,
                color = Color.argb(channel(tint[18]), channel(tint[4]), channel(tint[9]), channel(tint[14])),
            )
        }

        /** Adds the outline of everything a group draws, fills and strokes alike, to [into]. */
        private fun outlineOf(group: Node, style: Style, into: Path) {
            for (child in group.children) {
                when (child.name) {
                    "g" -> outlineOf(child, style.under(child), into)
                    "path", "rect", "circle" -> {
                        val own = style.under(child)
                        val path = geometry(child, own) ?: continue
                        if (own.fill != "none") into.op(path, Path.Op.UNION)
                        if (own.hasStroke && strokeWith(own)) {
                            scratch.rewind()
                            strokePaint.getFillPath(path, scratch)
                            into.op(scratch, Path.Op.UNION)
                        }
                    }
                }
            }
        }

        private fun pointedAt(reference: String): Node? {
            val id = reference.substringAfter("url(#", "").substringBefore(')')
            return if (id.isEmpty()) null else named[id]
        }

        private fun color(text: String): Int? {
            val value = text.trim()
            return when {
                value == "white" -> Color.WHITE
                value == "black" -> Color.BLACK
                value.startsWith("#") && value.length == 7 -> value.substring(1).toIntOrNull(16)?.let { it or OPAQUE }
                value.startsWith("#") && value.length == 4 -> {
                    val r = Character.digit(value[1], 16)
                    val g = Character.digit(value[2], 16)
                    val b = Character.digit(value[3], 16)
                    if (r < 0 || g < 0 || b < 0) null else Color.rgb(r * 17, g * 17, b * 17)
                }
                value.startsWith("rgb") -> {
                    val parts = value.substringAfter('(').substringBefore(')').split(',').mapNotNull { it.trim().toFloatOrNull() }
                    if (parts.size < 3) {
                        null
                    } else {
                        val alpha = (parts.getOrElse(3) { 1f }.coerceIn(0f, 1f) * 255f).toInt()
                        Color.argb(alpha, parts[0].toInt().coerceIn(0, 255), parts[1].toInt().coerceIn(0, 255), parts[2].toInt().coerceIn(0, 255))
                    }
                }
                else -> throw UnreadableStickerException("a colour this reader does not know: $value")
            }
        }
    }

    private const val OPAQUE = 0xFF000000.toInt()

    /** Art is a few hundred units across. Anything far beyond that is not a sticker. */
    private const val MAX_SIDE = 4096f
    private const val MAX_NODES = 20_000
}

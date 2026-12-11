package app.bansho.mcp

import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.Element
import app.bansho.model.FillStyle
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.Links
import app.bansho.model.ShapeKind
import app.bansho.model.StrokeElement
import app.bansho.model.StrokePoints
import app.bansho.model.StrokeStyle
import app.bansho.model.TableElement
import app.bansho.model.TextElement
import app.bansho.model.TextFonts
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import app.bansho.model.folder.FolderFormat
import app.bansho.model.geometry.Shapes
import java.awt.Font
import java.awt.font.FontRenderContext
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Something Claude asked to put on a page, before it becomes ink. */
data class Mark(
    val type: String,
    val x: Float? = null,
    val y: Float? = null,
    val width: Float? = null,
    val height: Float? = null,
    val points: List<Pair<Float, Float>>? = null,
    val color: String? = null,
    val strokeWidth: Float? = null,
    val text: String? = null,
    val label: String? = null,
    val fontSize: Float? = null,
    val fill: String? = null,
    val fillStyle: String? = null,
    val strokeStyle: String? = null,
    val sloppiness: Int? = null,
    val roundEdges: Boolean? = null,
    val opacity: Int? = null,
    val arrowType: String? = null,
    val startHead: String? = null,
    val endHead: String? = null,
    /** A table's cells, row by row. */
    val rows: List<List<String>>? = null,
    /** Whether a table's first row is its headings. */
    val header: Boolean? = null,
    /** The web address of a link or a video. */
    val url: String? = null,
    /** Where a tap on what is drawn leads: a web address, or "page 3" for a page of the notebook. */
    val link: String? = null,
    /** The font typed words are set in, by name: one of [TextFonts]. */
    val font: String? = null,
)

/**
 * Turns marks into the same elements the app makes: shapes and lines become
 * constant-width strokes, exactly as the shape tool draws them, and words
 * become text boxes. On the tablet they erase, select and move like anything
 * written by hand.
 */
class Drawing(
    private val pageId: String,
    private val newId: () -> String,
    private val nextZ: () -> Long,
    private val random: kotlin.random.Random = kotlin.random.Random.Default,
) {

    fun build(mark: Mark): List<Element> {
        val colour = colourOf(mark.color, if (mark.type == HIGHLIGHT) HIGHLIGHTER_YELLOW else INK)
        val width = (mark.strokeWidth ?: DEFAULT_STROKE).also { require(it.isFinite() && it > 0f) { "stroke_width must be above 0" } }
            .coerceIn(BrushSpec.MIN_SIZE, BrushSpec.MAX_SIZE)
        return when (mark.type) {
            RECTANGLE, ELLIPSE, TRIANGLE, DIAMOND -> box(mark) { l, t, r, b ->
                val kind = when (mark.type) {
                    RECTANGLE -> VectorKind.RECTANGLE
                    ELLIPSE -> VectorKind.ELLIPSE
                    TRIANGLE -> VectorKind.TRIANGLE
                    else -> VectorKind.DIAMOND
                }
                listOf(
                    VectorElement(
                        newId(), pageId, nextZ(), kind, look(mark, colour, width, kind != VectorKind.ELLIPSE), seed(),
                        width = r - l, height = b - t, transform = Affine.translation(l, t),
                    ),
                )
            } + label(mark, colour)
            LINE, ARROW -> {
                val points = mark.points ?: throw NotesException("a ${mark.type} needs points: [[x1, y1], [x2, y2], ...]")
                if (points.size < 2) throw NotesException("a ${mark.type} needs at least two points")
                if (points.size > VectorElement.MAX_POINTS) throw NotesException("a ${mark.type} has at most ${VectorElement.MAX_POINTS} points")
                checkPoints(points)
                val (x0, y0) = points.first()
                val type = named(mark.arrowType, LineType.entries.toTypedArray(), "arrow_type", LineType.STRAIGHT)
                val arrow = mark.type == ARROW
                listOf(
                    VectorElement(
                        newId(), pageId, nextZ(), VectorKind.LINE, look(mark, colour, width, false), seed(),
                        points = points.flatMap { (x, y) -> listOf(x - x0, y - y0) }.toFloatArray(),
                        lineType = type,
                        startHead = named(mark.startHead, LineHead.entries.toTypedArray(), "start_head", LineHead.NONE),
                        endHead = named(mark.endHead, LineHead.entries.toTypedArray(), "end_head", if (arrow) LineHead.ARROW else LineHead.NONE),
                        transform = Affine.translation(x0, y0),
                    ),
                ) + label(mark, colour)
            }
            FREEHAND -> {
                val points = mark.points ?: throw NotesException("freehand needs points: [[x1, y1], [x2, y2], ...]")
                if (points.isEmpty()) throw NotesException("freehand needs at least one point")
                checkPoints(points)
                listOf(polyline(points, colour, width, null))
            }
            HIGHLIGHT -> box(mark) { l, t, r, b ->
                // A highlighter stroke is at most as tall as its widest nib; a taller box gets several, one under another.
                val rows = max(1, ceil((b - t) / BrushSpec.MAX_SIZE).toInt())
                val band = ((b - t) / rows).coerceIn(BrushSpec.MIN_SIZE, BrushSpec.MAX_SIZE)
                (0 until rows).map { i ->
                    val y = t + band / 2f + i * band
                    StrokeElement(newId(), pageId, nextZ(), BrushSpec(BrushKind.HIGHLIGHTER, colour, band), straight(l, y, r, y))
                }
            }
            TEXT -> {
                val words = mark.text ?: throw NotesException("text needs \"text\"")
                if (words.isBlank()) throw NotesException("text needs some words")
                val x = mark.x ?: throw NotesException("text needs x and y")
                val y = mark.y ?: throw NotesException("text needs x and y")
                checkPoints(listOf(x to y))
                val size = (mark.fontSize ?: DEFAULT_FONT).coerceIn(TextElement.MIN_FONT_SIZE, TextElement.MAX_FONT_SIZE)
                val boxWidth = mark.width ?: (TextMeasure.widest(words, size) + 2f)
                listOf(textBox(words, x, y, boxWidth, size, colourOf(mark.color, INK), fontOf(mark.font)))
            }
            TABLE -> listOf(table(mark))
            LINK, VIDEO -> listOf(web(mark))
            else -> throw NotesException(
                "unknown type \"${mark.type}\": use ${TYPES.joinToString()}",
            )
        }
    }

    /** How a shape or line looks, from what was asked, the rest as a whiteboard sets it by default. */
    private fun look(mark: Mark, colour: Int, width: Float, corners: Boolean) = VectorStyle(
        strokeColor = colour,
        fillColor = mark.fill?.let { colourOf(it, 0) } ?: 0,
        fillStyle = named(mark.fillStyle, FillStyle.entries.toTypedArray(), "fill_style", FillStyle.SOLID),
        strokeWidth = width,
        strokeStyle = named(mark.strokeStyle, StrokeStyle.entries.toTypedArray(), "stroke_style", StrokeStyle.SOLID),
        roughness = (mark.sloppiness ?: 1).also { if (it !in 0..2) throw NotesException("sloppiness is 0, 1 or 2") },
        roundEdges = corners && (mark.roundEdges ?: true),
        opacity = (mark.opacity ?: 100).also { if (it !in 0..100) throw NotesException("opacity is 0 to 100") },
    )

    private fun seed(): Int = random.nextInt(1, Int.MAX_VALUE)

    private fun <T : Enum<T>> named(text: String?, values: Array<T>, what: String, fallback: T): T {
        if (text == null) return fallback
        val wanted = text.trim().lowercase().replace('_', '-')
        return values.firstOrNull { it.name.lowercase().replace('_', '-') == wanted }
            ?: throw NotesException("\"$text\" is not a $what: use ${values.joinToString { it.name.lowercase().replace('_', '-') }}")
    }

    private fun box(mark: Mark, make: (Float, Float, Float, Float) -> List<Element>): List<Element> {
        val x = mark.x ?: throw NotesException("a ${mark.type} needs x, y, width and height")
        val y = mark.y ?: throw NotesException("a ${mark.type} needs x, y, width and height")
        val w = mark.width ?: throw NotesException("a ${mark.type} needs x, y, width and height")
        val h = mark.height ?: throw NotesException("a ${mark.type} needs x, y, width and height")
        checkPoints(listOf(x to y, (x + w) to (y + h)))
        if (w <= 0f || h <= 0f) throw NotesException("width and height must be above 0")
        return make(x, y, x + w, y + h)
    }

    /**
     * Words for a shape or a line, when it was given a label: centred in a shape;
     * beside a line, clear of it, above it or to its right, at its middle.
     */
    private fun label(mark: Mark, colour: Int): List<Element> {
        val words = mark.label?.takeIf { it.isNotBlank() } ?: return emptyList()
        val size = (mark.fontSize ?: DEFAULT_LABEL_FONT).coerceIn(TextElement.MIN_FONT_SIZE, TextElement.MAX_FONT_SIZE)
        val points = mark.points
        if (points == null) {
            val room = max(TextElement.MIN_SIDE, (mark.width ?: 0f) - 12f)
            val width = min(room, TextMeasure.widest(words, size) + 2f)
            val height = TextMeasure.height(words, width, size)
            val cx = (mark.x ?: 0f) + (mark.width ?: 0f) / 2f
            val cy = (mark.y ?: 0f) + (mark.height ?: 0f) / 2f
            return listOf(textBox(words, cx - width / 2f, cy - height / 2f, width, size, colour))
        }
        val width = min(LINE_LABEL_WIDTH, TextMeasure.widest(words, size) + 2f)
        val height = TextMeasure.height(words, width, size)
        val k = (points.size - 2) / 2
        val (ax, ay) = points[k]
        val (bx, by) = points[k + 1]
        val length = sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay)).coerceAtLeast(0.001f)
        // A normal to the line, turned to point up the page, or right when the line is upright.
        var nx = -(by - ay) / length
        var ny = (bx - ax) / length
        if (ny > 0f || (ny == 0f && nx < 0f)) {
            nx = -nx
            ny = -ny
        }
        // Far enough along the normal that the box does not touch the line.
        val away = kotlin.math.abs(nx) * width / 2f + kotlin.math.abs(ny) * height / 2f + LABEL_GAP
        val cx = (ax + bx) / 2f + nx * away
        val cy = (ay + by) / 2f + ny * away
        return listOf(textBox(words, cx - width / 2f, cy - height / 2f, width, size, colour))
    }

    /**
     * A table as the app makes one: each column as wide as its widest words
     * (or spread over the width asked), each row as tall as its tallest cell.
     */
    private fun table(mark: Mark): TableElement {
        val rows = mark.rows ?: throw NotesException("a table needs rows: [[\"cell\", ...], ...]")
        if (rows.isEmpty() || rows.all { it.isEmpty() }) throw NotesException("a table needs at least one row with a cell in it")
        val columns = rows.maxOf { it.size }
        if (rows.size > TableElement.MAX_ROWS || columns > TableElement.MAX_COLUMNS) {
            throw NotesException("a table has at most ${TableElement.MAX_ROWS} rows and ${TableElement.MAX_COLUMNS} columns")
        }
        val x = mark.x ?: throw NotesException("a table needs x and y")
        val y = mark.y ?: throw NotesException("a table needs x and y")
        checkPoints(listOf(x to y))
        val size = (mark.fontSize ?: DEFAULT_TABLE_FONT).coerceIn(TextElement.MIN_FONT_SIZE, TextElement.MAX_FONT_SIZE)
        val cells = rows.flatMap { row -> List(columns) { c -> row.getOrElse(c) { "" } } }
        val pad = TableElement.PADDING
        val widths = FloatArray(columns) { c ->
            val widest = rows.indices.maxOf { r -> TextMeasure.widest(cells[r * columns + c].ifEmpty { " " }, size) }
            (widest + pad * 2f + 4f).coerceIn(max(TableElement.MIN_COLUMN, size * 3f), MAX_TABLE_COLUMN)
        }
        mark.width?.let { wanted ->
            require(wanted.isFinite() && wanted >= TableElement.MIN_COLUMN * columns) { "a table that narrow cannot hold $columns columns" }
            val scale = wanted / widths.sum()
            for (c in widths.indices) widths[c] = max(TableElement.MIN_COLUMN, widths[c] * scale)
        }
        val heights = FloatArray(rows.size) { r ->
            val lines = (0 until columns).maxOf { c -> TextMeasure.lines(cells[r * columns + c], widths[c] - pad * 2f, size).size }
            max(TableElement.minRowHeight(size), lines * size * TextMeasure.LINE_SPACING + pad * 2f)
        }
        return TableElement(
            newId(), pageId, nextZ(), rows.size, columns, widths, heights, cells, size,
            header = mark.header ?: true,
            color = colourOf(mark.color, INK),
            transform = Affine.translation(x, y),
        )
    }

    /**
     * A web address on the page: linked words, or for a YouTube address a
     * video card the user can play. Nothing is fetched: the words are the
     * title given, or the address itself.
     */
    private fun web(mark: Mark): WebElement {
        val url = mark.url?.let(Links::cleanWeb) ?: throw NotesException("a ${mark.type} needs a url: a web address")
        val x = mark.x ?: throw NotesException("a ${mark.type} needs x and y")
        val y = mark.y ?: throw NotesException("a ${mark.type} needs x and y")
        checkPoints(listOf(x to y))
        val title = (mark.text ?: "").replace('\n', ' ').trim().take(WebElement.MAX_TITLE)
        val video = mark.type == VIDEO
        if (video && Links.youTubeId(url) == null) throw NotesException("a video is a YouTube address; use link for any other")
        val (w, h) = if (video) {
            val wide = (mark.width ?: VIDEO_WIDTH).coerceIn(160f, 640f)
            wide to wide * 9f / 16f + 48f
        } else {
            val words = TextMeasure.width(title.ifEmpty { url }, LINK_FONT)
            (words + LINK_FONT * 1.6f + 4f).coerceAtMost(mark.width ?: 420f).coerceAtLeast(40f) to LINK_FONT * 1.6f
        }
        return WebElement(
            newId(), pageId, nextZ(),
            kind = if (video) WebKind.VIDEO else WebKind.LINK,
            url = url,
            title = title,
            site = Links.site(url),
            width = w,
            height = h,
            transform = Affine.translation(x, y),
        )
    }

    private fun textBox(
        words: String,
        x: Float,
        y: Float,
        width: Float,
        size: Float,
        colour: Int,
        font: String = TextFonts.DEFAULT,
    ): TextElement {
        if (words.toByteArray(Charsets.UTF_8).size > TextElement.MAX_TEXT_BYTES) throw NotesException("that text is too long for one box")
        val w = width.coerceIn(TextElement.MIN_SIDE, TextElement.MAX_SIDE)
        val h = TextMeasure.height(words, w, size).coerceIn(TextElement.MIN_SIDE, TextElement.MAX_SIDE)
        return TextElement(newId(), pageId, nextZ(), words, w, h, size, colour, Affine.translation(x, y), font = font)
    }

    private fun polyline(points: List<Pair<Float, Float>>, colour: Int, width: Float, kind: ShapeKind?) =
        StrokeElement(newId(), pageId, nextZ(), BrushSpec(BrushKind.BALLPOINT, colour, width), resample(points), shape = kind)

    private fun straight(x0: Float, y0: Float, x1: Float, y1: Float) = resample(listOf(x0 to y0, x1 to y1))

    private fun checkPoints(points: List<Pair<Float, Float>>) {
        for ((x, y) in points) {
            if (!x.isFinite() || !y.isFinite() || x < -LIMIT || y < -LIMIT || x > LIMIT || y > LIMIT) {
                throw NotesException("($x, $y) is not a place on a page")
            }
        }
    }

    companion object {
        /** The id of the font named [name], or the plain sans for none. */
        fun fontOf(name: String?): String {
            if (name.isNullOrBlank()) return TextFonts.DEFAULT
            return TextFonts.named(name)?.id
                ?: throw NotesException("there is no font called $name. The fonts: ${TextFonts.ALL.joinToString { it.name }}")
        }

        const val RECTANGLE = "rectangle"
        const val ELLIPSE = "ellipse"
        const val DIAMOND = "diamond"
        const val TRIANGLE = "triangle"
        const val LINE = "line"
        const val ARROW = "arrow"
        const val FREEHAND = "freehand"
        const val HIGHLIGHT = "highlight"
        const val TEXT = "text"
        const val TABLE = "table"
        const val LINK = "link"
        const val VIDEO = "video"

        val TYPES = listOf(RECTANGLE, ELLIPSE, DIAMOND, TRIANGLE, LINE, ARROW, FREEHAND, HIGHLIGHT, TEXT, TABLE, LINK, VIDEO)
        const val DEFAULT_TABLE_FONT = 14f
        private const val MAX_TABLE_COLUMN = 260f
        private const val LINK_FONT = 14f
        private const val VIDEO_WIDTH = 320f

        /** The app's own black ink. */
        const val INK = 0xFF1C2120.toInt()
        const val HIGHLIGHTER_YELLOW = 0xFFFFDF3D.toInt()
        const val DEFAULT_STROKE = 1.8f
        const val DEFAULT_FONT = 16f
        const val DEFAULT_LABEL_FONT = 14f

        /** The widest a line's label grows before it wraps, and its distance from the line. */
        private const val LINE_LABEL_WIDTH = 180f
        private const val LABEL_GAP = 4f

        /** Coordinates beyond this are a mistake, not a place. */
        private const val LIMIT = 20_000f

        /** The inks on the app's pens, by name. */
        val NAMED: Map<String, Int> = mapOf(
            "black" to INK,
            "blue" to 0xFF27479B.toInt(),
            "red" to 0xFFC2382E.toInt(),
            "green" to 0xFF1F7A54.toInt(),
            "orange" to 0xFFE2742B.toInt(),
            "yellow" to 0xFFF2C94C.toInt(),
            "purple" to 0xFF6E52DF.toInt(),
            "magenta" to 0xFFCF4A8F.toInt(),
            "pink" to 0xFFCF4A8F.toInt(),
            "grey" to 0xFF929292.toInt(),
            "gray" to 0xFF929292.toInt(),
            "white" to 0xFFFFFFFF.toInt(),
        )

        fun colourOf(text: String?, fallback: Int): Int {
            if (text == null) return fallback
            NAMED[text.trim().lowercase()]?.let { return it }
            return FolderFormat.parseColour(text.trim())
                ?: throw NotesException("\"$text\" is not a colour: use #RRGGBB or one of ${NAMED.keys.joinToString()}")
        }

        /** Even samples along a polyline, as the shape tool makes them, so the ink engine gets steady input. */
        fun resample(points: List<Pair<Float, Float>>): StrokePoints {
            val builder = StrokePoints.Builder(hasPressure = false, hasTilt = false, hasOrientation = false)
            var t = 0
            fun add(x: Float, y: Float) {
                builder.add(x, y, t)
                t += STEP_MILLIS
            }
            val (startX, startY) = points.first()
            add(startX, startY)
            for (i in 1 until points.size) {
                val (fromX, fromY) = points[i - 1]
                val (toX, toY) = points[i]
                val length = sqrt((toX - fromX) * (toX - fromX) + (toY - fromY) * (toY - fromY))
                val steps = max(1, ceil(length / Shapes.SPACING).toInt())
                for (s in 1..steps) {
                    val f = s.toFloat() / steps
                    add(fromX + (toX - fromX) * f, fromY + (toY - fromY) * f)
                }
            }
            return builder.build()
        }

        private const val STEP_MILLIS = 4
    }
}

/**
 * Sets words the way the app does: the plain sans, lines as wide as the box,
 * broken at spaces, each line 1.25 times the letter size. Used both to size a
 * new text box and to draw one, so the two agree.
 */
object TextMeasure {
    const val LINE_SPACING = 1.25f
    private val context = FontRenderContext(null, true, true)
    private val base = Font(Font.SANS_SERIF, Font.PLAIN, 1)

    fun font(size: Float): Font = base.deriveFont(size)

    fun width(text: String, size: Float): Float = font(size).getStringBounds(text, context).width.toFloat()

    /** The width of the longest line, as the words would stand unwrapped. */
    fun widest(text: String, size: Float): Float = text.split('\n').maxOf { width(it, size) }

    /** The lines the words fall into in a box [boxWidth] wide. */
    fun lines(text: String, boxWidth: Float, size: Float): List<String> {
        val out = ArrayList<String>()
        for (paragraph in text.split('\n')) {
            var line = StringBuilder()
            for (word in paragraph.split(' ')) {
                val tried = if (line.isEmpty()) word else "$line $word"
                if (line.isEmpty() || width(tried, size) <= boxWidth) {
                    line = StringBuilder(tried)
                    continue
                }
                out += line.toString()
                line = StringBuilder(word)
            }
            out += line.toString()
        }
        return out
    }

    fun height(text: String, boxWidth: Float, size: Float): Float =
        max(1, lines(text, boxWidth, size).size) * size * LINE_SPACING
}

package app.bansho.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import app.bansho.model.Affine
import app.bansho.model.Bounds
import app.bansho.model.TableElement
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** A web address on a page, with the picture of its preview when it has one. */
internal class WebItem(override val model: WebElement, private val pixels: Pixels) : PageItem() {
    constructor(model: WebElement, bitmap: Bitmap?) : this(model, Pixels(bitmap))

    val bitmap: Bitmap? get() = pixels.bitmap

    override val matrix: Matrix? = model.transform.toMatrixOrNull()

    override fun withTransform(transform: Affine): WebItem = WebItem(WebCards.resized(model, transform), pixels)

    override fun duplicated(id: String, pageId: String, z: Long, transform: Affine): WebItem =
        WebItem(WebCards.resized(model.copy(id = id, pageId = pageId, z = z), transform), pixels)

    /** The same card leading somewhere else. Its pixels are shared. */
    fun relinked(link: String?): WebItem = WebItem(model.copy(link = link), pixels)

    /** Where a tap plays the video or opens the page, in page points: the whole card. */
    val target: Bounds get() = model.bounds
}

/** A table of typed words on a page. */
internal class TableItem(override val model: TableElement) : PageItem() {
    override val matrix: Matrix? = model.transform.toMatrixOrNull()

    /** Each cell's words, set to wrap within its column, made when first drawn. */
    val layouts: List<StaticLayout> by lazy(LazyThreadSafetyMode.NONE) {
        List(model.rows * model.columns) { i ->
            val row = i / model.columns
            val column = i % model.columns
            Tables.layout(model.cells[i], model.columnWidths[column], model.fontSize, model.color, bold = model.header && row == 0)
        }
    }

    override fun withTransform(transform: Affine): TableItem = TableItem(Tables.resized(model, transform))

    override fun duplicated(id: String, pageId: String, z: Long, transform: Affine): TableItem =
        TableItem(Tables.resized(model.copy(id = id, pageId = pageId, z = z), transform))

    fun withColor(colorArgb: Int): TableItem = TableItem(model.copy(color = colorArgb))
}

/** The same item, leading to [link] instead; null leads nowhere. */
internal fun PageItem.withLink(link: String?): PageItem = when (this) {
    is InkElement -> relinked(link)
    is StickerItem -> StickerItem(model.copy(link = link), art)
    is TextItem -> TextItem(model.copy(link = link))
    is ImageItem -> relinked(link)
    is VectorItem -> VectorItem(model.copy(link = link))
    is WebItem -> relinked(link)
    is TableItem -> TableItem(model.copy(link = link))
}

/** Sizes and draws web cards. */
internal object WebCards {
    /** The box a new card starts in, in page points. */
    fun defaultSize(kind: WebKind, title: String): Pair<Float, Float> = when (kind) {
        WebKind.LINK -> {
            val words = linkPaint(LINK_SIZE).measureText(title.ifEmpty { " " })
            (words + LINK_SIZE * 1.6f + 4f).coerceAtMost(420f) to LINK_SIZE * 1.6f
        }
        WebKind.CARD -> 320f to 96f
        WebKind.VIDEO -> 320f to 180f + 48f
    }

    /**
     * A card moved, turned or enlarged: enlargement goes into its box, so its
     * words stay sharp and the same size; turning and moving stay in the transform.
     */
    fun resized(card: WebElement, transform: Affine): WebElement {
        val sx = kotlin.math.hypot(transform.a, transform.b)
        val sy = kotlin.math.hypot(transform.c, transform.d)
        val angle = kotlin.math.atan2(transform.b, transform.a)
        val placed = Affine(
            kotlin.math.cos(angle) + 0f, kotlin.math.sin(angle) + 0f, -kotlin.math.sin(angle) + 0f, kotlin.math.cos(angle) + 0f,
            transform.e, transform.f,
        )
        return card.copy(
            width = (card.width * sx).coerceIn(WebElement.MIN_SIDE, WebElement.MAX_SIDE),
            height = (card.height * sy).coerceIn(WebElement.MIN_SIDE, WebElement.MAX_SIDE),
            transform = placed,
        )
    }

    private const val LINK_SIZE = 14f
    private val LINK_LIGHT = 0xFF1F5FD0.toInt()
    private val LINK_DARK = 0xFF8AB4FF.toInt()

    private fun linkPaint(size: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        typeface = Typeface.DEFAULT
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val box = RectF()

    /** Draws the card in its own space, its box from (0, 0). Main thread or one drawing thread at a time. */
    @Synchronized
    fun draw(canvas: Canvas, item: WebItem, darkPaper: Boolean) {
        val card = item.model
        when (card.kind) {
            WebKind.LINK -> drawLink(canvas, card, darkPaper)
            WebKind.CARD -> drawCard(canvas, item, darkPaper)
            WebKind.VIDEO -> drawVideo(canvas, item, darkPaper)
        }
    }

    /** The address as linked words: a chain, then the title or the address, underlined. */
    private fun drawLink(canvas: Canvas, card: WebElement, darkPaper: Boolean) {
        val colour = if (darkPaper) LINK_DARK else LINK_LIGHT
        val size = min(LINK_SIZE, card.height / 1.6f)
        val paint = linkPaint(size).apply { color = colour }
        val glyph = size * 1.1f
        drawChain(canvas, glyph / 2f + 1f, card.height / 2f, glyph, colour, halo = false, darkPaper = darkPaper)
        val words = card.title.ifEmpty { card.url }
        val room = max(0f, card.width - glyph - 6f)
        val shown = TextUtils.ellipsize(words, paint, room, TextUtils.TruncateAt.END).toString()
        val baseline = card.height / 2f - (paint.ascent() + paint.descent()) / 2f
        canvas.drawText(shown, glyph + 6f, baseline, paint)
        edge.color = colour
        edge.strokeWidth = max(0.6f, size / 16f)
        val underline = baseline + size * 0.18f
        canvas.drawLine(glyph + 6f, underline, glyph + 6f + paint.measureText(shown), underline, edge)
    }

    private fun drawCard(canvas: Canvas, item: WebItem, darkPaper: Boolean) {
        val card = item.model
        val radius = min(10f, min(card.width, card.height) / 6f)
        box.set(0f, 0f, card.width, card.height)
        fill.color = if (darkPaper) CARD_DARK else CARD_LIGHT
        canvas.drawRoundRect(box, radius, radius, fill)
        val pad = min(10f, card.height / 8f)
        var textLeft = pad
        val bitmap = item.bitmap
        if (bitmap != null && !bitmap.isRecycled) {
            val side = card.height - pad * 2f
            box.set(pad, pad, pad + side, pad + side)
            path.rewind()
            path.addRoundRect(box, radius * 0.6f, radius * 0.6f, Path.Direction.CW)
            canvas.withClip(path) { drawCover(this, bitmap, box) }
            textLeft = pad * 2f + side
        }
        val ink = if (darkPaper) 0xFFF1EFEA.toInt() else 0xFF1B1C20.toInt()
        val quiet = if (darkPaper) 0xFFA29E97.toInt() else 0xFF666A75.toInt()
        val room = max(10f, card.width - textLeft - pad)
        val titleSize = min(13f, card.height / 6.5f)
        val title = text(card.title.ifEmpty { card.site.ifEmpty { card.url } }, room, titleSize, ink, bold = true, lines = 2)
        val about = text(card.description, room, titleSize * 0.85f, quiet, bold = false, lines = 2)
        var y = pad
        canvas.withTranslation(textLeft, y) { title.draw(this) }
        y += title.height + 3f
        if (card.description.isNotEmpty() && y + about.height < card.height - titleSize * 1.4f) {
            canvas.withTranslation(textLeft, y) { about.draw(this) }
        }
        // Where it leads, at the foot: a small chain and the site.
        val siteSize = titleSize * 0.8f
        val siteY = card.height - pad - siteSize * 0.5f
        drawChain(canvas, textLeft + siteSize * 0.55f, siteY, siteSize, quiet, halo = false, darkPaper = darkPaper)
        val sitePaint = linkPaint(siteSize).apply { color = quiet }
        val site = TextUtils.ellipsize(card.site.ifEmpty { card.url }, sitePaint, max(0f, room - siteSize * 1.4f), TextUtils.TruncateAt.END)
        canvas.drawText(site.toString(), textLeft + siteSize * 1.4f, siteY - (sitePaint.ascent() + sitePaint.descent()) / 2f, sitePaint)
        edge.color = if (darkPaper) 0xFF3B3A37.toInt() else 0xFFD9DCE3.toInt()
        edge.strokeWidth = 1f
        box.set(0.5f, 0.5f, card.width - 0.5f, card.height - 0.5f)
        canvas.drawRoundRect(box, radius, radius, edge)
    }

    private fun drawVideo(canvas: Canvas, item: WebItem, darkPaper: Boolean) {
        val card = item.model
        val radius = min(10f, min(card.width, card.height) / 8f)
        box.set(0f, 0f, card.width, card.height)
        fill.color = if (darkPaper) CARD_DARK else CARD_LIGHT
        canvas.drawRoundRect(box, radius, radius, fill)
        val foot = min(48f, card.height * 0.3f)
        val screen = RectF(0f, 0f, card.width, card.height - foot)
        path.rewind()
        path.addRoundRect(screen, floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f), Path.Direction.CW)
        val pictured = item.bitmap?.takeIf { !it.isRecycled }
        canvas.withClip(path) {
            if (pictured != null) {
                drawCover(this, pictured, screen)
            } else {
                fill.color = NO_PICTURE
                drawRect(screen, fill)
            }
        }
        // The play button, its weight a little right of centre, as such a triangle sits: a dark disc with a
        // white triangle over a picture, and the other way round on the plain screen of a video with none.
        val r = min(screen.width(), screen.height()) * 0.14f
        val cx = screen.centerX()
        val cy = screen.centerY()
        fill.color = if (pictured != null) 0xCC000000.toInt() else 0xF2FFFFFF.toInt()
        canvas.drawCircle(cx, cy, r, fill)
        fill.color = if (pictured != null) Color.WHITE else NO_PICTURE
        path.rewind()
        path.moveTo(cx - r * 0.32f, cy - r * 0.45f)
        path.lineTo(cx + r * 0.5f, cy)
        path.lineTo(cx - r * 0.32f, cy + r * 0.45f)
        path.close()
        canvas.drawPath(path, fill)

        val ink = if (darkPaper) 0xFFF1EFEA.toInt() else 0xFF1B1C20.toInt()
        val quiet = if (darkPaper) 0xFFA29E97.toInt() else 0xFF666A75.toInt()
        val pad = 8f
        val titleSize = min(12f, foot / 3.4f)
        val title = text(card.title.ifEmpty { "Video" }, card.width - pad * 2f, titleSize, ink, bold = true, lines = 1)
        canvas.withTranslation(pad, screen.bottom + pad * 0.8f) { title.draw(this) }
        val sitePaint = linkPaint(titleSize * 0.85f).apply { color = quiet }
        canvas.drawText(card.site.ifEmpty { "youtube.com" }, pad, card.height - pad, sitePaint)
        edge.color = if (darkPaper) 0xFF3B3A37.toInt() else 0xFFD9DCE3.toInt()
        edge.strokeWidth = 1f
        box.set(0.5f, 0.5f, card.width - 0.5f, card.height - 0.5f)
        canvas.drawRoundRect(box, radius, radius, edge)
    }

    /** The screen of a video whose picture was never fetched. */
    private const val NO_PICTURE = 0xFF2E2B28.toInt()

    /** The picture filling [into], cut to fit rather than squeezed. */
    private fun drawCover(canvas: Canvas, bitmap: Bitmap, into: RectF) {
        val scale = max(into.width() / bitmap.width, into.height() / bitmap.height)
        val w = into.width() / scale
        val h = into.height() / scale
        val left = (bitmap.width - w) / 2f
        val top = (bitmap.height - h) / 2f
        val src = android.graphics.Rect(left.toInt(), top.toInt(), (left + w).toInt(), (top + h).toInt())
        canvas.drawBitmap(bitmap, src, into, image)
    }

    private fun text(words: String, width: Float, size: Float, colour: Int, bold: Boolean, lines: Int): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            color = colour
        }
        return StaticLayout.Builder.obtain(words, 0, words.length, paint, ceil(width).toInt().coerceAtLeast(1))
            .setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE)
            .build()
    }

    private const val CARD_LIGHT = 0xFFFFFFFF.toInt()
    private const val CARD_DARK = 0xFF26302C.toInt()

    /**
     * A small chain of two links, centred on ([cx], [cy]) and [size] across:
     * the mark of a link. With [halo], a white edge keeps it clear of ink it lies over.
     */
    fun drawChain(canvas: Canvas, cx: Float, cy: Float, size: Float, colour: Int, halo: Boolean, darkPaper: Boolean) {
        val u = size / 16f
        path.rewind()
        // Two rounded links, each tilted forty-five degrees, overlapping in the middle.
        for (sign in floatArrayOf(-1f, 1f)) {
            if (!halo) break
            canvas.withTranslation(cx + sign * 2.6f * u, cy - sign * 2.6f * u) {
                rotate(-45f)
                box.set(-5f * u, -2.6f * u, 5f * u, 2.6f * u)
                edge.color = if (darkPaper) 0xFF1B2421.toInt() else Color.WHITE
                edge.strokeWidth = 4.2f * u
                drawRoundRect(box, 2.6f * u, 2.6f * u, edge)
            }
        }
        for (sign in floatArrayOf(-1f, 1f)) {
            canvas.withTranslation(cx + sign * 2.6f * u, cy - sign * 2.6f * u) {
                rotate(-45f)
                box.set(-5f * u, -2.6f * u, 5f * u, 2.6f * u)
                edge.color = colour
                edge.strokeWidth = 1.7f * u
                drawRoundRect(box, 2.6f * u, 2.6f * u, edge)
            }
        }
    }

    /** The mark drawn at the top right of anything that leads somewhere, in page points: its box. */
    fun badge(bounds: Bounds): RectF {
        val size = BADGE
        return RectF(bounds.right - size * 0.35f, bounds.top - size * 0.65f, bounds.right + size * 0.65f, bounds.top + size * 0.35f)
    }

    const val BADGE = 16f
}

/** Sizes and draws tables. */
internal object Tables {
    private val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ground = Paint(Paint.ANTI_ALIAS_FLAG)

    fun layout(text: String, columnWidth: Float, fontSize: Float, color: Int, bold: Boolean): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSize
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            this.color = color
        }
        val room = max(1f, columnWidth - TableElement.PADDING * 2f)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, ceil(room).toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, TextLayouts.LINE_SPACING)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
    }

    /** The table with every row as tall as its tallest cell needs, never shorter than one line. */
    fun fitted(table: TableElement): TableElement {
        val heights = FloatArray(table.rows) { row ->
            var tallest = TableElement.minRowHeight(table.fontSize)
            for (column in 0 until table.columns) {
                val words = table.cell(row, column)
                if (words.isEmpty()) continue
                val laid = layout(words, table.columnWidths[column], table.fontSize, table.color, bold = table.header && row == 0)
                tallest = max(tallest, laid.height + TableElement.PADDING * 2f)
            }
            tallest
        }
        return if (heights.contentEquals(table.rowHeights)) table else table.copy(rowHeights = heights)
    }

    /** A table enlarged: its columns widen, its words stay their size and its rows fit them again. */
    fun resized(table: TableElement, transform: Affine): TableElement {
        val sx = kotlin.math.hypot(transform.a, transform.b)
        val angle = kotlin.math.atan2(transform.b, transform.a)
        val placed = Affine(
            kotlin.math.cos(angle) + 0f, kotlin.math.sin(angle) + 0f, -kotlin.math.sin(angle) + 0f, kotlin.math.cos(angle) + 0f,
            transform.e, transform.f,
        )
        if (kotlin.math.abs(sx - 1f) < 1e-4f) return table.copy(transform = placed)
        val widths = FloatArray(table.columns) { (table.columnWidths[it] * sx).coerceIn(TableElement.MIN_COLUMN, TableElement.MAX_COLUMN) }
        return fitted(table.copy(columnWidths = widths, transform = placed))
    }

    /** Draws the table in its own space. */
    @Synchronized
    fun draw(canvas: Canvas, item: TableItem, darkPaper: Boolean) {
        val table = item.model
        val width = table.width
        val height = table.height
        if (table.header) {
            ground.color = (table.color and 0x00FFFFFF) or if (darkPaper) 0x26000000 else 0x14000000
            canvas.drawRect(0f, 0f, width, table.rowHeights[0], ground)
        }
        for (row in 0 until table.rows) {
            val top = table.rowTop(row)
            for (column in 0 until table.columns) {
                val left = table.columnLeft(column)
                canvas.withTranslation(left + TableElement.PADDING, top + TableElement.PADDING) {
                    item.layouts[row * table.columns + column].draw(this)
                }
            }
        }
        // Rules: the inside ones light, the frame a little stronger.
        rule.color = (table.color and 0x00FFFFFF) or 0x59000000
        rule.strokeWidth = 0.75f
        var x = 0f
        for (column in 0 until table.columns - 1) {
            x += table.columnWidths[column]
            canvas.drawLine(x, 0f, x, height, rule)
        }
        var y = 0f
        for (row in 0 until table.rows - 1) {
            y += table.rowHeights[row]
            canvas.drawLine(0f, y, width, y, rule)
        }
        rule.color = (table.color and 0x00FFFFFF) or 0x99000000.toInt()
        rule.strokeWidth = 1f
        canvas.drawRoundRect(0f, 0f, width, height, 3f, 3f, rule)
    }
}

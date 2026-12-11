package app.bansho.mcp

import app.bansho.model.BrushKind
import app.bansho.model.Element
import app.bansho.model.FontGroup
import app.bansho.model.ImageElement
import app.bansho.model.Page
import app.bansho.model.Ruling
import app.bansho.model.StickerElement
import app.bansho.model.StrokeElement
import app.bansho.model.StrokeStyle
import app.bansho.model.TableElement
import app.bansho.model.TextElement
import app.bansho.model.TextFonts
import app.bansho.model.VectorElement
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import app.bansho.model.geometry.SketchPath
import app.bansho.model.geometry.Sketcher
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.ImageIO
import kotlin.math.roundToInt
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer

/**
 * Draws a page as a picture for Claude to look at: the paper, any PDF page
 * under it, and everything on it, with a ruler along the top and the left
 * edge counting page points, so what Claude sees can be pointed at.
 *
 * It is drawn for reading, not for print: strokes are drawn from their
 * samples with round ends, close to how the tablet draws them.
 */
class PageRenderer(private val files: (hash: String) -> ByteArray?) {

    /**
     * @param scale pixels per page point.
     * @param rulers draws the rulers.
     * @return the picture as PNG bytes.
     */
    fun render(page: Page, elements: List<Element>, scale: Float, rulers: Boolean = true): ByteArray {
        val gutter = if (rulers) GUTTER else 0
        val width = (page.size.width * scale).roundToInt() + gutter
        val height = (page.size.height * scale).roundToInt() + gutter
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.color = Color.WHITE
            g.fillRect(0, 0, width, height)
            if (rulers) drawRulers(g, page, scale)

            val onPage = g.transform.also { it.translate(gutter.toDouble(), gutter.toDouble()); it.scale(scale.toDouble(), scale.toDouble()) }
            g.transform = onPage
            g.clip(java.awt.geom.Rectangle2D.Float(0f, 0f, page.size.width, page.size.height))
            g.color = Color(page.paper.tone.argb, true)
            g.fill(java.awt.geom.Rectangle2D.Float(0f, 0f, page.size.width, page.size.height))
            page.pdf?.let { drawPdf(g, it.blobHash, it.pageIndex, page, scale) }
            drawRuling(g, page)
            // As in the app, everything in stacking order, highlighter ink included: the newest lies on top.
            for (element in elements) {
                g.transform = onPage
                g.transform(element.transform.toAwt())
                when (element) {
                    is StrokeElement -> drawStroke(g, element, page.paper.tone.dark)
                    is TextElement -> drawText(g, element)
                    is ImageElement -> drawPicture(g, element)
                    is StickerElement -> drawSticker(g, element)
                    is VectorElement -> drawVector(g, element)
                    is WebElement -> drawWeb(g, element)
                    is TableElement -> drawTable(g, element)
                }
            }
        } finally {
            g.dispose()
        }
        val out = ByteArrayOutputStream()
        ImageIO.write(image, "png", out)
        return out.toByteArray()
    }

    private fun drawRulers(g: Graphics2D, page: Page, scale: Float) {
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 10)
        val metrics = g.fontMetrics
        for (point in 0..page.size.width.toInt() step TICK) {
            val x = GUTTER + point * scale
            val major = point % LABEL == 0
            g.color = if (major) RULER_MAJOR else RULER_MINOR
            g.draw(Line2D.Float(x, if (major) GUTTER - 9f else GUTTER - 5f, x, GUTTER.toFloat()))
            if (major && point > 0) {
                val label = point.toString()
                g.drawString(label, x - metrics.stringWidth(label) / 2f, GUTTER - 11f)
            }
        }
        for (point in 0..page.size.height.toInt() step TICK) {
            val y = GUTTER + point * scale
            val major = point % LABEL == 0
            g.color = if (major) RULER_MAJOR else RULER_MINOR
            g.draw(Line2D.Float(if (major) GUTTER - 9f else GUTTER - 5f, y, GUTTER.toFloat(), y))
            if (major && point > 0) {
                val label = point.toString()
                g.drawString(label, GUTTER - 11f - metrics.stringWidth(label), y + metrics.ascent / 2f - 1f)
            }
        }
    }

    private fun drawRuling(g: Graphics2D, page: Page) {
        val ruling = Ruling.of(page.paper.template, page.size)
        if (ruling.isBlank) return
        val tone = page.paper.tone
        g.stroke = BasicStroke(0.5f)
        g.color = Color(tone.rulingArgb, true)
        drawLines(g, ruling.lines)
        g.stroke = BasicStroke(1f)
        g.color = Color(tone.accentRulingArgb, true)
        drawLines(g, ruling.accentLines)
        if (ruling.dotSpacing > 0f) {
            g.color = Color(tone.rulingArgb, true)
            var y = ruling.dotOriginY
            while (y <= page.size.height) {
                var x = ruling.dotOriginX
                while (x <= page.size.width) {
                    g.fill(Ellipse2D.Float(x - 0.75f, y - 0.75f, 1.5f, 1.5f))
                    x += ruling.dotSpacing
                }
                y += ruling.dotSpacing
            }
        }
    }

    private fun drawLines(g: Graphics2D, lines: FloatArray) {
        var i = 0
        while (i + 3 < lines.size) {
            g.draw(Line2D.Float(lines[i], lines[i + 1], lines[i + 2], lines[i + 3]))
            i += 4
        }
    }

    private fun drawPdf(g: Graphics2D, hash: String, index: Int, page: Page, scale: Float) {
        val bytes = files(hash) ?: return missing(g, 0f, 0f, page.size.width, page.size.height, "PDF page not in the folder")
        try {
            Loader.loadPDF(bytes).use { document ->
                if (index !in 0 until document.numberOfPages) return
                val picture = PDFRenderer(document).renderImage(index, scale * PDF_SHARPNESS, ImageType.RGB)
                g.drawImage(
                    picture,
                    AffineTransform.getScaleInstance(
                        page.size.width.toDouble() / picture.width,
                        page.size.height.toDouble() / picture.height,
                    ),
                    null,
                )
            }
        } catch (unreadable: IOException) {
            missing(g, 0f, 0f, page.size.width, page.size.height, "PDF page could not be read")
        }
    }

    private fun drawStroke(g: Graphics2D, stroke: StrokeElement, darkPaper: Boolean) {
        val points = stroke.points
        if (points.size == 0) return
        val brush = stroke.brush
        val highlighter = brush.kind == BrushKind.HIGHLIGHTER
        val colour = Color(brush.colorArgb, false)
        g.color = if (highlighter) {
            Color(colour.red, colour.green, colour.blue, if (darkPaper) HIGHLIGHTER_ALPHA_DARK else HIGHLIGHTER_ALPHA)
        } else {
            colour
        }
        val pressure = points.pressure
        if (points.size == 1) {
            val r = brush.size / 2f
            g.fill(Ellipse2D.Float(points.x[0] - r, points.y[0] - r, brush.size, brush.size))
            return
        }
        if (brush.kind != BrushKind.PEN || pressure == null) {
            // One path, so a translucent highlighter does not darken where its pieces meet.
            val path = Path2D.Float()
            path.moveTo(points.x[0], points.y[0])
            for (i in 1 until points.size) path.lineTo(points.x[i], points.y[i])
            g.stroke = BasicStroke(brush.size, if (highlighter) BasicStroke.CAP_BUTT else BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(path)
            return
        }
        // A pen thins as the pressure lifts.
        for (i in 1 until points.size) {
            val p = (pressure[i - 1] + pressure[i]) / 2f
            g.stroke = BasicStroke(brush.size * (PEN_THINNEST + (1f - PEN_THINNEST) * p.coerceIn(0f, 1f)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(Line2D.Float(points.x[i - 1], points.y[i - 1], points.x[i], points.y[i]))
        }
    }

    private fun drawText(g: Graphics2D, text: TextElement) {
        g.color = Color(text.color, true)
        // The app's own font files are not here: the font is shown by its kind, near enough to read the page by.
        g.font = when (TextFonts.find(text.font)?.group) {
            FontGroup.SERIF -> Font(Font.SERIF, Font.PLAIN, 1).deriveFont(text.fontSize)
            FontGroup.MONO -> Font(Font.MONOSPACED, Font.PLAIN, 1).deriveFont(text.fontSize)
            else -> TextMeasure.font(text.fontSize)
        }
        val ascent = g.getFontMetrics(g.font).ascent
        val lineHeight = text.fontSize * TextMeasure.LINE_SPACING
        // The app centres each letter in its line, a little below the top.
        val firstBaseline = (lineHeight - text.fontSize) / 2f + ascent.toFloat().coerceAtMost(text.fontSize)
        TextMeasure.lines(text.text, text.width, text.fontSize).forEachIndexed { i, line ->
            g.drawString(line, 0f, firstBaseline + i * lineHeight)
        }
    }

    private fun drawPicture(g: Graphics2D, picture: ImageElement) {
        val bytes = files(picture.blob)
        val image = bytes?.let { runCatching { ImageIO.read(it.inputStream()) }.getOrNull() }
            ?: return missing(g, 0f, 0f, picture.width, picture.height, "picture")
        val toBox = AffineTransform.getScaleInstance(picture.width.toDouble() / image.width, picture.height.toDouble() / image.height)
        if (picture.erased.isEmpty()) {
            g.drawImage(image, toBox, null)
            return
        }
        // As in the app: the picture cleared where the eraser has been, so what is beneath shows.
        val clearedImage = java.awt.image.BufferedImage(image.width, image.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val paint = clearedImage.createGraphics()
        try {
            paint.drawImage(image, 0, 0, null)
            paint.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            paint.composite = AlphaComposite.Clear
            paint.transform(AffineTransform.getScaleInstance(image.width / picture.width.toDouble(), image.height / picture.height.toDouble()))
            for (erasure in picture.erased) {
                val path = Path2D.Float()
                path.moveTo(erasure.points[0], erasure.points[1])
                if (erasure.pointCount == 1) path.lineTo(erasure.points[0], erasure.points[1])
                for (i in 1 until erasure.pointCount) path.lineTo(erasure.points[2 * i], erasure.points[2 * i + 1])
                paint.stroke = BasicStroke(erasure.radius * 2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                paint.draw(path)
            }
        } finally {
            paint.dispose()
        }
        g.drawImage(clearedImage, toBox, null)
    }

    /** A shape or a line, from the same hand-drawn geometry the app draws. */
    private fun drawVector(g: Graphics2D, element: VectorElement) {
        val style = element.style
        val sketch = Sketcher.sketch(element)
        val saved = g.composite
        if (style.opacity < 100) g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, style.opacity / 100f)
        sketch.fill?.let {
            g.color = Color(style.fillColor, true)
            g.fill(it.toAwt())
        }
        sketch.hatches?.let {
            g.color = Color(style.fillColor, true)
            g.stroke = BasicStroke(sketch.hatchWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(it.toAwt())
        }
        g.color = Color(style.strokeColor, true)
        val width = if (style.strokeStyle == StrokeStyle.SOLID) style.strokeWidth else style.strokeWidth + 0.5f
        g.stroke = when (style.strokeStyle) {
            StrokeStyle.SOLID -> BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            StrokeStyle.DASHED -> BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, floatArrayOf(8f, 8f + width), 0f)
            StrokeStyle.DOTTED -> BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, floatArrayOf(0.01f, 5f + width * 1.5f), 0f)
        }
        g.draw(sketch.outline.toAwt())
        sketch.solidHeads?.let { g.fill(it.toAwt()) }
        sketch.heads?.let {
            g.stroke = BasicStroke(style.strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(it.toAwt())
        }
        g.composite = saved
    }

    private fun SketchPath.toAwt(): Path2D.Float {
        val path = Path2D.Float()
        forEach(
            move = { x, y -> path.moveTo(x, y) },
            line = { x, y -> path.lineTo(x, y) },
            cubic = { x1, y1, x2, y2, x, y -> path.curveTo(x1, y1, x2, y2, x, y) },
            close = { path.closePath() },
        )
        return path
    }

    /** Stickers are art that comes with the app; here they are a labelled outline of where one sits. */
    private fun drawSticker(g: Graphics2D, sticker: StickerElement) {
        missing(g, 0f, 0f, sticker.width, sticker.height, "sticker: ${sticker.sticker.substringAfter('/').replace('-', ' ')}")
    }

    /** A web address as the app shows it: linked words, a card with its preview, or a video's picture with a play mark. */
    private fun drawWeb(g: Graphics2D, card: WebElement) {
        val title = card.title.ifEmpty { card.url }
        if (card.kind == WebKind.LINK) {
            val size = minOf(14f, card.height / 1.6f)
            g.color = LINK_BLUE
            g.font = TextMeasure.font(size)
            val baseline = card.height / 2f + size * 0.35f
            val left = size * 1.1f + 6f
            g.drawString(clip(title, card.width - left, size), left, baseline)
            g.stroke = BasicStroke(maxOf(0.6f, size / 16f))
            g.draw(Line2D.Float(left, baseline + size * 0.18f, minOf(card.width, left + TextMeasure.width(title, size)), baseline + size * 0.18f))
            g.draw(Ellipse2D.Float(1f, card.height / 2f - size * 0.3f, size * 0.7f, size * 0.6f))
            return
        }
        val box = RoundRectangle2D.Float(0f, 0f, card.width, card.height, 16f, 16f)
        g.color = Color.WHITE
        g.fill(box)
        val picture = card.image?.let(files)?.let { runCatching { ImageIO.read(it.inputStream()) }.getOrNull() }
        val video = card.kind == WebKind.VIDEO
        val foot = if (video) minOf(48f, card.height * 0.3f) else 0f
        val place = if (video) {
            java.awt.geom.Rectangle2D.Float(0f, 0f, card.width, card.height - foot)
        } else {
            java.awt.geom.Rectangle2D.Float(0f, 0f, minOf(card.height, card.width * 0.4f), card.height)
        }
        val saved = g.clip
        g.clip(box)
        if (picture != null) {
            // Cover the place, as the app does: the picture's middle, cropped to its shape.
            val scale = maxOf(place.width / picture.width, place.height / picture.height)
            val dx = place.x + (place.width - picture.width * scale) / 2f
            val dy = place.y + (place.height - picture.height * scale) / 2f
            val savedInner = g.clip
            g.clip(place)
            g.drawImage(picture, AffineTransform(scale.toDouble(), 0.0, 0.0, scale.toDouble(), dx.toDouble(), dy.toDouble()), null)
            g.clip = savedInner
        } else if (video) {
            g.color = VIDEO_SCREEN
            g.fill(place)
        }
        g.clip = saved
        if (video) {
            val r = minOf(place.width, place.height) * 0.14f
            val cx = place.width / 2f
            val cy = place.height / 2f
            g.color = if (picture != null) Color(0, 0, 0, 0xCC) else Color(255, 255, 255, 0xF2)
            g.fill(Ellipse2D.Float(cx - r, cy - r, r * 2f, r * 2f))
            g.color = if (picture != null) Color.WHITE else VIDEO_SCREEN
            g.fill(Path2D.Float().apply { moveTo(cx - r * 0.35f, cy - r * 0.5f); lineTo(cx + r * 0.55f, cy); lineTo(cx - r * 0.35f, cy + r * 0.5f); closePath() })
            g.color = CARD_INK
            g.font = TextMeasure.font(13f).deriveFont(Font.BOLD)
            g.drawString(clip(title, card.width - 20f, 13f), 10f, card.height - foot + 20f)
            g.color = CARD_QUIET
            g.font = TextMeasure.font(11f)
            g.drawString(card.site, 10f, card.height - foot + 37f)
        } else {
            val left = (if (picture != null) place.width else 0f) + 10f
            g.color = CARD_INK
            g.font = TextMeasure.font(13f).deriveFont(Font.BOLD)
            g.drawString(clip(title, card.width - left - 10f, 13f), left, 24f)
            g.color = CARD_QUIET
            g.font = TextMeasure.font(11f)
            g.drawString(clip(card.description, card.width - left - 10f, 11f), left, 42f)
            g.drawString(card.site, left, card.height - 10f)
        }
        g.color = CARD_EDGE
        g.stroke = BasicStroke(1f)
        g.draw(box)
    }

    /** A table as the app draws it: its words in their cells, a tint under the headings, and its rules. */
    private fun drawTable(g: Graphics2D, table: TableElement) {
        val ink = Color(table.color, true)
        if (table.header) {
            g.color = Color(ink.red, ink.green, ink.blue, 0x14)
            g.fill(java.awt.geom.Rectangle2D.Float(0f, 0f, table.width, table.rowHeights[0]))
        }
        val pad = TableElement.PADDING
        val lineHeight = table.fontSize * TextMeasure.LINE_SPACING
        for (r in 0 until table.rows) {
            g.font = TextMeasure.font(table.fontSize).let { if (table.header && r == 0) it.deriveFont(Font.BOLD) else it }
            val ascent = g.getFontMetrics(g.font).ascent.toFloat().coerceAtMost(table.fontSize)
            for (c in 0 until table.columns) {
                g.color = ink
                val x = table.columnLeft(c) + pad
                val y = table.rowTop(r) + pad
                TextMeasure.lines(table.cell(r, c), table.columnWidths[c] - pad * 2f, table.fontSize).forEachIndexed { i, line ->
                    g.drawString(line, x, y + (lineHeight - table.fontSize) / 2f + ascent + i * lineHeight)
                }
            }
        }
        g.stroke = BasicStroke(1f)
        g.color = Color(ink.red, ink.green, ink.blue, 0x59)
        for (c in 1 until table.columns) g.draw(Line2D.Float(table.columnLeft(c), 0f, table.columnLeft(c), table.height))
        for (r in 1 until table.rows) g.draw(Line2D.Float(0f, table.rowTop(r), table.width, table.rowTop(r)))
        g.color = Color(ink.red, ink.green, ink.blue, 0x99)
        g.draw(RoundRectangle2D.Float(0f, 0f, table.width, table.height, 6f, 6f))
    }

    /** As many of [text]'s letters as fit in [width], with an ellipsis when some are left out. */
    private fun clip(text: String, width: Float, size: Float): String {
        if (TextMeasure.width(text, size) <= width) return text
        var end = text.length
        while (end > 0 && TextMeasure.width(text.substring(0, end) + "…", size) > width) end--
        return text.substring(0, end) + "…"
    }

    private fun missing(g: Graphics2D, x: Float, y: Float, w: Float, h: Float, label: String) {
        g.color = PLACEHOLDER
        g.stroke = BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, floatArrayOf(4f, 3f), 0f)
        g.draw(RoundRectangle2D.Float(x, y, w, h, 8f, 8f))
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 1).deriveFont(9f)
        g.drawString(label, x + 4f, y + 12f)
    }

    private fun app.bansho.model.Affine.toAwt() =
        AffineTransform(a.toDouble(), b.toDouble(), c.toDouble(), d.toDouble(), e.toDouble(), f.toDouble())

    companion object {
        private val LINK_BLUE = Color(0x1F5FD0)
        private val VIDEO_SCREEN = Color(0x2E2B28)
        private val CARD_INK = Color(0x1C2120)
        private val CARD_QUIET = Color(0x6B6F76)
        private val CARD_EDGE = Color(0xD9DBDF)

        /** Room for the rulers, in pixels. */
        const val GUTTER = 30

        /** A tick every so many points, and a number on every second tick. */
        private const val TICK = 50
        private const val LABEL = 100

        private const val PEN_THINNEST = 0.35f
        private const val HIGHLIGHTER_ALPHA = 110
        private const val HIGHLIGHTER_ALPHA_DARK = 150

        /** PDF pages are drawn a little sharper than the page, then scaled down. */
        private const val PDF_SHARPNESS = 1.25f

        private val RULER_MAJOR = Color(0x6A, 0x6E, 0x78)
        private val RULER_MINOR = Color(0xB4, 0xB8, 0xC0)
        private val PLACEHOLDER = Color(0x8A, 0x8E, 0x98)
    }
}

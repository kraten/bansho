package app.bansho.ink

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.withMatrix
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import app.bansho.model.Page
import app.bansho.model.Ruling

/**
 * Draws one page: paper, PDF background, ruling and ink.
 *
 * Every method expects the canvas to be set up so that one unit is one page
 * point with the origin at the page's top-left corner. The same painter serves
 * the screen, cover thumbnails and PDF export, so a page looks the same in all
 * three. One instance must only be used from one thread.
 */
internal class PagePainter {
    private val strokes: CanvasStrokeRenderer = CanvasStrokeRenderer.create()
    private val vectors = VectorPainter()

    private val paper = Paint()
    private val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val multiply = Paint().apply { blendMode = BlendMode.MULTIPLY }
    private val missing = Paint(Paint.ANTI_ALIAS_FLAG)

    private val scratch = Matrix()
    private val rect = RectF()

    /**
     * Paper colour, then the PDF page if there is one, then the ruling.
     *
     * @param ruleWidth width of ruled lines in page points.
     */
    fun drawBackground(canvas: Canvas, page: Page, pdfBitmap: Bitmap?, ruleWidth: Float) {
        val width = page.size.width
        val height = page.size.height
        val tone = page.paper.tone

        paper.color = tone.argb
        canvas.drawRect(0f, 0f, width, height, paper)

        if (pdfBitmap != null) {
            rect.set(0f, 0f, width, height)
            canvas.drawBitmap(pdfBitmap, null, rect, image)
        }

        val ruling = Ruling.of(page.paper.template, page.size)
        if (ruling.isBlank) return

        rule.strokeWidth = ruleWidth
        if (ruling.lines.isNotEmpty()) {
            rule.color = tone.rulingArgb
            canvas.drawLines(ruling.lines, rule)
        }
        if (ruling.accentLines.isNotEmpty()) {
            rule.color = tone.accentRulingArgb
            rule.strokeWidth = ruleWidth * ACCENT_RULE_FACTOR
            canvas.drawLines(ruling.accentLines, rule)
        }
        if (ruling.dotSpacing > 0f) {
            dot.color = tone.accentRulingArgb
            val radius = ruleWidth * DOT_RADIUS_FACTOR
            var y = ruling.dotOriginY
            while (y <= height) {
                var x = ruling.dotOriginX
                while (x <= width) {
                    canvas.drawCircle(x, y, radius, dot)
                    x += ruling.dotSpacing
                }
                y += ruling.dotSpacing
            }
        }
    }

    /**
     * Ink and stickers in stacking order, with every highlighter stroke
     * beneath everything else so that highlighting never dulls handwriting.
     *
     * @param pageToScreen the complete transform from page points to device
     *   pixels (ignoring translation). The stroke renderer uses it to size its
     *   anti-aliasing; it is not applied to the canvas here.
     * @param hidden ids to leave out (a live selection draws those itself).
     */
    fun drawInk(
        canvas: Canvas,
        page: Page,
        elements: List<PageItem>,
        fromIndex: Int,
        toIndex: Int,
        pageToScreen: Matrix,
        hidden: Set<String> = emptySet(),
        includeHighlighters: Boolean = true,
    ) {
        val dark = page.paper.tone.dark
        if (includeHighlighters && hasHighlighter(elements, fromIndex, toIndex, hidden)) {
            // On light paper the whole highlighter layer is multiplied into
            // what is underneath it.
            val layered = !dark
            if (layered) {
                rect.set(0f, 0f, page.size.width, page.size.height)
                canvas.saveLayer(rect, multiply)
            }
            for (i in fromIndex until toIndex) {
                val element = elements[i]
                if (element.isHighlighter && element.id !in hidden) {
                    drawElement(canvas, element, dark, pageToScreen)
                }
            }
            if (layered) canvas.restore()
        }
        for (i in fromIndex until toIndex) {
            val element = elements[i]
            if (!element.isHighlighter && element.id !in hidden) {
                drawElement(canvas, element, dark, pageToScreen)
            }
        }
    }

    /** One element, on top of whatever is already on the canvas. */
    fun drawElement(canvas: Canvas, element: PageItem, onDarkPaper: Boolean, pageToScreen: Matrix) {
        val own = element.matrix
        when (element) {
            is InkElement ->
                if (own == null) {
                    strokes.draw(canvas, element.stroke(onDarkPaper), pageToScreen)
                } else {
                    canvas.withMatrix(own) {
                        scratch.set(own)
                        scratch.postConcat(pageToScreen)
                        strokes.draw(this, element.stroke(onDarkPaper), scratch)
                    }
                }
            is StickerItem -> {
                // The art is a recording of lines and curves, replayed into the sticker's box.
                rect.set(0f, 0f, element.model.width, element.model.height)
                if (own == null) {
                    canvas.drawPicture(element.art.picture, rect)
                } else {
                    canvas.withMatrix(own) { drawPicture(element.art.picture, rect) }
                }
            }
            is TextItem -> if (own == null) {
                element.layout.draw(canvas)
            } else {
                canvas.withMatrix(own) { element.layout.draw(this) }
            }
            is ImageItem -> if (own == null) {
                drawPicture(canvas, element)
            } else {
                canvas.withMatrix(own) { drawPicture(this, element) }
            }
            is VectorItem -> if (own == null) {
                vectors.draw(canvas, element)
            } else {
                canvas.withMatrix(own) { vectors.draw(this, element) }
            }
            is WebItem -> if (own == null) {
                WebCards.draw(canvas, element, onDarkPaper)
            } else {
                canvas.withMatrix(own) { WebCards.draw(this, element, onDarkPaper) }
            }
            is TableItem -> if (own == null) {
                Tables.draw(canvas, element, onDarkPaper)
            } else {
                canvas.withMatrix(own) { Tables.draw(this, element, onDarkPaper) }
            }
        }
        // Anything that leads somewhere wears a small chain at its top right. A web card is a link already.
        if (element.model.link != null && element !is WebItem) {
            val badge = WebCards.badge(element.model.bounds)
            WebCards.drawChain(canvas, badge.centerX(), badge.centerY(), WebCards.BADGE * 0.9f, if (onDarkPaper) LINK_DARK else LINK_LIGHT, halo = true, darkPaper = onDarkPaper)
        }
    }

    /** A picture filling its box, or, when its file is missing, the empty frame it would fill. */
    private fun drawPicture(canvas: Canvas, element: ImageItem) {
        rect.set(0f, 0f, element.model.width, element.model.height)
        val bitmap = element.bitmap
        if (bitmap != null && !bitmap.isRecycled) {
            canvas.drawBitmap(bitmap, null, rect, image)
        } else {
            missing.style = Paint.Style.FILL
            missing.color = MISSING_FILL
            canvas.drawRect(rect, missing)
            missing.style = Paint.Style.STROKE
            missing.strokeWidth = 1f
            missing.color = MISSING_EDGE
            canvas.drawRect(rect, missing)
        }
    }

    private fun hasHighlighter(
        elements: List<PageItem>,
        fromIndex: Int,
        toIndex: Int,
        hidden: Set<String>,
    ): Boolean {
        for (i in fromIndex until toIndex) {
            if (elements[i].isHighlighter && elements[i].id !in hidden) return true
        }
        return false
    }

    companion object {
        /** Ruled line width on paper, in points, when not limited by the screen. */
        const val RULE_WIDTH = 0.6f
        private const val ACCENT_RULE_FACTOR = 1.6f
        private const val DOT_RADIUS_FACTOR = 1.25f
        private const val MISSING_FILL = 0xFFECEEF1.toInt()
        private const val LINK_LIGHT = 0xFF1F5FD0.toInt()
        private const val LINK_DARK = 0xFF8AB4FF.toInt()
        private const val MISSING_EDGE = 0xFFC3C7D1.toInt()
    }
}

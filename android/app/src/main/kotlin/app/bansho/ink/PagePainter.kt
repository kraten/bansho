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
    /** The ink engine's own renderer, made for the first stroke: a page without ink is drawn without the engine. */
    private val strokes: CanvasStrokeRenderer by lazy(LazyThreadSafetyMode.NONE) { CanvasStrokeRenderer.create() }
    private val vectors = VectorPainter()

    private val paper = Paint()
    private val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val multiply = Paint().apply { blendMode = BlendMode.MULTIPLY }
    private val missing = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        blendMode = BlendMode.CLEAR
    }

    private val scratch = Matrix()
    private val rect = RectF()
    private val layerStrokes = ArrayList<PageItem>()
    private val layerArea = RectF()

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
     * Everything on the page in stacking order, the newest on top, a
     * highlighter included: a stroke of it laid over a shape tints it.
     *
     * A highlighter is see-through, so where it crosses itself or another
     * pass the colour deepens, as a real one does. On light paper each run of
     * highlighter strokes is multiplied into what is beneath it, so words
     * under it stay fully dark.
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
    ) {
        val dark = page.paper.tone.dark
        var i = fromIndex
        while (i < toIndex) {
            val element = elements[i]
            when {
                element.id in hidden -> i++
                element.isHighlighter && !dark -> i = drawHighlights(canvas, elements, i, toIndex, pageToScreen, hidden)
                else -> {
                    drawElement(canvas, element, dark, pageToScreen)
                    i++
                }
            }
        }
    }

    /**
     * The highlighter strokes that come one after another from [start], drawn
     * together and multiplied into the page beneath. Returns where the run ended.
     */
    private fun drawHighlights(
        canvas: Canvas,
        elements: List<PageItem>,
        start: Int,
        end: Int,
        pageToScreen: Matrix,
        hidden: Set<String>,
    ): Int {
        layerStrokes.clear()
        layerArea.setEmpty()
        var i = start
        while (i < end) {
            val element = elements[i]
            if (element.id in hidden) {
                i++
                continue
            }
            if (!element.isHighlighter) break
            val bounds = element.model.bounds
            layerArea.union(bounds.left, bounds.top, bounds.right, bounds.bottom)
            layerStrokes += element
            i++
        }
        if (layerStrokes.isNotEmpty()) {
            canvas.saveLayer(layerArea, multiply)
            for (stroke in layerStrokes) drawElement(canvas, stroke, false, pageToScreen)
            canvas.restore()
        }
        return i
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

    /**
     * A picture filling its box, cleared where the eraser has been, or, when
     * its file is missing, the empty frame it would fill.
     */
    private fun drawPicture(canvas: Canvas, element: ImageItem) {
        rect.set(0f, 0f, element.model.width, element.model.height)
        val bitmap = element.bitmap
        if (bitmap != null && !bitmap.isRecycled) {
            val erasures = element.erasures
            if (erasures.isEmpty()) {
                canvas.drawBitmap(bitmap, null, rect, image)
            } else {
                // The picture on a layer of its own, the eraser's paths cleared out of it, so what is beneath shows.
                canvas.saveLayer(rect, null)
                canvas.drawBitmap(bitmap, null, rect, image)
                for ((path, radius) in erasures) {
                    clear.strokeWidth = radius * 2f
                    canvas.drawPath(path, clear)
                }
                canvas.restore()
            }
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

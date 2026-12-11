package app.bansho.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RenderNode
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * The recorded drawing of one page, kept between frames.
 *
 * Replaying a recorded list costs the main thread nothing, so panning and
 * zooming a page with thousands of strokes never re-walks them. The page is
 * split into three recordings so that the common events each redo as little as
 * possible:
 *
 * - background: paper, PDF bitmap, ruling. Redone when a sharper PDF bitmap
 *   arrives or the paper changes.
 * - base: all ink up to some point. Redone on erase, undo, selection and when
 *   the zoom settles at a new level.
 * - tail: the few strokes written since the base was recorded. Writing a
 *   stroke redoes only this.
 */
internal class PageLayer {
    private val background = RenderNode("bansho-paper")
    private val base = RenderNode("bansho-ink")
    private val tail = RenderNode("bansho-ink-tail")

    private var backgroundVersion = -1
    private var backgroundBitmap: Bitmap? = null
    private var backgroundScale = 0f

    private var mutationVersion = -1
    private var appendVersion = -1
    private var inkScale = 0f
    private var baseCount = 0
    private var recordedCount = 0

    private val pageToScreen = Matrix()

    /**
     * Draws the page. The canvas must already map page points to the screen.
     *
     * @param scale screen pixels per page point right now.
     * @param settled false while a pinch is in flight. Stale recordings are
     *   replayed at the new zoom instead of being redone every frame.
     */
    fun draw(
        canvas: Canvas,
        entry: PageEntry,
        painter: PagePainter,
        scale: Float,
        settled: Boolean,
        pdfBitmap: Bitmap?,
    ) {
        val page = entry.page
        val width = ceil(page.size.width).toInt()
        val height = ceil(page.size.height).toInt()

        val backgroundStale = backgroundVersion != entry.backgroundVersion ||
            backgroundBitmap !== pdfBitmap ||
            !background.hasDisplayList() ||
            (settled && scaleChanged(backgroundScale, scale))
        if (backgroundStale) {
            background.setPosition(0, 0, width, height)
            val recording = background.beginRecording()
            try {
                recording.clipRect(0f, 0f, page.size.width, page.size.height)
                // Never thinner than one device pixel, so rules stay visible zoomed out.
                painter.drawBackground(recording, page, pdfBitmap, max(PagePainter.RULE_WIDTH, 1f / scale))
            } finally {
                background.endRecording()
            }
            backgroundVersion = entry.backgroundVersion
            backgroundBitmap = pdfBitmap
            backgroundScale = scale
        }
        canvas.drawRenderNode(background)

        val elements = entry.elements
        val count = elements.size
        val needFull = mutationVersion != entry.mutationVersion ||
            !base.hasDisplayList() ||
            count < recordedCount ||
            (settled && scaleChanged(inkScale, scale)) ||
            (count - baseCount > TAIL_LIMIT && settled) ||
            appendedHighlighter(elements, recordedCount, count)

        if (needFull) {
            val recordScale = if (settled || inkScale == 0f) scale else inkScale
            pageToScreen.setScale(recordScale, recordScale)
            base.setPosition(0, 0, width, height)
            val recording = base.beginRecording()
            try {
                recording.clipRect(0f, 0f, page.size.width, page.size.height)
                painter.drawInk(recording, page, elements, 0, count, pageToScreen, entry.hidden)
            } finally {
                base.endRecording()
            }
            tail.discardDisplayList()
            mutationVersion = entry.mutationVersion
            appendVersion = entry.appendVersion
            inkScale = recordScale
            baseCount = count
            recordedCount = count
        } else if (appendVersion != entry.appendVersion || count != recordedCount) {
            pageToScreen.setScale(inkScale, inkScale)
            tail.setPosition(0, 0, width, height)
            val recording = tail.beginRecording()
            try {
                recording.clipRect(0f, 0f, page.size.width, page.size.height)
                // A highlighter never lands here: one written since the base was made redoes the base,
                // because it must multiply into everything beneath it.
                painter.drawInk(recording, page, elements, baseCount, count, pageToScreen, entry.hidden)
            } finally {
                tail.endRecording()
            }
            appendVersion = entry.appendVersion
            recordedCount = count
        }

        canvas.drawRenderNode(base)
        if (tail.hasDisplayList()) canvas.drawRenderNode(tail)
    }

    /** Frees the recordings. The layer can be drawn again afterwards. */
    fun release() {
        background.discardDisplayList()
        base.discardDisplayList()
        tail.discardDisplayList()
        backgroundBitmap = null
        backgroundVersion = -1
        mutationVersion = -1
        inkScale = 0f
        baseCount = 0
        recordedCount = 0
    }

    private fun appendedHighlighter(elements: List<PageItem>, from: Int, to: Int): Boolean {
        for (i in from until to) if (elements[i].isHighlighter) return true
        return false
    }

    private fun scaleChanged(recorded: Float, current: Float): Boolean =
        recorded == 0f || abs(recorded - current) > recorded * SCALE_TOLERANCE

    private companion object {
        /** New strokes are folded into the base recording once there are this many. */
        const val TAIL_LIMIT = 48
        const val SCALE_TOLERANCE = 0.01f
    }
}

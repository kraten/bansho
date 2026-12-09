package app.bansho.model.layout

import app.bansho.model.Bounds
import app.bansho.model.PageSize
import kotlin.math.max

/**
 * Where each page sits in the document. All values are page points.
 *
 * Down the page (the default), pages are stacked top to bottom with a gap
 * between them and centred on the vertical axis x = 0, so pages of different
 * widths (a mixed PDF, say) line up down the middle.
 *
 * Across ([horizontal]), pages stand side by side from x = 0 with a gap
 * between them, each centred on the height of the tallest, so a swipe turns
 * from one to the next like the leaves of a book.
 */
class PageLayout(
    sizes: List<PageSize>,
    val gap: Float = DEFAULT_GAP,
    val horizontal: Boolean = false,
) {
    private val widths = FloatArray(sizes.size) { sizes[it].width }
    private val heights = FloatArray(sizes.size) { sizes[it].height }

    /** Where each page starts along the way pages follow each other: its top down the page, its left across. */
    private val starts = FloatArray(sizes.size)

    val pageCount: Int get() = widths.size

    /** Width of the widest page, or 0 for an empty document. */
    val maxWidth: Float

    /** Height of the tallest page, or 0 for an empty document. */
    val maxHeight: Float

    /** Height of the whole document: the stack and its gaps down the page, the tallest page across. */
    val totalHeight: Float

    /** Width of the whole document: the widest page down the page, the row and its gaps across. */
    val totalWidth: Float

    init {
        var along = 0f
        var widest = 0f
        var tallest = 0f
        for (i in widths.indices) {
            starts[i] = along
            along += if (horizontal) widths[i] else heights[i]
            if (i < widths.lastIndex) along += gap
            widest = max(widest, widths[i])
            tallest = max(tallest, heights[i])
        }
        maxWidth = widest
        maxHeight = tallest
        totalHeight = if (horizontal) tallest else along
        totalWidth = if (horizontal) along else widest
    }

    /** The box that contains every page. */
    val bounds: Bounds
        get() = when {
            pageCount == 0 -> Bounds.EMPTY
            horizontal -> Bounds(0f, 0f, totalWidth, maxHeight)
            else -> Bounds(-maxWidth / 2f, 0f, maxWidth / 2f, totalHeight)
        }

    fun top(index: Int): Float = if (horizontal) (maxHeight - heights[index]) / 2f else starts[index]

    fun left(index: Int): Float = if (horizontal) starts[index] else -widths[index] / 2f

    fun width(index: Int): Float = widths[index]

    fun height(index: Int): Float = heights[index]

    fun pageBounds(index: Int): Bounds =
        Bounds(left(index), top(index), left(index) + widths[index], top(index) + heights[index])

    /**
     * The page under a document point, or -1 when the point is in a gap, beside
     * a narrower page, or outside the document.
     */
    fun pageAt(docX: Float, docY: Float): Int {
        val index = nearestPageAt(docX, docY)
        if (index < 0) return -1
        return if (pageBounds(index).contains(docX, docY)) index else -1
    }

    /** The page nearest to a document point, along the way pages follow each other, or -1 when empty. */
    fun nearestPageAt(docX: Float, docY: Float): Int = nearestPage(if (horizontal) docX else docY)

    /**
     * The page whose span along the way pages follow each other is closest to
     * [along] (a y down the page, an x across), or -1 when empty.
     */
    fun nearestPage(along: Float): Int {
        if (pageCount == 0) return -1
        // Binary search for the last page that starts at or before the point.
        var lo = 0
        var hi = pageCount - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (starts[mid] <= along) lo = mid else hi = mid - 1
        }
        // The point may be in the gap after page `lo`: pick whichever is nearer.
        if (lo < pageCount - 1) {
            val end = starts[lo] + length(lo)
            if (along > end && starts[lo + 1] - along < along - end) return lo + 1
        }
        return lo
    }

    /**
     * Indices of the pages that overlap a span along the way pages follow each
     * other (top to bottom down the page, left to right across), as an
     * inclusive range. Empty when nothing overlaps.
     */
    fun visiblePages(from: Float, to: Float): IntRange {
        val total = if (horizontal) totalWidth else totalHeight
        if (pageCount == 0 || to < 0f || from > total) return IntRange.EMPTY
        var first = nearestPage(from)
        if (starts[first] + length(first) < from && first < pageCount - 1) first++
        var last = first
        while (last < pageCount - 1 && starts[last + 1] <= to) last++
        if (starts[first] > to) return IntRange.EMPTY
        return first..last
    }

    /** The extent of a page along the way pages follow each other. */
    private fun length(index: Int): Float = if (horizontal) widths[index] else heights[index]

    companion object {
        const val DEFAULT_GAP = 14f
    }
}

package app.bansho.model.layout

import app.bansho.model.Bounds

/**
 * The view onto the document: `view = document * scale + offset`.
 *
 * [scale] is screen pixels per page point. All pan and zoom maths lives here,
 * free of any UI toolkit, so it is unit tested and shared in spirit with the
 * other platforms.
 */
data class Camera(val scale: Float, val offsetX: Float, val offsetY: Float) {

    fun toViewX(docX: Float): Float = docX * scale + offsetX

    fun toViewY(docY: Float): Float = docY * scale + offsetY

    fun toDocX(viewX: Float): Float = (viewX - offsetX) / scale

    fun toDocY(viewY: Float): Float = (viewY - offsetY) / scale

    /** Moves the view by a distance measured in screen pixels. */
    fun panned(dx: Float, dy: Float): Camera = copy(offsetX = offsetX + dx, offsetY = offsetY + dy)

    /**
     * Changes the zoom to [newScale] while keeping the document point under
     * the screen position ([focusX], [focusY]) exactly where it is. This is
     * what makes a pinch feel anchored to the fingers.
     */
    fun zoomedTo(newScale: Float, focusX: Float, focusY: Float): Camera {
        val docX = toDocX(focusX)
        val docY = toDocY(focusY)
        return Camera(newScale, focusX - docX * newScale, focusY - docY * newScale)
    }

    /**
     * Keeps the document on screen.
     *
     * On an axis where the content is smaller than the view it is centred
     * (horizontally) or pinned to the top inset (vertically). Where it is
     * larger, panning stops when an edge of the content reaches the matching
     * edge of the view, less the insets.
     */
    fun clamped(
        content: Bounds,
        viewWidth: Float,
        viewHeight: Float,
        insetTop: Float = 0f,
        insetBottom: Float = 0f,
        insetSide: Float = 0f,
    ): Camera {
        if (content.isEmpty) return this
        val contentWidth = content.width * scale
        val contentHeight = content.height * scale
        val availableWidth = viewWidth - insetSide * 2f
        val availableHeight = viewHeight - insetTop - insetBottom

        val x = if (contentWidth <= availableWidth) {
            viewWidth / 2f - content.centerX * scale
        } else {
            val max = insetSide - content.left * scale
            val min = viewWidth - insetSide - content.right * scale
            offsetX.coerceIn(min, max)
        }
        val y = if (contentHeight <= availableHeight) {
            insetTop - content.top * scale
        } else {
            val max = insetTop - content.top * scale
            val min = viewHeight - insetBottom - content.bottom * scale
            offsetY.coerceIn(min, max)
        }
        return Camera(scale, x, y)
    }

    companion object {
        /** The zoom at which [contentWidth] exactly fills the view between the side insets. */
        fun fitWidthScale(contentWidth: Float, viewWidth: Float, insetSide: Float = 0f): Float {
            val available = viewWidth - insetSide * 2f
            if (contentWidth <= 0f || available <= 0f) return 1f
            return available / contentWidth
        }
    }
}

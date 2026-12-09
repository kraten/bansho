package app.bansho.ink

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import app.bansho.model.Affine
import app.bansho.model.ImageElement
import app.bansho.model.TextElement
import kotlin.math.ceil

/** Typed words on a page, with their layout, made when first drawn and kept. */
internal class TextItem(override val model: TextElement) : PageItem() {
    override val matrix: Matrix? = model.transform.toMatrixOrNull()

    val layout: StaticLayout by lazy(LazyThreadSafetyMode.NONE) {
        TextLayouts.layout(model.text, model.width, model.fontSize, model.color)
    }

    override fun withTransform(transform: Affine): TextItem = TextItem(model.copy(transform = transform))

    override fun duplicated(id: String, pageId: String, z: Long, transform: Affine): TextItem =
        TextItem(model.copy(id = id, pageId = pageId, z = z, transform = transform))

    fun withColor(colorArgb: Int): TextItem = TextItem(model.copy(color = colorArgb))
}

/** A picture on a page, with its pixels, or null when the picture file is missing. */
internal class ImageItem(override val model: ImageElement, val bitmap: Bitmap?) : PageItem() {
    override val matrix: Matrix? = model.transform.toMatrixOrNull()

    override fun withTransform(transform: Affine): ImageItem = ImageItem(model.copy(transform = transform), bitmap)

    override fun duplicated(id: String, pageId: String, z: Long, transform: Affine): ImageItem =
        ImageItem(model.copy(id = id, pageId = pageId, z = z, transform = transform), bitmap)
}

/**
 * How typed words are set: the system's plain sans, in lines as wide as the
 * box, with no extra room above the first line or below the last, so a box
 * is exactly as tall as its words. The box being typed in is set the same
 * way, so the words do not move when typing ends.
 */
internal object TextLayouts {
    val typeface: Typeface = Typeface.DEFAULT

    /** Line height as a share of the letter size. */
    const val LINE_SPACING = 1.25f

    fun paint(fontSize: Float, color: Int): TextPaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
        typeface = this@TextLayouts.typeface
        textSize = fontSize
        this.color = color
    }

    fun layout(text: String, width: Float, fontSize: Float, color: Int): StaticLayout {
        val paint = paint(fontSize, color)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, ceil(width).toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, LINE_SPACING)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
    }

    /** How tall the words stand in a box of [width], never less than one line. */
    fun height(text: String, width: Float, fontSize: Float): Float {
        val laid = layout(text.ifEmpty { " " }, width, fontSize, 0xFF000000.toInt())
        return laid.height.toFloat().coerceAtLeast(fontSize * LINE_SPACING)
    }
}

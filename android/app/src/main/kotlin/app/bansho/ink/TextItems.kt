package app.bansho.ink

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import app.bansho.model.Affine
import app.bansho.model.ImageElement
import app.bansho.model.TextAlign
import app.bansho.model.TextElement
import app.bansho.model.TextFonts
import app.bansho.model.TextLook
import kotlin.math.ceil
import kotlin.math.max

/** Typed words on a page, with their layout, made when first drawn and kept. */
internal class TextItem(override val model: TextElement) : PageItem() {
    override val matrix: Matrix? = model.transform.toMatrixOrNull()

    val layout: StaticLayout by lazy(LazyThreadSafetyMode.NONE) {
        TextLayouts.layout(model.text, model.width, model.fontSize, model.color, model.font, model.look)
    }

    override fun withTransform(transform: Affine): TextItem = TextItem(model.copy(transform = transform))

    override fun duplicated(id: String, pageId: String, z: Long, transform: Affine): TextItem =
        TextItem(model.copy(id = id, pageId = pageId, z = z, transform = transform))

    fun withColor(colorArgb: Int): TextItem = TextItem(model.copy(color = colorArgb))

    /**
     * The same words restyled by [change], the box fitted to them again: as
     * wide as its longest line when its width follows its words, and always
     * as tall as they stand.
     */
    fun restyled(change: (TextElement) -> TextElement): TextItem = TextItem(TextLayouts.fitted(change(model)))
}

/** A picture on a page, with its pixels, or null when the picture file is missing. */
internal class ImageItem(override val model: ImageElement, private val pixels: Pixels) : PageItem() {
    constructor(model: ImageElement, bitmap: Bitmap?) : this(model, Pixels(bitmap))

    val bitmap: Bitmap? get() = pixels.bitmap

    override val matrix: Matrix? = model.transform.toMatrixOrNull()

    override fun withTransform(transform: Affine): ImageItem = ImageItem(model.copy(transform = transform), pixels)

    override fun duplicated(id: String, pageId: String, z: Long, transform: Affine): ImageItem =
        ImageItem(model.copy(id = id, pageId = pageId, z = z, transform = transform), pixels)

    /** The same picture with more of it erased. Its pixels are shared. */
    fun erased(model: ImageElement): ImageItem = ImageItem(model, pixels)

    /** The same picture leading somewhere else. Its pixels are shared. */
    fun relinked(link: String?): ImageItem = ImageItem(model.copy(link = link), pixels)

    /** Where the eraser has been, as paths in the picture's own box, worked out once. */
    val erasures: List<Pair<Path, Float>> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        model.erased.map { erasure ->
            val path = Path()
            path.moveTo(erasure.points[0], erasure.points[1])
            // One point clears a dot: a line of no length, drawn with round ends.
            if (erasure.pointCount == 1) path.lineTo(erasure.points[0], erasure.points[1])
            for (i in 1 until erasure.pointCount) path.lineTo(erasure.points[2 * i], erasure.points[2 * i + 1])
            path to erasure.radius
        }
    }
}

/**
 * How typed words are set: in the box's font (the system's plain sans unless
 * another was chosen), in lines as wide as the box, with no extra room above
 * the first line or below the last, so a box is exactly as tall as its words.
 * The box being typed in is set the same way, so the words do not move when
 * typing ends.
 */
internal object TextLayouts {
    /**
     * The face of the font [id] in the weight and slant of [look]. A font the
     * app carries in one weight is made bold and slanted by drawing it so.
     */
    fun typeface(id: String = TextFonts.DEFAULT, look: TextLook = TextLook.PLAIN): Typeface {
        val base = FontFaces.typeface(id)
        val style = when {
            look.bold && look.italic -> Typeface.BOLD_ITALIC
            look.bold -> Typeface.BOLD
            look.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return if (style == Typeface.NORMAL) base else Typeface.create(base, style)
    }

    /** Line height as a share of the letter size. */
    const val LINE_SPACING = 1.25f

    fun paint(fontSize: Float, color: Int, font: String = TextFonts.DEFAULT, look: TextLook = TextLook.PLAIN): TextPaint =
        TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            typeface = typeface(font, look)
            textSize = fontSize
            this.color = color
            isUnderlineText = look.underline
            isStrikeThruText = look.strike
        }

    fun alignment(look: TextLook): Layout.Alignment = when (look.align) {
        TextAlign.START -> Layout.Alignment.ALIGN_NORMAL
        TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
        TextAlign.END -> Layout.Alignment.ALIGN_OPPOSITE
    }

    fun layout(
        text: String,
        width: Float,
        fontSize: Float,
        color: Int,
        font: String = TextFonts.DEFAULT,
        look: TextLook = TextLook.PLAIN,
    ): StaticLayout {
        val paint = paint(fontSize, color, font, look)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, ceil(width).toInt().coerceAtLeast(1))
            .setAlignment(alignment(look))
            .setIncludePad(false)
            .setLineSpacing(0f, LINE_SPACING)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
    }

    /** How tall the words stand in a box of [width], never less than one line. */
    fun height(text: String, width: Float, fontSize: Float, font: String = TextFonts.DEFAULT, look: TextLook = TextLook.PLAIN): Float {
        val laid = layout(text.ifEmpty { " " }, width, fontSize, 0xFF000000.toInt(), font, look)
        return laid.height.toFloat().coerceAtLeast(fontSize * LINE_SPACING)
    }

    /** How wide the words stand unwrapped: their longest line, with a hair to spare, and never less than one letter. */
    fun naturalWidth(text: String, fontSize: Float, font: String = TextFonts.DEFAULT, look: TextLook = TextLook.PLAIN): Float {
        val paint = paint(fontSize, 0xFF000000.toInt(), font, look)
        val widest = text.split('\n').maxOf { line -> Layout.getDesiredWidth(line, paint) }
        return max(widest + fontSize * 0.08f + 1f, fontSize * 0.6f)
    }

    /**
     * [element] fitted to its words: a box whose width follows them is made
     * as wide as its longest line, up to [maxWidth]; every box is made as tall
     * as its words stand.
     */
    fun fitted(element: TextElement, maxWidth: Float = TextElement.MAX_SIDE): TextElement {
        val width = if (element.autoWidth) {
            naturalWidth(element.text, element.fontSize, element.font, element.look)
                .coerceIn(TextElement.MIN_SIDE, max(TextElement.MIN_SIDE, maxWidth))
        } else {
            element.width
        }
        val height = height(element.text, width, element.fontSize, element.font, element.look)
            .coerceIn(TextElement.MIN_SIDE, TextElement.MAX_SIDE)
        return element.copy(width = width, height = height)
    }
}

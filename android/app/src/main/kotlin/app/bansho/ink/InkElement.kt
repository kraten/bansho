package app.bansho.ink

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.ink.strokes.Stroke
import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.Element
import app.bansho.model.ImageElement
import app.bansho.model.Page
import app.bansho.model.StickerElement
import app.bansho.model.StrokeCodec
import app.bansho.model.StrokeElement
import app.bansho.model.TableElement
import app.bansho.model.TextElement
import app.bansho.model.VectorElement
import app.bansho.model.WebElement
import app.bansho.pictures.PictureSource
import app.bansho.stickers.StickerArt
import app.bansho.stickers.StickerShelf
import java.lang.ref.WeakReference

/**
 * Something on a page, paired with what it takes to draw it: a stroke with its
 * mesh, or a sticker with its art. [model] is the truth that gets saved.
 */
internal sealed class PageItem {
    abstract val model: Element

    val id: String get() = model.id

    /** The element's own transform as a platform matrix, or null when it has none. */
    abstract val matrix: Matrix?

    /** Highlighter ink is multiplied into what is beneath it, not painted over it. */
    open val isHighlighter: Boolean get() = false

    /** The same thing moved or scaled. */
    abstract fun withTransform(transform: Affine): PageItem

    /** A copy under a new identity, for duplicate and paste. */
    abstract fun duplicated(id: String, pageId: String, z: Long, transform: Affine): PageItem
}

/** The stored file whose picture this shows: a picture's own, or that of a web card's preview. Null for anything else. */
internal val Element.pictureFile: String?
    get() = when (this) {
        is ImageElement -> blob
        is WebElement -> image
        else -> null
    }

/**
 * The pixels of a stored picture, or null while its file is not on this
 * device. Everything showing one missing file shares one of these, items in
 * the undo history too, so once the file arrives they all have it.
 */
internal class Pixels(@Volatile var bitmap: Bitmap?)

/** Builds what a page shows from what is stored. Safe to use off the main thread. */
internal class PageItems(
    private val stickers: StickerShelf,
    private val pictures: PictureSource = PictureSource.NONE,
) {
    /** The pictures something was built without, by file, for as long as anything still shows them. */
    private val missing = HashMap<String, WeakReference<Pixels>>()

    /**
     * The drawable form of a stored element, or null when it cannot be
     * drawn: a stroke with no samples, or a sticker this version of the app
     * does not carry. Such an element is left alone in storage. A picture
     * whose file is missing is still shown, as an empty frame, so it can be
     * found and taken away.
     */
    fun create(model: Element): PageItem? = when (model) {
        is StrokeElement -> InkElement.create(model)
        is StickerElement -> stickers.art(model.sticker, model.tint)?.let { StickerItem(model, it) }
        is TextElement -> TextItem(model)
        is ImageElement -> ImageItem(model, pixels(model.blob))
        is VectorElement -> VectorItem(model)
        is WebElement -> WebItem(model, model.image?.let(::pixels) ?: Pixels(null))
        is TableElement -> TableItem(model)
    }

    private fun pixels(hash: String): Pixels {
        pictures.bitmap(hash)?.let { return Pixels(it) }
        val shared = synchronized(missing) {
            missing.values.removeAll { it.get() == null }
            missing[hash]?.get() ?: Pixels(null).also { missing[hash] = WeakReference(it) }
        }
        // Looked for once more now that it is noted as missing, in case it came just before.
        if (shared.bitmap == null) shared.bitmap = pictures.bitmap(hash)
        return shared
    }

    /**
     * Gives the pictures in [hashes], whose files have just arrived, to
     * everything built without them. What shows them must then be drawn again.
     * Reads storage: call it off the main thread.
     */
    fun filesArrived(hashes: Set<String>) {
        for (hash in hashes) {
            val shared = synchronized(missing) { missing[hash]?.get() } ?: continue
            val bitmap = pictures.bitmap(hash) ?: continue
            shared.bitmap = bitmap
            synchronized(missing) { missing -= hash }
        }
    }
}

/** A sticker on a page, with the drawing the shelf has for it. */
internal class StickerItem(override val model: StickerElement, val art: StickerArt) : PageItem() {
    override val matrix: Matrix? = model.transform.toMatrixOrNull()

    override fun withTransform(transform: Affine): StickerItem = StickerItem(model.copy(transform = transform), art)

    override fun duplicated(id: String, pageId: String, z: Long, transform: Affine): StickerItem =
        StickerItem(model.copy(id = id, pageId = pageId, z = z, transform = transform), art)
}

/**
 * A stored stroke paired with its generated geometry.
 *
 * [base] is the engine's mesh for the stroke and is shared between copies that
 * only differ in colour or position, because neither changes the shape.
 */
internal class InkElement private constructor(
    override val model: StrokeElement,
    private val base: Stroke,
) : PageItem() {
    override val isHighlighter: Boolean get() = model.brush.kind == BrushKind.HIGHLIGHTER

    override val matrix: Matrix? = model.transform.toMatrixOrNull()

    private var dry: Stroke? = null

    /**
     * The stroke in the colour it is painted with once finished: a
     * highlighter in its see-through colour, on any paper; anything else as it
     * was drawn.
     */
    @Suppress("UNUSED_PARAMETER")
    fun stroke(onDarkPaper: Boolean): Stroke {
        if (!isHighlighter) return base
        dry?.let { return it }
        return base.copy(InkBrushes.brush(model.brush, InkBrushes.dryColor(model.brush))).also { dry = it }
    }

    /** The same ink moved or scaled. The mesh is reused. */
    override fun withTransform(transform: Affine): InkElement =
        InkElement(model.copy(transform = transform), base)

    /** The same ink leading somewhere else. The mesh is reused. */
    fun relinked(link: String?): InkElement = InkElement(model.copy(link = link), base)

    /** The same ink in another colour. The mesh is reused. */
    fun withColor(colorArgb: Int): InkElement {
        val brush = model.brush.copy(colorArgb = colorArgb)
        return InkElement(model.copy(brush = brush), base.copy(InkBrushes.brush(brush)))
    }

    override fun duplicated(id: String, pageId: String, z: Long, transform: Affine): InkElement =
        InkElement(model.copy(id = id, pageId = pageId, z = z, transform = transform), base)

    companion object {
        /**
         * Generates the geometry for a stored stroke. Returns null when the
         * stroke has no drawable samples. Safe to call off the main thread.
         */
        fun create(model: StrokeElement): InkElement? {
            val stroke = InkBrushes.stroke(model.brush, model.points) ?: return null
            return InkElement(model, stroke)
        }

        /**
         * Builds the element for a stroke the user just finished.
         *
         * The samples are passed through the storage format first, so the
         * geometry shown from now on is generated from exactly the values that
         * will be read back from disk.
         */
        fun fromFinished(
            id: String,
            pageId: String,
            z: Long,
            brush: BrushSpec,
            finished: Stroke,
        ): InkElement? {
            val raw = InkBrushes.points(finished.inputs)
            if (raw.size == 0) return null
            val stored = StrokeCodec.decode(StrokeCodec.encode(raw))
            return create(StrokeElement(id = id, pageId = pageId, z = z, brush = brush, points = stored))
        }
    }
}

internal fun Affine.toMatrixOrNull(): Matrix? {
    if (isIdentity) return null
    return Matrix().apply { setValues(floatArrayOf(a, c, e, b, d, f, 0f, 0f, 1f)) }
}

/** One page of the open notebook, with whatever ink is currently in memory. */
internal class PageEntry(var page: Page) {
    enum class Load { NOT_LOADED, LOADING, LOADED }

    /** Elements in stacking order, bottom first. Main thread only. */
    val elements = ArrayList<PageItem>()

    var load: Load = Load.NOT_LOADED

    /** Rises when ink is appended on top. Renderers can then draw just the new part. */
    var appendVersion: Int = 0
        private set

    /** Rises on any other change to the ink. Renderers must redraw the page. */
    var mutationVersion: Int = 0
        private set

    /** Rises when the paper, the size or the PDF background changes. */
    var backgroundVersion: Int = 0
        private set

    /** Elements that are part of a live selection and drawn by the selection overlay instead. */
    var hidden: Set<String> = emptySet()
        set(value) {
            if (field != value) {
                field = value
                mutationVersion++
            }
        }

    /** Edits to this page that are queued but not yet written to disk. */
    var pendingWrites: Int = 0

    val id: String get() = page.id

    fun append(element: PageItem) {
        elements.add(element)
        appendVersion++
    }

    fun mutated() {
        mutationVersion++
    }

    fun backgroundChanged() {
        backgroundVersion++
    }

    /** Removes [removed] and inserts [added], keeping stacking order. */
    fun replace(removed: List<PageItem>, added: List<PageItem>) {
        if (removed.isEmpty() && added.isEmpty()) return
        // A pure "new ink on top" edit can use the cheap append path.
        val top = elements.lastOrNull()?.model?.z ?: Long.MIN_VALUE
        if (removed.isEmpty() && added.all { it.model.z >= top } && added.isSortedByZ()) {
            added.forEach(::append)
            return
        }
        var anchor = -1
        if (removed.isNotEmpty()) {
            val ids = removed.mapTo(HashSet()) { it.id }
            anchor = elements.indexOfFirst { it.id in ids }
            elements.removeAll { it.id in ids }
        }
        for (element in added) {
            // Pieces of an erased stroke share its z and go back where it was.
            val index = insertionIndex(element.model.z, anchor)
            elements.add(index, element)
            if (anchor >= 0 && index <= anchor) anchor++
        }
        mutationVersion++
    }

    private fun insertionIndex(z: Long, anchor: Int): Int {
        if (anchor in 0..elements.size) {
            val before = elements.getOrNull(anchor - 1)?.model?.z ?: Long.MIN_VALUE
            val after = elements.getOrNull(anchor)?.model?.z ?: Long.MAX_VALUE
            if (z in before..after) return anchor
        }
        var lo = 0
        var hi = elements.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (elements[mid].model.z <= z) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun List<PageItem>.isSortedByZ(): Boolean {
        for (i in 1 until size) if (this[i].model.z < this[i - 1].model.z) return false
        return true
    }
}

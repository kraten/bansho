package app.bansho.model

/** A folder in the library. Folders nest through [parentId]. */
data class Folder(
    val id: String,
    val name: String,
    val parentId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    /**
     * Index into the folder colours, kept as a number like a notebook's cover, or [AUTO_COLOUR] to let
     * the folder's id choose one.
     */
    val colour: Int = AUTO_COLOUR,
) {
    companion object {
        /** The colour of a folder nobody has painted: picked by its id, so it never changes on its own. */
        const val AUTO_COLOUR = -1
    }
}

/**
 * A notebook: an ordered run of pages that share a default paper.
 *
 * @property cover index into the cover palette, kept as a number so a palette
 *   refresh never has to rewrite stored notebooks.
 * @property trashedAt when the notebook was moved to the trash, or null.
 */
data class Notebook(
    val id: String,
    val title: String,
    val folderId: String?,
    val cover: Int,
    val paper: Paper,
    val pageSize: PageSize,
    val favorite: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val openedAt: Long,
    val trashedAt: Long?,
)

/** A page of an imported PDF used as a page background. */
data class PdfRef(val blobHash: String, val pageIndex: Int)

/**
 * One page. [orderKey] sorts pages inside a notebook (see [OrderKey]); ties are
 * broken by [id] so the order is the same on every device.
 */
data class Page(
    val id: String,
    val notebookId: String,
    val orderKey: String,
    val size: PageSize,
    val paper: Paper,
    val pdf: PdfRef?,
)

/** Anything placed on a page. */
sealed interface Element {
    val id: String
    val pageId: String

    /** Stacking order within the page: larger draws on top. */
    val z: Long

    /** Maps the element's own coordinates to page coordinates. */
    val transform: Affine

    /** The area the element covers on the page, used for culling and hit tests. */
    val bounds: Bounds

    /**
     * Where touching the element takes the reader: a web address, or a page
     * (see [Links]); null for nowhere.
     */
    val link: String?
}

data class StrokeElement(
    override val id: String,
    override val pageId: String,
    override val z: Long,
    val brush: BrushSpec,
    val points: StrokePoints,
    override val transform: Affine = Affine.IDENTITY,
    val shape: ShapeKind? = null,
    override val link: String? = null,
) : Element {
    override val bounds: Bounds by lazy(LazyThreadSafetyMode.PUBLICATION) {
        // Half the brush width on every side, scaled with the element.
        val pad = brush.size / 2f
        points.bounds.inflate(pad).transformed(transform)
    }
}

/**
 * A picture from the app's sticker shelf, placed on a page.
 *
 * The element stores which picture it is, not the picture: the art comes with
 * the app. A note written on one device therefore shows the same sticker on
 * another, and a sticker this version does not know is kept, untouched, for a
 * version that does.
 *
 * @property sticker which picture: `<pack>/<name>`, as the shelf lists it.
 * @property width the picture's box, in page points, before [transform]. The
 *   drawing is fitted to this box.
 * @property tint the colour the drawing is done in, as ARGB, or [NO_TINT] to
 *   leave it as it was drawn. Only art of a single colour (the arrows) takes
 *   a tint; a pack that does not is drawn as it was, whatever is stored here.
 */
data class StickerElement(
    override val id: String,
    override val pageId: String,
    override val z: Long,
    val sticker: String,
    val width: Float,
    val height: Float,
    override val transform: Affine = Affine.IDENTITY,
    val tint: Int = NO_TINT,
    override val link: String? = null,
) : Element {
    override val bounds: Bounds by lazy(LazyThreadSafetyMode.PUBLICATION) {
        Bounds(0f, 0f, width, height).transformed(transform)
    }

    companion object {
        /** The value of [tint] that means: as drawn. */
        const val NO_TINT = 0

        /** Limits on the stored box. A bad row must never produce a sticker too small to find or absurdly large. */
        const val MIN_SIDE = 1f
        const val MAX_SIDE = 4000f

        const val MAX_KEY_LENGTH = 96
        private val KEY = Regex("[a-z0-9]+(-[a-z0-9]+)*/[a-z0-9]+(-[a-z0-9]+)*")

        /**
         * True for a well-formed sticker name: two words of lower-case letters,
         * digits and single hyphens, joined by one slash. Nothing else is ever
         * accepted from storage, because the name ends up as part of a file name.
         */
        fun isValidKey(key: String): Boolean = key.length <= MAX_KEY_LENGTH && KEY.matches(key)
    }
}

/**
 * Typed words on a page, in a box of a set width. The words wrap within it
 * and the box grows down as they do.
 *
 * @property width the box's width, in page points, before [transform].
 * @property height the box's height as the words were last laid out, so the
 *   element's place is known before anything is measured again.
 * @property fontSize the size of the letters, in page points.
 * @property color the colour of the letters, as ARGB.
 * @property font the font the words are set in: one of [TextFonts], or the
 *   platform's plain sans for [TextFonts.DEFAULT].
 * @property look bold, italic, underline, strike-through and alignment, for all of the words.
 * @property autoWidth true while the box grows and shrinks with its words, as
 *   a new box does until its width is set by hand; [width] is then as wide as
 *   the longest line, up to the page's edge.
 */
data class TextElement(
    override val id: String,
    override val pageId: String,
    override val z: Long,
    val text: String,
    val width: Float,
    val height: Float,
    val fontSize: Float,
    val color: Int,
    override val transform: Affine = Affine.IDENTITY,
    override val link: String? = null,
    val font: String = TextFonts.DEFAULT,
    val look: TextLook = TextLook.PLAIN,
    val autoWidth: Boolean = false,
) : Element {
    override val bounds: Bounds by lazy(LazyThreadSafetyMode.PUBLICATION) {
        Bounds(0f, 0f, width, height).transformed(transform)
    }

    companion object {
        /** Limits on what is stored. A bad row must never make a box too small to find, or absurd. */
        const val MIN_SIDE = 4f
        const val MAX_SIDE = 4000f
        const val MIN_FONT_SIZE = 4f
        const val MAX_FONT_SIZE = 400f

        /** The most text one box holds, in bytes of UTF-8: some ten pages of prose. */
        const val MAX_TEXT_BYTES = 20_000
    }
}

/**
 * A picture brought in from outside, placed on a page. The picture itself is
 * a file in the blob store, named by the SHA-256 of its bytes; the element
 * keeps only that name and the box it is drawn into.
 *
 * @property blob the picture's hash: exactly 64 lower case hex digits.
 * @property width the box, in page points, before [transform]. The picture fills it.
 */
data class ImageElement(
    override val id: String,
    override val pageId: String,
    override val z: Long,
    val blob: String,
    val width: Float,
    val height: Float,
    override val transform: Affine = Affine.IDENTITY,
    override val link: String? = null,
    /** Where the eraser has cleared the picture, oldest first. The picture's file is never changed. */
    val erased: List<Erasure> = emptyList(),
) : Element {
    override val bounds: Bounds by lazy(LazyThreadSafetyMode.PUBLICATION) {
        Bounds(0f, 0f, width, height).transformed(transform)
    }

    companion object {
        const val MIN_SIDE = 1f
        const val MAX_SIDE = 4000f

        /** At most this many points of erasing are kept on one picture, all its erasures together. */
        const val MAX_ERASED_POINTS = 20_000

        /** Hashes become file names, so only exactly 64 lower case hex digits are ever accepted. */
        fun isValidHash(hash: String): Boolean = hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' }
    }
}

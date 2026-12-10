package app.bansho.model

/** How a web address is shown on a page. [id] is what gets stored. */
enum class WebKind(val id: Int) {
    /** The address as a line of linked words: no preview. */
    LINK(1),

    /** A card with the page's title, its words and picture, as a preview. */
    CARD(2),

    /** A video, shown with its picture, played on the page when asked. */
    VIDEO(3),
    ;

    companion object {
        fun fromId(id: Int): WebKind? = entries.firstOrNull { it.id == id }
    }
}

/**
 * A web address placed on a page: a link, a preview card or a video.
 *
 * What a preview shows (title, description, site and picture) was fetched
 * once, when the address was added, and is kept with the note, so the card
 * reads the same offline and on every device. The picture is a file in the
 * blob store, named by its hash.
 *
 * @property image the preview's picture: 64 hex digits, or null for none.
 */
data class WebElement(
    override val id: String,
    override val pageId: String,
    override val z: Long,
    val kind: WebKind,
    val url: String,
    val title: String,
    val description: String = "",
    val site: String = "",
    val image: String? = null,
    val width: Float,
    val height: Float,
    override val transform: Affine = Affine.IDENTITY,
    override val link: String? = null,
) : Element {
    override val bounds: Bounds by lazy(LazyThreadSafetyMode.PUBLICATION) {
        Bounds(0f, 0f, width, height).transformed(transform)
    }

    companion object {
        const val MIN_SIDE = 8f
        const val MAX_SIDE = 4000f
        const val MAX_TITLE = 300
        const val MAX_DESCRIPTION = 600
        const val MAX_SITE = 120
    }
}

/**
 * Binary encoding of what a [WebElement] stores besides its place, version 1.
 * Specified in `docs/spec/web-and-table-format.md`.
 *
 * ```
 * byte   version      always 1
 * byte   kind         WebKind id
 * float  width
 * float  height
 * string url, title, description, site, image   each a 16-bit length and UTF-8
 * ```
 */
object WebCodec {
    const val VERSION = 1

    fun encode(element: WebElement): ByteArray {
        val out = Bytes.Writer()
        out.byte(VERSION)
        out.byte(element.kind.id)
        out.float(element.width)
        out.float(element.height)
        out.string(element.url)
        out.string(element.title.take(WebElement.MAX_TITLE))
        out.string(element.description.take(WebElement.MAX_DESCRIPTION))
        out.string(element.site.take(WebElement.MAX_SITE))
        out.string(element.image.orEmpty())
        return out.toByteArray()
    }

    /** @throws MalformedElementException when the bytes are not a web card this version can read. */
    fun decode(bytes: ByteArray, id: String, pageId: String, z: Long, transform: Affine, link: String?): WebElement {
        val input = Bytes.Reader(bytes)
        if (input.byte() != VERSION) throw MalformedElementException("unknown version")
        val kind = WebKind.fromId(input.byte()) ?: throw MalformedElementException("unknown kind")
        val width = input.float()
        val height = input.float()
        val url = input.string()
        val title = input.string()
        val description = input.string()
        val site = input.string()
        val image = input.string().ifEmpty { null }
        input.end()
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) throw MalformedElementException("a box of $width by $height")
        if (!Links.isWeb(url) || !Links.isValid(url)) throw MalformedElementException("not a web address")
        if (image != null && !ImageElement.isValidHash(image)) throw MalformedElementException("not a picture's hash")
        return WebElement(
            id = id,
            pageId = pageId,
            z = z,
            kind = kind,
            url = url,
            title = title.take(WebElement.MAX_TITLE),
            description = description.take(WebElement.MAX_DESCRIPTION),
            site = site.take(WebElement.MAX_SITE),
            image = image,
            width = width.coerceIn(WebElement.MIN_SIDE, WebElement.MAX_SIDE),
            height = height.coerceIn(WebElement.MIN_SIDE, WebElement.MAX_SIDE),
            transform = transform,
            link = link,
        )
    }
}

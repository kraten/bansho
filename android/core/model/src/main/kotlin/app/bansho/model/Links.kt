package app.bansho.model

/**
 * Where an element can take its reader: a web page, or a page of a notebook.
 *
 * A web link is an `http` or `https` address. A page link is
 * `bansho://page/<page id>`: it names the page itself, so it still leads there
 * after the pages around it are moved, added or deleted.
 */
object Links {
    const val PAGE_PREFIX = "bansho://page/"
    const val MAX_LENGTH = 2048

    fun toPage(pageId: String): String = PAGE_PREFIX + pageId

    /** The page a link leads to, or null when it leads elsewhere. */
    fun pageOf(link: String?): String? =
        link?.takeIf { it.startsWith(PAGE_PREFIX) }?.removePrefix(PAGE_PREFIX)?.takeIf(Ids::isValid)

    fun isWeb(link: String?): Boolean =
        link != null && (link.startsWith("https://", ignoreCase = true) || link.startsWith("http://", ignoreCase = true))

    /** True for a link that may be stored: a web address or a page, and nothing that could run code. */
    fun isValid(link: String?): Boolean =
        link != null && link.length <= MAX_LENGTH && link.none { it.isISOControl() || it == ' ' } &&
            (pageOf(link) != null || (isWeb(link) && link.substringAfter("://").substringBefore('/').contains('.')))

    /**
     * A web address as typed or pasted, made whole: trimmed, and given
     * `https://` when it has no scheme. Null when it is not one.
     */
    fun cleanWeb(text: String): String? {
        val trimmed = text.trim().removeSurrounding("<", ">")
        if (trimmed.isEmpty()) return null
        val whole = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        return whole.takeIf { isWeb(it) && isValid(it) }
    }

    /** A link read from storage: kept when valid, dropped otherwise. */
    fun sanitize(link: String?): String? = link?.takeIf(::isValid)

    /**
     * The YouTube video an address points at, as its eleven-character id, or
     * null. Watch pages, short links, shorts, live and embed addresses all count.
     */
    fun youTubeId(url: String): String? {
        val match = YOUTUBE.find(url.trim()) ?: return null
        return match.groupValues[1]
    }

    /** The bare host of a web address, without `www.`: what a card shows for where it leads. */
    fun site(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').removePrefix("www.").lowercase()

    private val YOUTUBE = Regex(
        """^(?:https?://)?(?:www\.|m\.|music\.)?(?:youtube\.com/(?:watch\?(?:.*&)?v=|shorts/|live/|embed/)|youtu\.be/|youtube-nocookie\.com/embed/)([A-Za-z0-9_-]{11})(?:[?&#/].*)?$""",
        RegexOption.IGNORE_CASE,
    )
}

/** The same element leading to [link] instead, or to nowhere when null. */
fun Element.withLink(link: String?): Element = when (this) {
    is StrokeElement -> copy(link = link)
    is StickerElement -> copy(link = link)
    is TextElement -> copy(link = link)
    is ImageElement -> copy(link = link)
    is VectorElement -> copy(link = link)
    is WebElement -> copy(link = link)
    is TableElement -> copy(link = link)
}

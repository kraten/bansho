package app.bansho.data.web

import app.bansho.data.BlobStore
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.db.BlobRow
import app.bansho.model.Links
import app.bansho.model.WebKind
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Previews of web addresses: the page's title, description, site and
 * picture, fetched once, when a link is added, and kept with the note.
 *
 * This and the video player are the only things in Bansho that go online,
 * and only when the user adds a link or presses play. Nothing about the user
 * is sent: only a request for the page, as any browser makes, with no cookies.
 */
class WebPreviews(
    private val db: BanshoDatabase,
    private val blobs: BlobStore,
    private val fetch: (String, Int) -> Fetched? = ::download,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    /** What a preview shows. [image] is the hash of its picture in the blob store, or null. */
    data class Preview(
        val kind: WebKind,
        val url: String,
        val title: String,
        val description: String,
        val site: String,
        val image: String?,
    )

    /** A response: its bytes, the address it finally came from, and its declared type. */
    class Fetched(val bytes: ByteArray, val url: String, val contentType: String?)

    /**
     * The preview of [url], fetched now. A YouTube address gives a video; any
     * other page a card. When the page cannot be reached it gives what is known
     * without it (the address and its site), never an error.
     */
    suspend fun preview(url: String): Preview = withContext(Dispatchers.IO) {
        val video = Links.youTubeId(url)
        if (video != null) return@withContext videoPreview(url, video)
        val site = Links.site(url)
        val page = try {
            fetch(url, MAX_PAGE_BYTES)
        } catch (failure: IOException) {
            null
        }
        if (page == null || page.contentType?.contains("html", ignoreCase = true) == false) {
            return@withContext Preview(WebKind.CARD, url, "", "", site, null)
        }
        val meta = parse(String(page.bytes, charsetOf(page.contentType, page.bytes)), page.url)
        val image = meta.image?.let { store(it) }
        Preview(WebKind.CARD, url, meta.title, meta.description, meta.site ?: site, image)
    }

    private suspend fun videoPreview(url: String, video: String): Preview {
        // YouTube's own description of a video: its title and channel, as JSON.
        val oEmbed = try {
            fetch("https://www.youtube.com/oembed?format=json&url=" + java.net.URLEncoder.encode("https://www.youtube.com/watch?v=$video", "UTF-8"), MAX_JSON_BYTES)
        } catch (failure: IOException) {
            null
        }
        var title = ""
        var channel = ""
        if (oEmbed != null) {
            try {
                val json = Json.parseToJsonElement(String(oEmbed.bytes, Charsets.UTF_8)) as? JsonObject
                title = json?.get("title")?.jsonPrimitive?.content.orEmpty()
                channel = json?.get("author_name")?.jsonPrimitive?.content.orEmpty()
            } catch (unreadable: Exception) {
                // A video without a title still plays.
            }
        }
        val image = store("https://i.ytimg.com/vi/$video/hqdefault.jpg")
        return Preview(WebKind.VIDEO, url, title, channel, "youtube.com", image)
    }

    /** Fetches a picture and keeps it in the blob store; its hash, or null when it could not be had. */
    private suspend fun store(imageUrl: String): String? {
        val got = try {
            fetch(imageUrl, MAX_IMAGE_BYTES)
        } catch (failure: IOException) {
            null
        } ?: return null
        val mime = got.contentType?.substringBefore(';')?.trim()?.lowercase()
        if (mime != null && !mime.startsWith("image/")) return null
        return try {
            val stored = blobs.put(ByteArrayInputStream(got.bytes), MAX_IMAGE_BYTES.toLong())
            db.blobs().upsert(BlobRow(stored.hash, stored.size, mime ?: "image/jpeg", wallClock()))
            stored.hash
        } catch (failure: IOException) {
            null
        }
    }

    /** What a page says about itself in its head. */
    data class Meta(val title: String, val description: String, val site: String?, val image: String?)

    companion object {
        const val MAX_PAGE_BYTES = 768 * 1024
        const val MAX_JSON_BYTES = 64 * 1024
        const val MAX_IMAGE_BYTES = 5 * 1024 * 1024
        private const val TIMEOUT_MILLIS = 8_000
        private const val AGENT = "Mozilla/5.0 (Linux; Android) Bansho"

        /**
         * Reads a page's own description of itself: the Open Graph tags first,
         * then the plain ones. The picture's address is made whole against [base].
         */
        fun parse(html: String, base: String): Meta {
            val head = html.substringBefore("</head>", html).take(MAX_PAGE_BYTES)
            val metas = META.findAll(head).map { tag ->
                val attributes = ATTRIBUTE.findAll(tag.value).associate { it.groupValues[1].lowercase() to unescape(it.groupValues[3].ifEmpty { it.groupValues[4] }) }
                (attributes["property"] ?: attributes["name"] ?: "").lowercase() to (attributes["content"] ?: "")
            }.filter { it.first.isNotEmpty() && it.second.isNotBlank() }.toList()
            fun first(vararg keys: String): String? = keys.firstNotNullOfOrNull { key -> metas.firstOrNull { it.first == key }?.second?.trim() }
            val title = first("og:title", "twitter:title")
                ?: TITLE.find(head)?.groupValues?.get(1)?.let(::unescape)?.trim()
                ?: ""
            val description = first("og:description", "twitter:description", "description").orEmpty()
            val site = first("og:site_name")
            val image = first("og:image:secure_url", "og:image", "twitter:image", "twitter:image:src")?.let { resolve(base, it) }
            return Meta(
                title.replace(Regex("\\s+"), " ").take(300),
                description.replace(Regex("\\s+"), " ").take(600),
                site?.take(120),
                image?.takeIf { Links.isWeb(it) },
            )
        }

        private fun resolve(base: String, address: String): String? = try {
            URI(base).resolve(address.trim()).toString()
        } catch (bad: Exception) {
            null
        }

        private fun unescape(text: String): String = ENTITY.replace(text) { match ->
            val name = match.groupValues[1]
            when {
                name.startsWith("#x", ignoreCase = true) -> name.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: match.value
                name.startsWith("#") -> name.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: match.value
                else -> NAMED[name] ?: match.value
            }
        }

        private fun charsetOf(contentType: String?, bytes: ByteArray): java.nio.charset.Charset {
            val declared = contentType?.substringAfter("charset=", "")?.trim()?.trim('"')?.ifEmpty { null }
                ?: Regex("<meta[^>]+charset=[\"']?([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE)
                    .find(String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1))?.groupValues?.get(1)
            return try {
                declared?.let { java.nio.charset.Charset.forName(it) } ?: Charsets.UTF_8
            } catch (unknown: Exception) {
                Charsets.UTF_8
            }
        }

        /** Fetches [url], following redirects, reading at most [limit] bytes. Null for anything but a success. */
        fun download(url: String, limit: Int): Fetched? {
            var address = url
            repeat(MAX_REDIRECTS) {
                if (!Links.isWeb(address)) return null
                val connection = URL(address).openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = TIMEOUT_MILLIS
                    connection.readTimeout = TIMEOUT_MILLIS
                    connection.useCaches = false
                    connection.setRequestProperty("User-Agent", AGENT)
                    connection.setRequestProperty("Accept", "text/html,application/json,image/*;q=0.9,*/*;q=0.5")
                    val code = connection.responseCode
                    if (code in 300..399) {
                        val next = connection.getHeaderField("Location") ?: return null
                        address = URI(address).resolve(next).toString()
                        return@repeat
                    }
                    if (code !in 200..299) return null
                    val bytes = connection.inputStream.use { it.readAtMost(limit) }
                    return Fetched(bytes, address, connection.contentType)
                } finally {
                    connection.disconnect()
                }
            }
            return null
        }

        private fun InputStream.readAtMost(limit: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (out.size() < limit) {
                val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
                if (read < 0) break
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }

        private const val MAX_REDIRECTS = 5
        private val META = Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE)
        private val ATTRIBUTE = Regex("([a-zA-Z:-]+)\\s*=\\s*(\"([^\"]*)\"|'([^']*)')")
        private val TITLE = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
        private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
        private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "ndash" to "–", "mdash" to "—", "hellip" to "…")
    }
}

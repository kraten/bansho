package app.bansho.data.sync.drive

import app.bansho.data.sync.RemoteAuthException
import app.bansho.data.sync.RemoteFile
import app.bansho.data.sync.RemoteFullException
import app.bansho.data.sync.RemoteMissingException
import app.bansho.data.sync.RemoteStore
import app.bansho.data.sync.SpaceReporter
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Access tokens for the person's Drive, from whatever signed them in. */
interface TokenSource {
    /** A token for Drive's app data folder. Throws [RemoteAuthException] when the person must sign in again. */
    suspend fun token(): String

    /** Drive refused [stale]: forget it, and give a fresh one. */
    suspend fun refresh(stale: String): String
}

/** How much of the person's Google storage is used, in bytes; [limit] is null when there is none. */
data class DriveSpace(val used: Long, val limit: Long?)

/**
 * A [RemoteStore] in the app data folder of the person's own Google Drive:
 * a folder only Bansho (any Bansho client of the same Google Cloud project)
 * can see, which counts toward their Google storage. See
 * `docs/spec/sync-format.md`.
 *
 * Names are kept whole as Drive file names; Drive's file ids are learnt from
 * the listing. Requests carry the access token and nothing else of the
 * person's.
 */
class DriveStore(
    private val tokens: TokenSource,
    private val http: Http = UrlHttp(),
    private val pause: suspend (Long) -> Unit = { delay(it) },
) : RemoteStore, SpaceReporter {
    /** Drive's id for each name, from the last listing and from what this store wrote since. */
    private val ids = HashMap<String, String>()
    private val random = SecureRandom()

    override suspend fun list(): List<RemoteFile> = io {
        val found = LinkedHashMap<String, RemoteFile>()
        val learnt = HashMap<String, String>()
        var page: String? = null
        do {
            val url = "$API/files?spaces=appDataFolder&pageSize=1000" +
                "&fields=${encode("nextPageToken,files(id,name,size)")}" +
                (page?.let { "&pageToken=${encode(it)}" } ?: "")
            val json = parse(call(HttpRequest("GET", url)).body)
            for (file in (json["files"] as? JsonArray).orEmpty()) {
                val obj = file as? JsonObject ?: continue
                val name = obj.text("name") ?: continue
                val id = obj.text("id") ?: continue
                // Drive allows two files of one name; either will do, since such files are the same.
                if (name in found) continue
                found[name] = RemoteFile(name, (obj["size"] as? JsonPrimitive)?.let { it.longOrNull ?: it.content.toLongOrNull() } ?: 0L)
                learnt[name] = id
            }
            page = json.text("nextPageToken")
        } while (page != null)
        // A file written a moment ago may not be listed yet: its id is kept until the listing has it.
        synchronized(ids) { ids.putAll(learnt) }
        found.values.toList()
    }

    override suspend fun read(name: String): ByteArray = io {
        val id = idOf(name) ?: throw RemoteMissingException(name)
        val response = call(HttpRequest("GET", "$API/files/$id?alt=media"), missing = name)
        response.body
    }

    override suspend fun download(name: String, target: File) {
        io {
            val id = idOf(name) ?: throw RemoteMissingException(name)
            call(HttpRequest("GET", "$API/files/$id?alt=media", saveTo = target), missing = name)
        }
    }

    override suspend fun write(name: String, bytes: ByteArray) {
        io {
            val id = synchronized(ids) { ids[name] }
            if (id != null) {
                try {
                    call(HttpRequest("PATCH", "$UPLOAD/files/$id?uploadType=media", mapOf(CONTENT_TYPE to OCTETS), body = bytes), missing = name)
                    return@io
                } catch (gone: RemoteMissingException) {
                    // Removed since it was listed: make it afresh.
                }
            }
            if (bytes.size <= SIMPLE_LIMIT) {
                create(name, bytes)
            } else {
                val temp = File.createTempFile("drive", ".part")
                try {
                    temp.writeBytes(bytes)
                    resumable(name, temp)
                } finally {
                    temp.delete()
                }
            }
        }
    }

    override suspend fun upload(name: String, source: File) {
        io {
            val id = synchronized(ids) { ids[name] }
            if (id != null) {
                try {
                    call(
                        HttpRequest("PATCH", "$UPLOAD/files/$id?uploadType=media", mapOf(CONTENT_TYPE to OCTETS), bodyFile = source),
                        missing = name,
                    )
                    return@io
                } catch (gone: RemoteMissingException) {
                    // Removed since it was listed: make it afresh.
                }
            }
            if (source.length() <= SIMPLE_LIMIT) create(name, source.readBytes()) else resumable(name, source)
        }
    }

    /** A new file, its name and bytes in one request. */
    private suspend fun create(name: String, bytes: ByteArray) {
        val boundary = "bansho" + random.nextLong().toULong().toString(16)
        val metadata = metadata(name).toByteArray(Charsets.UTF_8)
        val body = java.io.ByteArrayOutputStream(bytes.size + metadata.size + 256).apply {
            write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray())
            write(metadata)
            write("\r\n--$boundary\r\nContent-Type: $OCTETS\r\n\r\n".toByteArray())
            write(bytes)
            write("\r\n--$boundary--\r\n".toByteArray())
        }.toByteArray()
        val response = call(
            HttpRequest(
                "POST",
                "$UPLOAD/files?uploadType=multipart&fields=id",
                mapOf(CONTENT_TYPE to "multipart/related; boundary=$boundary"),
                body = body,
            ),
        )
        remember(name, response)
    }

    override suspend fun delete(name: String) {
        io {
            val id = synchronized(ids) { ids.remove(name) } ?: lookUp(name) ?: return@io
            val response = send(HttpRequest("DELETE", "$API/files/$id"))
            if (!response.ok && response.code != 404) failure(response)
        }
    }

    override suspend fun space(): DriveSpace? = about().second

    /** Who is signed in and how full their storage is: shown to the person, never stored elsewhere. */
    suspend fun about(): Pair<String?, DriveSpace?> = io {
        val json = parse(call(HttpRequest("GET", "$API/about?fields=${encode("user(emailAddress),storageQuota(limit,usage)")}")).body)
        val email = (json["user"] as? JsonObject)?.text("emailAddress")
        val quota = json["storageQuota"] as? JsonObject
        val used = quota?.text("usage")?.toLongOrNull()
        val space = used?.let { DriveSpace(it, quota.text("limit")?.toLongOrNull()) }
        email to space
    }

    // ---- Requests ------------------------------------------------------------------------------

    /** A large file, in a resumable upload: one request to open it, one to send the bytes. */
    private suspend fun resumable(name: String, source: File) {
        val open = call(
            HttpRequest(
                "POST",
                "$UPLOAD/files?uploadType=resumable&fields=id",
                mapOf(
                    CONTENT_TYPE to "application/json; charset=UTF-8",
                    "X-Upload-Content-Type" to OCTETS,
                    "X-Upload-Content-Length" to source.length().toString(),
                ),
                body = metadata(name).toByteArray(Charsets.UTF_8),
            ),
        )
        val location = open.headers["location"] ?: throw IOException("Drive gave no upload address")
        if (!location.startsWith("$UPLOAD/")) throw IOException("Drive gave an unexpected upload address")
        val sent = call(HttpRequest("PUT", location, mapOf(CONTENT_TYPE to OCTETS), bodyFile = source))
        remember(name, sent)
    }

    private fun remember(name: String, response: HttpResponse) {
        val id = parse(response.body).text("id") ?: throw IOException("Drive did not say which file it made")
        synchronized(ids) { ids[name] = id }
    }

    private suspend fun idOf(name: String): String? = synchronized(ids) { ids[name] } ?: lookUp(name)

    /** Finds a file Drive did not list yet, by its name. */
    private suspend fun lookUp(name: String): String? {
        val query = "name = '${name.replace("\\", "\\\\").replace("'", "\\'")}'"
        val url = "$API/files?spaces=appDataFolder&q=${encode(query)}&fields=${encode("files(id,name)")}"
        val json = parse(call(HttpRequest("GET", url)).body)
        val id = (json["files"] as? JsonArray).orEmpty().firstNotNullOfOrNull { (it as? JsonObject)?.text("id") } ?: return null
        synchronized(ids) { ids[name] = id }
        return id
    }

    /**
     * Sends [request] with a token, once more with a fresh token if Drive
     * refused the first, and again after a pause when Drive is busy.
     * A missing file is [RemoteMissingException] when [missing] names it.
     */
    private suspend fun call(request: HttpRequest, missing: String? = null): HttpResponse {
        var attempt = 0
        while (true) {
            val response = send(request)
            if (response.ok) return response
            if (response.code == 404 && missing != null) {
                synchronized(ids) { ids.remove(missing) }
                throw RemoteMissingException(missing)
            }
            if (busy(response) && attempt < RETRIES) {
                pause(BACKOFF_MILLIS shl attempt)
                attempt += 1
                continue
            }
            failure(response)
        }
    }

    private var token: String? = null

    private suspend fun send(request: HttpRequest): HttpResponse {
        val first = token ?: tokens.token().also { token = it }
        val response = http.send(request.withToken(first))
        if (response.code != 401) return response
        val fresh = tokens.refresh(first).also { token = it }
        val again = http.send(request.withToken(fresh))
        if (again.code == 401) throw RemoteAuthException("Google refused the sign-in")
        return again
    }

    private fun HttpRequest.withToken(token: String) =
        HttpRequest(method, url, headers + ("Authorization" to "Bearer $token"), body, bodyFile, saveTo)

    private fun busy(response: HttpResponse): Boolean =
        response.code == 429 || response.code >= 500 ||
            (response.code == 403 && reason(response) in setOf("rateLimitExceeded", "userRateLimitExceeded"))

    private fun failure(response: HttpResponse): Nothing {
        val reason = reason(response)
        when {
            reason == "storageQuotaExceeded" -> throw RemoteFullException("Google storage is full")
            response.code == 403 && reason in setOf("insufficientPermissions", "appNotAuthorizedToFile", "insufficientFilePermissions") ->
                throw RemoteAuthException("Bansho may no longer use this Drive ($reason)")
            else -> throw IOException("Drive answered ${response.code}${reason?.let { " ($it)" } ?: ""}")
        }
    }

    /** The reason Drive gives for an error, as in `{"error": {"errors": [{"reason": ...}]}}`. */
    private fun reason(response: HttpResponse): String? = try {
        val error = parse(response.body)["error"] as? JsonObject
        (error?.get("errors") as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.text("reason") }
            ?: (error?.get("status") as? JsonPrimitive)?.content
    } catch (unreadable: IOException) {
        null
    }

    private fun metadata(name: String): String = buildJsonObject {
        put("name", name)
        put("parents", JsonArray(listOf(JsonPrimitive("appDataFolder"))))
    }.toString()

    private fun parse(bytes: ByteArray): JsonObject = try {
        Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as? JsonObject ?: throw IOException("Drive sent something unexpected")
    } catch (broken: SerializationException) {
        throw IOException("Drive sent something unexpected", broken)
    } catch (broken: IllegalArgumentException) {
        throw IOException("Drive sent something unexpected", broken)
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    private companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val CONTENT_TYPE = "Content-Type"
        const val OCTETS = "application/octet-stream"

        /** Larger files go in a resumable upload, as Drive asks. */
        const val SIMPLE_LIMIT = 5L * 1024 * 1024

        const val RETRIES = 4
        const val BACKOFF_MILLIS = 1_000L
    }
}

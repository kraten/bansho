package app.bansho.data.sync.drive

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * One HTTP request. The body is [body] or [bodyFile], never both; a response
 * body goes to [saveTo] when it is given and the request succeeded.
 */
class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val bodyFile: File? = null,
    val saveTo: File? = null,
)

/** A response: its status, its headers (names in lower case) and its body, empty when saved to a file. */
class HttpResponse(val code: Int, val headers: Map<String, String>, val body: ByteArray) {
    val ok: Boolean get() = code in 200..299
}

/** Sends requests. Blocking: call from a background thread. Tests answer with a stand-in. */
fun interface Http {
    @Throws(IOException::class)
    fun send(request: HttpRequest): HttpResponse
}

/** [Http] over the platform's own connection, which keeps no cookies and sends nothing but what it is given. */
class UrlHttp : Http {
    override fun send(request: HttpRequest): HttpResponse {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_MILLIS
            connection.readTimeout = READ_MILLIS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            if (request.method == "PATCH") {
                // HttpURLConnection knows no PATCH; Google's APIs accept the override header.
                connection.requestMethod = "POST"
                connection.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            } else {
                connection.requestMethod = request.method
            }
            for ((name, value) in request.headers) connection.setRequestProperty(name, value)
            val body = request.body
            val file = request.bodyFile
            when {
                body != null -> {
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(body.size.toLong())
                    connection.outputStream.use { it.write(body) }
                }
                file != null -> {
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(file.length())
                    connection.outputStream.use { out -> file.inputStream().use { it.copyTo(out, BUFFER) } }
                }
                request.method == "POST" || request.method == "PATCH" -> {
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(0L)
                    connection.outputStream.close()
                }
            }
            val code = connection.responseCode
            val headers = connection.headerFields
                .filterKeys { it != null }
                .mapKeys { it.key.lowercase() }
                .mapValues { it.value.joinToString(",") }
            val stream: InputStream? = if (code in 200..299) connection.inputStream else connection.errorStream
            val saveTo = request.saveTo
            val bytes = stream?.use { input ->
                if (saveTo != null && code in 200..299) {
                    saveTo.outputStream().use { input.copyTo(it, BUFFER) }
                    ByteArray(0)
                } else {
                    readCapped(input)
                }
            } ?: ByteArray(0)
            return HttpResponse(code, headers, bytes)
        } finally {
            connection.disconnect()
        }
    }

    private fun readCapped(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_BODY_BYTES) throw IOException("the response is larger than expected")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private companion object {
        const val CONNECT_MILLIS = 20_000
        const val READ_MILLIS = 60_000
        const val BUFFER = 64 * 1024

        /** A response held in memory is a set of changes or a listing; anything larger goes to a file. */
        const val MAX_BODY_BYTES = 300L * 1024 * 1024
    }
}

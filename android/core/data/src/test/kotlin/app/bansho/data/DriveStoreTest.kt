package app.bansho.data

import app.bansho.data.sync.RemoteAuthException
import app.bansho.data.sync.RemoteFullException
import app.bansho.data.sync.RemoteMissingException
import app.bansho.data.sync.drive.DriveStore
import app.bansho.data.sync.drive.Http
import app.bansho.data.sync.drive.HttpRequest
import app.bansho.data.sync.drive.HttpResponse
import app.bansho.data.sync.drive.TokenSource
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test

/** The Drive transport against a stand-in for Drive that answers as its documentation says. */
class DriveStoreTest {
    private class Tokens : TokenSource {
        var issued = 0
        var refreshed = 0

        override suspend fun token(): String = "token-${++issued}"

        override suspend fun refresh(stale: String): String {
            refreshed += 1
            return "token-${++issued}"
        }
    }

    /** Drive's app data folder, in memory, answering the requests the store makes. */
    private class FakeDrive : Http {
        val files = LinkedHashMap<String, Pair<String, ByteArray>>()
        val requests = ArrayList<HttpRequest>()
        var refuseToken: String? = null
        var full = false
        var busyTimes = 0
        private var next = 1

        override fun send(request: HttpRequest): HttpResponse {
            requests += request
            val auth = request.headers["Authorization"]
            if (auth == null || auth == "Bearer $refuseToken") return json(401, """{"error":{"code":401}}""")
            if (busyTimes > 0) {
                busyTimes -= 1
                return json(429, """{"error":{"errors":[{"reason":"rateLimitExceeded"}]}}""")
            }
            val url = request.url
            return when {
                request.method == "GET" && url.contains("/files?") && url.contains("pageSize=1000") -> {
                    val all = files.entries.toList()
                    val second = url.contains("pageToken=")
                    val page = if (second) all.drop(2) else all.take(2)
                    val more = if (!second && all.size > 2) ",\"nextPageToken\":\"p2\"" else ""
                    json(200, "{\"files\":[" + page.joinToString(",") { (id, file) ->
                        """{"id":"$id","name":"${file.first}","size":"${file.second.size}"}"""
                    } + "]$more}")
                }
                request.method == "GET" && url.contains("/files?") && url.contains("q=") -> {
                    val match = files.entries.filter { url.contains(java.net.URLEncoder.encode("'${it.value.first}'", "UTF-8")) }
                    json(200, "{\"files\":[" + match.joinToString(",") { """{"id":"${it.key}","name":"${it.value.first}"}""" } + "]}")
                }
                request.method == "GET" && url.contains("alt=media") -> {
                    val id = url.substringAfter("/files/").substringBefore("?")
                    val file = files[id] ?: return json(404, """{"error":{"code":404}}""")
                    request.saveTo?.writeBytes(file.second)
                    HttpResponse(200, emptyMap(), if (request.saveTo != null) ByteArray(0) else file.second)
                }
                request.method == "POST" && url.contains("uploadType=multipart") -> {
                    if (full) return json(403, """{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}""")
                    val body = request.body!!.toString(Charsets.ISO_8859_1)
                    val name = Regex("\"name\":\"([^\"]+)\"").find(body)!!.groupValues[1]
                    val boundary = request.headers["Content-Type"]!!.substringAfter("boundary=")
                    val content = body.split("--$boundary")[2].substringAfter("\r\n\r\n").removeSuffix("\r\n")
                    val id = "id${next++}"
                    files[id] = name to content.toByteArray(Charsets.ISO_8859_1)
                    json(200, """{"id":"$id"}""")
                }
                request.method == "PATCH" && url.contains("uploadType=media") -> {
                    val id = url.substringAfter("/files/").substringBefore("?")
                    val file = files[id] ?: return json(404, """{"error":{"code":404}}""")
                    files[id] = file.first to (request.body ?: request.bodyFile!!.readBytes())
                    json(200, """{"id":"$id"}""")
                }
                request.method == "DELETE" -> {
                    val id = url.substringAfter("/files/")
                    if (files.remove(id) == null) json(404, "{}") else HttpResponse(204, emptyMap(), ByteArray(0))
                }
                request.method == "GET" && url.contains("/about?") ->
                    json(200, """{"user":{"emailAddress":"student@example.com"},"storageQuota":{"limit":"16106127360","usage":"1024"}}""")
                else -> json(400, """{"error":{"code":400}}""")
            }
        }

        private fun json(code: Int, text: String) = HttpResponse(code, emptyMap(), text.toByteArray())
    }

    private val drive = FakeDrive()
    private val tokens = Tokens()
    private val store = DriveStore(tokens, drive) { }

    @Test
    fun writesListsReadsAndDeletesInTheAppDataFolder() = runBlocking<Unit> {
        store.write("store.json", "{}".toByteArray())
        store.write("log/a/000000000001.json.gz", byteArrayOf(1, 2, 3))
        store.write("blobs/x", byteArrayOf(9))

        val listed = store.list()

        assertThat(listed.map { it.name }).containsExactly("store.json", "log/a/000000000001.json.gz", "blobs/x")
        assertThat(listed.first { it.name == "blobs/x" }.size).isEqualTo(1L)
        assertThat(store.read("log/a/000000000001.json.gz")).isEqualTo(byteArrayOf(1, 2, 3))
        val create = drive.requests.first { it.method == "POST" }
        assertThat(create.body!!.toString(Charsets.ISO_8859_1)).contains("\"parents\":[\"appDataFolder\"]")

        store.delete("blobs/x")
        assertThat(store.list().map { it.name }).doesNotContain("blobs/x")
    }

    @Test
    fun writingANameAgainReplacesItsFile() = runBlocking<Unit> {
        store.write("devices/d.json", "one".toByteArray())
        store.write("devices/d.json", "two".toByteArray())

        assertThat(drive.files).hasSize(1)
        assertThat(store.read("devices/d.json").toString(Charsets.UTF_8)).isEqualTo("two")
    }

    @Test
    fun aFileNotListedYetIsFoundByName() = runBlocking<Unit> {
        drive.files["late"] = "snapshot/x/manifest.json" to "m".toByteArray()

        assertThat(store.read("snapshot/x/manifest.json").toString(Charsets.UTF_8)).isEqualTo("m")
    }

    @Test
    fun aMissingFileSaysSo() {
        assertThrows(RemoteMissingException::class.java) { runBlocking { store.read("log/none") } }
    }

    @Test
    fun downloadsGoStraightToAFile() = runBlocking<Unit> {
        store.write("blobs/y", byteArrayOf(4, 5, 6))
        val target = File.createTempFile("drive", ".test")
        try {
            store.download("blobs/y", target)
            assertThat(target.readBytes()).isEqualTo(byteArrayOf(4, 5, 6))
        } finally {
            target.delete()
        }
    }

    @Test
    fun aRefusedTokenIsRefreshedOnce() = runBlocking<Unit> {
        drive.refuseToken = "token-1"
        store.write("a", byteArrayOf(1))

        assertThat(tokens.refreshed).isEqualTo(1)
        assertThat(drive.files).hasSize(1)
    }

    @Test
    fun aTokenRefusedTwiceMeansSigningInAgain() {
        val stubborn = object : Http {
            override fun send(request: HttpRequest) = HttpResponse(401, emptyMap(), ByteArray(0))
        }
        val refused = DriveStore(tokens, stubborn) { }
        assertThrows(RemoteAuthException::class.java) { runBlocking { refused.list() } }
    }

    @Test
    fun aBusyDriveIsAskedAgainAfterAPause() = runBlocking<Unit> {
        drive.busyTimes = 2
        store.write("a", byteArrayOf(1))

        assertThat(drive.files).hasSize(1)
    }

    @Test
    fun aFullDriveSaysSo() {
        drive.full = true
        assertThrows(RemoteFullException::class.java) { runBlocking { store.write("a", byteArrayOf(1)) } }
    }

    @Test
    fun listingFollowsEveryPage() = runBlocking<Unit> {
        for (i in 1..5) store.write("f$i", byteArrayOf(i.toByte()))

        assertThat(store.list().map { it.name }).containsExactly("f1", "f2", "f3", "f4", "f5")
    }

    @Test
    fun aboutGivesTheAccountAndItsSpace() = runBlocking<Unit> {
        val (email, space) = store.about()

        assertThat(email).isEqualTo("student@example.com")
        assertThat(space?.used).isEqualTo(1024L)
        assertThat(space?.limit).isEqualTo(16_106_127_360L)
    }
}

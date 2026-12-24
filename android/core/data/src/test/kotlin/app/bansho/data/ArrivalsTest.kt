package app.bansho.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.db.BlobRow
import app.bansho.data.linked.Incoming
import app.bansho.data.sync.CloudState
import app.bansho.data.sync.CloudSync
import app.bansho.data.sync.DeviceInfo
import app.bansho.data.sync.RemoteFile
import app.bansho.data.sync.RemoteMissingException
import app.bansho.data.sync.RemoteStore
import app.bansho.data.sync.SyncEngine
import app.bansho.data.sync.SyncedSettings
import app.bansho.model.Ids
import app.bansho.model.ImageElement
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PdfRef
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import app.bansho.model.sync.SyncLayout
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.TreeMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the app is told while it syncs with an account: rows, then files, and all of it even when a sync fails. */
@RunWith(RobolectricTestRunner::class)
class ArrivalsTest {
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private val scratch = ArrayList<File>()
    private val databases = ArrayList<BanshoDatabase>()
    private val store = Store()

    /** A store in memory, some of whose files cannot be read for now. */
    private class Store : RemoteStore {
        val files = TreeMap<String, ByteArray>()

        @Volatile
        var broken: (String) -> Boolean = { false }

        override suspend fun list(): List<RemoteFile> = files.map { RemoteFile(it.key, it.value.size.toLong()) }

        override suspend fun read(name: String): ByteArray {
            if (broken(name)) throw IOException("the connection went away")
            return files[name] ?: throw RemoteMissingException(name)
        }

        override suspend fun write(name: String, bytes: ByteArray) {
            files[name] = bytes.copyOf()
        }

        override suspend fun upload(name: String, source: File) = write(name, source.readBytes())

        override suspend fun download(name: String, target: File) = target.writeBytes(read(name))

        override suspend fun delete(name: String) {
            files.remove(name)
        }
    }

    private inner class Device(name: String, val id: String = Ids.next()) {
        val db = BanshoDatabase.inMemory(context).also { databases += it }
        val blobs = BlobStore(folder("blobs"))
        val stamps = Stamps(db) { START }
        val library = LibraryRepository(db, stamps, blobs, shared = { true })
        val documents = DocumentRepository(db, stamps)
        val engine = SyncEngine(db, stamps, blobs, DeviceInfo(name, "test", "1.0", 1), { folder("fetch") }) { START }
        val cloud = CloudSync(db, engine, SyncedSettings(db, stamps), scope, File(folder("state"), "sync.json"), open = { store })
        val told = CopyOnWriteArrayList<Incoming>()

        suspend fun keep(bytes: ByteArray): String {
            val stored = blobs.put(ByteArrayInputStream(bytes))
            db.blobs().upsert(BlobRow(stored.hash, stored.size, "image/png", START))
            return stored.hash
        }

        /** Everything told so far, together, once some of it is [enough]. */
        suspend fun heard(enough: (Incoming) -> Boolean): Incoming = withTimeout(10_000) {
            while (told.none(enough)) delay(10)
            told.reduce(Incoming::plus)
        }

        suspend fun connect() {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { cloud.incoming.collect { told += it } }
            cloud.start()
            cloud.isShared()
            cloud.connect("someone")
            atRest()
        }

        /** Waits until a sync has come to an end, well or badly. */
        suspend fun atRest() = withTimeout(10_000) {
            while (cloud.status.value.let { it.syncing || (it.lastSync == null && it.problem == null) }) delay(10)
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        databases.forEach { it.close() }
        scratch.forEach { it.deleteRecursively() }
    }

    private fun folder(name: String) = File(context.cacheDir, "$name-${System.nanoTime()}").also {
        it.mkdirs()
        scratch += it
    }

    /** A notebook with [pictures] on its page, sent by a tablet. Returns its id, its page's and the pictures' files. */
    private suspend fun sent(vararg pictures: ByteArray): Triple<String, String, List<String>> {
        val tablet = Device("Tablet")
        val notebook = tablet.library.createNotebook("Biology", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val page = tablet.documents.pages(notebook.id).single()
        val files = pictures.map { tablet.keep(it) }
        tablet.documents.applyEdit(notebook.id, emptyList(), files.map { ImageElement(Ids.next(), page.id, 9L, it, 40f, 30f) })
        tablet.engine.sync(store, CloudState(Ids.next()))
        return Triple(notebook.id, page.id, files)
    }

    @Test
    fun rowsAreToldBeforeAnyFileAndEachFileAsItLands() = runBlocking<Unit> {
        val (notebook, page, files) = sent(byteArrayOf(1, 2, 3), byteArrayOf(4, 5, 6))
        val phone = Device("Phone")
        val told = ArrayList<Incoming>()

        val outcome = phone.engine.sync(store, CloudState(Ids.next()), arrived = { news ->
            // Whoever is told can use it at once.
            assertThat(phone.documents.notebook(notebook)).isNotNull()
            for (hash in news.allFiles) assertThat(phone.blobs.exists(hash)).isTrue()
            if (news.files.isEmpty()) for (hash in files) assertThat(phone.blobs.exists(hash)).isFalse()
            told += news
        })

        assertThat(told).hasSize(3)
        assertThat(told[0].notebooks).containsExactly(notebook)
        assertThat(told[0].pages).containsExactly(page)
        assertThat(told[0].files).isEmpty()
        for (news in told.drop(1)) assertThat(news).isEqualTo(Incoming(files = mapOf(notebook to news.allFiles)))
        assertThat(told.drop(1).flatMap { it.allFiles }).containsExactlyElementsIn(files)
        assertThat(outcome.incoming.files).containsExactly(notebook, files.toSet())
    }

    @Test
    fun aFileThatComesLongAfterItsPageIsToldOfAlone() = runBlocking<Unit> {
        val (notebook, _, files) = sent(byteArrayOf(1, 2, 3))
        val phone = Device("Phone")
        // On a metered connection the rows come and the picture waits.
        val rows = phone.engine.sync(store, CloudState(Ids.next()), files = false)
        assertThat(rows.incoming.files).isEmpty()

        val later = phone.engine.sync(store, rows.state)

        assertThat(later.incoming).isEqualTo(Incoming(files = mapOf(notebook to files.toSet())))
        assertThat(phone.engine.sync(store, later.state).incoming.isEmpty).isTrue()
    }

    @Test
    fun aFileIsToldOfForEveryNotebookThatUsesItHoweverItIsUsed() = runBlocking<Unit> {
        val tablet = Device("Tablet")
        val file = tablet.keep(byteArrayOf(1, 2, 3))
        val books = List(4) { tablet.library.createNotebook("Book $it", null, Paper.DEFAULT, PageSize.A4, cover = 1).id }
        val pages = books.map { tablet.documents.pages(it).single() }
        tablet.documents.applyEdit(books[0], emptyList(), listOf(ImageElement(Ids.next(), pages[0].id, 1L, file, 40f, 30f)))
        val card = WebElement(Ids.next(), pages[1].id, 1L, WebKind.CARD, "https://example.org", "Cells", "", "example.org", file, 320f, 96f)
        tablet.documents.applyEdit(books[1], emptyList(), listOf(card))
        tablet.documents.savePage(pages[2].copy(pdf = PdfRef(file, 0)))
        tablet.engine.sync(store, CloudState(Ids.next()))

        val incoming = Device("Phone").engine.sync(store, CloudState(Ids.next())).incoming

        assertThat(incoming.files.keys).containsExactly(books[0], books[1], books[2])
        assertThat(incoming.allFiles).containsExactly(file)
    }

    @Test
    fun aSyncThatFailsHasToldAllItBroughtInAndTheNextTellsTheRest() = runBlocking<Unit> {
        val (notebook, page, files) = sent(byteArrayOf(1, 2, 3), byteArrayOf(4, 5, 6))
        var fetched = 0
        // The connection goes while the second picture is on its way.
        store.broken = { SyncLayout.parseBlob(it) != null && ++fetched > 1 }
        val phone = Device("Phone")

        phone.connect()

        assertThat(phone.cloud.status.value.problem).isEqualTo(CloudSync.Problem.FAILED)
        val first = phone.heard { it.files.isNotEmpty() }
        assertThat(first.notebooks).containsExactly(notebook)
        assertThat(first.pages).containsExactly(page)
        assertThat(first.allFiles).hasSize(1)
        assertThat(phone.blobs.exists(first.allFiles.single())).isTrue()

        store.broken = { false }
        phone.told.clear()
        phone.cloud.syncNow()

        val second = phone.heard { it.files.isNotEmpty() }
        assertThat(second).isEqualTo(Incoming(files = mapOf(notebook to files.toSet() - first.allFiles)))
    }

    @Test
    fun rowsAreToldWhenTheSyncFailsBeforeAnyFileIsLookedFor() = runBlocking<Unit> {
        val (notebook, _, _) = sent()
        val more = Device("Laptop", id = "ffffffff-0000-7000-8000-00000000000f")
        more.library.createNotebook("Unread", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        more.engine.sync(store, CloudState(more.id))
        // The tablet's changes are read; the laptop's, which come after them, are not.
        store.broken = { SyncLayout.parseLog(it)?.device == more.id }
        val phone = Device("Phone")

        phone.connect()

        assertThat(phone.cloud.status.value.problem).isEqualTo(CloudSync.Problem.FAILED)
        assertThat(phone.heard { it.notebooks.isNotEmpty() }.notebooks).containsExactly(notebook)
    }

    @Test
    fun aSyncThatIsStoppedHasToldAllItBroughtIn() = runBlocking<Unit> {
        val (notebook, _, files) = sent(byteArrayOf(1, 2, 3))
        val phone = Device("Phone")
        val told = ArrayList<Incoming>()
        // Stopped, as Android stops work in the background, between keeping the picture and noting when.
        lateinit var job: Job
        val stopped = SyncEngine(phone.db, phone.stamps, phone.blobs, DeviceInfo("Phone", "test", "1.0", 1), { folder("fetch") }) {
            job.cancel()
            START
        }
        job = launch(Dispatchers.Default, start = CoroutineStart.LAZY) {
            stopped.sync(store, CloudState(Ids.next()), arrived = {
                // Telling may take a moment, and still goes through.
                yield()
                told += it
            })
        }
        job.join()

        assertThat(job.isCancelled).isTrue()
        assertThat(phone.blobs.exists(files.single())).isTrue()
        assertThat(told.reduce(Incoming::plus).notebooks).containsExactly(notebook)
        assertThat(told.last()).isEqualTo(Incoming(files = mapOf(notebook to files.toSet())))
    }

    @Test
    fun aSyncThatIsStoppedWhileTellingStillTellsIt() = runBlocking<Unit> {
        val (notebook, _, files) = sent(byteArrayOf(1, 2, 3))
        for (stopAt in 1..2) {
            val phone = Device("Phone $stopAt")
            val told = ArrayList<Incoming>()
            var telling = 0
            lateinit var job: Job
            job = launch(Dispatchers.Default, start = CoroutineStart.LAZY) {
                phone.engine.sync(store, CloudState(Ids.next()), arrived = {
                    // Stopped after the telling has begun, and before whoever listens has taken it in.
                    if (++telling == stopAt) job.cancel()
                    yield()
                    told += it
                })
            }
            job.join()

            assertThat(job.isCancelled).isTrue()
            assertThat(told.reduce(Incoming::plus).notebooks).containsExactly(notebook)
            // Every file that was kept has been told of.
            assertThat(told.reduce(Incoming::plus).allFiles).isEqualTo(files.filter { phone.blobs.exists(it) }.toSet())
            if (stopAt == 2) assertThat(told.last()).isEqualTo(Incoming(files = mapOf(notebook to files.toSet())))
        }
    }

    private companion object {
        const val START = 1_765_300_000_000L
    }
}

package app.bansho.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.bansho.AppContainer
import app.bansho.data.BlobStore
import app.bansho.data.DocumentRepository
import app.bansho.data.LibraryRepository
import app.bansho.data.Stamps
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.sync.CloudState
import app.bansho.data.sync.DeviceInfo
import app.bansho.data.sync.RemoteFile
import app.bansho.data.sync.RemoteMissingException
import app.bansho.data.sync.RemoteStore
import app.bansho.data.sync.SyncEngine
import app.bansho.ink.ImageItem
import app.bansho.ink.PageEntry
import app.bansho.ink.PageItem
import app.bansho.ink.PaintedPdf
import app.bansho.ink.WebItem
import app.bansho.model.Affine
import app.bansho.model.Ids
import app.bansho.model.ImageElement
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PdfRef
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import app.bansho.model.sync.SyncLayout
import app.bansho.ui.editor.EditorViewModel
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentSkipListMap
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures and a PDF that come from another device while the notebook they
 * are in is open: the whole app but its screens, syncing with a store in
 * memory. They must show where they belong, and nothing else may change.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, shadows = [PaintedPdf::class, PaintedPdf.Page::class])
class FilesArriveTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val store = Store()
    private lateinit var container: AppContainer
    private lateinit var notebookId: String

    /** A store in memory that holds pictures and PDFs back until [letThrough]. */
    private class Store : RemoteStore {
        val files = ConcurrentSkipListMap<String, ByteArray>()
        val asked = CompletableDeferred<Unit>()
        private val gate = CompletableDeferred<Unit>()

        fun letThrough() = gate.complete(Unit)

        override suspend fun list() = files.map { RemoteFile(it.key, it.value.size.toLong()) }

        override suspend fun read(name: String) = files[name] ?: throw RemoteMissingException(name)

        override suspend fun write(name: String, bytes: ByteArray) {
            files[name] = bytes.copyOf()
        }

        override suspend fun upload(name: String, source: File) = write(name, source.readBytes())

        override suspend fun download(name: String, target: File) {
            asked.complete(Unit)
            gate.await()
            target.writeBytes(read(name))
        }

        override suspend fun delete(name: String) {
            files.remove(name)
        }
    }

    /** What another device wrote: two pages of a red PDF, with a green picture on both and a blue web card on the first. */
    @Before
    fun setUp() = runBlocking {
        val db = BanshoDatabase.inMemory(context)
        val blobs = BlobStore(File(context.cacheDir, "tablet-${System.nanoTime()}"))
        val stamps = Stamps(db)
        val library = LibraryRepository(db, stamps, blobs, shared = { true })
        val documents = DocumentRepository(db, stamps)
        val pdf = blobs.put(PaintedPdf.bytes(Color.RED).inputStream()).hash
        val green = blobs.put(plain(Color.GREEN).inputStream()).hash
        val blue = blobs.put(plain(Color.BLUE).inputStream()).hash

        val notebook = library.createNotebook("Cells", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val first = documents.pages(notebook.id).single().copy(pdf = PdfRef(pdf, 0))
        val second = first.copy(id = Ids.next(), orderKey = "b", pdf = PdfRef(pdf, 1))
        documents.savePages(notebook.id, listOf(first, second))
        val pictures = listOf(first, second).map {
            ImageElement(Ids.next(), it.id, 1L, green, 100f, 100f, Affine.translation(PICTURE - 50f, PICTURE - 50f))
        }
        val card = WebElement(
            Ids.next(), first.id, 2L, WebKind.CARD, "https://example.org", "Cells", "", "example.org", blue, 320f, 96f,
            Affine.translation(100f, CARD - 48f),
        )
        documents.applyEdit(notebook.id, emptyList(), pictures + card)
        SyncEngine(db, stamps, blobs, DeviceInfo("Tablet", "test", "1.0", 1), { File(context.cacheDir, "sent") })
            .sync(store, CloudState(Ids.next()))
        assertThat(store.files.keys.filter { SyncLayout.parseBlob(it) != null }).hasSize(3)
        db.close()
        // Off a device, the graphics library breaks if two threads are the first to read a picture
        // from a file, so one is read here before the app has its threads.
        blobs.file(green).inputStream().use { assertThat(BitmapFactory.decodeFileDescriptor(it.fd)).isNotNull() }

        notebookId = notebook.id
        container = AppContainer(context, reach = { store })
    }

    @After
    fun tearDown() = container.scope.cancel()

    private fun plain(colour: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(colour)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    /** Lets the main thread work until [done], as it would by itself on a device. */
    private fun until(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 15_000_000_000L
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            check(System.nanoTime() < end) { "waited too long until $what" }
            Thread.sleep(5)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> now(work: suspend () -> T): T {
        val result = container.scope.async { work() }
        until("the work was done") { result.isCompleted }
        return result.getCompleted()
    }

    private fun Bitmap.at(x: Float, y: Float): Int {
        val scale = width / PageSize.A4.width
        return getPixel((x * scale).toInt(), (y * scale).toInt())
    }

    private fun assertColour(actual: Int, expected: Int) {
        val apart = listOf(Color.red(actual) - Color.red(expected), Color.green(actual) - Color.green(expected), Color.blue(actual) - Color.blue(expected))
        assertThat(apart.maxOf(::abs)).isLessThan(12)
    }

    private fun assertShowsNoFile(bitmap: Bitmap) {
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            val colour = bitmap.getPixel(x, y)
            val parts = listOf(Color.red(colour), Color.green(colour), Color.blue(colour))
            assertThat(parts.max() - parts.min()).isLessThan(100)
        }
    }

    /** The notebook open on its first page, its rows here and its files on their way. */
    private fun openWithoutFiles(): EditorViewModel {
        container.cloudSync.connect("someone")
        until("the rows are in and the files are asked for") { store.asked.isCompleted }
        val editor = EditorViewModel(notebookId, container)
        until("the notebook opened") { editor.session.status == EditorSession.Status.READY }
        editor.session.requestLoad(0)
        until("the first page was read") { editor.session.pages[0].load == PageEntry.Load.LOADED }
        assertThat(editor.session.pages[0].elements).hasSize(2)
        assertThat(editor.session.pages[0].elements.none { it.isShown }).isTrue()
        return editor
    }

    /** Whether a picture or a web card has its pixels. */
    private val PageItem.isShown: Boolean
        get() = when (this) {
            is ImageItem -> bitmap != null
            is WebItem -> bitmap != null
            else -> error("not a picture")
        }

    @Test
    fun `files that come while their notebook is open show in it, in its thumbnails and on its cover`() {
        val editor = openWithoutFiles()
        val session = editor.session
        // The second page is far down the notebook: only its thumbnail is on show.
        assertThat(session.pages[1].load).isEqualTo(PageEntry.Load.NOT_LOADED)

        val versions = session.pages.map(editor::thumbnailVersion)
        for ((entry, version) in session.pages.zip(versions)) assertShowsNoFile(now { editor.load(entry.id, version) }!!)
        val contentAt = now { container.data.library.observeNotebooks().first() }.single().contentAt
        assertShowsNoFile(now { container.covers.load(notebookId, contentAt) }!!)
        val coverVersion = container.covers.version(notebookId)
        // A cover without its pictures is not kept for the next time the app runs.
        val keptCover = File(context.cacheDir, "covers/$notebookId.jpg")
        assertThat(keptCover.exists()).isFalse()
        // The canvas asks for its PDF as it draws, and gets nothing.
        val ref = session.pages[0].page.pdf!!
        assertThat(container.pdfPages.get(ref, 500f) {}).isNull()

        val drawnAgain = ArrayList<String>()
        val edited = ArrayList<String>()
        session.addListener(object : EditorSession.Listener {
            override fun onPagesChanged() { edited += "pages" }
            override fun onInkChanged(entry: PageEntry) { edited += entry.id }
            override fun onBackgroundChanged(entry: PageEntry) { edited += entry.id }
            override fun onUnloaded(entry: PageEntry) { edited += entry.id }
            override fun onFilesArrived(entry: PageEntry) {
                drawnAgain += entry.id
                container.pdfPages.get(ref, 500f) {}
            }
        })
        val elements = session.pages[0].elements.toList()

        store.letThrough()
        until("the sync was done") { container.cloudSync.status.value.lastSync != null }
        until("the canvas has the PDF") { container.pdfPages.get(ref, 500f) {} != null }
        until("the picture and the card's are here") { session.pages[0].elements.all { it.isShown } }
        until("every page was drawn again") { drawnAgain.toSet() == session.pages.map { it.id }.toSet() }
        until("the cover is to be made again") { container.covers.version(notebookId) > coverVersion }

        for ((index, entry) in session.pages.withIndex()) {
            val version = editor.thumbnailVersion(entry)
            assertThat(version).isNotEqualTo(versions[index])
            val thumbnail = now { editor.load(entry.id, version) }!!
            assertColour(thumbnail.at(20f, 20f), Color.RED)
            assertColour(thumbnail.at(PICTURE, PICTURE), Color.GREEN)
            if (index == 0) assertColour(thumbnail.at(145f, CARD), Color.BLUE)
        }
        val cover = now { container.covers.load(notebookId, contentAt) }!!
        assertColour(cover.at(20f, 20f), Color.RED)
        assertColour(cover.at(PICTURE, PICTURE), Color.GREEN)
        assertColour(cover.at(145f, CARD), Color.BLUE)
        assertThat(keptCover.exists()).isTrue()

        // Nothing else happened: no edit, nothing to undo or to send, the same things on the page.
        assertThat(edited).isEmpty()
        assertThat(session.canUndo).isFalse()
        assertThat(session.pages[0].elements).containsExactlyElementsIn(elements).inOrder()
        assertThat(now { container.data.database.sync().dirtyCount() }).isEqualTo(0)
    }

    @Test
    fun `what was taken off the page before its file came shows when undo brings it back`() {
        val editor = openWithoutFiles()
        val session = editor.session
        val entry = session.pages[0]
        val picture = entry.elements.single { it is ImageItem }
        session.replaceInk(entry, listOf(picture), listOf(picture.withTransform(Affine.translation(10f, 10f))))
        session.clearPage(0)
        assertThat(entry.elements).isEmpty()

        store.letThrough()
        until("the sync was done") { container.cloudSync.status.value.lastSync != null }

        session.undo()
        assertThat(entry.elements).hasSize(2)
        until("both are shown again") { entry.elements.all { it.isShown } }
        session.undo()
        assertThat(entry.elements).contains(picture)
        assertThat(entry.elements.all { it.isShown }).isTrue()
    }

    private companion object {
        /** The middle of the picture, across and down, in page points. */
        const val PICTURE = 400f

        /** The middle of the web card, down. */
        const val CARD = 600f
    }
}

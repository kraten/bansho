package app.bansho.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.db.BlobRow
import app.bansho.data.linked.FolderSync
import app.bansho.data.linked.Incoming
import app.bansho.data.linked.SyncState
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.HlcClock
import app.bansho.model.Ids
import app.bansho.model.ImageElement
import app.bansho.model.OrderKey
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.StrokeElement
import app.bansho.model.StrokePoints
import app.bansho.model.TextElement
import app.bansho.model.folder.ElementRecord
import app.bansho.model.folder.FileTree
import app.bansho.model.folder.FolderFormat
import app.bansho.model.folder.FolderLayout
import app.bansho.model.folder.FolderTree
import app.bansho.model.folder.FolderView
import app.bansho.model.folder.NotebookRecord
import app.bansho.model.folder.PageRecord
import app.bansho.model.folder.TreeEntry
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FolderSyncTest {
    private lateinit var context: Context
    private lateinit var db: BanshoDatabase
    private lateinit var blobs: BlobStore
    private lateinit var stamps: Stamps
    private lateinit var library: LibraryRepository
    private lateinit var documents: DocumentRepository
    private lateinit var sync: FolderSync
    private lateinit var root: File
    private lateinit var tree: CountingTree
    private val scratch = ArrayList<File>()
    private var now = 1_700_000_000_000L

    /** A folder on disk that also counts the files written to it. */
    private class CountingTree(private val inner: FileTree) : FolderTree by inner {
        val written = ArrayList<String>()

        override fun write(path: List<String>, bytes: ByteArray) {
            written += path.joinToString("/")
            inner.write(path, bytes)
        }

        override fun copyFrom(path: List<String>, source: File) {
            written += path.joinToString("/")
            inner.copyFrom(path, source)
        }

        override fun list(path: List<String>): List<TreeEntry> = inner.list(path)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        open()
        root = folder("linked")
        tree = CountingTree(FileTree(root))
    }

    /** A fresh library: its own database and file store. */
    private fun open() {
        db = BanshoDatabase.inMemory(context)
        blobs = BlobStore(folder("blobs"))
        stamps = Stamps(db) { now }
        library = LibraryRepository(db, stamps, blobs)
        documents = DocumentRepository(db, stamps)
        sync = FolderSync(db, stamps, blobs) { now }
    }

    private fun folder(name: String) = File(context.cacheDir, "$name-${System.nanoTime()}").also {
        it.mkdirs()
        scratch += it
    }

    @After
    fun tearDown() {
        db.close()
        scratch.forEach { it.deleteRecursively() }
    }

    private fun stroke(pageId: String, z: Long) = StrokeElement(
        id = Ids.next(),
        pageId = pageId,
        z = z,
        brush = BrushSpec(BrushKind.PEN, 0xFF1B1C20.toInt(), 1.4f),
        points = StrokePoints(floatArrayOf(10f, 20f), floatArrayOf(10f, 12f), intArrayOf(0, 8)),
    )

    private fun text(pageId: String, words: String, z: Long = 50L, id: String = Ids.next()) =
        TextElement(id, pageId, z, words, 160f, 20f, 16f, 0xFF1B1C20.toInt())

    /** A future stamp, as something writing from another machine would mint. */
    private fun later(seconds: Long) = HlcClock.pack(now + seconds * 1000, 0)

    private suspend fun notebookWithInk(title: String = "Biology"): Pair<String, String> {
        val notebook = library.createNotebook(title, null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val page = documents.pages(notebook.id).single()
        documents.applyEdit(notebook.id, emptyList(), listOf(stroke(page.id, 1L), text(page.id, "Cells")))
        return notebook.id to page.id
    }

    private fun pageFile(dir: String, pageId: String) =
        FolderFormat.decodePage(tree.read(FolderLayout.pagePath(dir, pageId))!!)

    @Test
    fun theFirstPassCopiesTheWholeLibrary() = runTest {
        val folder = library.createFolder("Semester 2", null)
        val (book, page) = notebookWithInk()
        val picture = blobs.put(ByteArrayInputStream(byteArrayOf(1, 2, 3)))
        db.blobs().upsert(BlobRow(picture.hash, picture.size, "image/png", now))
        documents.applyEdit(book, emptyList(), listOf(ImageElement(Ids.next(), page, 9L, picture.hash, 40f, 30f)))

        val state = sync.push(tree, SyncState())

        assertThat(state.dirs).containsExactly(book, "Biology.bansho")
        assertThat(FolderFormat.decodeLibrary(tree.read(listOf(FolderLayout.LIBRARY))!!).map { it.name })
            .containsExactly(folder.name)
        val notebook = FolderFormat.decodeNotebook(tree.read(FolderLayout.notebookPath("Biology.bansho"))!!)
        assertThat(notebook.notebook.title).isEqualTo("Biology")
        assertThat(notebook.pages.map { it.id }).containsExactly(page)
        assertThat(pageFile("Biology.bansho", page).elements).hasSize(3)
        assertThat(File(root, "Biology.bansho/files/${picture.hash}.png").readBytes()).isEqualTo(byteArrayOf(1, 2, 3))
        assertThat(File(root, FolderLayout.README).isFile).isTrue()
    }

    @Test
    fun aPictureThatComesAfterItsPageIsCopiedToo() = runTest {
        val (book, page) = notebookWithInk()
        val bytes = byteArrayOf(1, 2, 3)
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        documents.applyEdit(book, emptyList(), listOf(ImageElement(Ids.next(), page, 9L, hash, 40f, 30f)))
        // Something written long after, so nothing about the page itself says it is to be copied again.
        now += 60_000
        library.createNotebook("Later", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val state = sync.push(tree, SyncState())
        val files = listOf(state.dirs.getValue(book), FolderLayout.FILES)
        assertThat(tree.list(files)).isEmpty()

        blobs.put(ByteArrayInputStream(bytes))
        tree.written.clear()
        sync.push(tree, state, Incoming(files = mapOf(book to setOf(hash))))

        assertThat(tree.list(files).map { FolderLayout.hashOfFileName(it.name) }).containsExactly(hash)
        assertThat(tree.written).doesNotContain(FolderLayout.pagePath(state.dirs.getValue(book), page).joinToString("/"))
    }

    @Test
    fun laterPassesWriteOnlyWhatChanged() = runTest {
        val (book, page) = notebookWithInk("Biology")
        val (_, otherPage) = notebookWithInk("Physics")
        var state = sync.push(tree, SyncState())
        // Each pass looks a few seconds behind the last, so a write racing it is never missed;
        // the pass after the first one may therefore write a page again. Settle that first.
        now += 60_000
        documents.applyEdit(book, emptyList(), listOf(text(page, "Ribosomes")))
        state = sync.push(tree, state)
        tree.written.clear()

        now += 60_000
        documents.applyEdit(book, emptyList(), listOf(text(page, "Mitochondria")))
        state = sync.push(tree, state)

        assertThat(tree.written).containsExactly("Biology.bansho/notebook.json", "Biology.bansho/pages/$page.json")
        assertThat(pageFile("Biology.bansho", page).elements.mapNotNull { (it.element as? TextElement)?.text })
            .containsExactly("Cells", "Ribosomes", "Mitochondria")
        assertThat(pageFile("Physics.bansho", otherPage).elements).hasSize(2)
        assertThat(state.dirs).hasSize(2)
    }

    @Test
    fun aRenamedNotebookIsRenamedInTheFolderAndADeletedOneLeavesIt() = runTest {
        val (book, _) = notebookWithInk("Biology")
        val (gone, _) = notebookWithInk("Physics")
        var state = sync.push(tree, SyncState())

        now += 60_000
        library.renameNotebook(book, "Cell Biology")
        library.trashNotebook(gone)
        library.deleteNotebookForever(gone)
        state = sync.push(tree, state)

        assertThat(state.dirs).containsExactly(book, "Cell Biology.bansho")
        assertThat(File(root, "Cell Biology.bansho/notebook.json").isFile).isTrue()
        assertThat(File(root, "Biology.bansho").exists()).isFalse()
        assertThat(File(root, "Physics.bansho").exists()).isFalse()
    }

    @Test
    fun changesInTheInboxAreBroughtInTheNewestWinning() = runTest {
        val (book, page) = notebookWithInk()
        var state = sync.push(tree, SyncState())
        val ink = documents.elements(page)
        val strokeId = ink.first { it is StrokeElement }.id
        val textId = ink.first { it is TextElement }.id
        val added = Ids.next()
        val name = FolderView.writeChanges(
            tree,
            FolderFormat.Changes(
                author = "Claude",
                elements = listOf(
                    ElementRecord(added, page, later(10), text(page, "From Claude", z = 99L, id = added)),
                    ElementRecord(strokeId, page, later(11), null),
                    // Older than what the app holds, so it changes nothing.
                    ElementRecord(textId, page, 1L, text(page, "stale", id = textId)),
                ),
            ),
        )

        val (incoming, applied) = sync.bringIn(tree)
        assertThat(applied).containsExactly(name)
        assertThat(incoming.pages).containsExactly(page)
        assertThat(incoming.notebooks).containsExactly(book)
        val words = documents.elements(page).map { (it as? TextElement)?.text ?: "stroke" }
        assertThat(words).containsExactly("Cells", "From Claude").inOrder()

        state = sync.push(tree, state, incoming)
        sync.clearInbox(tree, applied)
        assertThat(pageFile("Biology.bansho", page).elements.filter { !it.deleted }.map { it.id })
            .containsExactly(textId, added)
        assertThat(tree.list(listOf(FolderLayout.INBOX))).isEmpty()

        // Stamps keep rising past what arrived, so the next edit here is the newest.
        now += 1_000
        documents.applyEdit(book, listOf(added), emptyList())
        assertThat(db.linked().elements(listOf(added)).single().stamp).isGreaterThan(later(10))
        assertThat(state.watermark).isGreaterThan(0L)
    }

    @Test
    fun aNotebookMadeOutsideTheAppJoinsTheLibrary() = runTest {
        val id = Ids.next()
        val pageId = Ids.next()
        val stamp = later(5)
        FolderView.writeChanges(
            tree,
            FolderFormat.Changes(
                author = "Claude",
                notebooks = listOf(
                    NotebookRecord(id, "Revision plan", null, 2, Paper.DEFAULT, PageSize.A4, false, now, now, null, stamp),
                ),
                pages = listOf(PageRecord(Page(pageId, id, OrderKey.FIRST, PageSize.A4, Paper.DEFAULT, null), stamp)),
                elements = listOf(ElementRecord(Ids.next(), pageId, stamp, text(pageId, "Week 1"))),
            ),
        )

        val (incoming, _) = sync.bringIn(tree)
        val state = sync.push(tree, SyncState(watermark = 1L), incoming)

        val listed = library.observeNotebooks().first().map { it.notebook.title }
        assertThat(listed).containsExactly("Revision plan")
        assertThat(incoming.pageLists).containsExactly(id)
        assertThat(state.dirs).containsExactly(id, "Revision plan.bansho")
        assertThat(pageFile("Revision plan.bansho", pageId).elements).hasSize(1)
    }

    @Test
    fun aLibraryInTheFolderIsBroughtBackOnANewDevice() = runTest {
        library.createFolder("Semester 2", null)
        val (book, page) = notebookWithInk()
        val picture = blobs.put(ByteArrayInputStream(byteArrayOf(7, 7, 7)))
        db.blobs().upsert(BlobRow(picture.hash, picture.size, "image/jpeg", now))
        documents.applyEdit(book, emptyList(), listOf(ImageElement(Ids.next(), page, 9L, picture.hash, 40f, 30f)))
        sync.push(tree, SyncState())
        db.close()

        open()
        val (incoming, _) = sync.restore(tree)

        assertThat(incoming.notebooks).contains(book)
        assertThat(library.observeNotebooks().first().map { it.notebook.title }).containsExactly("Biology")
        assertThat(library.observeFolders().first().map { it.name }).containsExactly("Semester 2")
        assertThat(documents.elements(page)).hasSize(3)
        assertThat(blobs.exists(picture.hash)).isTrue()
        assertThat(db.blobs().find(picture.hash)?.mime).isEqualTo("image/jpeg")
    }

    @Test
    fun aShapeIsStoredAndCopiedAsItWas() = runTest {
        val (book, page) = notebookWithInk()
        val shape = app.bansho.model.VectorElement(
            id = Ids.next(),
            pageId = page,
            z = 80L,
            kind = app.bansho.model.VectorKind.LINE,
            style = app.bansho.model.VectorStyle(0xFF1971C2.toInt(), strokeStyle = app.bansho.model.StrokeStyle.DOTTED, roughness = 2),
            seed = 31,
            points = floatArrayOf(0f, 0f, 40f, -20f, 90f, 10f),
            lineType = app.bansho.model.LineType.CURVED,
            endHead = app.bansho.model.LineHead.TRIANGLE,
            transform = app.bansho.model.Affine.translation(50f, 60f),
        )
        documents.applyEdit(book, emptyList(), listOf(shape))
        assertThat(documents.elements(page).single { it.id == shape.id }).isEqualTo(shape)

        sync.push(tree, SyncState())
        assertThat(pageFile("Biology.bansho", page).elements.single { it.id == shape.id }.element).isEqualTo(shape)
    }

    @Test
    fun linksCardsAndTablesAreStoredAndCopiedAsTheyWere() = runTest {
        val (book, page) = notebookWithInk()
        val linkedStroke = documents.elements(page).first { it is StrokeElement }.let { (it as StrokeElement).copy(link = app.bansho.model.Links.toPage(page)) }
        val preview = blobs.put(ByteArrayInputStream(byteArrayOf(4, 5, 6)))
        db.blobs().upsert(BlobRow(preview.hash, preview.size, "image/jpeg", now))
        val card = app.bansho.model.WebElement(
            id = Ids.next(), pageId = page, z = 90L, kind = app.bansho.model.WebKind.VIDEO,
            url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ", title = "A video", site = "youtube.com",
            image = preview.hash, width = 320f, height = 220f,
        )
        val table = app.bansho.model.TableElement.blank(Ids.next(), page, 91L, 2, 2, 14f, 0xFF1C2120.toInt(), app.bansho.model.Affine.translation(5f, 5f))
            .withCell(0, 0, "Term").copy(link = "https://example.com/glossary")
        documents.applyEdit(book, emptyList(), listOf(linkedStroke, card, table))
        val stored = documents.elements(page).associateBy { it.id }
        assertThat(stored.getValue(linkedStroke.id).link).isEqualTo(linkedStroke.link)
        assertThat(stored.getValue(card.id)).isEqualTo(card)
        assertThat(stored.getValue(table.id)).isEqualTo(table)

        sync.push(tree, SyncState())
        val copied = pageFile("Biology.bansho", page).elements.associate { it.id to it.element }
        assertThat(copied.getValue(card.id)).isEqualTo(card)
        assertThat(copied.getValue(table.id)).isEqualTo(table)
        // The preview's picture travels with the note.
        assertThat(File(root, "Biology.bansho/files/${preview.hash}.jpg").isFile).isTrue()
        // And cleaning up leaves it, since a card still shows it.
        library.purge()
        assertThat(blobs.exists(preview.hash)).isTrue()
    }

    @Test
    fun anInboxFileThatIsStillArrivingIsLeftForLater() = runTest {
        tree.write(listOf(FolderLayout.INBOX, "00000000000000000001-half.json"), "{ \"format\": \"ban".toByteArray())
        val (incoming, applied) = sync.bringIn(tree)
        assertThat(incoming).isEqualTo(Incoming())
        assertThat(applied).isEmpty()
        assertThat(tree.list(listOf(FolderLayout.INBOX))).hasSize(1)
    }
}

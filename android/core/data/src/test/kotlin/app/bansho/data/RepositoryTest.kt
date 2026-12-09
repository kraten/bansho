package app.bansho.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.db.BlobRow
import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.Folder
import app.bansho.model.Ids
import app.bansho.model.ImageElement
import app.bansho.model.OrderKey
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.PdfRef
import app.bansho.model.ShapeKind
import app.bansho.model.StickerElement
import app.bansho.model.StrokeElement
import app.bansho.model.StrokePoints
import app.bansho.model.TextElement
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RepositoryTest {
    private lateinit var context: Context
    private lateinit var db: BanshoDatabase
    private lateinit var blobDir: File
    private lateinit var blobs: BlobStore
    private lateinit var library: LibraryRepository
    private lateinit var documents: DocumentRepository
    private var now = 1_700_000_000_000L

    private val paper = Paper(PaperTemplate.GRID, PaperTone.IVORY)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = BanshoDatabase.inMemory(context)
        blobDir = File(context.cacheDir, "test-blobs-${System.nanoTime()}")
        blobs = BlobStore(blobDir)
        val stamps = Stamps(db) { now }
        library = LibraryRepository(db, stamps, blobs)
        documents = DocumentRepository(db, stamps)
    }

    @After
    fun tearDown() {
        db.close()
        blobDir.deleteRecursively()
    }

    private fun stroke(pageId: String, z: Long, x: Float = 10f) = StrokeElement(
        id = Ids.next(),
        pageId = pageId,
        z = z,
        brush = BrushSpec(BrushKind.PEN, 0xFF1B2421.toInt(), 1.4f),
        points = StrokePoints(
            x = floatArrayOf(x, x + 5f, x + 9.5f),
            y = floatArrayOf(20f, 24f, 31.25f),
            t = intArrayOf(0, 8, 16),
            pressure = floatArrayOf(0.2f, 0.6f, 0.4f),
        ),
        transform = Affine.translation(3f, -2f),
        shape = ShapeKind.LINE,
    )

    @Test
    fun `a new notebook starts with one page of its paper`() = runTest {
        val notebook = library.createNotebook("  Physics\n101  ", null, paper, PageSize.A4, cover = 2)

        val pages = documents.pages(notebook.id)

        assertThat(notebook.title).isEqualTo("Physics101")
        assertThat(pages).hasSize(1)
        assertThat(pages[0].paper).isEqualTo(paper)
        assertThat(pages[0].size).isEqualTo(PageSize.A4)
        assertThat(pages[0].orderKey).isEqualTo(OrderKey.FIRST)
        val summary = library.observeNotebooks().first().single()
        assertThat(summary.pageCount).isEqualTo(1)
        assertThat(summary.firstPageId).isEqualTo(pages[0].id)
    }

    @Test
    fun `a blank title falls back to Untitled and long titles are capped`() = runTest {
        val blank = library.createNotebook("   ", null, paper, PageSize.A4, 0)
        val long = library.createNotebook("x".repeat(500), null, paper, PageSize.A4, 0)

        assertThat(blank.title).isEqualTo("Untitled")
        assertThat(long.title).hasLength(LibraryRepository.MAX_TITLE_LENGTH)
    }

    @Test
    fun `strokes survive a save and load exactly`() = runTest {
        val notebook = library.createNotebook("Notes", null, paper, PageSize.A4, 0)
        val page = documents.pages(notebook.id).single()
        val first = stroke(page.id, z = 2)
        val second = stroke(page.id, z = 1, x = 200f)

        documents.applyEdit(notebook.id, removed = emptyList(), saved = listOf(first, second))
        val loaded = documents.elements(page.id).map { it as StrokeElement }

        // Stacking order, not insertion order.
        assertThat(loaded.map { it.id }).containsExactly(second.id, first.id).inOrder()
        val back = loaded.first { it.id == first.id }
        assertThat(back.brush).isEqualTo(first.brush)
        assertThat(back.transform).isEqualTo(first.transform)
        assertThat(back.shape).isEqualTo(ShapeKind.LINE)
        assertThat(back.points.t).isEqualTo(first.points.t)
        for (i in 0 until back.points.size) {
            assertThat(back.points.x[i]).isWithin(0.0051f).of(first.points.x[i])
            assertThat(back.points.y[i]).isWithin(0.0051f).of(first.points.y[i])
            assertThat(back.points.pressure!![i]).isWithin(0.001f).of(first.points.pressure!![i])
        }
    }

    @Test
    fun `an edit removes and saves in one step and deleted ink can be restored`() = runTest {
        val notebook = library.createNotebook("Notes", null, paper, PageSize.A4, 0)
        val page = documents.pages(notebook.id).single()
        val original = stroke(page.id, z = 1)
        documents.applyEdit(notebook.id, emptyList(), listOf(original))

        val pieceA = stroke(page.id, z = 2)
        val pieceB = stroke(page.id, z = 3)
        documents.applyEdit(notebook.id, removed = listOf(original.id), saved = listOf(pieceA, pieceB))
        assertThat(documents.elements(page.id).map { it.id }).containsExactly(pieceA.id, pieceB.id)

        // Undo: the pieces go, the original comes back.
        documents.applyEdit(notebook.id, removed = listOf(pieceA.id, pieceB.id), saved = listOf(original))
        assertThat(documents.elements(page.id).map { it.id }).containsExactly(original.id)
    }

    @Test
    fun `a damaged stroke is skipped without losing the rest of the page`() = runTest {
        val notebook = library.createNotebook("Notes", null, paper, PageSize.A4, 0)
        val page = documents.pages(notebook.id).single()
        val good = stroke(page.id, z = 1)
        val bad = stroke(page.id, z = 2)
        documents.applyEdit(notebook.id, emptyList(), listOf(good, bad))
        val badRow = db.elements().list(page.id).first { it.id == bad.id }
        db.elements().upsertAll(listOf(badRow.copy(payload = byteArrayOf(9, 9, 9), stamp = badRow.stamp + 1)))

        val loaded = documents.elements(page.id)

        assertThat(loaded.map { it.id }).containsExactly(good.id)
    }

    @Test
    fun `a sticker survives a save and load beside the ink around it`() = runTest {
        val notebook = library.createNotebook("Stickers", null, paper, PageSize.A4, 0)
        val page = documents.pages(notebook.id).single()
        val under = stroke(page.id, 1)
        val sticker = StickerElement(
            id = Ids.next(),
            pageId = page.id,
            z = 2,
            sticker = "cheeky-piggies/ok",
            width = 120f,
            height = 118.5f,
            transform = Affine.scale(1.5f, 1.5f).then(Affine.translation(40f, 60f)),
        )
        val over = stroke(page.id, 3)
        // An arrow drawn in red, and one left as it was drawn.
        val red = StickerElement(Ids.next(), page.id, 4, "arrows/arrow-7", 60f, 48f, tint = 0xFFC2382E.toInt())
        val plain = StickerElement(Ids.next(), page.id, 5, "arrows/arrow-8", 60f, 48f)
        documents.applyEdit(notebook.id, emptyList(), listOf(under, sticker, over, red, plain))

        val loaded = documents.elements(page.id)
        assertThat(loaded.map { it.id }).containsExactly(under.id, sticker.id, over.id, red.id, plain.id).inOrder()
        assertThat(loaded[1]).isEqualTo(sticker)
        assertThat((loaded[3] as StickerElement).tint).isEqualTo(0xFFC2382E.toInt())
        assertThat((loaded[4] as StickerElement).tint).isEqualTo(StickerElement.NO_TINT)
        documents.applyEdit(notebook.id, listOf(red.id, plain.id), emptyList())

        // Taking it off the page and putting it back is an edit like any other.
        documents.applyEdit(notebook.id, listOf(sticker.id), emptyList())
        assertThat(documents.elements(page.id).map { it.id }).containsExactly(under.id, over.id).inOrder()
        documents.applyEdit(notebook.id, emptyList(), listOf(sticker))
        assertThat(documents.elements(page.id)).hasSize(3)
    }

    @Test
    fun `typed words and a picture survive a save and load`() = runTest {
        val notebook = library.createNotebook("Words", null, paper, PageSize.A4, 0)
        val page = documents.pages(notebook.id).single()
        val words = TextElement(
            id = Ids.next(),
            pageId = page.id,
            z = 1,
            text = "Entropy rises.\nAlways.",
            width = 320f,
            height = 40f,
            fontSize = 16f,
            color = 0xFF27479B.toInt(),
            transform = Affine.translation(24f, 80f),
        )
        val picture = ImageElement(
            id = Ids.next(),
            pageId = page.id,
            z = 2,
            blob = "ab".repeat(32),
            width = 300f,
            height = 200f,
            transform = Affine.scale(0.5f, 0.5f).then(Affine.translation(100f, 300f)),
        )
        documents.applyEdit(notebook.id, emptyList(), listOf(words, picture))

        val loaded = documents.elements(page.id)
        assertThat(loaded).containsExactly(words, picture).inOrder()
    }

    @Test
    fun `housekeeping keeps a picture's file while a page shows it, and lets it go after`() = runTest {
        val photo = blobs.put("photo".toByteArray().inputStream())
        db.blobs().upsert(BlobRow(photo.hash, photo.size, "image/png", now))
        val notebook = library.createNotebook("Trip", null, paper, PageSize.A4, 0)
        val page = documents.pages(notebook.id).single()
        val picture = ImageElement(Ids.next(), page.id, 1, photo.hash, 200f, 150f)
        documents.applyEdit(notebook.id, emptyList(), listOf(picture))

        library.purge()
        assertThat(blobs.exists(photo.hash)).isTrue()

        documents.applyEdit(notebook.id, listOf(picture.id), emptyList())
        library.purge()
        assertThat(blobs.exists(photo.hash)).isFalse()
        assertThat(db.blobs().allHashes()).doesNotContain(photo.hash)
    }

    @Test
    fun `a sticker row that cannot be read is skipped and a kind from the future is left alone`() = runTest {
        val notebook = library.createNotebook("Damaged stickers", null, paper, PageSize.A4, 0)
        val page = documents.pages(notebook.id).single()
        val good = StickerElement(Ids.next(), page.id, 1, "paper/star", 100f, 100f)
        documents.applyEdit(notebook.id, emptyList(), listOf(good))
        val row = db.elements().list(page.id).single()
        db.elements().upsertAll(
            listOf(
                // A name that is not a sticker name, a box that is not a box, and a kind this version has never heard of.
                row.copy(id = "bad-name", payload = row.payload.copyOf(9) + "../../etc/passwd".toByteArray()),
                row.copy(id = "bad-box", payload = row.payload.copyOf().also { it[1] = 0; it[2] = 0; it[3] = 0; it[4] = 0 }),
                row.copy(id = "from-the-future", kind = 99),
            ),
        )
        assertThat(documents.elements(page.id).map { it.id }).containsExactly(good.id)
        // Nothing was thrown away: the rows are still stored for a version that can read them.
        assertThat(db.elements().list(page.id)).hasSize(4)
    }

    @Test
    fun `pages keep their order key order and a deleted page can come back`() = runTest {
        val notebook = library.createNotebook("Notes", null, paper, PageSize.A4, 0)
        val first = documents.pages(notebook.id).single()
        val third = first.copy(id = Ids.next(), orderKey = OrderKey.after(first.orderKey))
        val second = first.copy(id = Ids.next(), orderKey = OrderKey.between(first.orderKey, third.orderKey))
        documents.savePage(third)
        documents.savePage(second)
        assertThat(documents.pages(notebook.id).map { it.id })
            .containsExactly(first.id, second.id, third.id).inOrder()

        documents.deletePage(second)
        assertThat(documents.pages(notebook.id).map { it.id }).containsExactly(first.id, third.id).inOrder()

        documents.savePage(second)
        assertThat(documents.pages(notebook.id).map { it.id })
            .containsExactly(first.id, second.id, third.id).inOrder()
    }

    @Test
    fun `trash hides nothing from the list but marks the notebook and restore clears it`() = runTest {
        val notebook = library.createNotebook("Notes", null, paper, PageSize.A4, 0)

        library.trashNotebook(notebook.id)
        assertThat(library.observeNotebooks().first().single().notebook.trashedAt).isEqualTo(now)

        library.restoreNotebook(notebook.id)
        assertThat(library.observeNotebooks().first().single().notebook.trashedAt).isNull()
    }

    @Test
    fun `deleting forever removes the notebook its pages and its ink`() = runTest {
        val keep = library.createNotebook("Keep", null, paper, PageSize.A4, 0)
        val gone = library.createNotebook("Gone", null, paper, PageSize.A4, 0)
        val keepPage = documents.pages(keep.id).single()
        val gonePage = documents.pages(gone.id).single()
        documents.applyEdit(keep.id, emptyList(), listOf(stroke(keepPage.id, 1)))
        documents.applyEdit(gone.id, emptyList(), listOf(stroke(gonePage.id, 1), stroke(gonePage.id, 2)))

        library.deleteNotebookForever(gone.id)

        assertThat(library.observeNotebooks().first().map { it.notebook.id }).containsExactly(keep.id)
        assertThat(db.pages().find(gonePage.id)).isNull()
        assertThat(db.elements().count(gonePage.id)).isEqualTo(0)
        assertThat(db.elements().maxStamp()).isNotNull()
        assertThat(documents.elements(keepPage.id)).hasSize(1)
    }

    @Test
    fun `expired trash is purged and recent trash is kept`() = runTest {
        val old = library.createNotebook("Old", null, paper, PageSize.A4, 0)
        library.trashNotebook(old.id)
        now += LibraryRepository.TRASH_RETENTION_MILLIS + 1_000
        val recent = library.createNotebook("Recent", null, paper, PageSize.A4, 0)
        library.trashNotebook(recent.id)

        library.expireTrash()

        assertThat(library.observeNotebooks().first().map { it.notebook.id }).containsExactly(recent.id)
    }

    @Test
    fun `duplicate copies pages and ink under new ids`() = runTest {
        val notebook = library.createNotebook("Original", null, paper, PageSize.A4, 3)
        val page = documents.pages(notebook.id).single()
        documents.applyEdit(notebook.id, emptyList(), listOf(stroke(page.id, 1), stroke(page.id, 2)))

        val copy = library.duplicateNotebook(notebook.id, "Original copy")!!
        val copiedPage = documents.pages(copy.id).single()
        val copiedInk = documents.elements(copiedPage.id)

        assertThat(copy.id).isNotEqualTo(notebook.id)
        assertThat(copy.title).isEqualTo("Original copy")
        assertThat(copy.cover).isEqualTo(3)
        assertThat(copiedPage.id).isNotEqualTo(page.id)
        assertThat(copiedInk).hasSize(2)
        assertThat(copiedInk.map { it.id }).containsNoneIn(documents.elements(page.id).map { it.id })
        // Editing the copy leaves the original alone.
        documents.applyEdit(copy.id, copiedInk.map { it.id }, emptyList())
        assertThat(documents.elements(page.id)).hasSize(2)
    }

    @Test
    fun `deleting a folder moves its contents up instead of deleting them`() = runTest {
        val outer = library.createFolder("Semester 1", null)
        val inner = library.createFolder("Maths", outer.id)
        val child = library.createFolder("Homework", inner.id)
        val notebook = library.createNotebook("Calculus", inner.id, paper, PageSize.A4, 0)

        library.deleteFolder(inner.id)

        val folders = library.observeFolders().first()
        assertThat(folders.map { it.id }).containsExactly(outer.id, child.id)
        assertThat(folders.first { it.id == child.id }.parentId).isEqualTo(outer.id)
        assertThat(library.observeNotebooks().first().single().notebook.folderId).isEqualTo(outer.id)
        assertThat(notebook.folderId).isEqualTo(inner.id)
    }

    @Test
    fun `a folder moves with everything in it but never into itself or a folder inside it`() = runTest {
        val outer = library.createFolder("Semester 1", null)
        val inner = library.createFolder("Maths", outer.id)
        val deepest = library.createFolder("Homework", inner.id)
        val other = library.createFolder("Semester 2", null)
        val notebook = library.createNotebook("Calculus", inner.id, paper, PageSize.A4, 0)

        // Into itself, into the folder inside it, or into a folder that is not there: refused, nothing changes.
        assertThat(library.moveFolder(outer.id, outer.id)).isFalse()
        assertThat(library.moveFolder(outer.id, deepest.id)).isFalse()
        assertThat(library.moveFolder(outer.id, "no-such-folder")).isFalse()
        assertThat(library.observeFolders().first().first { it.id == outer.id }.parentId).isNull()

        // Into another folder: its folders and notebooks go with it, untouched.
        assertThat(library.moveFolder(inner.id, other.id)).isTrue()
        val folders = library.observeFolders().first().associateBy { it.id }
        assertThat(folders.getValue(inner.id).parentId).isEqualTo(other.id)
        assertThat(folders.getValue(deepest.id).parentId).isEqualTo(inner.id)
        assertThat(library.observeNotebooks().first().single().notebook.folderId).isEqualTo(inner.id)
        assertThat(notebook.folderId).isEqualTo(inner.id)

        // And back out to the top of the library.
        assertThat(library.moveFolder(inner.id, null)).isTrue()
        assertThat(library.observeFolders().first().first { it.id == inner.id }.parentId).isNull()
    }

    @Test
    fun `a folder keeps the colour it is painted and can hand the choice back to its id`() = runTest {
        val folder = library.createFolder("Physics", null)
        assertThat(folder.colour).isEqualTo(Folder.AUTO_COLOUR)

        library.setFolderColour(folder.id, 6)
        assertThat(library.observeFolders().first().single().colour).isEqualTo(6)

        library.setFolderColour(folder.id, Folder.AUTO_COLOUR)
        assertThat(library.observeFolders().first().single().colour).isEqualTo(Folder.AUTO_COLOUR)
    }

    @Test
    fun `a notebook restored after its folder was deleted returns to the top level`() = runTest {
        val folder = library.createFolder("Temp", null)
        val notebook = library.createNotebook("Draft", folder.id, paper, PageSize.A4, 0)
        library.trashNotebook(notebook.id)
        // The folder row is removed outright, as housekeeping would after a delete.
        db.folders().upsert(db.folders().find(folder.id)!!.copy(deleted = true))

        library.restoreNotebook(notebook.id)

        assertThat(library.observeNotebooks().first().single().notebook.folderId).isNull()
    }

    @Test
    fun `stamps rise with every write even when the clock stands still`() = runTest {
        val notebook = library.createNotebook("Notes", null, paper, PageSize.A4, 0)
        val before = db.notebooks().find(notebook.id)!!.stamp

        library.renameNotebook(notebook.id, "Renamed")
        library.setFavorite(notebook.id, true)

        val row = db.notebooks().find(notebook.id)!!
        assertThat(row.stamp).isGreaterThan(before)
        assertThat(row.title).isEqualTo("Renamed")
        assertThat(row.favorite).isTrue()
        assertThat(row.dirty).isTrue()
    }

    @Test
    fun `blob store deduplicates by content and refuses oversized files`() = runTest {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }

        val first = blobs.put(bytes.inputStream())
        val second = blobs.put(bytes.inputStream())

        assertThat(second.hash).isEqualTo(first.hash)
        assertThat(first.size).isEqualTo(200_000L)
        assertThat(blobs.file(first.hash).readBytes()).isEqualTo(bytes)
        assertThat(File(blobDir, "incoming").listFiles()!!).isEmpty()

        val failure = runCatching { blobs.put(bytes.inputStream(), maxBytes = 1_000) }.exceptionOrNull()
        assertThat(failure).isInstanceOf(BlobTooLargeException::class.java)
        assertThat(File(blobDir, "incoming").listFiles()!!).isEmpty()
    }

    @Test
    fun `blob hashes that are not hashes never reach the file system`() {
        assertThat(BlobStore.isValidHash("../../etc/passwd")).isFalse()
        assertThat(BlobStore.isValidHash("ABCDEF" + "0".repeat(58))).isFalse()
        assertThat(blobs.exists("../secret")).isFalse()
        assertThat(runCatching { blobs.file("../secret") }.isFailure).isTrue()
    }

    @Test
    fun `housekeeping deletes files no page refers to and keeps the ones in use`() = runTest {
        val used = blobs.put("used".toByteArray().inputStream())
        val unused = blobs.put("unused".toByteArray().inputStream())
        db.blobs().upsert(BlobRow(used.hash, used.size, PdfImporter.PDF_MIME, now))
        db.blobs().upsert(BlobRow(unused.hash, unused.size, PdfImporter.PDF_MIME, now))
        val notebook = library.createNotebook("Scan", null, paper, PageSize.A4, 0)
        val page = documents.pages(notebook.id).single()
        documents.savePage(page.copy(pdf = PdfRef(used.hash, 0)))

        library.purge()

        assertThat(blobs.exists(used.hash)).isTrue()
        assertThat(blobs.exists(unused.hash)).isFalse()
        assertThat(db.blobs().allHashes()).containsExactly(used.hash)
        assertThat(documents.pages(notebook.id).single().pdf).isEqualTo(PdfRef(used.hash, 0))
    }

    @Test
    fun `a stored page with a nonsense size is clamped on load`() = runTest {
        val notebook = library.createNotebook("Notes", null, paper, PageSize.A4, 0)
        val row = db.pages().list(notebook.id).single()
        // (The database itself refuses NaN, so only finite nonsense can be stored.)
        db.pages().upsert(row.copy(width = 0f, height = 1e9f))

        val page: Page = documents.pages(notebook.id).single()

        assertThat(page.size.width).isEqualTo(PageSize.MIN_SIDE)
        assertThat(page.size.height).isEqualTo(PageSize.MAX_SIDE)
    }
}

package app.bansho.model.folder

import app.bansho.model.Ids
import app.bansho.model.OrderKey
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.TextElement
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import org.junit.Test

class FolderViewTest {
    private val root: File = Files.createTempDirectory("folder").toFile()
    private val tree = FileTree(root)
    private val book = Ids.next()
    private val page = Ids.next()

    private fun notebook(title: String, stamp: Long) = NotebookRecord(
        book, title, null, 0, Paper.DEFAULT, PageSize.A4, false, 1L, 2L, null, stamp,
    )

    private fun text(id: String, words: String, stamp: Long, z: Long = 1L) =
        ElementRecord(id, page, stamp, TextElement(id, page, z, words, 100f, 20f, 16f, 0xFF000000.toInt()))

    private fun writeMirror(dir: String, title: String = "Biology", stamp: Long = 10L, elements: List<ElementRecord>) {
        val pages = listOf(PageRecord(Page(page, book, OrderKey.FIRST, PageSize.A4, Paper.DEFAULT, null), stamp))
        tree.write(FolderLayout.notebookPath(dir), FolderFormat.encodeNotebook(FolderFormat.NotebookFile(notebook(title, stamp), pages)))
        tree.write(FolderLayout.pagePath(dir, page), FolderFormat.encodePage(FolderFormat.PageFile(page, elements)))
    }

    @Test
    fun theInboxIsLaidOverTheCopyAndTheNewestRowWins() {
        val kept = Ids.next()
        val edited = Ids.next()
        val erased = Ids.next()
        writeMirror(
            "Biology.bansho",
            elements = listOf(text(kept, "kept", 5L, z = 1L), text(edited, "old words", 5L, z = 2L), text(erased, "doomed", 5L, z = 3L)),
        )
        val added = Ids.next()
        FolderView.writeChanges(
            tree,
            FolderFormat.Changes(
                author = "test",
                elements = listOf(
                    text(edited, "new words", 20L, z = 2L),
                    ElementRecord(erased, page, 20L, null),
                    text(added, "added", 21L, z = 9L),
                    // Older than the copy the app holds: it changes nothing.
                    text(kept, "stale", 1L),
                ),
            ),
        )

        val view = FolderView.read(tree)
        val words = view.elements(page).map { (it as TextElement).text }
        assertThat(words).containsExactly("kept", "new words", "added").inOrder()
        assertThat(view.latestStamp).isEqualTo(21L)
        assertThat(view.inbox).hasSize(1)
    }

    @Test
    fun aNotebookMadeOutsideTheAppIsListedBeforeTheAppHasCopiedIt() {
        val made = NotebookRecord(Ids.next(), "From Claude", null, 2, Paper.DEFAULT, PageSize.A4, false, 1L, 3L, null, 30L)
        val first = PageRecord(Page(Ids.next(), made.id, OrderKey.FIRST, PageSize.A4, Paper.DEFAULT, null), 30L)
        FolderView.writeChanges(tree, FolderFormat.Changes("test", notebooks = listOf(made), pages = listOf(first)))

        val view = FolderView.read(tree)
        assertThat(view.liveNotebooks().map { it.title }).containsExactly("From Claude")
        assertThat(view.livePages(made.id).map { it.id }).containsExactly(first.id)
        assertThat(view.notebookDirs).doesNotContainKey(made.id)
    }

    @Test
    fun whenTwoDirectoriesClaimANotebookTheNewerCopyIsItsHome() {
        writeMirror("Old name.bansho", title = "Old name", stamp = 10L, elements = emptyList())
        writeMirror("New name.bansho", title = "New name", stamp = 11L, elements = emptyList())
        val view = FolderView.read(tree)
        assertThat(view.notebooks.getValue(book).title).isEqualTo("New name")
        assertThat(view.notebookDirs[book]).isEqualTo("New name.bansho")
    }

    @Test
    fun filesThatCannotBeReadArePassedOver() {
        tree.write(listOf("Broken.bansho", FolderLayout.NOTEBOOK), "{ nope".toByteArray())
        tree.write(listOf(FolderLayout.INBOX, "00000000000000000001-half.json"), "{ \"format\": \"ban".toByteArray())
        val view = FolderView.read(tree)
        assertThat(view.notebooks).isEmpty()
        assertThat(view.inbox).isEmpty()
    }
}

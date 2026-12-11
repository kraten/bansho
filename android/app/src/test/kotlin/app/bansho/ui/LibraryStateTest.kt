package app.bansho.ui

import app.bansho.model.Folder
import app.bansho.settings.LibraryPrefs
import app.bansho.data.sync.CloudSync
import app.bansho.ui.library.LibrarySection
import app.bansho.ui.library.LibraryUiState
import app.bansho.ui.library.buildLibraryState
import app.bansho.ui.library.folderAndInside
import app.bansho.ui.library.folderTree
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The rules that decide what the library shows and where things can go, without a screen. */
class LibraryStateTest {
    private fun folder(id: String, name: String, parent: String? = null) = Folder(id, name, parent, 0L, 0L)

    private val semester = folder("a", "Semester 2")
    private val week = folder("b", "Week 3", "a")
    private val lectures = folder("c", "Lectures", "b")
    private val exams = folder("d", "Exam prep")
    private val algebra = folder("e", "Algebra", "a")

    @Test
    fun `syncing is suggested once there are a few notebooks and nothing connected, until put away`() {
        val shelf = LibraryUiState(loading = false, liveNotebooks = 3)
        assertThat(shelf.suggestsSync).isTrue()
        assertThat(shelf.copy(liveNotebooks = 2).suggestsSync).isFalse()
        assertThat(shelf.copy(syncSuggestionDismissed = true).suggestsSync).isFalse()
        assertThat(shelf.copy(cloud = CloudSync.Status(account = "a@gmail.com")).suggestsSync).isFalse()
        // Only at the top of the library, where the welcome line stands.
        assertThat(shelf.copy(path = listOf(semester)).suggestsSync).isFalse()
        assertThat(shelf.copy(query = "alg").suggestsSync).isFalse()
        assertThat(shelf.copy(section = LibrarySection.TRASH).suggestsSync).isFalse()
    }

    @Test
    fun `an empty library offers to bring notebooks from Google Drive until an account is connected`() {
        val empty = LibraryUiState(loading = false, libraryEmpty = true)
        assertThat(empty.offersDrive).isTrue()
        assertThat(empty.copy(cloud = CloudSync.Status(account = "a@gmail.com")).offersDrive).isFalse()
        assertThat(empty.copy(libraryEmpty = false).offersDrive).isFalse()
        assertThat(empty.copy(driveOfferDismissed = true).offersDrive).isFalse()
    }

    @Test
    fun `the tree lists each folder under the one it lives in, by name`() {
        val tree = folderTree(listOf(week, exams, lectures, semester, algebra))
        assertThat(tree.map { it.folder.name to it.depth }).containsExactly(
            "Exam prep" to 0,
            "Semester 2" to 0,
            "Algebra" to 1,
            "Week 3" to 1,
            "Lectures" to 2,
        ).inOrder()
    }

    @Test
    fun `a folder whose parent has gone, or that is caught in a loop, still stands in the tree`() {
        val orphan = folder("x", "Orphan", "gone")
        val one = folder("y", "One", "z")
        val two = folder("z", "Two", "y")
        val tree = folderTree(listOf(orphan, one, two))
        assertThat(tree.map { it.folder.id }).containsExactly("x", "y", "z")
    }

    @Test
    fun `a folder cannot go into itself or into anything inside it`() {
        val all = listOf(semester, week, lectures, exams, algebra)
        assertThat(folderAndInside(all, "a")).containsExactly("a", "b", "c", "e")
        assertThat(folderAndInside(all, "b")).containsExactly("b", "c")
        assertThat(folderAndInside(all, "d")).containsExactly("d")
    }

    @Test
    fun `a folder on the shelf counts the folders inside it`() {
        val state = buildLibraryState(
            notebooks = emptyList(),
            folders = listOf(semester, week, algebra, lectures, exams),
            prefs = LibraryPrefs(),
            section = LibrarySection.NOTEBOOKS,
            folderId = null,
            query = "",
        )
        assertThat(state.folders.map { it.folder.name to it.folderCount }).containsExactly(
            "Exam prep" to 0,
            "Semester 2" to 2,
        ).inOrder()
    }
}

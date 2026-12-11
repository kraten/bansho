package app.bansho.model.folder

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FolderLayoutTest {
    @Test
    fun titlesBecomeSafeDirectoryNames() {
        assertThat(FolderLayout.notebookDirName("Organic Chemistry", emptyList())).isEqualTo("Organic Chemistry.bansho")
        assertThat(FolderLayout.notebookDirName("  a/b: c?  ", emptyList())).isEqualTo("a b c.bansho")
        assertThat(FolderLayout.notebookDirName("...", emptyList())).isEqualTo("Untitled.bansho")
        assertThat(FolderLayout.notebookDirName("x".repeat(300), emptyList())).hasLength(80 + ".bansho".length)
    }

    @Test
    fun aTakenNameGetsANumberWhateverItsCase() {
        val taken = listOf("biology.bansho", "Biology (2).bansho")
        assertThat(FolderLayout.notebookDirName("Biology", taken)).isEqualTo("Biology (3).bansho")
        assertThat(FolderLayout.dirFitsTitle("Biology (3).bansho", "Biology")).isTrue()
        assertThat(FolderLayout.dirFitsTitle("Biology.bansho", "Physics")).isFalse()
    }

    @Test
    fun storedFilesAreNamedByHash() {
        val hash = "0123456789abcdef".repeat(4)
        assertThat(FolderLayout.fileName(hash, "application/pdf")).isEqualTo("$hash.pdf")
        assertThat(FolderLayout.hashOfFileName("$hash.pdf")).isEqualTo(hash)
        assertThat(FolderLayout.hashOfFileName("notes.pdf")).isNull()
    }

    @Test
    fun changeFilesSortInTheOrderTheyWereMade() {
        val early = FolderLayout.changesFileName(9L, "aaaa")
        val late = FolderLayout.changesFileName(10L, "0000")
        assertThat(early < late).isTrue()
    }
}

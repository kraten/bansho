package app.bansho.model.folder

import app.bansho.model.Element
import app.bansho.model.Page
import java.security.SecureRandom

/**
 * A linked folder read whole: the copy the app keeps there, with every set of
 * changes waiting in the inbox laid over it, the newest copy of each row winning.
 * This is the library as it will be once the app has brought the changes in.
 *
 * Folders, notebooks and pages are read at once; what is on a page is read
 * when it is asked for, since that is most of the folder.
 */
class FolderView private constructor(
    private val tree: FolderTree,
    val folders: Map<String, FolderRecord>,
    val notebooks: Map<String, NotebookRecord>,
    val pages: Map<String, PageRecord>,
    /** For each notebook the app has copied, the directory its copy is in. */
    val notebookDirs: Map<String, String>,
    /** The sets of changes waiting for the app, oldest first. */
    val inbox: List<InboxFile>,
) {
    class InboxFile(val name: String, val changes: FolderFormat.Changes)

    private val inboxElements: Map<String, List<ElementRecord>> =
        inbox.flatMap { it.changes.elements }.groupBy { it.pageId }

    private val fileNames = HashMap<String, List<String>>()

    /** The largest stamp among the rows read so far: new changes must be stamped above it. */
    var latestStamp: Long = (folders.values + notebooks.values + pages.values).maxOfOrNull { it.stamp } ?: 0L
        private set

    /** Notebooks that are neither deleted nor in the trash, most recently changed first. */
    fun liveNotebooks(): List<NotebookRecord> =
        notebooks.values.filter { !it.deleted && it.trashedAt == null }.sortedByDescending { it.contentAt }

    /** The pages of a notebook in order. */
    fun livePages(notebookId: String): List<Page> = pages.values
        .filter { !it.deleted && it.page.notebookId == notebookId }
        .map { it.page }
        .sortedWith(compareBy({ it.orderKey }, { it.id }))

    /** Every copy of every row ever on a page, newest of each. */
    fun elementRecords(pageId: String): Map<String, ElementRecord> {
        val merged = HashMap<String, ElementRecord>()
        val notebookId = pages[pageId]?.page?.notebookId
        val dir = notebookId?.let(notebookDirs::get)
        if (dir != null) {
            val stored = tree.read(FolderLayout.pagePath(dir, pageId))
            if (stored != null) {
                try {
                    merged.fold(FolderFormat.decodePage(stored).elements)
                } catch (damaged: MalformedFolderFileException) {
                    // A page file that cannot be read is treated as empty: the app writes it again.
                }
            }
        }
        merged.fold(inboxElements[pageId].orEmpty())
        merged.values.maxOfOrNull { it.stamp }?.let { latestStamp = maxOf(latestStamp, it) }
        return merged
    }

    /** What is on a page now, bottom first. */
    fun elements(pageId: String): List<Element> = elementRecords(pageId).values
        .mapNotNull { it.element }
        .sortedWith(compareBy({ it.z }, { it.id }))

    /**
     * The path of the stored file with [hash] that a notebook's pages use, or
     * null when the app has not copied it into the folder.
     */
    fun filePath(notebookId: String, hash: String): List<String>? {
        val dir = notebookDirs[notebookId] ?: return null
        val names = fileNames.getOrPut(dir) {
            tree.list(listOf(dir, FolderLayout.FILES)).filter { !it.directory }.map { it.name }
        }
        val name = names.firstOrNull { FolderLayout.hashOfFileName(it) == hash } ?: return null
        return listOf(dir, FolderLayout.FILES, name)
    }

    companion object {
        /** Reads the folder. Files that cannot be read are passed over, never fatal. */
        fun read(tree: FolderTree): FolderView {
            val folders = HashMap<String, FolderRecord>()
            tree.read(listOf(FolderLayout.LIBRARY))?.let { bytes ->
                try {
                    folders.fold(FolderFormat.decodeLibrary(bytes))
                } catch (damaged: MalformedFolderFileException) {
                    // No folders, then: notebooks still list, at the top of the library.
                }
            }

            val notebooks = HashMap<String, NotebookRecord>()
            val pages = HashMap<String, PageRecord>()
            val dirs = HashMap<String, String>()
            for (entry in tree.list(emptyList())) {
                if (!entry.directory || !entry.name.endsWith(FolderLayout.NOTEBOOK_SUFFIX)) continue
                val bytes = tree.read(FolderLayout.notebookPath(entry.name)) ?: continue
                val file = try {
                    FolderFormat.decodeNotebook(bytes)
                } catch (damaged: MalformedFolderFileException) {
                    continue
                }
                val id = file.notebook.id
                // Two directories can claim one notebook for a moment, while a sync tool catches up
                // with a rename. The newer copy of the notebook decides which one is its home.
                val previous = notebooks[id]
                if (previous == null || file.notebook.stamp > previous.stamp) dirs[id] = entry.name
                notebooks.fold(listOf(file.notebook))
                pages.fold(file.pages)
            }

            val inbox = readInbox(tree)
            for (set in inbox) {
                folders.fold(set.changes.folders)
                notebooks.fold(set.changes.notebooks)
                pages.fold(set.changes.pages)
            }
            return FolderView(tree, folders, notebooks, pages, dirs, inbox)
        }

        /** The sets of changes in the inbox that can be read, oldest first. */
        fun readInbox(tree: FolderTree): List<InboxFile> = tree.list(listOf(FolderLayout.INBOX))
            .filter { !it.directory && it.name.endsWith(".json") }
            .sortedBy { it.name }
            .mapNotNull { entry ->
                val bytes = tree.read(listOf(FolderLayout.INBOX, entry.name)) ?: return@mapNotNull null
                try {
                    InboxFile(entry.name, FolderFormat.decodeChanges(bytes))
                } catch (damaged: MalformedFolderFileException) {
                    // Perhaps still arriving through a sync tool. It is read again next time.
                    null
                }
            }

        /** Puts a set of changes in the inbox for the app to bring in, and returns its file name. */
        fun writeChanges(tree: FolderTree, changes: FolderFormat.Changes): String {
            val word = ByteArray(4).also(random::nextBytes).joinToString("") { "%02x".format(it) }
            val name = FolderLayout.changesFileName(changes.latestStamp, word)
            tree.write(listOf(FolderLayout.INBOX, name), FolderFormat.encodeChanges(changes))
            return name
        }

        private val random = SecureRandom()
    }
}

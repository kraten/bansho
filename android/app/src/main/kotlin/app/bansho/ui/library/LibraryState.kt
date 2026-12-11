package app.bansho.ui.library

import app.bansho.data.NotebookSummary
import app.bansho.data.PdfImporter
import app.bansho.data.linked.LinkedFolder
import app.bansho.data.sync.CloudSync
import app.bansho.sync.GoogleDrive
import app.bansho.model.Folder
import app.bansho.settings.Appearance
import app.bansho.settings.LibraryPrefs
import app.bansho.settings.LibrarySort

enum class LibrarySection { NOTEBOOKS, FAVOURITES, TRASH }

/**
 * @property notebookCount how many notebooks stand directly in the folder.
 * @property changedAt when a notebook in the folder was last written in, or,
 *   for a folder that holds none, when the folder itself last changed.
 * @property folderCount how many folders stand directly in the folder.
 */
data class FolderItem(
    val folder: Folder,
    val notebookCount: Int,
    val changedAt: Long = folder.updatedAt,
    val folderCount: Int = 0,
)

/** One folder in the tree of every folder, and how deep it lies: 0 at the top of the library. */
data class FolderNode(val folder: Folder, val depth: Int)

data class LibraryUiState(
    val loading: Boolean = true,
    /** Whether the app is light or dark, as chosen in the library's menu. */
    val appearance: Appearance = Appearance.SYSTEM,
    /** The folder the library is copied to, for Claude and other tools, and how it stands. */
    val linked: LinkedFolder.Status = LinkedFolder.Status(),
    /** Sync with the person's Google Drive, and how it stands. */
    val cloud: CloudSync.Status = CloudSync.Status(),
    /** True while the person is connecting an account. */
    val connecting: Boolean = false,
    /** Why the last attempt to connect did not, until the person tries again. */
    val connectFailure: GoogleDrive.Failure? = null,
    val section: LibrarySection = LibrarySection.NOTEBOOKS,
    /** Folders from the top of the library down to the open one. Empty at the top. */
    val path: List<Folder> = emptyList(),
    val folders: List<FolderItem> = emptyList(),
    val notebooks: List<NotebookSummary> = emptyList(),
    /** Every folder, for the "move to folder" list. */
    val allFolders: List<Folder> = emptyList(),
    val query: String = "",
    val prefs: LibraryPrefs = LibraryPrefs(),
    val trashCount: Int = 0,
    /** True when the whole library holds no notebook and no folder at all. */
    val libraryEmpty: Boolean = false,
    /** How many notebooks the library holds, outside the trash, wherever they stand. */
    val liveNotebooks: Int = 0,
    /** True once the person has put away the suggestion to sync, on this device. */
    val syncSuggestionDismissed: Boolean = false,
    /** True once the person has put away the empty library's offer to bring notebooks over, on this device. */
    val driveOfferDismissed: Boolean = false,
    val importing: Boolean = false,
    val importFailure: PdfImporter.Failure? = null,
) {
    val currentFolder: Folder? get() = path.lastOrNull()
    val searching: Boolean get() = query.isNotBlank()

    /** True when "new notebook" and "import" make sense here. */
    val canCreate: Boolean get() = section == LibrarySection.NOTEBOOKS && !searching

    /**
     * True when an empty library offers to bring notebooks over from Google
     * Drive, for someone who already uses Bansho on another device.
     */
    val offersDrive: Boolean
        get() = libraryEmpty && canCreate && path.isEmpty() && !cloud.connected && !driveOfferDismissed

    /**
     * True when the top of the library suggests syncing, once: a few
     * notebooks written, nothing connected, and not put away.
     */
    val suggestsSync: Boolean
        get() = !cloud.connected && !syncSuggestionDismissed && liveNotebooks >= SUGGEST_SYNC_AFTER &&
            canCreate && path.isEmpty()

    /** Which offer to sync the library shows at its foot, if any. */
    val syncOffer: SyncOfferKind?
        get() = when {
            offersDrive -> SyncOfferKind.BRING_OVER
            suggestsSync -> SyncOfferKind.KEEP_EVERYWHERE
            else -> null
        }
}

/** How many notebooks someone has before the library suggests keeping them on every device. */
internal const val SUGGEST_SYNC_AFTER = 3

/**
 * Works out what the library shows from everything stored and the user's
 * current view. A pure function, so every rule here is unit tested.
 */
internal fun buildLibraryState(
    notebooks: List<NotebookSummary>,
    folders: List<Folder>,
    prefs: LibraryPrefs,
    section: LibrarySection,
    folderId: String?,
    query: String,
): LibraryUiState {
    val trashed = notebooks.filter { it.notebook.trashedAt != null }
    val live = notebooks.filter { it.notebook.trashedAt == null }
    val byId = folders.associateBy { it.id }

    // Walk up from the open folder. A folder that has vanished (deleted on
    // another screen) simply drops the view back to the top.
    val path = ArrayList<Folder>()
    var cursor = folderId?.let(byId::get)
    val seen = HashSet<String>()
    while (cursor != null && seen.add(cursor.id)) {
        path.add(0, cursor)
        cursor = cursor.parentId?.let(byId::get)
    }
    val current = path.lastOrNull()?.id

    val trimmed = query.trim()
    val shown: List<NotebookSummary>
    val shownFolders: List<FolderItem>
    when {
        section == LibrarySection.TRASH -> {
            shown = trashed.sortedByDescending { it.notebook.trashedAt }
            shownFolders = emptyList()
        }
        trimmed.isNotEmpty() -> {
            // Search looks through the whole library, not just the open folder.
            shown = sort(live.filter { it.notebook.title.contains(trimmed, ignoreCase = true) }, prefs.sort)
            shownFolders = emptyList()
        }
        section == LibrarySection.FAVOURITES -> {
            shown = sort(live.filter { it.notebook.favorite }, prefs.sort)
            shownFolders = emptyList()
        }
        else -> {
            shown = sort(live.filter { it.notebook.folderId.orTopLevel(byId) == current }, prefs.sort)
            shownFolders = folders
                .filter { it.parentId.orTopLevel(byId) == current }
                .sortedBy { it.name.lowercase() }
                .map { folder ->
                    val inside = live.filter { it.notebook.folderId == folder.id }
                    FolderItem(
                        folder = folder,
                        notebookCount = inside.size,
                        changedAt = inside.maxOfOrNull { it.contentAt } ?: folder.updatedAt,
                        folderCount = folders.count { it.parentId == folder.id },
                    )
                }
        }
    }
    return LibraryUiState(
        loading = false,
        section = section,
        path = if (section == LibrarySection.NOTEBOOKS) path else emptyList(),
        folders = shownFolders,
        notebooks = shown,
        allFolders = folders.sortedBy { it.name.lowercase() },
        query = query,
        prefs = prefs,
        trashCount = trashed.size,
        libraryEmpty = live.isEmpty() && folders.isEmpty(),
        liveNotebooks = live.size,
    )
}

/**
 * Every folder in the order a tree is read: each folder, then the folders
 * inside it, by name. A folder whose parent has gone stands at the top, and so
 * does one caught in a loop of folders inside each other, which only a
 * damaged copy of the library could hold.
 */
internal fun folderTree(folders: List<Folder>): List<FolderNode> {
    val byId = folders.associateBy { it.id }
    val inside = folders.groupBy { it.parentId.orTopLevel(byId) }
    val out = ArrayList<FolderNode>(folders.size)
    val seen = HashSet<String>()
    fun walk(parent: String?, depth: Int) {
        for (folder in inside[parent].orEmpty().sortedBy { it.name.lowercase() }) {
            if (!seen.add(folder.id)) continue
            out += FolderNode(folder, depth)
            walk(folder.id, depth + 1)
        }
    }
    walk(null, 0)
    for (folder in folders.sortedBy { it.name.lowercase() }) {
        if (seen.add(folder.id)) {
            out += FolderNode(folder, 0)
            walk(folder.id, 1)
        }
    }
    return out
}

/** A folder and every folder inside it, however deep: the places that folder can never be moved into. */
internal fun folderAndInside(folders: List<Folder>, id: String): Set<String> {
    val inside = folders.groupBy { it.parentId }
    val out = HashSet<String>()
    val waiting = ArrayDeque(listOf(id))
    while (waiting.isNotEmpty()) {
        val next = waiting.removeLast()
        if (out.add(next)) inside[next]?.forEach { waiting.addLast(it.id) }
    }
    return out
}

/** A reference to a folder that no longer exists counts as the top level. */
private fun String?.orTopLevel(folders: Map<String, Folder>): String? =
    if (this != null && this in folders) this else null

private fun sort(items: List<NotebookSummary>, sort: LibrarySort): List<NotebookSummary> = when (sort) {
    LibrarySort.RECENT -> items.sortedByDescending { it.contentAt }
    LibrarySort.NAME -> items.sortedBy { it.notebook.title.lowercase() }
    LibrarySort.CREATED -> items.sortedByDescending { it.notebook.createdAt }
}

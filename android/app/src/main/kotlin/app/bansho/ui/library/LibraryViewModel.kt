package app.bansho.ui.library

import android.app.Activity
import android.net.Uri
import androidx.activity.result.ActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bansho.AppContainer
import app.bansho.data.LibraryRepository
import app.bansho.data.PdfImporter
import app.bansho.data.linked.LinkedFolder
import app.bansho.data.sync.CloudSync
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.settings.Appearance
import app.bansho.settings.LibrarySort
import app.bansho.settings.SettingsStore
import app.bansho.sync.GoogleDrive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LibraryViewModel(
    private val library: LibraryRepository,
    private val importer: PdfImporter,
    private val settings: SettingsStore,
    private val forgetCover: (String) -> Unit,
    private val linkedFolder: LinkedFolder? = null,
    private val cloud: CloudSync? = null,
    private val drive: GoogleDrive? = null,
) : ViewModel() {

    private data class View(
        val section: LibrarySection = LibrarySection.NOTEBOOKS,
        val folderId: String? = null,
        val query: String = "",
        val importing: Boolean = false,
        val importFailure: PdfImporter.Failure? = null,
        val connecting: Boolean = false,
        val connectFailure: GoogleDrive.Failure? = null,
    )

    private val view = MutableStateFlow(View())
    private val openRequests = Channel<String>(Channel.BUFFERED)

    /** Notebook ids the screen should open, one at a time. */
    val openNotebook = openRequests.receiveAsFlow()

    val state: StateFlow<LibraryUiState> = combine(
        library.observeNotebooks(),
        library.observeFolders(),
        combine(
            settings.library,
            settings.appearance,
            linkedFolder?.status ?: flowOf(LinkedFolder.Status()),
            cloud?.status ?: flowOf(CloudSync.Status()),
            combine(settings.driveOfferDismissed, settings.syncSuggestionDismissed, ::PutAway),
            ::Outside,
        ),
        view,
    ) { notebooks, folders, outside, view ->
        buildLibraryState(notebooks, folders, outside.prefs, view.section, view.folderId, view.query).copy(
            importing = view.importing,
            importFailure = view.importFailure,
            appearance = outside.appearance,
            linked = outside.linked,
            cloud = outside.cloud,
            driveOfferDismissed = outside.putAway.driveOffer,
            syncSuggestionDismissed = outside.putAway.syncSuggestion,
            connecting = view.connecting,
            connectFailure = view.connectFailure,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun showSection(section: LibrarySection) = view.update { it.copy(section = section, query = "") }

    fun openFolder(folderId: String?) =
        view.update { it.copy(folderId = folderId, section = LibrarySection.NOTEBOOKS, query = "") }

    /** Steps out of the open folder. Returns false when already at the top. */
    fun goUp(): Boolean {
        val current = state.value
        return when {
            current.searching -> {
                view.update { it.copy(query = "") }
                true
            }
            current.section != LibrarySection.NOTEBOOKS -> {
                view.update { it.copy(section = LibrarySection.NOTEBOOKS) }
                true
            }
            current.currentFolder != null -> {
                view.update { it.copy(folderId = current.currentFolder?.parentId) }
                true
            }
            else -> false
        }
    }

    fun search(query: String) = view.update { it.copy(query = query) }

    fun setSort(sort: LibrarySort) = launch { settings.saveLibrary(settings.library.first().copy(sort = sort)) }

    fun setAppearance(appearance: Appearance) = launch { settings.saveAppearance(appearance) }

    /** Links the folder the user picked, in place of any other. */
    fun linkFolder(uri: Uri) {
        linkedFolder?.link(uri)
    }

    fun unlinkFolder() {
        linkedFolder?.unlink()
    }

    /**
     * Connects the person's Google Drive. Google may need to ask them first:
     * [askPerson] shows its screen, whose answer comes back to [finishDrive].
     * Signing in again asks for the account already connected.
     */
    fun connectDrive(askPerson: (IntentSenderRequest) -> Unit) {
        val drive = drive ?: return
        if (view.value.connecting) return
        view.update { it.copy(connecting = true, connectFailure = null) }
        launch { follow(drive.begin(cloud?.status?.value?.account), askPerson) }
    }

    fun finishDrive(result: ActivityResult) {
        val drive = drive ?: return
        if (result.resultCode != Activity.RESULT_OK) {
            view.update { it.copy(connecting = false) }
            return
        }
        launch { follow(drive.finish(result.data)) {} }
    }

    private fun follow(step: GoogleDrive.Step, askPerson: (IntentSenderRequest) -> Unit) {
        when (step) {
            is GoogleDrive.Step.Connected -> {
                cloud?.connect(step.account)
                view.update { it.copy(connecting = false) }
            }
            is GoogleDrive.Step.AskPerson -> askPerson(step.request)
            is GoogleDrive.Step.Failed -> view.update {
                it.copy(connecting = false, connectFailure = step.reason.takeIf { reason -> reason != GoogleDrive.Failure.CANCELLED })
            }
        }
    }

    fun syncNow() {
        cloud?.syncNow()
    }

    /** Stops syncing and gives back Bansho's access to the account's Drive. */
    fun disconnectDrive() {
        val account = cloud?.status?.value?.account
        cloud?.disconnect()
        if (account != null) launch { drive?.revoke(account) }
    }

    fun dismissConnectFailure() = view.update { it.copy(connectFailure = null) }

    /** Puts an offer to sync away for good, on this device. */
    fun dismissSyncOffer(kind: SyncOfferKind) = launch {
        when (kind) {
            SyncOfferKind.BRING_OVER -> settings.saveDriveOfferDismissed()
            SyncOfferKind.KEEP_EVERYWHERE -> settings.saveSyncSuggestionDismissed()
        }
    }

    fun createNotebook(title: String, paper: Paper, landscape: Boolean, letterSize: Boolean, cover: Int) = launch {
        val base = if (letterSize) PageSize.LETTER else PageSize.A4
        val size = if (landscape) base.rotated() else base
        val notebook = library.createNotebook(title, state.value.currentFolder?.id, paper, size, cover)
        settings.saveLibrary(
            settings.library.first().copy(paper = paper, landscape = landscape, letterSize = letterSize, cover = cover),
        )
        openRequests.send(notebook.id)
    }

    fun importPdf(uri: Uri, fallbackTitle: String) = launch {
        if (view.value.importing) return@launch
        view.update { it.copy(importing = true, importFailure = null) }
        val cover = settings.library.first().cover
        val result = try {
            importer.import(uri, state.value.currentFolder?.id, cover, fallbackTitle)
        } finally {
            view.update { it.copy(importing = false) }
        }
        when (result) {
            is PdfImporter.Result.Imported -> openRequests.send(result.notebook.id)
            is PdfImporter.Result.Failed -> view.update { it.copy(importFailure = result.reason) }
        }
    }

    fun dismissImportFailure() = view.update { it.copy(importFailure = null) }

    fun open(notebookId: String) = launch {
        library.markOpened(notebookId)
        openRequests.send(notebookId)
    }

    fun rename(notebookId: String, title: String) = launch { library.renameNotebook(notebookId, title) }

    fun setFavourite(notebookId: String, favourite: Boolean) = launch { library.setFavorite(notebookId, favourite) }

    fun setCover(notebookId: String, cover: Int) = launch { library.setCover(notebookId, cover) }

    fun duplicate(notebookId: String, copyTitle: String) = launch { library.duplicateNotebook(notebookId, copyTitle) }

    fun move(notebookId: String, folderId: String?) = launch { library.moveNotebook(notebookId, folderId) }

    fun trash(notebookId: String) = launch { library.trashNotebook(notebookId) }

    fun restore(notebookId: String) = launch { library.restoreNotebook(notebookId) }

    fun deleteForever(notebookId: String) = launch {
        library.deleteNotebookForever(notebookId)
        forgetCover(notebookId)
    }

    fun emptyTrash() = launch {
        val ids = state.value.notebooks.map { it.notebook.id }
        library.emptyTrash()
        ids.forEach(forgetCover)
    }

    fun createFolder(name: String) = launch { library.createFolder(name, state.value.currentFolder?.id) }

    fun renameFolder(folderId: String, name: String) = launch { library.renameFolder(folderId, name) }

    fun deleteFolder(folderId: String) = launch { library.deleteFolder(folderId) }

    fun moveFolder(folderId: String, parentId: String?) = launch { library.moveFolder(folderId, parentId) }

    fun setFolderColour(folderId: String, colour: Int) = launch { library.setFolderColour(folderId, colour) }

    /** What the library shows that does not come from the notebooks themselves. */
    private data class Outside(
        val prefs: app.bansho.settings.LibraryPrefs,
        val appearance: Appearance,
        val linked: LinkedFolder.Status,
        val cloud: CloudSync.Status,
        val putAway: PutAway,
    )

    /** Which offers to sync the person has put away on this device. */
    private data class PutAway(val driveOffer: Boolean, val syncSuggestion: Boolean)

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                LibraryViewModel(
                    library = container.data.library,
                    importer = container.data.pdfImporter,
                    settings = container.settings,
                    forgetCover = container.covers::forget,
                    linkedFolder = container.linkedFolder,
                    cloud = container.cloudSync,
                    drive = container.drive,
                )
            }
        }
    }
}

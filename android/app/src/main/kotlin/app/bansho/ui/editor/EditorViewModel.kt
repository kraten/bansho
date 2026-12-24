package app.bansho.ui.editor

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bansho.AppContainer
import app.bansho.cutout.Cutouts
import app.bansho.data.PictureImporter
import app.bansho.data.web.WebPreviews
import app.bansho.editor.EditorSession
import app.bansho.editor.ToolState
import app.bansho.export.PdfExporter
import app.bansho.ink.PageEntry
import app.bansho.ink.SelectionInfo
import app.bansho.model.Links
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import app.bansho.settings.PageFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a PDF export stands. */
sealed interface ExportState {
    data object Idle : ExportState

    data class Working(val done: Int, val total: Int) : ExportState

    data class Ready(val share: Intent, val reducedQuality: Boolean) : ExportState

    data object TooLarge : ExportState

    data object Failed : ExportState
}

/** Supplies small pictures of pages for the pages panel. */
interface ThumbnailSource {
    suspend fun load(pageId: String, version: Int): Bitmap?
}

internal class EditorViewModel(
    notebookId: String,
    private val container: AppContainer,
) : ViewModel(), ThumbnailSource {

    val session = EditorSession(
        notebookId = notebookId,
        documents = container.data.documents,
        items = container.items,
        loader = viewModelScope,
        writer = container.scope,
    )

    var tools by mutableStateOf(ToolState())
        private set

    /** False until saved tool settings have been read, so the canvas never starts with the wrong pen. */
    var toolsReady by mutableStateOf(false)
        private set
    var currentPage by mutableIntStateOf(0)
    var zoomPercent by mutableIntStateOf(100)
    var selection by mutableStateOf<SelectionInfo?>(null)
    var export by mutableStateOf<ExportState>(ExportState.Idle)
        private set

    /** True while the notebook is locked: it can be read, turned and zoomed, but nothing on it changes. */
    var locked by mutableStateOf(false)
        private set

    /**
     * True while everything but the pages is put away, so the page has the
     * screen to itself. A tap beside the pages puts the controls away; any
     * tap brings them back.
     */
    var focused by mutableStateOf(false)

    fun canvasTapped(onPage: Boolean) {
        if (focused) {
            focused = false
        } else if (!onPage) {
            focused = true
        }
    }

    /** True while words are being typed on the page. */
    var typing by mutableStateOf(false)

    /** Why the last picture did not come in, until the notice saying so is closed. */
    var pictureFailure by mutableStateOf<PictureImporter.Failure?>(null)
        private set

    /** Which way the pages follow each other. */
    var pageFlow by mutableStateOf(PageFlow.VERTICAL)
        private set

    /** The notebook title as shown. Updated at once on rename, before storage confirms. */
    var title by mutableStateOf("")
        private set

    private var saveTools: Job? = null

    /** The tools as last read or saved, which a save compares against. */
    private var savedTools: ToolState? = null
    private val thumbnails = object : LruCache<String, Bitmap>(THUMBNAIL_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    init {
        viewModelScope.launch {
            tools = container.settings.tools.first()
            savedTools = tools
            // Read with the pens, so the page opens locked or turned the right way from its first frame.
            val editor = container.settings.editor.first()
            locked = notebookId in editor.locked
            pageFlow = editor.flow
            toolsReady = true
            session.open()
            title = session.notebook?.title.orEmpty()
            container.data.library.markOpened(notebookId)
        }
        // What arrives through a linked folder (Claude's drawing, say) or from another device
        // shows on the open page.
        viewModelScope.launch {
            merge(container.linkedFolder.incoming, container.cloudSync.incoming).collect { incoming ->
                // Whichever notebook they came for: a file is stored once, and this one may use it too.
                if (incoming.files.isNotEmpty()) session.filesArrived(incoming.allFiles)
                if (incoming.settings.isNotEmpty()) takeInSettings()
                if (notebookId !in incoming.notebooks) return@collect
                session.bringIn(incoming.pages, pageListChanged = notebookId in incoming.pageLists) {
                    typing || selection != null
                }
            }
        }
    }

    fun updateLocked(value: Boolean) {
        if (value == locked) return
        locked = value
        if (value) selection = null
        val id = session.notebookId
        container.scope.launch { container.settings.saveLocked(id, value) }
    }

    fun updatePageFlow(flow: PageFlow) {
        if (flow == pageFlow) return
        pageFlow = flow
        container.scope.launch { container.settings.savePageFlow(flow) }
    }

    /**
     * Brings in a picture the user picked, and hands it to [place] with its
     * pixels, read small, to be put on the page.
     */
    fun importPicture(uri: Uri, place: (hash: String, bitmap: Bitmap?, width: Int, height: Int) -> Unit) {
        viewModelScope.launch {
            when (val result = container.data.pictureImporter.import(uri)) {
                is PictureImporter.Result.Imported -> {
                    val bitmap = withContext(Dispatchers.IO) { container.pictures.bitmap(result.hash) }
                    place(result.hash, bitmap, result.width, result.height)
                }
                is PictureImporter.Result.Failed -> pictureFailure = result.reason
            }
        }
    }

    fun dismissPictureFailure() {
        pictureFailure = null
    }

    /** True while a picture's background is being taken out. */
    var cuttingOut by mutableStateOf(false)
        private set

    var cutoutFailure by mutableStateOf<Cutouts.Failure?>(null)
        private set

    /** Takes the background out of the picture in [hash]'s file, and hands the new file to [replace]. */
    fun cutOut(hash: String, replace: (hash: String, bitmap: Bitmap) -> Unit) {
        if (cuttingOut) return
        cuttingOut = true
        viewModelScope.launch {
            try {
                when (val result = container.cutouts.cutOut(hash)) {
                    is Cutouts.Result.Cut -> replace(result.hash, result.bitmap)
                    is Cutouts.Result.Failed -> cutoutFailure = result.reason
                }
            } finally {
                cuttingOut = false
            }
        }
    }

    fun dismissCutoutFailure() {
        cutoutFailure = null
    }

    /** True while the preview of a web address being added is fetched. */
    var fetchingPreview by mutableStateOf(false)
        private set


    /**
     * Makes what a web address shows on the page. Without a preview nothing
     * goes online: the link is the address itself. With one, the page (or for
     * YouTube, the video's own description) is fetched once, now, and its
     * picture kept with the notebook.
     */
    fun addWeb(url: String, preview: Boolean, place: (WebPreviews.Preview, Bitmap?) -> Unit) {
        if (!preview && Links.youTubeId(url) == null) {
            place(WebPreviews.Preview(WebKind.LINK, url, "", "", Links.site(url), null), null)
            return
        }
        if (fetchingPreview) return
        fetchingPreview = true
        viewModelScope.launch {
            try {
                val found = container.data.webPreviews.preview(url)
                val bitmap = found.image?.let { withContext(Dispatchers.IO) { container.pictures.bitmap(it) } }
                place(found, bitmap)
            } finally {
                fetchingPreview = false
            }
        }
    }

    fun updateTools(change: (ToolState) -> ToolState) {
        val updated = change(tools)
        if (updated == tools) return
        tools = updated
        // Dragging a width slider changes this many times a second; save once it settles.
        saveTools?.cancel()
        saveTools = container.scope.launch {
            delay(SAVE_TOOLS_DELAY_MILLIS)
            // Only what changed here is written: a pen changed on another device meanwhile stays.
            container.settings.saveTools(updated, previous = savedTools)
            savedTools = updated
        }
    }

    /**
     * Settings changed on another device: the pens, the page flow and the lock
     * follow, once any change made here has been saved. The tool in hand stays.
     */
    private suspend fun takeInSettings() {
        saveTools?.join()
        val stored = container.settings.tools.first()
        tools = stored.copy(tool = tools.tool, stylusSeen = tools.stylusSeen || stored.stylusSeen)
        savedTools = tools
        val editor = container.settings.editor.first()
        val nowLocked = session.notebookId in editor.locked
        if (nowLocked != locked) {
            locked = nowLocked
            if (nowLocked) selection = null
        }
        pageFlow = editor.flow
    }

    fun rename(newTitle: String) {
        val id = session.notebookId
        viewModelScope.launch {
            container.data.library.renameNotebook(id, newTitle)
            title = container.data.documents.notebook(id)?.title ?: title
        }
    }

    fun exportPdf() {
        val notebook = session.notebook ?: return
        if (export is ExportState.Working) return
        export = ExportState.Working(0, session.pages.size)
        viewModelScope.launch {
            // Everything written so far must be on disk before it is read back.
            session.flush()
            val result = container.exporter.export(notebook.copy(title = title)) { done, total ->
                export = ExportState.Working(done, total)
            }
            export = when (result) {
                is PdfExporter.Result.Done ->
                    ExportState.Ready(container.exporter.shareIntent(result.file), result.reducedQuality)
                PdfExporter.Result.TooLarge -> ExportState.TooLarge
                PdfExporter.Result.Failed -> ExportState.Failed
            }
        }
    }

    fun dismissExport() {
        export = ExportState.Idle
    }

    /** A number that changes whenever the page would look different. */
    fun thumbnailVersion(entry: PageEntry): Int =
        entry.mutationVersion * 31 + entry.appendVersion * 7 + entry.backgroundVersion + entry.load.ordinal * 100_003

    override suspend fun load(pageId: String, version: Int): Bitmap? {
        val key = "$pageId@$version"
        thumbnails.get(key)?.let { return it }
        val entry = session.pages.firstOrNull { it.id == pageId } ?: return null
        val page = entry.page
        val rasterizer = container.rasterizer
        val bitmap = if (entry.load == PageEntry.Load.LOADED) {
            // Copied here, on the main thread, so drawing never races with editing.
            val ink = entry.elements.toList()
            rasterizer.render(page, ink, THUMBNAIL_WIDTH)
        } else {
            withContext(rasterizer.context) {
                val ink = container.data.documents.elements(page.id).mapNotNull(container.items::create)
                rasterizer.renderNow(page, ink, THUMBNAIL_WIDTH)
            }
        }
        thumbnails.put(key, bitmap)
        return bitmap
    }

    override fun onCleared() {
        // Pending saves keep draining on the app scope; the queue just stops taking new ones.
        session.close()
    }

    companion object {
        private const val THUMBNAIL_WIDTH = 240
        private const val THUMBNAIL_BYTES = 16 * 1024 * 1024
        private const val SAVE_TOOLS_DELAY_MILLIS = 400L

        fun factory(container: AppContainer, notebookId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer { EditorViewModel(notebookId, container) }
        }
    }
}

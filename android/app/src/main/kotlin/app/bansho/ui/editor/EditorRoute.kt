package app.bansho.ui.editor

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.StrictMode
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.bansho.R
import app.bansho.editor.EditorSession
import app.bansho.editor.restyled
import app.bansho.ink.InkCanvasView
import app.bansho.ink.PdfPageCache
import app.bansho.ink.SelectionInfo
import app.bansho.model.Links
import app.bansho.model.StickerElement
import app.bansho.model.WebElement
import app.bansho.stickers.StickerShelf
import app.bansho.ui.editor.tray.TrayReach
import app.bansho.ui.theme.Tone
import app.bansho.ui.editor.tray.CutoutNotice
import app.bansho.ui.editor.tray.WriteToTypeControl
import app.bansho.ui.editor.tray.WriteToTypeOffer
import app.bansho.ui.editor.tray.LocalWriteToType
import app.bansho.cutout.Cutouts
import app.bansho.handwriting.WriteToType
import kotlinx.coroutines.launch

/** Connects the editor screen to its view model and to the real writing surface. */
@Composable
internal fun EditorRoute(
    viewModel: EditorViewModel,
    pdfPages: PdfPageCache,
    stickers: StickerShelf,
    writeToType: WriteToType,
    cutouts: Cutouts,
    onBack: () -> Unit,
) {
    val cutoutsAllowed by cutouts.allowed.collectAsState(initial = false)
    // Asked once, the first time a background is to be taken out: what Google's subject finder fetches and sends.
    var askingCutout by remember { mutableStateOf(false) }
    val writing by writeToType.state.collectAsState()
    val writingAsked by writeToType.asked.collectAsState(initial = true)
    // The first time the pen writes beside a box of words, while writing to type is off: ask once.
    var offeringWriting by remember { mutableStateOf(false) }
    val writingAwaited by writeToType.awaited.collectAsState()
    val writeControl = remember(writeToType, writing, writingAwaited) {
        WriteToTypeControl(
            state = writing,
            download = writeToType.download,
            awaited = writingAwaited,
            told = writeToType::told,
            turn = { on -> if (on) writeToType.turnOn() else writeToType.turnOff() },
        )
    }
    FastestRefreshRate()
    val session = viewModel.session
    val context = LocalContext.current
    val trayReach = with(LocalDensity.current) { TrayReach.toPx() }
    val barReach = with(LocalDensity.current) { editorBarReach(LocalWindowInfo.current.containerSize.width.toDp()).toPx() }
    var canvasView by remember { mutableStateOf<InkCanvasView?>(null) }
    // The picture selected alone loses its background; the new picture takes its place as one undo step.
    val cutOut: () -> Unit = {
        canvasView?.selectedPicture()?.let { picture ->
            viewModel.cutOut(picture.blob) { hash, bitmap -> canvasView?.replacePicture(picture.id, hash, bitmap) }
        }
    }
    val scope = rememberCoroutineScope()
    // The system's own picker: no permission is asked for, and only the picture chosen is shared.
    val picturePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            viewModel.importPicture(uri) { hash, bitmap, width, height ->
                canvasView?.placePicture(hash, bitmap, width, height)
            }
        }
    }

    // Rebuilt when pages or ink change, so page numbers and thumbnails follow.
    val pages = remember(session.pagesVersion, session.inkVersion) {
        session.pages.mapIndexed { index, entry ->
            PageInfo(entry.id, index + 1, entry.page.paper, entry.page.size, viewModel.thumbnailVersion(entry))
        }
    }
    val state = EditorUiState(
        status = session.status,
        title = viewModel.title,
        pages = pages,
        currentPage = viewModel.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0)),
        zoomPercent = viewModel.zoomPercent,
        tools = viewModel.tools,
        canUndo = session.canUndo,
        canRedo = session.canRedo,
        selection = viewModel.selection,
        saveFailed = session.saveFailed,
        export = viewModel.export,
        locked = viewModel.locked,
        pageFlow = viewModel.pageFlow,
        typing = viewModel.typing,
        pictureFailure = viewModel.pictureFailure,
        focused = viewModel.focused,
        fetchingPreview = viewModel.fetchingPreview,
        cuttingOut = viewModel.cuttingOut,
        cutoutFailure = viewModel.cutoutFailure,
    )
    val callbacks = remember(viewModel) {
        EditorCallbacks(
            back = onBack,
            rename = viewModel::rename,
            setTools = viewModel::updateTools,
            undo = session::undo,
            redo = session::redo,
            goToPage = { index -> canvasView?.scrollToPage(index) },
            addPage = { after ->
                val index = session.addPage(after)
                if (index >= 0) canvasView?.post { canvasView?.scrollToPage(index) }
            },
            duplicatePage = { index ->
                val copy = session.duplicatePage(index)
                if (copy >= 0) canvasView?.post { canvasView?.scrollToPage(copy) }
            },
            deletePage = { index -> session.deletePage(index) },
            movePage = session::movePage,
            setPaper = session::setPaper,
            fitWidth = { canvasView?.fitWidth() },
            exportPdf = viewModel::exportPdf,
            dismissExport = viewModel::dismissExport,
            share = { intent ->
                // As the chooser opens, the system asks this app's own file provider about the
                // file on this thread. That short read is the system's doing, not a stall of ours.
                val policy = StrictMode.allowThreadDiskReads()
                try {
                    context.startActivity(intent)
                } finally {
                    StrictMode.setThreadPolicy(policy)
                }
            },
            deleteSelection = { canvasView?.deleteSelection() },
            duplicateSelection = { canvasView?.duplicateSelection() },
            recolorSelection = { argb -> canvasView?.recolorSelection(argb) },
            restyleWords = { edit -> canvasView?.restyleWords(edit) },
            clearSelection = { canvasView?.clearSelection() },
            arrangeSelection = { move -> canvasView?.arrangeSelection(move) },
            restyleSelection = { edit -> canvasView?.restyleSelection { it.restyled(edit) } },
            clearPage = session::clearPage,
            placeSticker = { key, tint ->
                // The drawing is read off the main thread; it is nearly always in hand already,
                // because the panel has just shown it.
                scope.launch {
                    val colour = if (stickers.isTintable(key)) tint else StickerElement.NO_TINT
                    val art = stickers.load(key, colour) ?: return@launch
                    val (width, height) = stickers.placedSize(key, art)
                    canvasView?.placeSticker(key, art, width, height, colour)
                }
            },
            setLocked = viewModel::updateLocked,
            setPageFlow = viewModel::updatePageFlow,
            addPicture = {
                picturePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            dismissPictureFailure = viewModel::dismissPictureFailure,
            removeBackground = { if (cutoutsAllowed) cutOut() else askingCutout = true },
            dismissCutoutFailure = viewModel::dismissCutoutFailure,
            addWeb = { url, preview ->
                viewModel.addWeb(url, preview) { found, bitmap ->
                    canvasView?.placeWeb(found.kind, found.url, found.title, found.description, found.site, found.image, bitmap)
                }
            },
            addTable = { rows, columns -> canvasView?.placeTable(rows, columns) },
            linkSelection = { link -> canvasView?.linkSelection(link) },
            editTable = { change -> canvasView?.editTable(change) },
            openLink = { link -> followLink(context, link, session, canvasView) },
        )
    }

    // Back first ends typing, then lets go of a selection, then leaves the notebook.
    BackHandler(enabled = viewModel.selection != null) { canvasView?.clearSelection() }
    BackHandler(enabled = viewModel.typing) { canvasView?.commitText() }
    // With the controls put away, back brings them out again before anything else.
    BackHandler(enabled = viewModel.focused) { viewModel.focused = false }

    val canvasLabel = stringResource(R.string.editor_canvas)
    CompositionLocalProvider(LocalWriteToType provides writeControl) {
        EditorScreen(state, callbacks, thumbnails = viewModel, stickers = stickers) { modifier ->
            // The surface is created once the saved pens are known, so the first
            // stroke is never drawn with a default the user had changed.
            if (session.status == EditorSession.Status.READY && viewModel.toolsReady) {
                AndroidView(
                    modifier = modifier.semantics { contentDescription = canvasLabel },
                    factory = { viewContext ->
                        InkCanvasView(viewContext, session, pdfPages, stickers).also { view ->
                            view.callbacks = object : InkCanvasView.Callbacks {
                                override fun onStylusUsed() {
                                    if (!viewModel.tools.stylusSeen) viewModel.updateTools { it.copy(stylusSeen = true) }
                                }

                                override fun onViewportChanged(firstVisiblePage: Int, zoomPercent: Int) {
                                    viewModel.currentPage = firstVisiblePage
                                    viewModel.zoomPercent = zoomPercent
                                }

                                override fun onSelectionChanged(selection: SelectionInfo?) {
                                    viewModel.selection = selection
                                }

                                override fun onUndoGesture() = session.undo()

                                override fun onRedoGesture() = session.redo()

                                override fun onTextEditing(editing: Boolean) {
                                    viewModel.typing = editing
                                }

                                override fun onTap(onPage: Boolean) = viewModel.canvasTapped(onPage)

                                override fun onOpenLink(link: String) = callbacks.openLink(link)

                            override fun onWriteToTypeOffered() {
                                offeringWriting = true
                                writeToType.markAsked()
                            }

                                override fun onPlayVideo(card: WebElement) {
                                    playVideo(context, card)
                                }
                            }
                            canvasView = view
                        }
                    },
                    update = { view ->
                        // Read in the update, so the canvas takes the reader the moment it is ready.
                        view.handwriting = if (writing == WriteToType.State.READY) writeToType.reader else null
                    view.offerHandwriting = writing == WriteToType.State.OFF && !writingAsked
                        view.darkChrome = Tone.isDark
                        view.pageFlow = viewModel.pageFlow
                        view.locked = viewModel.locked
                        view.focused = viewModel.focused
                        view.tools = viewModel.tools
                        view.bottomReserve = trayReach
                        view.topReserve = barReach
                    },
                    onRelease = { canvasView = null },
                )
            }
        }
    }
    if (askingCutout) {
        CutoutNotice(
            onAgree = {
                askingCutout = false
                cutouts.allow()
                cutOut()
            },
            onDismiss = { askingCutout = false },
        )
    }
    if (offeringWriting) {
        WriteToTypeOffer(
            onTurnOn = {
                offeringWriting = false
                writeToType.turnOn()
            },
            onDismiss = { offeringWriting = false },
        )
    }
}

/**
 * Goes where a link leads: a page of this notebook is scrolled to; a web
 * address opens in the browser. A page that has since been deleted is said so.
 */
private fun followLink(context: Context, link: String, session: EditorSession, canvas: InkCanvasView?) {
    val page = Links.pageOf(link)
    if (page != null) {
        val index = session.pages.indexOfFirst { it.id == page }
        if (index >= 0) {
            canvas?.scrollToPage(index)
        } else {
            Toast.makeText(context, R.string.link_gone, Toast.LENGTH_SHORT).show()
        }
        return
    }
    openWeb(context, link)
}

/** Opens a web address in the browser; with nothing to open it, the address is shown. */
private fun openWeb(context: Context, link: String) {
    if (!Links.isWeb(link)) return
    val intent = Intent(Intent.ACTION_VIEW, link.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
    try {
        context.startActivity(intent)
    } catch (none: ActivityNotFoundException) {
        Toast.makeText(context, link, Toast.LENGTH_SHORT).show()
    }
}

/**
 * Plays a YouTube video in the YouTube app, or, where it is not installed, on
 * YouTube's page in the browser. The app does not play it itself: Android's
 * built-in web view shows some devices' video as sound over a black picture.
 */
private fun playVideo(context: Context, card: WebElement) {
    val watch = watchAddress(card.url) ?: return openWeb(context, card.url)
    val inYouTube = Intent(Intent.ACTION_VIEW, watch.toUri()).setPackage(YOUTUBE_APP)
    try {
        context.startActivity(inYouTube)
    } catch (none: ActivityNotFoundException) {
        openWeb(context, watch)
    }
}

private const val YOUTUBE_APP = "com.google.android.youtube"

/** The YouTube page a video is watched on, whichever form of its address was added, or null for any other address. */
internal fun watchAddress(url: String): String? = Links.youTubeId(url)?.let { "https://www.youtube.com/watch?v=$it" }

/**
 * Asks for the screen's fastest refresh rate while a notebook is open, and
 * hands the choice back to the system on leaving. Ink follows a pen more
 * closely at 90 or 120 frames a second, and left to itself the screen may
 * settle on 60.
 */
@Composable
private fun FastestRefreshRate() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        val window = activity.window
        val display = ContextCompat.getDisplayOrDefault(activity)
        val current = display.mode
        val fastest = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate }
        val before = window.attributes.preferredDisplayModeId
        if (fastest != null) {
            window.attributes = window.attributes.apply { preferredDisplayModeId = fastest.modeId }
        }
        onDispose {
            window.attributes = window.attributes.apply { preferredDisplayModeId = before }
        }
    }
}

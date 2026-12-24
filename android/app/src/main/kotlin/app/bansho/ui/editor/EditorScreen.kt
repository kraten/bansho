package app.bansho.ui.editor

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import app.bansho.ui.editor.tray.AnyColour
import app.bansho.ui.editor.tray.PanelValue
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.bansho.R
import app.bansho.cutout.Cutouts
import app.bansho.data.PictureImporter
import app.bansho.editor.Defaults
import app.bansho.model.VectorStyle
import app.bansho.editor.EditorSession
import app.bansho.editor.FingerMode
import app.bansho.editor.StyleEdit
import app.bansho.editor.Tool
import app.bansho.editor.ToolState
import app.bansho.editor.WordsEdit
import app.bansho.ink.SelectionInfo
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.TableElement
import app.bansho.model.TextAlign
import app.bansho.model.WebElement
import app.bansho.model.geometry.Arrange
import app.bansho.settings.PageFlow
import app.bansho.stickers.StickerSource
import app.bansho.ui.components.BanshoButton
import app.bansho.ui.components.BanshoDialog
import app.bansho.ui.components.BanshoMenu
import app.bansho.ui.components.BanshoMenuItem
import app.bansho.ui.components.ButtonWeight
import app.bansho.ui.components.FloatingBar
import app.bansho.ui.components.IconAction
import app.bansho.ui.components.SectionLabel
import app.bansho.ui.components.Swatch
import app.bansho.ui.components.TextAction
import app.bansho.ui.components.floatShadow
import app.bansho.ui.editor.tray.FontChoices
import app.bansho.ui.editor.tray.LocalWriteToType
import app.bansho.ui.editor.tray.PaperPanel
import app.bansho.ui.editor.tray.SelectionStyle
import app.bansho.ui.editor.tray.ToolTray
import app.bansho.ui.editor.tray.TrayReachWithMenu
import app.bansho.ui.editor.tray.WriteToTypeNote
import app.bansho.ui.editor.tray.label
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.library.NameDialog
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.Tone
import kotlin.math.roundToInt

/** A page as the editor chrome needs to know it. */
data class PageInfo(
    val id: String,
    /** 1-based position in the notebook. */
    val number: Int,
    val paper: Paper,
    val size: PageSize,
    /** Changes whenever the page would look different, so thumbnails know to refresh. */
    val version: Int,
)

internal data class EditorUiState(
    val status: EditorSession.Status,
    val title: String,
    val pages: List<PageInfo>,
    val currentPage: Int,
    val zoomPercent: Int,
    val tools: ToolState,
    val canUndo: Boolean,
    val canRedo: Boolean,
    val selection: SelectionInfo?,
    val saveFailed: Boolean,
    val export: ExportState,
    /** Locked for reading: pages turn and zoom, but nothing on them can change. */
    val locked: Boolean = false,
    val pageFlow: PageFlow = PageFlow.VERTICAL,
    /** Words are being typed: the keyboard is up, and the tray steps aside for it. */
    val typing: Boolean = false,
    /** Why the last picture asked for did not come in, until that has been read. */
    val pictureFailure: PictureImporter.Failure? = null,
    /** Everything but the pages is put away. */
    val focused: Boolean = false,
    /** True while the preview of a web address being added is fetched. */
    val fetchingPreview: Boolean = false,
    /** True while a picture's background is being taken out. */
    val cuttingOut: Boolean = false,
    /** Why the last background could not be taken out, until that has been read. */
    val cutoutFailure: Cutouts.Failure? = null,
)

/** Everything the editor chrome can ask for. */
internal class EditorCallbacks(
    val back: () -> Unit,
    val rename: (String) -> Unit,
    val setTools: ((ToolState) -> ToolState) -> Unit,
    val undo: () -> Unit,
    val redo: () -> Unit,
    val goToPage: (Int) -> Unit,
    val addPage: (afterIndex: Int) -> Unit,
    val duplicatePage: (Int) -> Unit,
    val deletePage: (Int) -> Unit,
    val movePage: (from: Int, to: Int) -> Unit,
    val setPaper: (Int, Paper) -> Unit,
    val fitWidth: () -> Unit,
    val exportPdf: () -> Unit,
    val dismissExport: () -> Unit,
    val share: (Intent) -> Unit,
    val deleteSelection: () -> Unit,
    val duplicateSelection: () -> Unit,
    val recolorSelection: (Int) -> Unit,
    /** Changes how the boxes of words selected are set: font, size, bold, italic, underline, strike or alignment. */
    val restyleWords: (WordsEdit) -> Unit = {},
    val clearSelection: () -> Unit,
    /** Moves the selection back or forth in the stack of what is on its page. */
    val arrangeSelection: (Arrange) -> Unit = {},
    /** Changes the look of the shapes and lines selected. */
    val restyleSelection: (StyleEdit) -> Unit = {},
    val clearPage: (Int) -> Unit,
    /** Puts a sticker on the page in view: which one, and the colour to draw it in (0 for as drawn). */
    val placeSticker: (String, Int) -> Unit,
    val setLocked: (Boolean) -> Unit = {},
    val setPageFlow: (PageFlow) -> Unit = {},
    /** Opens the system's picker to bring a picture onto the page in view. */
    val addPicture: () -> Unit = {},
    val dismissPictureFailure: () -> Unit = {},
    /** Take the background out of the picture selected alone. */
    val removeBackground: () -> Unit = {},
    val dismissCutoutFailure: () -> Unit = {},
    /** Adds a web address to the page in view: as a link, or with a preview of the page (a video, for YouTube). */
    val addWeb: (url: String, preview: Boolean) -> Unit = { _, _ -> },
    /** Adds an empty table of so many rows and columns to the page in view. */
    val addTable: (rows: Int, columns: Int) -> Unit = { _, _ -> },
    /** Makes what is selected lead to a page or a web address, or to nowhere when null. */
    val linkSelection: (String?) -> Unit = {},
    /** Changes the table selected alone. */
    val editTable: ((TableElement) -> TableElement) -> Unit = {},
    /** Goes where a link leads: a page of this notebook, or a web address in the browser. */
    val openLink: (String) -> Unit = {},
)

/**
 * The editor: the writing surface from edge to edge, with small white bars
 * floating over its upper corners and the tool tray floating at its foot.
 * [canvas] is the writing surface itself, passed in so that tests can stand a
 * plain picture in for the ink engine.
 */
@Composable
internal fun EditorScreen(
    state: EditorUiState,
    on: EditorCallbacks,
    thumbnails: ThumbnailSource,
    stickers: StickerSource,
    canvas: @Composable (Modifier) -> Unit,
) {
    var pagesOpen by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var paperDialog by remember { mutableStateOf(false) }
    val ready = state.status == EditorSession.Status.READY
    val barReach = with(LocalDensity.current) { editorBarReach(LocalWindowInfo.current.containerSize.width.toDp()) }

    Box(Modifier.fillMaxSize().background(Tone.Canvas).windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (state.status == EditorSession.Status.MISSING) {
            MissingNotebook(on.back)
        } else {
            var canvasSize by remember { mutableStateOf(IntSize.Zero) }
            Box(Modifier.fillMaxSize().onSizeChanged { canvasSize = it }) {
                canvas(Modifier.fillMaxSize())
                if (state.saveFailed) {
                    SaveFailedNotice(Modifier.align(Alignment.TopCenter).padding(top = barReach))
                } else if (state.fetchingPreview) {
                    FetchingNote(Modifier.align(Alignment.TopCenter).padding(top = barReach))
                } else if (state.cuttingOut) {
                    FetchingNote(Modifier.align(Alignment.TopCenter).padding(top = barReach), R.string.cutout_working)
                } else {
                    LocalWriteToType.current?.let { WriteToTypeNote(it, Modifier.align(Alignment.TopCenter).padding(top = barReach)) }
                }
                if (state.zoomPercent != 100 && !state.focused) {
                    // Beside the tray where the screen is wide enough for both, otherwise above it.
                    val beside = state.locked ||
                        canvasSize.width >= with(LocalDensity.current) { ZOOM_NOTE_BESIDE_TRAY.roundToPx() }
                    ZoomNote(
                        state.zoomPercent,
                        on.fitWidth,
                        Modifier.align(Alignment.BottomStart).padding(bottom = if (beside) 4.dp else TrayReachWithMenu),
                    )
                }
                if (!state.locked && !state.focused) {
                    state.selection?.let {
                        val reserve = LocalDensity.current
                        SelectionBar(
                            it,
                            canvasSize,
                            state.pages,
                            on,
                            topReserve = with(reserve) { barReach.roundToPx() },
                            bottomReserve = with(reserve) { TrayReachWithMenu.roundToPx() },
                        )
                    }
                }
                // Locked, the tray goes down out of sight and a note says why the pen no longer writes.
                AnimatedVisibility(
                    visible = ready && state.locked && !state.focused,
                    enter = slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it * 2 },
                    exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it * 2 },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp),
                ) {
                    LockedNote(onUnlock = { on.setLocked(false) })
                }
                AnimatedVisibility(
                    visible = ready && !state.locked && !state.typing && !state.focused,
                    enter = slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it },
                    exit = slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    ToolTray(
                        tools = state.tools,
                        stickers = stickers,
                        setTools = on.setTools,
                        onSticker = on.placeSticker,
                        onClearPage = { on.clearPage(state.currentPage) },
                        onPicture = on.addPicture,
                        onWeb = on.addWeb,
                        onTable = on.addTable,
                    )
                }
            }
        }
        // The bars rise out of sight while the page has the screen to itself, and come back down.
        AnimatedVisibility(
            visible = !state.focused,
            enter = slideInVertically(tween(240, easing = FastOutSlowInEasing)) { -it * 2 },
            exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { -it * 2 },
        ) {
            EditorBars(
                state = state,
                on = on,
                onPages = { pagesOpen = true },
                onRename = { renaming = true },
                onChangePaper = { paperDialog = true },
            )
        }
    }

    if (pagesOpen && ready) {
        PagesOverview(
            pages = state.pages,
            current = state.currentPage,
            thumbnails = thumbnails,
            on = on,
            locked = state.locked,
            onClose = { pagesOpen = false },
        )
    }
    if (renaming) {
        NameDialog(
            title = stringResource(R.string.dialog_rename_title),
            initial = state.title,
            placeholder = stringResource(R.string.untitled),
            confirm = stringResource(R.string.action_save),
            onConfirm = {
                renaming = false
                on.rename(it)
            },
            onDismiss = { renaming = false },
        )
    }
    if (paperDialog) {
        state.pages.getOrNull(state.currentPage)?.let { page ->
            PagePaperDialog(
                current = page.paper,
                onApply = { paper ->
                    paperDialog = false
                    on.setPaper(state.currentPage, paper)
                },
                onDismiss = { paperDialog = false },
            )
        }
    }
    ExportDialogs(state.export, on)
    state.pictureFailure?.let { reason ->
        Notice(
            title = stringResource(R.string.picture_failed_title),
            body = stringResource(
                when (reason) {
                    PictureImporter.Failure.TOO_LARGE -> R.string.picture_too_large
                    PictureImporter.Failure.NOT_A_PICTURE -> R.string.picture_not_picture
                    PictureImporter.Failure.UNREADABLE -> R.string.picture_unreadable
                },
            ),
            onClose = on.dismissPictureFailure,
        )
    }
    state.cutoutFailure?.let { reason ->
        Notice(
            title = stringResource(R.string.cutout_failed_title),
            body = stringResource(
                when (reason) {
                    Cutouts.Failure.MISSING -> R.string.cutout_missing
                    Cutouts.Failure.NOTHING_FOUND -> R.string.cutout_nothing
                    Cutouts.Failure.UNAVAILABLE -> R.string.cutout_unavailable
                },
            ),
            onClose = on.dismissCutoutFailure,
        )
    }
}

// ---- The bars ---------------------------------------------------------------------------

/** How far down from the top of the canvas the floating bars reach on a wide screen. Pages start below this. */
internal val EditorBarReach = 68.dp

/** Narrower than this, the bars do not fit on one line: the lasso, undo and redo go on a second. */
private val BarsOnOneLine = 560.dp

/** How far down the floating bars reach on a screen [width] wide: one line of them, or two. */
internal fun editorBarReach(width: Dp): Dp = if (width < BarsOnOneLine) EditorBarReach + 56.dp else EditorBarReach

/**
 * The small bars that float over the top of the page: the way back, the pages
 * and where one is among them, and on the far side the page's paper and
 * everything else. Settings for the page sit up here; what goes on the page
 * is in the tray at the foot.
 */
@Composable
private fun EditorBars(
    state: EditorUiState,
    on: EditorCallbacks,
    onPages: () -> Unit,
    onRename: () -> Unit,
    onChangePaper: () -> Unit,
) {
    val ready = state.status == EditorSession.Status.READY
    // Selecting and taking back act on the notebook, not on one tool, so they sit up here.
    val editing = ready && !state.locked
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val oneLine = maxWidth >= BarsOnOneLine
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FloatingBar { IconAction(BanshoIcons.Back, stringResource(R.string.editor_back_to_library), on.back) }
                if (ready) {
                    FloatingBar {
                        IconAction(BanshoIcons.Grid, stringResource(R.string.editor_pages), onPages)
                        if (!state.locked) {
                            IconAction(BanshoIcons.AddPage, stringResource(R.string.editor_add_page), onClick = {
                                on.addPage(state.currentPage)
                            })
                        }
                        Text(
                            stringResource(R.string.editor_page_indicator, state.currentPage + 1, state.pages.size),
                            style = BanshoType.Note,
                            color = Tone.Quiet,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 4.dp, end = 16.dp),
                        )
                    }
                }
                Box(Modifier.weight(1f))
                if (ready) {
                    FloatingBar {
                        // Selecting and taking back first, then what is set for the page and the notebook.
                        if (editing && oneLine) {
                            EditActions(state, on)
                            BarRule()
                        }
                        val page = state.pages.getOrNull(state.currentPage)
                        if (!state.locked && page != null) {
                            PaperButton(page.paper) { paper -> on.setPaper(state.currentPage, paper) }
                        }
                        IconAction(
                            if (state.locked) BanshoIcons.Lock else BanshoIcons.LockOpen,
                            stringResource(if (state.locked) R.string.editor_unlock else R.string.editor_lock),
                            onClick = { on.setLocked(!state.locked) },
                            active = state.locked,
                        )
                        MoreMenu(state, on, onRename, onChangePaper)
                    }
                }
            }
            // On a narrow screen they take a line of their own, under the rest at the right.
            if (editing && !oneLine) {
                FloatingBar(Modifier.align(Alignment.End)) { EditActions(state, on) }
            }
        }
    }
}

/**
 * The lasso, undo and redo. The lasso is picked up like a pen, and shows it is
 * in hand: a tap with it picks up the thing under it, a loop drawn with it
 * picks up what it goes round. Touched again, it is put down and what was held
 * before comes back: a tool, or nothing.
 */
@Composable
private fun EditActions(state: EditorUiState, on: EditorCallbacks) {
    var before by rememberSaveable { mutableStateOf(Tool.HAND) }
    val holding = state.tools.tool == Tool.LASSO
    IconAction(
        BanshoIcons.Lasso,
        stringResource(R.string.tool_lasso),
        onClick = {
            if (holding) {
                on.setTools { it.copy(tool = before) }
            } else {
                before = state.tools.tool
                on.setTools { it.copy(tool = Tool.LASSO) }
            }
        },
        active = holding,
    )
    IconAction(BanshoIcons.Undo, stringResource(R.string.editor_undo), on.undo, enabled = state.canUndo)
    IconAction(BanshoIcons.Redo, stringResource(R.string.editor_redo), on.redo, enabled = state.canRedo)
}

/**
 * A button of the selection bar: an icon alone, named for a screen reader and
 * in a tip shown while a pen points at it or a finger rests on it. A toggle
 * that is on sits on a patch of the accent's tint.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    active: Boolean = false,
    tint: Color = Tone.Ink,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(Corners.Control)
                .background(if (active) Tone.AccentSoft else Color.Transparent)
                .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
                .semantics {
                    contentDescription = label
                    selected = active
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = if (active) Tone.Accent else tint, modifier = Modifier.size(22.dp))
        }
    }
}

/** The letter size of the words selected, in whole points, a point less or more a touch. */
@Composable
private fun SizeStepper(points: Float, onSize: (Float) -> Unit) {
    val whole = points.roundToInt()
    Row(verticalAlignment = Alignment.CenterVertically) {
        BarButton(BanshoIcons.Minus, stringResource(R.string.text_size_smaller), { onSize((whole - 1).toFloat()) })
        Text(
            whole.toString(),
            style = BanshoType.Action,
            color = Tone.Ink,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.width(32.dp).semantics { contentDescription = "$whole pt" },
        )
        BarButton(BanshoIcons.Plus, stringResource(R.string.text_size_larger), { onSize((whole + 1).toFloat()) })
    }
}

/** A short rule with round ends between two groups of a bar: the edits, and the page and notebook. */
@Composable
private fun BarRule() {
    Box(
        Modifier
            .padding(horizontal = 4.dp)
            .width(1.5.dp)
            .height(22.dp)
            .background(Tone.Line, RoundedCornerShape(1.dp)),
    )
}

/** The page's paper: a sheet that lets down the card of colours and rulings for the page in view. */
@Composable
private fun PaperButton(paper: Paper, onPaper: (Paper) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(BanshoIcons.Paper, stringResource(R.string.tray_paper), onClick = { open = !open }, active = open)
        if (open) PaperPanel(paper, onPaper) { open = false }
    }
}

@Composable
private fun MoreMenu(
    state: EditorUiState,
    on: EditorCallbacks,
    onRename: () -> Unit,
    onChangePaper: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(BanshoIcons.More, stringResource(R.string.menu_editor_more), onClick = { open = true })
        BanshoMenu(open, onDismiss = { open = false }) {
            // What this is: the notebook's name and how long it runs.
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp).widthIn(max = 260.dp)) {
                Text(
                    state.title,
                    style = BanshoType.Name,
                    color = Tone.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    pluralStringResource(R.plurals.library_page_count, state.pages.size, state.pages.size),
                    style = BanshoType.Note,
                    color = Tone.Quiet,
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Tone.Line))
            BanshoMenuItem(stringResource(R.string.notebook_rename), icon = BanshoIcons.Edit, onClick = {
                open = false
                onRename()
            })
            BanshoMenuItem(stringResource(R.string.menu_export_pdf), icon = BanshoIcons.Share, onClick = {
                open = false
                on.exportPdf()
            })
            BanshoMenuItem(stringResource(R.string.menu_fit_width), icon = BanshoIcons.FitWidth, onClick = {
                open = false
                on.fitWidth()
            })
            BanshoMenuItem(stringResource(R.string.menu_paper), icon = BanshoIcons.Paper, enabled = !state.locked, onClick = {
                open = false
                onChangePaper()
            })
            SectionLabel(
                stringResource(R.string.menu_view_title),
                Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp),
            )
            val flows = listOf(
                Triple(PageFlow.VERTICAL, R.string.menu_view_vertical, BanshoIcons.ViewVertical),
                Triple(PageFlow.HORIZONTAL, R.string.menu_view_horizontal, BanshoIcons.ViewHorizontal),
            )
            for ((flow, label, icon) in flows) {
                BanshoMenuItem(
                    stringResource(label),
                    icon = icon,
                    checked = state.pageFlow == flow,
                    onClick = {
                        open = false
                        on.setPageFlow(flow)
                    },
                )
            }
            SectionLabel(
                stringResource(R.string.menu_finger_title),
                Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp),
            )
            val modes = listOf(
                Triple(FingerMode.AUTO, R.string.menu_finger_auto, BanshoIcons.Stylus),
                Triple(FingerMode.DRAW, R.string.menu_finger_draw, BanshoIcons.Scribble),
                Triple(FingerMode.NAVIGATE, R.string.menu_finger_navigate, BanshoIcons.Pan),
            )
            for ((mode, label, icon) in modes) {
                BanshoMenuItem(
                    stringResource(label),
                    icon = icon,
                    checked = state.tools.fingerMode == mode,
                    onClick = {
                        open = false
                        on.setTools { it.copy(fingerMode = mode) }
                    },
                )
            }
        }
    }
}

// ---- Over the canvas --------------------------------------------------------------------

/**
 * Actions for what is selected, as icons, placed beside the selection without
 * covering it, and between the bars at the top and the tray at the foot.
 * Boxes of words add their own: font, letter size, bold, italic, underline,
 * strike-through and alignment.
 *
 * @param topReserve how far down the bars at the top reach, in pixels.
 * @param bottomReserve how far up the tray reaches, in pixels.
 */
@Composable
private fun SelectionBar(
    selection: SelectionInfo,
    canvas: IntSize,
    pages: List<PageInfo>,
    on: EditorCallbacks,
    topReserve: Int = 0,
    bottomReserve: Int = 0,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    // Which of the bar's cards is open, if any. Each opens beside the selection, never over it.
    var open by remember { mutableStateOf<SelectionCard?>(null) }
    val density = LocalDensity.current
    val margin = with(density) { 10.dp.roundToPx() }
    // Beside the selection, over as little of it as can be, and never over the bars or the tray.
    val bar = selectionBarSpot(
        selection = IntRect(
            selection.left.roundToInt(),
            selection.top.roundToInt(),
            selection.right.roundToInt(),
            selection.bottom.roundToInt(),
        ),
        bar = size,
        canvas = canvas,
        topLimit = topReserve + margin,
        bottomLimit = canvas.height - bottomReserve - margin,
        margin = margin,
    )
    Box(Modifier.offset { bar }.onSizeChanged { size = it }) {
        Row(
            Modifier
                .floatShadow(20.dp, drop = 4.dp, blur = 12.dp)
                .background(Tone.Surface, Corners.Control)
                .border(1.dp, Tone.Line.copy(alpha = 0.7f), Corners.Control)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val words = selection.words
            if (words != null) {
                BarButton(BanshoIcons.Font, stringResource(R.string.text_font), { open = SelectionCard.FONT })
                SizeStepper(words.fontSize) { size -> on.restyleWords(WordsEdit.Size(size)) }
                BarRule()
                BarButton(BanshoIcons.Bold, stringResource(R.string.text_bold), { on.restyleWords(WordsEdit.Bold(!words.look.bold)) }, active = words.look.bold)
                BarButton(BanshoIcons.Italic, stringResource(R.string.text_italic), { on.restyleWords(WordsEdit.Italic(!words.look.italic)) }, active = words.look.italic)
                BarButton(
                    BanshoIcons.Underline,
                    stringResource(R.string.text_underline),
                    { on.restyleWords(WordsEdit.Underline(!words.look.underline)) },
                    active = words.look.underline,
                )
                BarButton(BanshoIcons.Strike, stringResource(R.string.text_strike), { on.restyleWords(WordsEdit.Strike(!words.look.strike)) }, active = words.look.strike)
                // One button for where the lines stand: each touch moves to the next of start, centre and end.
                val next = TextAlign.entries[(words.look.align.ordinal + 1) % TextAlign.entries.size]
                BarButton(
                    when (words.look.align) {
                        TextAlign.START -> BanshoIcons.AlignStart
                        TextAlign.CENTER -> BanshoIcons.AlignCenter
                        TextAlign.END -> BanshoIcons.AlignEnd
                    },
                    stringResource(
                        when (words.look.align) {
                            TextAlign.START -> R.string.text_align_start
                            TextAlign.CENTER -> R.string.text_align_center
                            TextAlign.END -> R.string.text_align_end
                        },
                    ),
                    { on.restyleWords(WordsEdit.Align(next)) },
                )
                BarRule()
            }
            // Shapes and lines have a look of their own to change, as their tools offer.
            if (selection.look != null) BarButton(BanshoIcons.Tune, stringResource(R.string.selection_style), { open = SelectionCard.STYLE })
            // A shape's fill, a touch away as its outline's colour is, not only inside its style.
            if (selection.look?.boxes == true) BarButton(BanshoIcons.Fill, stringResource(R.string.selection_fill), { open = SelectionCard.FILL })
            // Colour is for ink and line art. With only pictures in hand there is nothing it could change.
            if (selection.canRecolour) BarButton(BanshoIcons.Colour, stringResource(R.string.selection_colour), { open = SelectionCard.COLOUR })
            if (selection.table != null) BarButton(BanshoIcons.Table, stringResource(R.string.selection_table), { open = SelectionCard.TABLE })
            if (selection.picture) BarButton(BanshoIcons.Cutout, stringResource(R.string.selection_remove_background), on.removeBackground)
            BarButton(BanshoIcons.Link, stringResource(R.string.selection_link), { open = SelectionCard.LINK }, active = selection.link != null)
            BarButton(BanshoIcons.ToFront, stringResource(R.string.selection_arrange), { open = SelectionCard.ARRANGE })
            BarButton(BanshoIcons.Copy, stringResource(R.string.selection_duplicate), on.duplicateSelection)
            BarButton(BanshoIcons.Trash, stringResource(R.string.selection_delete), on.deleteSelection, tint = Tone.Danger)
            BarRule()
            BarButton(BanshoIcons.Check, stringResource(R.string.selection_done), on.clearSelection, tint = Tone.Accent)
        }
        val card = open
        if (card != null) {
            val gap = with(density) { 14.dp.roundToPx() }
            val placement = remember(selection, bar, margin, gap) {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize,
                    ): IntOffset {
                        // The popup is anchored to the bar; the canvas's corner is the bar's place less its offset.
                        val originX = anchorBounds.left - bar.x
                        val originY = anchorBounds.top - bar.y
                        val chosen = IntRect(
                            originX + selection.left.roundToInt(),
                            originY + selection.top.roundToInt(),
                            originX + selection.right.roundToInt(),
                            originY + selection.bottom.roundToInt(),
                        )
                        return besideSelection(windowSize, chosen, popupContentSize, margin, gap)
                    }
                }
            }
            val roomy = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } - 40.dp
            Popup(
                popupPositionProvider = placement,
                onDismissRequest = { open = null },
                properties = PopupProperties(focusable = true),
            ) {
                Column(
                    Modifier
                        .padding(12.dp)
                        .floatShadow(20.dp, drop = 6.dp, blur = 16.dp)
                        .background(Tone.Surface, Corners.Card)
                        .border(1.dp, Tone.Line, Corners.Card)
                        .clip(Corners.Card)
                        .heightIn(max = roomy)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                ) {
                    when (card) {
                        SelectionCard.STYLE -> selection.look?.let { SelectionStyle(it, on.restyleSelection) }
                        SelectionCard.COLOUR -> Palette(Defaults.PALETTE) { argb ->
                            open = null
                            on.recolorSelection(argb)
                        }
                        SelectionCard.FILL -> FillCard(selection.look?.style) { argb ->
                            open = null
                            on.restyleSelection(StyleEdit.Background(argb))
                        }
                        SelectionCard.LINK -> LinkCard(selection.link, pages) { link ->
                            open = null
                            on.linkSelection(link)
                        }
                        SelectionCard.TABLE -> selection.table?.let { TableCard(it, on.editTable) }
                        SelectionCard.FONT -> Column(Modifier.width(280.dp)) {
                            FontChoices(selection.words?.font) { id ->
                                open = null
                                on.restyleWords(WordsEdit.Font(id))
                            }
                        }
                        SelectionCard.ARRANGE -> Column(Modifier.width(IntrinsicSize.Max)) {
                            val moves = listOf(
                                Triple(Arrange.TO_FRONT, R.string.arrange_to_front, BanshoIcons.ToFront),
                                Triple(Arrange.FORWARD, R.string.arrange_forward, BanshoIcons.Forward),
                                Triple(Arrange.BACKWARD, R.string.arrange_backward, BanshoIcons.Backward),
                                Triple(Arrange.TO_BACK, R.string.arrange_to_back, BanshoIcons.ToBack),
                            )
                            // Arranging keeps the card open, so a selection can be stepped back or forth more than once.
                            for ((move, label, icon) in moves) {
                                BanshoMenuItem(stringResource(label), icon = icon, onClick = { on.arrangeSelection(move) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The cards that open from the selection bar. */
private enum class SelectionCard { STYLE, COLOUR, FILL, ARRANGE, LINK, TABLE, FONT }

/**
 * Where a card about a selection goes in a window: beside the selection,
 * never over it, so what is being changed stays in view. To its right when
 * the card fits there, else to its left; when neither side has the room, on
 * the roomier side against the window's edge. Level with the selection's top,
 * moved up or down as far as needed to stay in the window.
 */
internal fun besideSelection(window: IntSize, selection: IntRect, card: IntSize, margin: Int, gap: Int): IntOffset {
    val roomRight = window.width - margin - selection.right
    val roomLeft = selection.left - margin
    val x = when {
        roomRight >= card.width + gap -> selection.right + gap
        roomLeft >= card.width + gap -> selection.left - gap - card.width
        roomRight >= roomLeft -> window.width - margin - card.width
        else -> margin
    }
    val y = selection.top.coerceIn(margin, (window.height - margin - card.height).coerceAtLeast(margin))
    return IntOffset(x.coerceAtLeast(0), y)
}

/**
 * The fills a selected shape can take: none, the five washes the shape tool
 * offers, then the whole palette and any colour at all.
 */
@Composable
private fun FillCard(look: VectorStyle?, onFill: (Int) -> Unit) {
    val current = look?.takeIf { it.hasFill }?.fillColor
    Column(Modifier.width(IntrinsicSize.Max).padding(horizontal = 6.dp, vertical = 2.dp)) {
        SectionLabel(stringResource(R.string.selection_fill), Modifier.padding(start = 8.dp, top = 6.dp, bottom = 2.dp))
        // No fill stands on a row of its own, named as Any colour is, so the swatches below keep five columns.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Swatch(
                color = Tone.Surface,
                selected = current == null,
                label = stringResource(R.string.fill_none),
                onClick = { onFill(0) },
                crossed = true,
            )
            Text(stringResource(R.string.fill_none), Modifier.padding(start = 4.dp), style = PanelValue, color = Tone.Body)
        }
        Row {
            Defaults.BACKGROUNDS.drop(1).forEachIndexed { index, argb ->
                Swatch(
                    color = Color(argb),
                    selected = current == argb,
                    label = stringResource(R.string.fill_colour, index + 1),
                    onClick = { onFill(argb) },
                )
            }
        }
        Defaults.PALETTE.chunked(5).forEachIndexed { row, colours ->
            Row {
                colours.forEachIndexed { column, argb ->
                    Swatch(
                        color = Color(argb),
                        selected = current == argb,
                        label = stringResource(R.string.tool_palette_colour, row * 5 + column + 1),
                        onClick = { onFill(argb) },
                    )
                }
            }
        }
        Box(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            AnyColour(
                current = current ?: Defaults.BACKGROUNDS[3],
                offered = current == null || current in Defaults.BACKGROUNDS || current in Defaults.PALETTE,
                onPick = onFill,
                dot = 22.dp,
            )
        }
    }
}

/** A grid of colours to choose from, five to a row, for the menu on the selection bar. */
@Composable
private fun Palette(colors: List<Int>, onChoose: (Int) -> Unit) {
    // As wide as the rows of colours, so the colour picker under them matches.
    Column(Modifier.width(IntrinsicSize.Max).padding(horizontal = 6.dp, vertical = 2.dp)) {
        SectionLabel(
            stringResource(R.string.tool_colour_choose),
            Modifier.padding(start = 8.dp, top = 6.dp, bottom = 2.dp),
        )
        colors.chunked(5).forEachIndexed { row, rowColors ->
            Row {
                rowColors.forEachIndexed { column, argb ->
                    Swatch(
                        color = Color(argb),
                        selected = false,
                        label = stringResource(R.string.tool_colour, row * 5 + column + 1),
                        onClick = { onChoose(argb) },
                    )
                }
            }
        }
        Box(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            AnyColour(current = Defaults.INK_BLUE, offered = true, onPick = onChoose, dot = 22.dp)
        }
    }
}

/** At this width and over there is room for the zoom note beside the tray. */
private val ZOOM_NOTE_BESIDE_TRAY = 960.dp

/** Shown while zoomed. Tapping it returns to the natural page width. */
/** The note at the foot of a locked notebook: why the pen no longer writes, and the way to let it. */
@Composable
private fun LockedNote(onUnlock: () -> Unit) {
    Row(
        Modifier
            .floatShadow(24.dp)
            .background(Tone.Surface, Corners.Pill)
            .border(1.dp, Tone.Line, Corners.Pill)
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(BanshoIcons.Lock, contentDescription = null, tint = Tone.Body, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.editor_locked_note), style = BanshoType.Action, color = Tone.Ink, maxLines = 1)
        Spacer(Modifier.width(6.dp))
        TextAction(stringResource(R.string.editor_unlock_short), onUnlock, color = Tone.Accent)
    }
}

@Composable
private fun ZoomNote(zoomPercent: Int, onReset: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.zoom_reset, zoomPercent)
    Box(
        modifier
            .padding(12.dp)
            .background(Tone.Surface, Corners.Control)
            .clickable(role = Role.Button, onClick = onReset)
            .semantics { contentDescription = description }
            .heightIn(min = 40.dp)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.editor_zoom, zoomPercent), style = BanshoType.Note, color = Tone.Ink)
    }
}

@Composable
private fun FetchingNote(modifier: Modifier = Modifier, words: Int = R.string.insert_fetching) {
    Box(
        modifier
            .padding(12.dp)
            .background(Tone.Ink, Corners.Control)
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(stringResource(words), style = BanshoType.Body, color = Tone.Canvas)
    }
}

@Composable
private fun SaveFailedNotice(modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(12.dp)
            .widthIn(max = 520.dp)
            .background(Tone.Danger, Corners.Control)
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(stringResource(R.string.editor_save_failed), style = BanshoType.Body, color = Tone.Canvas)
    }
}

@Composable
private fun MissingNotebook(onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.editor_missing), style = BanshoType.Title, color = Tone.Ink)
        BanshoButton(stringResource(R.string.editor_back_to_library), onBack, weight = ButtonWeight.PRIMARY)
    }
}

// ---- Export -----------------------------------------------------------------------------

@Composable
private fun ExportDialogs(export: ExportState, on: EditorCallbacks) {
    when (export) {
        ExportState.Idle -> Unit
        is ExportState.Working -> BanshoDialog(
            title = stringResource(R.string.export_title),
            // Writing cannot be interrupted half way, so there is nothing to dismiss to.
            onDismiss = {},
            actions = {},
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    stringResource(R.string.export_working, export.done.coerceAtLeast(1), export.total),
                    style = BanshoType.Body,
                    color = Tone.Body,
                )
                LinearProgressIndicator(
                    progress = { if (export.total == 0) 0f else export.done.toFloat() / export.total },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = Tone.Accent,
                    trackColor = Tone.Canvas,
                    drawStopIndicator = {},
                )
            }
        }
        is ExportState.Ready -> {
            LaunchedEffect(export) {
                on.share(export.share)
                if (!export.reducedQuality) on.dismissExport()
            }
            if (export.reducedQuality) {
                Notice(stringResource(R.string.export_done_title), stringResource(R.string.export_reduced), on.dismissExport)
            }
        }
        ExportState.TooLarge ->
            Notice(stringResource(R.string.export_title), stringResource(R.string.export_too_large), on.dismissExport)
        ExportState.Failed ->
            Notice(stringResource(R.string.export_title), stringResource(R.string.export_failed), on.dismissExport)
    }
}

@Composable
private fun Notice(title: String, body: String, onClose: () -> Unit) {
    BanshoDialog(
        title = title,
        onDismiss = onClose,
        actions = { TextAction(stringResource(R.string.action_close), onClose, color = Tone.Ink) },
    ) {
        Text(body, style = BanshoType.Body, color = Tone.Body)
    }
}

package app.bansho.ui.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bansho.R
import app.bansho.data.NotebookSummary
import app.bansho.data.PdfImporter
import app.bansho.model.Folder
import app.bansho.model.Paper
import app.bansho.settings.Appearance
import app.bansho.settings.LibrarySort
import app.bansho.ui.components.BanshoDialog
import app.bansho.ui.components.BanshoMenu
import app.bansho.ui.components.BanshoMenuItem
import app.bansho.ui.components.FilterChip
import app.bansho.ui.components.IconAction
import app.bansho.ui.components.SectionLabel
import app.bansho.ui.components.Swatch
import app.bansho.ui.components.TextAction
import app.bansho.ui.components.floatShadow
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.CoverColors
import app.bansho.ui.theme.Tone
import java.util.Calendar
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Everything the library screen can ask for. */
class LibraryCallbacks(
    val showSection: (LibrarySection) -> Unit,
    val openFolder: (String?) -> Unit,
    val search: (String) -> Unit,
    val setSort: (LibrarySort) -> Unit,
    val open: (String) -> Unit,
    val createNotebook: (String, Paper, Boolean, Boolean, Int) -> Unit,
    val importPdf: () -> Unit,
    val rename: (String, String) -> Unit,
    val setFavourite: (String, Boolean) -> Unit,
    val setCover: (String, Int) -> Unit,
    val duplicate: (String, String) -> Unit,
    val move: (String, String?) -> Unit,
    val trash: (String) -> Unit,
    val restore: (String) -> Unit,
    val deleteForever: (String) -> Unit,
    val emptyTrash: () -> Unit,
    val createFolder: (String) -> Unit,
    val renameFolder: (String, String) -> Unit,
    val deleteFolder: (String) -> Unit,
    val moveFolder: (String, String?) -> Unit,
    val setFolderColour: (String, Int) -> Unit,
    val setAppearance: (Appearance) -> Unit = {},
    val chooseLinkedFolder: () -> Unit = {},
    val unlinkFolder: () -> Unit = {},
    val dismissImportFailure: () -> Unit,
)

/** Connects the library screen to its view model and to the system file picker. */
@Composable
fun LibraryRoute(viewModel: LibraryViewModel, covers: CoverSource, onOpenNotebook: (String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val fallbackTitle = stringResource(R.string.untitled)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importPdf(uri, fallbackTitle)
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.linkFolder(uri)
    }
    LaunchedEffect(viewModel) { viewModel.openNotebook.collect(onOpenNotebook) }
    BackHandler(enabled = state.searching || state.section != LibrarySection.NOTEBOOKS || state.currentFolder != null) {
        viewModel.goUp()
    }
    val callbacks = remember(viewModel) {
        LibraryCallbacks(
            showSection = viewModel::showSection,
            openFolder = viewModel::openFolder,
            search = viewModel::search,
            setSort = viewModel::setSort,
            open = viewModel::open,
            createNotebook = viewModel::createNotebook,
            importPdf = { picker.launch(arrayOf(PdfImporter.PDF_MIME)) },
            rename = viewModel::rename,
            setFavourite = viewModel::setFavourite,
            setCover = viewModel::setCover,
            duplicate = viewModel::duplicate,
            move = viewModel::move,
            trash = viewModel::trash,
            restore = viewModel::restore,
            deleteForever = viewModel::deleteForever,
            emptyTrash = viewModel::emptyTrash,
            createFolder = viewModel::createFolder,
            renameFolder = viewModel::renameFolder,
            deleteFolder = viewModel::deleteFolder,
            moveFolder = viewModel::moveFolder,
            setFolderColour = viewModel::setFolderColour,
            setAppearance = viewModel::setAppearance,
            chooseLinkedFolder = { folderPicker.launch(null) },
            unlinkFolder = viewModel::unlinkFolder,
            dismissImportFailure = viewModel::dismissImportFailure,
        )
    }
    LibraryScreen(state, covers, callbacks)
}

@Composable
fun LibraryScreen(state: LibraryUiState, covers: CoverSource, on: LibraryCallbacks) {
    var dialog by remember { mutableStateOf<LibraryDialog?>(null) }
    var notice by remember { mutableStateOf<MoveNotice?>(null) }
    val latestOn by rememberUpdatedState(on)
    val latestState by rememberUpdatedState(state)
    val haptics = LocalHapticFeedback.current
    val carriedPicture = rememberGraphicsLayer()
    val drag = remember {
        LibraryDrag(
            onDrop = { what, folderId ->
                when (what) {
                    is Carried.Notebook -> latestOn.move(what.item.notebook.id, folderId)
                    is Carried.Folder -> latestOn.moveFolder(what.item.folder.id, folderId)
                }
                notice = MoveNotice(
                    place = folderId?.let { id -> latestState.allFolders.firstOrNull { it.id == id }?.name },
                    undo = {
                        when (what) {
                            is Carried.Notebook -> latestOn.move(what.item.notebook.id, what.from)
                            is Carried.Folder -> latestOn.moveFolder(what.item.folder.id, what.from)
                        }
                    },
                )
            },
            haptic = { haptics.performHapticFeedback(it) },
        ).also { it.picture = carriedPicture }
    }
    // Cards are carried only where folders are on show: among the notebooks, not in a search.
    val carrying = state.section == LibrarySection.NOTEBOOKS && !state.searching
    val query = rememberTextFieldState(state.query)
    var searchOpen by rememberSaveable { mutableStateOf(state.query.isNotEmpty()) }
    LaunchedEffect(query) { snapshotFlow { query.text.toString() }.collect(on.search) }
    // Leaving search from elsewhere (back, a chip) clears the field and folds it away.
    LaunchedEffect(state.query) {
        if (state.query.isEmpty() && query.text.isNotEmpty()) {
            query.clearText()
            searchOpen = false
        }
    }
    // An open search with nothing typed in it is the first thing the back key puts away.
    BackHandler(enabled = searchOpen && !state.searching) { searchOpen = false }

    val shelf = rememberLazyGridState()
    val shelfArea = remember { arrayOfNulls<Rect>(1) }
    ShelfAutoScroll(drag, shelf, shelfArea)
    Box(Modifier.fillMaxSize().background(Tone.Surface).onGloballyPositioned { drag.screen = it }) {
        // Read where it is drawn, so scrolling moves the light without recomposing the screen.
        HeadLight(
            scrolledBy = {
                if (shelf.firstVisibleItemIndex == 0) shelf.firstVisibleItemScrollOffset.toFloat() else Float.MAX_VALUE
            },
        )
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val compact = maxWidth < 640.dp
            val gutter = if (compact) 16.dp else 24.dp
            Shelf(
                state = state,
                covers = covers,
                grid = shelf,
                gutter = gutter,
                on = on,
                drag = drag.takeIf { carrying },
                modifier = Modifier.onGloballyPositioned { shelfArea[0] = drag.visibleBounds(it) },
            ) { dialog = it }
            SearchPill(
                query = query,
                open = searchOpen,
                openWidth = min(maxWidth - gutter * 2, 380.dp),
                onOpen = { searchOpen = true },
                onClose = {
                    query.clearText()
                    searchOpen = false
                },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = HeadTop, end = gutter),
            )
            if (state.canCreate) {
                CreateButton(on, Modifier.align(Alignment.BottomEnd).padding(end = gutter, bottom = 20.dp)) {
                    dialog = it
                }
            }
            notice?.let { shown ->
                MoveNoticePill(
                    notice = shown,
                    onDone = { if (notice === shown) notice = null },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = gutter, end = gutter + 72.dp, bottom = 24.dp),
                )
            }
        }
        // The card being carried, over everything else on the screen.
        CarriedCardLayer(drag)
        if (state.importing) ImportingNotice()
    }

    LibraryDialogHost(dialog, state, on) { dialog = null }
    state.importFailure?.let { ImportFailureDialog(it, on.dismissImportFailure) }
}

// ---- The light at the head of the library -----------------------------------------------

/** How far down the page the light reaches, measured from the very top of the screen. */
private val HeadLightHeight = 300.dp

private val Sky = Color(0xFF4C8DF6)
private val Shallows = Color(0xFF3FCFC6)
private val PaperDot = Color(0xFF9DB5E6)
private val PaperDotNight = Color(0xFF5E5C57)

/** How many strengths a dot can be drawn at. Each is one stroke of the brush for all its dots. */
private const val DOT_STEPS = 6

/** One pool of light: an ellipse, strongest at its centre and gone at its rim. */
private class Pool(val center: Offset, val radiusX: Float, val radiusY: Float) {
    /** One at the centre, falling to nothing at the rim and beyond. */
    fun at(x: Float, y: Float): Float {
        val dx = (x - center.x) / radiusX
        val dy = (y - center.y) / radiusY
        return (1f - sqrt(dx * dx + dy * dy)).coerceIn(0f, 1f)
    }

    fun brush(color: Color, strength: Float): Brush = Brush.radialGradient(
        0f to color.copy(alpha = strength),
        0.30f to color.copy(alpha = strength * 0.80f),
        0.55f to color.copy(alpha = strength * 0.44f),
        0.78f to color.copy(alpha = strength * 0.14f),
        1f to color.copy(alpha = 0f),
        center = center,
        radius = radiusX,
    )
}

private fun DrawScope.drawPool(pool: Pool, brush: Brush) {
    scale(1f, pool.radiusY / pool.radiusX, pivot = pool.center) {
        drawCircle(brush, pool.radiusX, pool.center)
    }
}

/** Eases from nothing at [from] to one at [to]. */
private fun ease(from: Float, to: Float, value: Float): Float {
    val t = ((value - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * The light at the head of the library: blue falling from the upper edge
 * across a sheet of dotted paper. The dots are white where the light is strong
 * and pale blue where the paper is bare, and both thin out to nothing well
 * before the sheet ends. It belongs to the page, so it slides away with the
 * shelf, at half the shelf's pace.
 */
@Composable
private fun HeadLight(scrolledBy: () -> Float) {
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(HeadLightHeight)
            .graphicsLayer {
                val gone = (scrolledBy() / size.height).coerceIn(0f, 1f)
                translationY = -gone * size.height * 0.5f
                alpha = 1f - gone
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                val sky = Pool(Offset(w * 0.54f, -h * 0.08f), w * 0.46f, h * 0.92f)
                val shallows = Pool(Offset(w * 0.90f, -h * 0.12f), w * 0.34f, h * 0.70f)
                val paper = Pool(Offset(w * 0.62f, -h * 0.05f), w * 0.62f, h * 0.90f)
                // By night the light is lower and the dotted paper dimmer, so the page is not lit like a lamp.
                val night = Tone.isDark
                val skyBrush = sky.brush(Sky, if (night) 0.34f else 0.52f)
                val shallowsBrush = shallows.brush(Shallows, if (night) 0.24f else 0.40f)
                val bareDot = if (night) PaperDotNight else PaperDot
                val litDot = if (night) 0.5f else 0.9f

                val pitch = 13.dp.toPx()
                val dot = 2.4.dp.toPx()
                val columns = ceil(w / pitch).toInt() + 1
                val rows = ceil(h / pitch).toInt()
                val left = (w - (columns - 1) * pitch) / 2f
                val white = List(DOT_STEPS) { ArrayList<Offset>() }
                val pale = List(DOT_STEPS) { ArrayList<Offset>() }
                for (row in 0 until rows) {
                    val y = pitch * 0.5f + row * pitch
                    for (column in 0 until columns) {
                        val x = left + column * pitch
                        val lit = ease(0.04f, 0.42f, maxOf(sky.at(x, y), shallows.at(x, y)))
                        val bare = ease(0f, 0.55f, paper.at(x, y)) * (1f - lit)
                        val whiteStep = (lit * DOT_STEPS).roundToInt()
                        val paleStep = (bare * DOT_STEPS).roundToInt()
                        if (whiteStep > 0) white[whiteStep - 1] += Offset(x, y)
                        if (paleStep > 0) pale[paleStep - 1] += Offset(x, y)
                    }
                }
                onDrawBehind {
                    drawPool(sky, skyBrush)
                    drawPool(shallows, shallowsBrush)
                    for (step in 0 until DOT_STEPS) {
                        val share = (step + 1f) / DOT_STEPS
                        val paleInk = bareDot.copy(alpha = 0.5f * share)
                        val whiteInk = Color.White.copy(alpha = litDot * share)
                        drawPoints(pale[step], PointMode.Points, paleInk, dot, StrokeCap.Round)
                        drawPoints(white[step], PointMode.Points, whiteInk, dot, StrokeCap.Round)
                    }
                }
            },
    )
}

// ---- Header -----------------------------------------------------------------------------

/** The gap above the search pill, and the pill's own height: the head keeps this line clear for it. */
private val HeadTop = 8.dp
private val PillHeight = 48.dp

/**
 * The head of the library, which scrolls away with the shelf: a line left
 * clear for the search pill, a greeting in large type, a line about what is on
 * show, then the chips that choose it (or the way back out of a folder).
 */
@Composable
private fun Header(state: LibraryUiState, on: LibraryCallbacks, drag: LibraryDrag?, show: (LibraryDialog) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(HeadTop + PillHeight + 10.dp))
        Text(
            greeting(),
            style = BanshoType.Display,
            color = Tone.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            subline(state),
            style = BanshoType.Lead,
            color = Tone.Body,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.height(14.dp))
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.path.isEmpty()) {
                SectionChips(state, on, Modifier.weight(1f))
            } else {
                Trail(state.path, on, drag, Modifier.weight(1f))
            }
            if (state.section == LibrarySection.TRASH && state.trashCount > 0) {
                TextAction(
                    stringResource(R.string.library_empty_trash_action),
                    onClick = { show(LibraryDialog.EmptyTrash) },
                    color = Tone.Danger,
                )
            }
            OptionsMenu(state, on, show)
        }
    }
}

/** A greeting for the time of day, looked at again each time the library comes back into view. */
@Composable
private fun greeting(): String {
    var hour by remember { mutableIntStateOf(hourNow()) }
    LifecycleResumeEffect(Unit) {
        hour = hourNow()
        onPauseOrDispose { }
    }
    return stringResource(
        when (hour) {
            in 5..11 -> R.string.library_greeting_morning
            in 12..16 -> R.string.library_greeting_afternoon
            else -> R.string.library_greeting_evening
        },
    )
}

private fun hourNow(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

/**
 * The line under the greeting. At the top of the library it is a word of
 * welcome; anywhere else it is a fact about what is on show. When there is
 * nothing to show it says so, and it is the only place that does.
 */
@Composable
private fun subline(state: LibraryUiState): String {
    val count = state.notebooks.size
    val nothing = !state.loading && count == 0 && state.folders.isEmpty()
    return when {
        state.searching ->
            if (nothing) {
                stringResource(R.string.library_empty_search)
            } else {
                pluralStringResource(R.plurals.library_found_count, count, count)
            }
        state.section == LibrarySection.TRASH ->
            stringResource(if (nothing) R.string.library_empty_trash else R.string.library_trash_note)
        state.section == LibrarySection.FAVOURITES ->
            if (nothing) {
                stringResource(R.string.library_empty_favourites)
            } else {
                pluralStringResource(R.plurals.library_notebook_count, count, count)
            }
        nothing ->
            stringResource(if (state.libraryEmpty) R.string.library_empty_first else R.string.library_empty_folder)
        // A folder says how many notebooks it holds, unless all it holds is other folders.
        state.currentFolder != null && count > 0 ->
            pluralStringResource(R.plurals.library_notebook_count, count, count)
        else -> stringResource(R.string.library_greeting_sub)
    }
}

/**
 * The three views of the library. The one in force is a tinted pill with its
 * name; the others wait as bare icons.
 */
@Composable
private fun SectionChips(state: LibraryUiState, on: LibraryCallbacks, modifier: Modifier = Modifier) {
    Row(
        // Hangs by the chip's own padding so its first word lines up with the greeting.
        modifier.offset(x = (-4).dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val chips = listOf(
            Triple(LibrarySection.NOTEBOOKS, stringResource(R.string.library_tab_notebooks), null),
            Triple(LibrarySection.FAVOURITES, stringResource(R.string.library_tab_favourites), BanshoIcons.Star),
            Triple(LibrarySection.TRASH, stringResource(R.string.library_tab_trash), BanshoIcons.Trash),
        )
        for ((section, label, icon) in chips) {
            FilterChip(
                text = label,
                selected = state.section == section && !state.searching,
                onClick = { on.showSection(section) },
                icon = icon,
                nameOnlyWhenChosen = true,
            )
        }
    }
}

/**
 * The way out of a folder: home, then every folder down to the open one, which
 * is named in blue. Home and the folders above can take a carried card too:
 * each lights up while a card is carried over it.
 */
@Composable
private fun Trail(path: List<Folder>, on: LibraryCallbacks, drag: LibraryDrag?, modifier: Modifier = Modifier) {
    Row(
        // The house hangs in the margin by its own padding, so its drawing keeps the page's left edge.
        modifier.offset(x = (-12).dp).horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crumb(drag, null) {
            IconAction(
                BanshoIcons.Home,
                stringResource(R.string.library_home),
                onClick = { on.openFolder(null) },
                tint = Tone.Body,
            )
        }
        path.forEachIndexed { index, folder ->
            Icon(
                BanshoIcons.ChevronRight,
                contentDescription = null,
                tint = Tone.Quiet,
                modifier = Modifier.size(18.dp),
            )
            if (index == path.lastIndex) {
                Text(
                    folder.name,
                    style = BanshoType.Action,
                    fontWeight = FontWeight.SemiBold,
                    color = Tone.Accent,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 14.dp),
                )
            } else {
                Crumb(drag, folder.id) { TextAction(folder.name, onClick = { on.openFolder(folder.id) }) }
            }
        }
    }
}

/** A place in the trail a carried card can be dropped on. It swells and fills with blue while one is over it. */
@Composable
private fun Crumb(drag: LibraryDrag?, folderId: String?, content: @Composable () -> Unit) {
    if (drag == null) {
        content()
        return
    }
    val key = trailTargetKey(folderId)
    val lit by animateFloatAsState(
        targetValue = if (drag.over == key) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 480f),
        label = "crumb lit",
    )
    Box(
        Modifier
            .dropTarget(drag, key, folderId)
            .graphicsLayer {
                scaleX = 1f + 0.1f * lit
                scaleY = 1f + 0.1f * lit
            }
            .background(Tone.AccentSoft.copy(alpha = lit), Corners.Pill),
    ) { content() }
}

/** Where a dropped card went, and how to put it back where it was. */
private class MoveNotice(val place: String?, val undo: () -> Unit)

/**
 * Says where a dropped card went, with a way to put it back. It rises into
 * place, never hidden on the way, and goes by itself after a few seconds.
 */
@Composable
private fun MoveNoticePill(notice: MoveNotice, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val rise = remember(notice) { Animatable(1f) }
    LaunchedEffect(notice) {
        rise.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 420f))
        delay(NOTICE_MILLIS)
        onDone()
    }
    Row(
        modifier
            .graphicsLayer { translationY = rise.value * 36.dp.toPx() }
            .widthIn(max = 460.dp)
            .floatShadow(26.dp, drop = 6.dp, blur = 16.dp)
            .background(Tone.Surface, Corners.Pill)
            .border(1.dp, Tone.Line, Corners.Pill)
            .heightIn(min = 52.dp)
            .padding(start = 18.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(BanshoIcons.MoveToFolder, contentDescription = null, tint = Tone.Accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(R.string.library_moved_to, notice.place ?: stringResource(R.string.library_home)),
            style = BanshoType.Action,
            color = Tone.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(6.dp))
        TextAction(
            stringResource(R.string.library_moved_undo),
            onClick = {
                notice.undo()
                onDone()
            },
            color = Tone.Accent,
        )
    }
}

private const val NOTICE_MILLIS = 5_000L

/** How the cards left on the shelf close up behind one carried away. */
private val ShelfSettle = spring(dampingRatio = 0.86f, stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold)

/**
 * While a card is carried near the top or the foot of the shelf, the shelf
 * scrolls that way, faster the nearer the edge, so a card can be carried to a
 * folder out of sight. A card picked up near an edge has to be carried a
 * little way first, so the shelf never runs off on its own at the first touch.
 */
@Composable
private fun ShelfAutoScroll(drag: LibraryDrag, shelf: LazyGridState, area: Array<Rect?>) {
    val carrying = drag.phase == CarryPhase.Carrying
    val density = LocalDensity.current
    LaunchedEffect(carrying) {
        if (!carrying) return@LaunchedEffect
        val edge = with(density) { 96.dp.toPx() }
        val fastest = with(density) { 18.dp.toPx() }
        val underway = with(density) { 24.dp.toPx() }
        snapshotFlow {
            val view = area[0]
            val y = drag.finger.y
            when {
                view == null || drag.travelled < underway -> 0f
                y < view.top + edge -> -fastest * ((view.top + edge - y) / edge).coerceIn(0f, 1f)
                y > view.bottom - edge -> fastest * ((y - (view.bottom - edge)) / edge).coerceIn(0f, 1f)
                else -> 0f
            }
        }.collectLatest { speed ->
            // Keeps on at this speed until the finger moves or the shelf can go no further.
            while (speed != 0f) {
                withFrameNanos { }
                val went = shelf.scrollBy(speed)
                drag.refreshOver()
                if (went == 0f) break
            }
        }
    }
}

/**
 * Search, floating at the head of the library: a round button that opens out
 * into a field when it is asked for and folds away again when it is closed.
 */
@Composable
private fun SearchPill(
    query: TextFieldState,
    open: Boolean,
    openWidth: Dp,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val width by animateDpAsState(
        targetValue = if (open) openWidth else PillHeight,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "search width",
    )
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // Opening the pill is asking to type: the cursor goes to the field and the keyboard comes up with it.
    LaunchedEffect(open) {
        if (open) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
    Row(
        modifier
            .floatShadow(PillHeight / 2)
            .size(width, PillHeight)
            .background(Tone.Surface, Corners.Pill)
            .border(1.dp, Tone.Line, Corners.Pill)
            .clip(Corners.Pill),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!open) {
            IconAction(BanshoIcons.Search, stringResource(R.string.library_search_open), onClick = onOpen)
        } else {
            // Stands exactly where the button's own glass stood, so nothing jumps as the pill opens.
            Icon(
                BanshoIcons.Search,
                contentDescription = null,
                tint = Tone.Quiet,
                modifier = Modifier.padding(start = 12.dp).size(24.dp),
            )
            BasicTextField(
                state = query,
                modifier = Modifier.weight(1f).padding(start = 10.dp).focusRequester(focus),
                textStyle = BanshoType.Body.copy(color = Tone.Ink),
                cursorBrush = SolidColor(Tone.Accent),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { focusManager.clearFocus() },
                decorator = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.text.isEmpty()) {
                            Text(
                                stringResource(R.string.library_search_hint),
                                style = BanshoType.Body,
                                color = Tone.Quiet,
                                maxLines = 1,
                            )
                        }
                        field()
                    }
                },
            )
            IconAction(
                BanshoIcons.Close,
                stringResource(R.string.library_search_close),
                onClick = onClose,
                tint = Tone.Quiet,
            )
        }
    }
}

@Composable
private fun OptionsMenu(state: LibraryUiState, on: LibraryCallbacks, show: (LibraryDialog) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(BanshoIcons.More, stringResource(R.string.library_options), onClick = { open = true })
        BanshoMenu(open, onDismiss = { open = false }) {
            if (state.canCreate) {
                BanshoMenuItem(stringResource(R.string.library_new_folder), icon = BanshoIcons.FolderAdd, onClick = {
                    open = false
                    show(LibraryDialog.NewFolder)
                })
            }
            SectionLabel(
                stringResource(R.string.library_sort),
                Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp),
            )
            val sorts = listOf(
                Triple(LibrarySort.RECENT, R.string.library_sort_recent, BanshoIcons.Clock),
                Triple(LibrarySort.NAME, R.string.library_sort_name, BanshoIcons.SortName),
                Triple(LibrarySort.CREATED, R.string.library_sort_created, BanshoIcons.Calendar),
            )
            for ((sort, label, icon) in sorts) {
                BanshoMenuItem(
                    stringResource(label),
                    icon = icon,
                    onClick = {
                        open = false
                        on.setSort(sort)
                    },
                    checked = state.prefs.sort == sort,
                )
            }
            SectionLabel(
                stringResource(R.string.appearance_title),
                Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp),
            )
            val looks = listOf(
                Triple(Appearance.SYSTEM, R.string.appearance_system, BanshoIcons.ThemeSystem),
                Triple(Appearance.LIGHT, R.string.appearance_light, BanshoIcons.ThemeLight),
                Triple(Appearance.DARK, R.string.appearance_dark, BanshoIcons.ThemeDark),
            )
            for ((look, label, icon) in looks) {
                BanshoMenuItem(
                    stringResource(label),
                    icon = icon,
                    checked = state.appearance == look,
                    onClick = {
                        open = false
                        on.setAppearance(look)
                    },
                )
            }
            Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Tone.Line))
            BanshoMenuItem(stringResource(R.string.linked_folder_menu), icon = BanshoIcons.FolderLink, onClick = {
                open = false
                show(LibraryDialog.LinkedFolder)
            })
            BanshoMenuItem(stringResource(R.string.library_licences), icon = BanshoIcons.Licence, onClick = {
                open = false
                show(LibraryDialog.Licences)
            })
        }
    }
}

// ---- The shelf --------------------------------------------------------------------------

@Composable
private fun Shelf(
    state: LibraryUiState,
    covers: CoverSource,
    grid: LazyGridState,
    gutter: Dp,
    on: LibraryCallbacks,
    drag: LibraryDrag?,
    modifier: Modifier = Modifier,
    show: (LibraryDialog) -> Unit,
) {
    val inTrash = state.section == LibrarySection.TRASH
    val folders by rememberUpdatedState(state.allFolders)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(CardMetrics.MinWidth),
        modifier = modifier.fillMaxSize(),
        state = grid,
        // The foot is kept clear so the last row can be scrolled out from under the create button.
        contentPadding = PaddingValues(start = gutter, end = gutter, bottom = 104.dp),
        horizontalArrangement = Arrangement.spacedBy(CardMetrics.Gap),
        verticalArrangement = Arrangement.spacedBy(CardMetrics.Gap),
    ) {
        item(key = "head", span = { GridItemSpan(maxLineSpan) }, contentType = "head") {
            Header(state, on, drag, show)
        }
        items(state.folders, key = { "f-${it.folder.id}" }, contentType = { "folder" }) { item ->
            val carried = Carried.Folder(item)
            Box(Modifier.animateItem(fadeInSpec = null, placementSpec = ShelfSettle, fadeOutSpec = tween(170))) {
                FolderCard(
                    item = item,
                    onOpen = { on.openFolder(item.folder.id) },
                    carry = drag?.let { CardCarry(it, carried.key, { carried }, { foldersClosedTo(carried, folders) }) },
                ) { dismiss ->
                    FolderMenu(item.folder, dismiss, on, show)
                }
            }
        }
        items(state.notebooks, key = { "n-${it.notebook.id}" }, contentType = { "notebook" }) { item ->
            val carried = Carried.Notebook(item)
            Box(Modifier.animateItem(fadeInSpec = null, placementSpec = ShelfSettle, fadeOutSpec = tween(170))) {
                NotebookCard(
                    item = item,
                    covers = covers,
                    inTrash = inTrash,
                    onOpen = { if (inTrash) on.restore(item.notebook.id) else on.open(item.notebook.id) },
                    carry = drag?.let { CardCarry(it, carried.key, { carried }, { emptySet() }) },
                ) { dismiss ->
                    if (inTrash) TrashedMenu(item, dismiss, on, show) else NotebookMenu(item, dismiss, on, show)
                }
            }
        }
        if (!state.loading && state.notebooks.isEmpty() && state.folders.isEmpty() && state.canCreate) {
            // An empty library, or an empty folder, shows where its first notebooks will stand.
            item(key = "start-notebook") {
                StartCard(BanshoIcons.Plus, stringResource(R.string.library_new_notebook)) {
                    show(LibraryDialog.NewNotebook)
                }
            }
            item(key = "start-pdf") {
                StartCard(BanshoIcons.Import, stringResource(R.string.library_import_pdf), on.importPdf)
            }
        }
    }
}

/** The round button at the foot of the library that starts something new. */
@Composable
private fun CreateButton(on: LibraryCallbacks, modifier: Modifier, show: (LibraryDialog) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.library_create)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(modifier) {
        Box(
            Modifier
                // The one shadow in the library with colour in it: the button's own blue, cast straight down.
                .floatShadow(28.dp, drop = 6.dp, blur = 14.dp, color = Tone.Accent.copy(alpha = 0.36f))
                .size(56.dp)
                .background(if (pressed) Tone.AccentPressed else Tone.Accent, CircleShape)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = label,
                ) { open = true }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(BanshoIcons.Plus, contentDescription = null, tint = Tone.OnAccent, modifier = Modifier.size(26.dp))
        }
        BanshoMenu(open, onDismiss = { open = false }) {
            BanshoMenuItem(stringResource(R.string.library_new_notebook), icon = BanshoIcons.Notebook, onClick = {
                open = false
                show(LibraryDialog.NewNotebook)
            })
            BanshoMenuItem(stringResource(R.string.library_import_pdf), icon = BanshoIcons.Import, onClick = {
                open = false
                on.importPdf()
            })
            BanshoMenuItem(stringResource(R.string.library_new_folder), icon = BanshoIcons.FolderAdd, onClick = {
                open = false
                show(LibraryDialog.NewFolder)
            })
        }
    }
}

// ---- Menus ------------------------------------------------------------------------------

@Composable
private fun NotebookMenu(
    item: NotebookSummary,
    dismiss: () -> Unit,
    on: LibraryCallbacks,
    show: (LibraryDialog) -> Unit,
) {
    val notebook = item.notebook
    val copyTitle = stringResource(R.string.notebook_copy_title, notebook.title)
    BanshoMenuItem(stringResource(R.string.notebook_rename), icon = BanshoIcons.Edit, onClick = {
        dismiss()
        show(LibraryDialog.Rename(item))
    })
    BanshoMenuItem(
        stringResource(
            if (notebook.favorite) R.string.notebook_favourite_remove else R.string.notebook_favourite_add,
        ),
        // The star as the notebook has it now: an outline to make it a favourite, filled to take that away.
        icon = if (notebook.favorite) BanshoIcons.StarFilled else BanshoIcons.Star,
        onClick = {
            dismiss()
            on.setFavourite(notebook.id, !notebook.favorite)
        },
    )
    BanshoMenuItem(stringResource(R.string.notebook_duplicate), icon = BanshoIcons.Copy, onClick = {
        dismiss()
        on.duplicate(notebook.id, copyTitle)
    })
    BanshoMenuItem(stringResource(R.string.notebook_move), icon = BanshoIcons.MoveToFolder, onClick = {
        dismiss()
        show(LibraryDialog.Move(item))
    })
    SectionLabel(
        stringResource(R.string.notebook_cover_colour),
        Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp),
    )
    Row(Modifier.padding(horizontal = 4.dp)) {
        CoverColors.forEachIndexed { index, color ->
            Swatch(
                color = color,
                selected = index == notebook.cover.mod(CoverColors.size),
                label = stringResource(R.string.cover_colour_label, index + 1),
                onClick = { on.setCover(notebook.id, index) },
                diameter = 20.dp,
            )
        }
    }
    BanshoMenuItem(stringResource(R.string.notebook_trash), icon = BanshoIcons.Trash, danger = true, onClick = {
        dismiss()
        on.trash(notebook.id)
    })
}

@Composable
private fun TrashedMenu(
    item: NotebookSummary,
    dismiss: () -> Unit,
    on: LibraryCallbacks,
    show: (LibraryDialog) -> Unit,
) {
    BanshoMenuItem(stringResource(R.string.notebook_restore), icon = BanshoIcons.Restore, onClick = {
        dismiss()
        on.restore(item.notebook.id)
    })
    BanshoMenuItem(
        stringResource(R.string.notebook_delete_forever),
        icon = BanshoIcons.DeleteForever,
        danger = true,
        onClick = {
            dismiss()
            show(LibraryDialog.DeleteForever(item))
        },
    )
}

/** A folder's menu: its name, where it lives, its colour, and the way to be rid of it. */
@Composable
private fun FolderMenu(folder: Folder, dismiss: () -> Unit, on: LibraryCallbacks, show: (LibraryDialog) -> Unit) {
    BanshoMenuItem(stringResource(R.string.folder_rename), icon = BanshoIcons.Edit, onClick = {
        dismiss()
        show(LibraryDialog.RenameFolder(folder))
    })
    BanshoMenuItem(stringResource(R.string.folder_move), icon = BanshoIcons.MoveToFolder, onClick = {
        dismiss()
        show(LibraryDialog.MoveFolder(folder))
    })
    SectionLabel(
        stringResource(R.string.folder_colour),
        Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp),
    )
    val current = folderTintIndex(folder)
    Row(Modifier.padding(horizontal = 4.dp)) {
        FolderColourOrder.forEachIndexed { place, index ->
            Swatch(
                color = FolderTints[index].card,
                selected = index == current,
                label = stringResource(R.string.folder_colour_label, place + 1),
                onClick = { on.setFolderColour(folder.id, index) },
                diameter = 20.dp,
            )
        }
    }
    BanshoMenuItem(stringResource(R.string.folder_delete), icon = BanshoIcons.Trash, danger = true, onClick = {
        dismiss()
        show(LibraryDialog.DeleteFolder(folder))
    })
}

// ---- Import feedback --------------------------------------------------------------------

/** Shown while a PDF is copied in. It blocks touches so a second import cannot start. */
@Composable
private fun ImportingNotice() {
    Box(
        Modifier
            .fillMaxSize()
            .background(Tone.Scrim)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 360.dp)
                .background(Tone.Surface, Corners.Sheet)
                .padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.library_importing), style = BanshoType.Title, color = Tone.Ink)
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(4.dp),
                color = Tone.Accent,
                trackColor = Tone.Field,
            )
        }
    }
}

@Composable
private fun ImportFailureDialog(reason: PdfImporter.Failure, onDismiss: () -> Unit) {
    BanshoDialog(
        title = stringResource(R.string.import_failed_title),
        onDismiss = onDismiss,
        actions = { TextAction(stringResource(R.string.action_close), onDismiss, color = Tone.Ink) },
    ) {
        Text(
            stringResource(
                when (reason) {
                    PdfImporter.Failure.TOO_LARGE -> R.string.import_too_large
                    PdfImporter.Failure.PROTECTED -> R.string.import_protected
                    PdfImporter.Failure.NOT_A_PDF -> R.string.import_not_pdf
                    PdfImporter.Failure.EMPTY -> R.string.import_empty
                    PdfImporter.Failure.TOO_MANY_PAGES -> R.string.import_too_many_pages
                    PdfImporter.Failure.UNREADABLE -> R.string.import_unreadable
                },
            ),
            style = BanshoType.Body,
            color = Tone.Body,
        )
    }
}

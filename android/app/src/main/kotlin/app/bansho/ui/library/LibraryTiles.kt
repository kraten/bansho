package app.bansho.ui.library

import android.content.Context
import android.graphics.Bitmap
import android.text.format.DateUtils
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bansho.R
import app.bansho.data.NotebookSummary
import app.bansho.model.Folder
import app.bansho.model.PaperTone
import app.bansho.ui.components.BanshoMenu
import app.bansho.ui.components.IconAction
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.CoverColors
import app.bansho.ui.theme.Tone
import java.time.Instant
import java.time.ZoneId

/** Supplies cover pictures. An interface so tests and previews can stand in for the real renderer. */
interface CoverSource {
    fun cached(notebookId: String, contentAt: Long): Bitmap?

    suspend fun load(notebookId: String, contentAt: Long): Bitmap?

    /**
     * Rises when a cover is to be loaded again although the notebook has not
     * changed: a picture or PDF it was made without has arrived. Compose
     * follows it.
     */
    fun version(notebookId: String): Int = 0
}

/**
 * Every card has the same parts at the same heights, whatever it holds, so the
 * grid never goes ragged: a line saying when, two lines kept for the name, then
 * a picture of fixed proportions.
 */
internal object CardMetrics {
    /** Narrow enough for two cards on a phone, wide enough that a date and a time fit on one line. */
    val MinWidth = 172.dp

    /** The space between cards, across and down. */
    val Gap = 20.dp

    /** Width over height of the picture under the name. */
    const val PICTURE_ASPECT = 1.62f
}

// A long word in a name is broken with a hyphen where the language allows, not cut wherever the line ends.
private val CardName = TextStyle(
    fontSize = 16.sp,
    lineHeight = 21.sp,
    fontWeight = FontWeight.Medium,
    hyphens = Hyphens.Auto,
    lineBreak = LineBreak.Heading,
)
private val CardFact = TextStyle(fontSize = 13.sp, lineHeight = 17.sp)
private val CardInset = 14.dp

/** The air above the line saying when, between it and the name, and between the name and the picture. */
private val FactTop = 12.dp
private val NameTop = 3.dp
private val PictureTop = 4.dp

/** The menu button beside the name. The name's row is never shorter than this. */
private val MenuSize = 48.dp

/**
 * The height of everything in a card above its picture. It follows the
 * reader's text size, so nothing is ever cut to fit a fixed box.
 */
@Composable
private fun cardHeadHeight(): Dp = with(LocalDensity.current) {
    val name = (CardName.lineHeight * 2).toDp()
    FactTop + CardFact.lineHeight.toDp() + NameTop + maxOf(name, MenuSize) + PictureTop
}

/**
 * How a card can be carried: the library's shared carrying state, the card's
 * key on the shelf, and, asked for at the moment it is picked up, what it is
 * and the folders it could not go into.
 */
internal class CardCarry(
    val drag: LibraryDrag,
    val key: String,
    val what: () -> Carried,
    val inside: () -> Set<String>,
)

/**
 * The frame shared by notebook and folder cards: a line saying when, the name
 * with the card's menu beside its first line, and a picture below.
 *
 * With [carry], the card can be held and carried into a folder. While it is
 * carried it draws itself into the carried picture, and on the shelf leaves
 * only a dashed outline of where it stood. Held and let go without moving,
 * it opens its menu.
 *
 * @param ring a ring drawn round the card in place of its edge, or null.
 */
@Composable
private fun CardFrame(
    description: String,
    onClick: () -> Unit,
    fill: Color,
    edge: Color,
    name: String,
    nameColor: Color,
    menuLabel: String,
    menuTint: Color,
    modifier: Modifier = Modifier,
    state: String? = null,
    carry: CardCarry? = null,
    ring: Color? = null,
    fact: @Composable RowScope.() -> Unit,
    menu: @Composable (dismiss: () -> Unit) -> Unit,
    picture: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    var menuOpen by remember { mutableStateOf(false) }
    // Where the card is laid out, kept for the carrying gesture, which needs it at the moment it starts.
    val laidOut = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val pinnable = LocalPinnableContainer.current
    val latest by rememberUpdatedState(carry)
    val drag = carry?.drag
    val key = carry?.key
    Column(
        modifier
            .onGloballyPositioned { coordinates ->
                laidOut[0] = coordinates
                // Its place on the shelf, for a carried card to fly back to.
                if (drag != null && drag.carried?.key == key) drag.home = drag.wholeBounds(coordinates)
            }
            .drawWithContent {
                val picture = drag?.picture
                if (drag != null && picture != null && drag.carried?.key == key) {
                    picture.record { this@drawWithContent.drawContent() }
                    drawLeftPlace()
                } else {
                    drawContent()
                }
            }
            .fillMaxWidth()
            .background(fill, Corners.Card)
            .border(
                width = if (focused || ring != null) 2.dp else 1.dp,
                color = when {
                    ring != null -> ring
                    focused || pressed -> Tone.Accent
                    else -> edge
                },
                shape = Corners.Card,
            )
            .clip(Corners.Card)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            // Inside the click, so that it hears the finger first and can take it from the click once it carries.
            .then(
                if (drag != null && key != null) {
                    Modifier.pointerInput(drag, key) {
                        carryGesture(
                            drag = drag,
                            what = { latest!!.what() },
                            inside = { latest!!.inside() },
                            coordinates = { laidOut[0]?.takeIf { it.isAttached } },
                            pinnable = pinnable,
                            onHeldStill = { menuOpen = true },
                        )
                    }
                } else {
                    Modifier
                },
            )
            .semantics {
                contentDescription = description
                if (state != null) stateDescription = state
            },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = CardInset, end = CardInset, top = FactTop),
            verticalAlignment = Alignment.CenterVertically,
            content = fact,
        )
        Row(Modifier.fillMaxWidth().padding(start = CardInset, top = NameTop)) {
            Text(
                name,
                style = CardName,
                color = nameColor,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // Raised so the three dots sit level with the first line of the name, not between its two.
            Box(Modifier.offset(y = (-13).dp)) {
                IconAction(BanshoIcons.More, menuLabel, onClick = { menuOpen = true }, tint = menuTint)
                BanshoMenu(menuOpen, onDismiss = { menuOpen = false }) { menu { menuOpen = false } }
            }
        }
        Spacer(Modifier.height(PictureTop))
        Box(Modifier.fillMaxWidth().aspectRatio(CardMetrics.PICTURE_ASPECT)) { picture() }
    }
}

/**
 * A place on an empty shelf where the first notebook will stand: the outline
 * of a card, drawn in dashes, that starts one when it is touched. It is
 * exactly the size of the cards that will follow it.
 */
@Composable
internal fun StartCard(icon: ImageVector, label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .background(if (pressed) Tone.Field else Color.Transparent, Corners.Card)
            .drawBehind {
                val stroke = (if (focused) 2.dp else 1.5.dp).toPx()
                val dash = 7.dp.toPx()
                drawRoundRect(
                    color = if (focused || pressed) Tone.Accent else StartEdge,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(16.dp.toPx() - stroke / 2f),
                    style = Stroke(
                        width = stroke,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
                    ),
                )
            }
            .clip(Corners.Card)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
    ) {
        // Holds the tile to the height of a real card at any width and any text size.
        Column {
            Spacer(Modifier.height(cardHeadHeight()))
            Spacer(Modifier.fillMaxWidth().aspectRatio(CardMetrics.PICTURE_ASPECT))
        }
        Column(
            Modifier.matchParentSize().padding(horizontal = CardInset),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, contentDescription = null, tint = Tone.Accent, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(10.dp))
            Text(
                label,
                style = CardName,
                color = Tone.Ink,
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A dashed outline has less ink in it than a solid one, so it is drawn a step stronger than a hairline. */
private val StartEdge: Color get() = Tone.Dashes

/** The place a carried card stood in: its outline in dashes, as an empty place on the shelf is drawn. */
private fun DrawScope.drawLeftPlace() {
    val stroke = 1.5.dp.toPx()
    val dash = 7.dp.toPx()
    drawRoundRect(
        color = StartEdge,
        topLeft = Offset(stroke / 2f, stroke / 2f),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(16.dp.toPx() - stroke / 2f),
        style = Stroke(width = stroke, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))),
    )
}

/** A notebook: when it was last written in, its name, and the top of its first page. */
@Composable
internal fun NotebookCard(
    item: NotebookSummary,
    covers: CoverSource,
    inTrash: Boolean,
    onOpen: () -> Unit,
    carry: CardCarry? = null,
    menu: @Composable (dismiss: () -> Unit) -> Unit,
) {
    val notebook = item.notebook
    val favourite = notebook.favorite && !inTrash
    val mark = CoverColors[notebook.cover.mod(CoverColors.size)]
    val pages = pluralStringResource(R.plurals.library_page_count, item.pageCount, item.pageCount)
    val favouriteMark = stringResource(R.string.library_favourite_mark)
    CardFrame(
        description = notebook.title,
        // How long it runs is not drawn on the card; a screen reader still says it.
        state = if (favourite) "$pages, $favouriteMark" else pages,
        onClick = onOpen,
        fill = Tone.Surface,
        edge = Tone.Line,
        name = notebook.title,
        nameColor = Tone.Ink,
        menuLabel = stringResource(R.string.notebook_menu, notebook.title),
        menuTint = Tone.Quiet,
        carry = carry,
        fact = {
            Text(
                text = writtenAt(if (inTrash) notebook.trashedAt ?: item.contentAt else item.contentAt),
                style = CardFact,
                color = Tone.Quiet,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(7.dp))
            // One mark in the notebook's own colour trails the date: a dot, or a star once it is a favourite.
            if (favourite) {
                Icon(BanshoIcons.StarFilled, contentDescription = null, tint = mark, modifier = Modifier.size(13.dp))
            } else {
                Box(Modifier.size(7.dp).background(mark, CircleShape))
            }
        },
        menu = menu,
        picture = { NotebookPicture(item, covers) },
    )
}

/** The top of the notebook's first page, on its own paper, under a hairline. */
@Composable
private fun NotebookPicture(item: NotebookSummary, covers: CoverSource) {
    val notebook = item.notebook
    val picture by produceState(
        initialValue = covers.cached(notebook.id, item.contentAt),
        notebook.id,
        item.contentAt,
        covers.version(notebook.id),
    ) {
        value = covers.load(notebook.id, item.contentAt) ?: value
    }
    Box(Modifier.fillMaxSize().background(Color(notebook.paper.tone.argb))) {
        picture?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Tone.Line))
    }
}

/**
 * A folder: a card in a colour of its own, with a file folder standing in its
 * foot and what it holds written on the folder's front: so many notebooks, so
 * many folders, or that it is empty.
 */
@Composable
internal fun FolderCard(
    item: FolderItem,
    onOpen: () -> Unit,
    carry: CardCarry? = null,
    menu: @Composable (dismiss: () -> Unit) -> Unit,
) {
    val tint = item.folder.tint()
    val drag = carry?.drag
    val targetKey = folderTargetKey(item.folder.id)
    val awaited = drag != null && drag.over == targetKey
    // Something carried over it: the folder leans in and opens its mouth.
    val open by animateFloatAsState(
        targetValue = if (awaited) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f),
        label = "folder open",
    )
    // Something landed in it: it gulps.
    val gulp = remember { Animatable(1f) }
    val landed = drag?.landings?.get(targetKey) ?: 0
    LaunchedEffect(landed) {
        if (landed == 0) return@LaunchedEffect
        gulp.snapTo(1f)
        gulp.animateTo(1.07f, tween(110, easing = FastOutSlowInEasing))
        gulp.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 520f))
    }
    CardFrame(
        description = item.folder.name,
        onClick = onOpen,
        fill = tint.card,
        edge = tint.card,
        name = item.folder.name,
        nameColor = tint.ink,
        menuLabel = stringResource(R.string.folder_menu, item.folder.name),
        menuTint = tint.ink,
        modifier = Modifier
            .then(if (drag != null) Modifier.dropTarget(drag, targetKey, item.folder.id) else Modifier)
            .graphicsLayer {
                val grown = (1f + 0.045f * open) * gulp.value
                scaleX = grown
                scaleY = grown
            },
        carry = carry,
        ring = if (awaited) tint.ink.copy(alpha = 0.55f) else null,
        fact = {
            Text(
                writtenAt(item.changedAt),
                style = CardFact,
                // Thinned only a little: on the deepest of the folder colours it must still read with ease.
                color = tint.ink.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        menu = menu,
        picture = {
            val holds = item.notebookCount > 0 || item.folderCount > 0
            Canvas(Modifier.fillMaxSize()) { folderArt(tint, holds || open > 0.01f, open) }
            Column(Modifier.align(Alignment.BottomStart).padding(start = CardInset, end = CardInset, bottom = 12.dp)) {
                val lines = buildList {
                    if (item.notebookCount > 0) {
                        add(pluralStringResource(R.plurals.library_notebook_count, item.notebookCount, item.notebookCount))
                    }
                    if (item.folderCount > 0) {
                        add(pluralStringResource(R.plurals.library_folder_count, item.folderCount, item.folderCount))
                    }
                    if (isEmpty()) add(stringResource(R.string.folder_empty))
                }
                for (line in lines) {
                    Text(line, style = CardFact, color = tint.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
    )
}

/**
 * A folder's colours: the card, the board at the folder's back, its front from
 * top to foot, and an ink of the same hue dark enough to read on all of them.
 */
internal class FolderTint(
    val card: Color,
    val back: Color,
    val front: Color,
    val frontFoot: Color,
    val ink: Color,
)

/**
 * The folder colours. A folder stores its colour as a place in this list, so a
 * colour is never moved or taken out, only added at the end.
 */
internal val FolderTints = listOf(
    // Sky, leaf, amber, coral, lagoon: the five a folder nobody has painted can get.
    FolderTint(Color(0xFF7AAEFF), Color(0xFF5F96F2), Color(0xFFA9CAFF), Color(0xFF9BC0FF), Color(0xFF0A2A66)),
    FolderTint(Color(0xFF7FD28B), Color(0xFF62BD70), Color(0xFFA8E5B0), Color(0xFF9ADDA3), Color(0xFF0D3A18)),
    FolderTint(Color(0xFFFFC35F), Color(0xFFF3AB3C), Color(0xFFFFD98F), Color(0xFFFFD07C), Color(0xFF472C00)),
    FolderTint(Color(0xFFFF9E8C), Color(0xFFF28571), Color(0xFFFFBDB0), Color(0xFFFFB1A2), Color(0xFF5A1507)),
    FolderTint(Color(0xFF61D0C3), Color(0xFF45BBAD), Color(0xFF92E2D8), Color(0xFF83DBD0), Color(0xFF053F39)),
    // Rose, plum and graphite, for painting by hand.
    FolderTint(Color(0xFFF59AC0), Color(0xFFE77FAC), Color(0xFFFAC1DA), Color(0xFFF7B3D0), Color(0xFF5C0F33)),
    FolderTint(Color(0xFFB9A3F2), Color(0xFFA088E8), Color(0xFFD5C8F8), Color(0xFFCBBDF6), Color(0xFF2D1763)),
    FolderTint(Color(0xFFB6BCC6), Color(0xFF9CA3AF), Color(0xFFD4D8DE), Color(0xFFC8CDD5), Color(0xFF1E232B)),
)

/** How many of the colours a folder nobody has painted can get: the five there were before painting. */
private const val UNPAINTED_TINTS = 5

/** The place in [FolderTints] of the colour a folder is drawn in. */
internal fun folderTintIndex(folder: Folder): Int =
    if (folder.colour in FolderTints.indices) folder.colour else folder.id.hashCode().mod(UNPAINTED_TINTS)

internal fun Folder.tint(): FolderTint = FolderTints[folderTintIndex(this)]

/** The order the folder colours are offered in: once round the colour wheel, then grey. */
internal val FolderColourOrder = listOf(3, 2, 1, 4, 0, 6, 5, 7)

/**
 * A file folder seen from the front, standing in the foot of its card: the
 * back board with its tab, sheets showing over it when the folder holds
 * something, and the front board, whose upper edge catches a little light.
 *
 * @param open how far the folder opens its mouth, 0 to 1, for something
 *   carried over it: the front board drops and the sheets rise.
 */
private fun DrawScope.folderArt(tint: FolderTint, holdsSomething: Boolean, open: Float = 0f) {
    val w = size.width
    val h = size.height
    val round = 12.dp.toPx()
    val tabTop = 2.dp.toPx()
    val tabWidth = w * 0.38f
    val slope = 22.dp.toPx()
    // The upper edge of the back board, right of the tab, and of the front board below it.
    val shoulder = tabTop + 15.dp.toPx()
    val lip = shoulder + 13.dp.toPx() + 9.dp.toPx() * open
    val rise = 7.dp.toPx() * open

    val back = Path().apply {
        moveTo(0f, h)
        lineTo(0f, tabTop + round)
        quadraticTo(0f, tabTop, round, tabTop)
        lineTo(tabWidth, tabTop)
        cubicTo(tabWidth + slope * 0.5f, tabTop, tabWidth + slope * 0.5f, shoulder, tabWidth + slope, shoulder)
        lineTo(w - round, shoulder)
        quadraticTo(w, shoulder, w, shoulder + round)
        lineTo(w, h)
        close()
    }
    drawPath(back, tint.back)

    if (holdsSomething) {
        // Two sheets standing in the folder, the one behind a little askew. Both run on down behind the front.
        val left = tabWidth + slope + 2.dp.toPx()
        val sheet = Size(w - 10.dp.toPx() - left, lip - shoulder + 16.dp.toPx())
        val corner = CornerRadius(5.dp.toPx())
        rotate(-3f - 4f * open, pivot = Offset(w - 10.dp.toPx(), lip)) {
            drawRoundRect(
                Color.White.copy(alpha = 0.62f),
                topLeft = Offset(left, shoulder - 11.dp.toPx() - rise),
                size = sheet,
                cornerRadius = corner,
            )
        }
        drawRoundRect(
            Color.White,
            topLeft = Offset(left, shoulder - 7.dp.toPx() - rise * 0.6f),
            size = sheet,
            cornerRadius = corner,
        )
    }

    val front = Path().apply {
        moveTo(0f, h)
        lineTo(0f, lip + round)
        quadraticTo(0f, lip, round, lip)
        lineTo(w - round, lip)
        quadraticTo(w, lip, w, lip + round)
        lineTo(w, h)
        close()
    }
    drawPath(front, Brush.verticalGradient(listOf(tint.front, tint.frontFoot), startY = lip, endY = h))
    // Where the front board's upper edge catches the light.
    val glint = lip + 1.dp.toPx()
    drawLine(
        Color.White.copy(alpha = 0.5f),
        Offset(round, glint),
        Offset(w - round, glint),
        strokeWidth = 1.5.dp.toPx(),
        cap = StrokeCap.Round,
    )
}

/** When something was last written in, looked at again each minute. */
@Composable
private fun writtenAt(time: Long): String {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    return remember(time, now / 60_000) { describeTime(context, time, now) }
}

/**
 * A moment the way a person would say it: "Today, 5:57 am", "Yesterday, 9:02
 * pm", then the day and month with the time, and in any other year the date
 * alone. The words and their order come from the system, so they follow the
 * reader's language and clock.
 */
internal fun describeTime(context: Context, time: Long, now: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val date = when {
        day == today || day == today.minusDays(1) ->
            DateUtils.getRelativeTimeSpanString(time, now, DateUtils.DAY_IN_MILLIS).toString()
        day.year == today.year -> DateUtils.formatDateTime(
            context,
            time,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR,
        )
        else -> return DateUtils.formatDateTime(
            context,
            time,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR,
        )
    }
    val clock = DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_TIME)
    return context.getString(R.string.library_day_and_time, date, clock)
}

/** Human names for the paper tones, shared by the dialogs. */
@Composable
internal fun PaperTone.label(): String = stringResource(
    when (this) {
        PaperTone.WHITE -> R.string.tone_white
        PaperTone.IVORY -> R.string.tone_ivory
        PaperTone.MIST -> R.string.tone_mist
        PaperTone.NIGHT -> R.string.tone_night
    },
)

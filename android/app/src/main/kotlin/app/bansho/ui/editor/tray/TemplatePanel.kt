package app.bansho.ui.editor.tray

import android.graphics.RectF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.bansho.R
import app.bansho.editor.Defaults
import app.bansho.model.LineType
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.stickers.Sticker
import app.bansho.stickers.StickerArt
import app.bansho.stickers.StickerPack
import app.bansho.stickers.StickerSource
import app.bansho.ui.components.BanshoField
import app.bansho.ui.components.ChoiceRow
import app.bansho.ui.components.Swatch
import app.bansho.ui.components.floatShadow
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.library.label
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.Tone
import kotlin.math.max

/*
 * The two cards that open over the last tools in the tray: stickers and
 * arrows, and the page's paper. They are the app's own cards, the same white
 * sheet with the same head, tiles and colours as a tool's settings card, so
 * that everything that opens over the tray reads as one family.
 */

private val StickerCardWidth = 396.dp
private val StickerCardHeight = 548.dp
private val PaperCardWidth = 372.dp

/** Room around a card for its shadow, which a popup would otherwise crop. */
private val CardShadowRoom = 22.dp

private val TileShape = RoundedCornerShape(14.dp)

internal val CardTitle = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
internal val CardLabel = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
internal val CardNote = TextStyle(fontSize = 13.sp, lineHeight = 17.sp)
private val TileName = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)

/** The colour the arrows are drawn in as they come: a quiet grey. */
private val ArrowsAsDrawn = Color(0xFFBFC0BF)

/** Colours an arrow can be drawn in, the pen's black first. Zero stands for "as drawn". */
private val ArrowColours = listOf(
    Defaults.INK_BLACK,
    Defaults.INK_RED,
    Defaults.INK_ORANGE,
    Defaults.INK_YELLOW,
    Defaults.INK_GREEN,
    Defaults.INK_BLUE,
    Defaults.INK_PURPLE,
    Defaults.INK_MAGENTA,
    0,
)

/**
 * What the sticker and arrow cards remember between openings: the pack last
 * looked at, and the colour arrows are drawn in. Arrows start out in the
 * ballpoint's deep blue, by the owner's choice: quieter than red, clearer
 * than black beside writing. The pale grey they were drawn in is hard to see
 * on a white page, and is still there to choose.
 */
@Stable
internal class StickerPanelState(group: String = "", pack: String = "", arrowTint: Int = Defaults.INK_BLUE) {
    var group by mutableStateOf(group)
    var pack by mutableStateOf(pack)
    var arrowTint by mutableIntStateOf(arrowTint)

    companion object {
        /** The names the two groups go by when one is remembered or asked for. */
        const val STICKERS = "stickers"
        const val ARROWS = "arrows"

        val Saver: Saver<StickerPanelState, Any> = listSaver(
            save = { listOf(it.group, it.pack, it.arrowTint) },
            restore = { StickerPanelState(it[0] as String, it[1] as String, it[2] as Int) },
        )
    }
}

/**
 * The white card the pickers are made of, standing over the tool that opened
 * it, or hanging under it when it was opened from the bar at the top. It
 * shuts when something outside it is touched.
 *
 * @param height the card's height, or null to let it be as tall as what it holds.
 * @param hanging whether the card hangs under what opened it, instead of standing over it.
 */
@Composable
internal fun PickerCard(
    width: Dp,
    height: Dp?,
    onDismiss: () -> Unit,
    hanging: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    // A card opened from the tray is drawn at the app's own size, not the tray's larger one.
    val density = LocalTrayOuterDensity.current ?: LocalDensity.current
    CompositionLocalProvider(LocalDensity provides density) { PickerCardBody(width, height, onDismiss, hanging, content) }
}

@Composable
private fun PickerCardBody(
    width: Dp,
    height: Dp?,
    onDismiss: () -> Unit,
    hanging: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val position = remember(density, hanging) {
        with(density) {
            if (hanging) {
                BelowAnchor(gap = 10.dp.roundToPx(), room = CardShadowRoom.roundToPx())
            } else {
                AboveToolAnchor(gap = 20.dp.roundToPx(), room = CardShadowRoom.roundToPx())
            }
        }
    }
    val fitted = with(density) { min(width, window.width.toDp() - CardShadowRoom * 2) }
    val rise = rememberCardRise()
    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Box(Modifier.padding(CardShadowRoom)) {
            Column(
                Modifier
                    .width(fitted)
                    .then(if (height != null) Modifier.height(height) else Modifier)
                    .risingCard(rise, hanging)
                    .floatShadow(28.dp, drop = 8.dp, blur = 18.dp)
                    .background(Tone.Surface, Corners.Sheet)
                    .border(1.dp, Tone.Line, Corners.Sheet)
                    .clip(Corners.Sheet)
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp),
                content = content,
            )
        }
    }
}

/** A small round button at one end of a card's head. */
@Composable
internal fun HeadButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(32.dp)
            .background(Tone.Field, CircleShape)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Tone.Body, modifier = Modifier.size(16.dp))
    }
}

/**
 * The card of the sticker, or of the arrow: each has its own. Its head holds
 * its name, with a way to search the stickers on one side and the way out on
 * the other. Under it comes what belongs to the group: the sticker packs, each
 * a tile with one of its stickers, or the colour arrows are drawn in and the
 * lines to draw. Then the stickers themselves, large, with nothing round
 * them. Touching one puts it on the page and shuts the card.
 *
 * @param group [StickerPanelState.STICKERS] or [StickerPanelState.ARROWS]: which card this is.
 * @param onSticker called with the sticker chosen and the colour to draw it
 *   in: zero for a picture, or for an arrow left as drawn.
 */
@Composable
internal fun StickerPanel(
    stickers: StickerSource,
    state: StickerPanelState,
    group: String,
    onSticker: (String, Int) -> Unit,
    onDismiss: () -> Unit,
    arrowType: LineType? = null,
    onLine: (LineType) -> Unit = {},
) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    // The bars above and the tray below are left clear, as far as the screen allows.
    val height = with(density) { min(StickerCardHeight, max(300f, window.height.toDp().value - 176f).dp) }

    val packs = stickers.packs
    val pictures = remember(packs) { packs.filter { !it.tintable } }
    val arrows = remember(packs) { packs.filter { it.tintable } }
    val onArrows = group == StickerPanelState.ARROWS && arrows.isNotEmpty()
    val pack = pictures.firstOrNull { it.id == state.pack } ?: pictures.firstOrNull()
    var searching by remember { mutableStateOf(false) }
    val query = rememberTextFieldState()
    val sought = if (searching) query.text.toString().trim() else ""
    // An arrow takes the colour chosen for arrows; a picture is always as it was drawn.
    fun tintOf(owner: StickerPack): Int = if (owner.tintable) state.arrowTint else 0

    PickerCard(StickerCardWidth, height, onDismiss) {
        Box(Modifier.fillMaxWidth().height(52.dp)) {
            if (searching) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    BanshoField(
                        state = query,
                        placeholder = stringResource(R.string.templates_search),
                        modifier = Modifier.weight(1f).focusRequester(focus),
                        shape = Corners.Pill,
                        leading = {
                            Icon(
                                BanshoIcons.Search,
                                contentDescription = null,
                                tint = Tone.Quiet,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    )
                    Spacer(Modifier.width(10.dp))
                    HeadButton(BanshoIcons.Close, stringResource(R.string.templates_search_close)) {
                        query.clearText()
                        searching = false
                    }
                }
            } else {
                // Search looks through the stickers; the arrows are few enough to see at once.
                if (!onArrows) {
                    HeadButton(
                        BanshoIcons.Search,
                        stringResource(R.string.templates_search),
                        Modifier.align(Alignment.CenterStart),
                    ) { searching = true }
                }
                Text(
                    stringResource(if (onArrows) R.string.templates_arrows else R.string.templates_stickers),
                    style = CardTitle,
                    color = Tone.Ink,
                    modifier = Modifier.align(Alignment.Center),
                )
                HeadButton(
                    BanshoIcons.Close,
                    stringResource(R.string.panel_close),
                    Modifier.align(Alignment.CenterEnd),
                    onDismiss,
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        when {
            // A search looks through everything at once, so the choices of one group step aside.
            sought.isNotEmpty() || searching -> Unit
            onArrows -> {
                Text(stringResource(R.string.panel_colour), style = CardLabel, color = Tone.Body)
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    ArrowColours.forEachIndexed { index, argb ->
                        Swatch(
                            color = if (argb == 0) ArrowsAsDrawn else Color(argb),
                            selected = argb == state.arrowTint,
                            label = if (argb == 0) {
                                stringResource(R.string.templates_arrow_as_drawn)
                            } else {
                                stringResource(R.string.templates_arrow_colour, index + 1)
                            },
                            onClick = { state.arrowTint = argb },
                            diameter = 22.dp,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            else -> {
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (entry in pictures) {
                        PackTile(entry, chosen = entry == pack, stickers, Modifier.weight(1f)) { state.pack = entry.id }
                    }
                }
                if (pack != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(pack.name, style = CardLabel, color = Tone.Ink, modifier = Modifier.weight(1f))
                        Text(
                            pluralStringResource(R.plurals.templates_sticker_count, pack.stickers.size, pack.stickers.size),
                            style = CardNote,
                            color = Tone.Quiet,
                        )
                    }
                }
            }
        }

        val columns = if (sought.isEmpty() && onArrows) 5 else 4
        // A list of its own for each thing shown, so a pack or a group always opens at its top.
        val grid = remember(onArrows, pack?.id, searching) { LazyGridState() }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = grid,
            modifier = Modifier.fillMaxSize().fadedWhereItGoesOn(grid, 28.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when {
                searching -> {
                    val found = if (sought.isEmpty()) {
                        emptyList()
                    } else {
                        packs.flatMap { owner ->
                            // The name of a pack finds everything in it.
                            val all = owner.name.contains(sought, ignoreCase = true)
                            owner.stickers
                                .filter { all || it.name.contains(sought, ignoreCase = true) }
                                .map { it to owner }
                        }
                    }
                    if (found.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                stringResource(
                                    if (sought.isEmpty()) R.string.templates_search_hint else R.string.templates_none_found,
                                ),
                                style = CardNote,
                                color = Tone.Quiet,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                            )
                        }
                    }
                    itemsIndexed(found, key = { _, (sticker, _) -> sticker.key }) { index, (sticker, owner) ->
                        val tint = tintOf(owner)
                        StickerTile(sticker, tint, stickers, owner.inset(), turnAt(index)) { onSticker(sticker.key, tint) }
                    }
                }
                onArrows -> {
                    // Lines first: arrows to draw, which stretch and bend and keep their heads the same size.
                    item(span = { GridItemSpan(maxLineSpan) }, key = "lines") {
                        Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.templates_lines), style = CardLabel, color = Tone.Ink)
                            Tiles(
                                options = LineType.entries,
                                picked = arrowType,
                                label = { it?.label().orEmpty() },
                                glyph = { type, color -> if (type != null) arrowTypeGlyph(type, color) },
                                tileWidth = 64.dp,
                            ) { type -> if (type != null) onLine(type) }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "arrow stickers") {
                        Text(stringResource(R.string.templates_arrow_stickers), style = CardLabel, color = Tone.Ink)
                    }
                    val tint = state.arrowTint
                    for (owner in arrows) {
                        itemsIndexed(owner.stickers, key = { _, it -> it.key }) { index, sticker ->
                            StickerTile(sticker, tint, stickers, owner.inset(), turnAt(index)) { onSticker(sticker.key, tint) }
                        }
                    }
                }
                else -> {
                    val owner = pack ?: return@LazyVerticalGrid
                    itemsIndexed(owner.stickers, key = { _, it -> it.key }) { index, sticker ->
                        StickerTile(sticker, 0, stickers, owner.inset(), turnAt(index)) { onSticker(sticker.key, 0) }
                    }
                }
            }
        }
    }
}

/**
 * A sticker pack to choose: a tile with the pack's cover sticker on it,
 * outlined like the tiles of a tool's settings. The one on show is tinted and
 * ringed in blue.
 */
@Composable
private fun PackTile(
    pack: StickerPack,
    chosen: Boolean,
    stickers: StickerSource,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val name = stringResource(R.string.templates_pack, pack.name)
    Box(
        modifier
            .height(64.dp)
            .background(if (chosen) Tone.AccentSoft else Tone.Surface, Corners.Control)
            .border(if (chosen) 2.dp else 1.dp, if (chosen) Tone.Accent else Tone.Line, Corners.Control)
            .clip(Corners.Control)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics {
                contentDescription = name
                selected = chosen
            },
        contentAlignment = Alignment.Center,
    ) {
        pack.cover?.let { cover -> StickerPicture(cover.key, 0, stickers, Modifier.size(50.dp)) }
    }
}

/** A sticker's drawing, fitted whole into whatever room it is given. Nothing is drawn until it has been read. */
@Composable
private fun StickerPicture(key: String, tint: Int, stickers: StickerSource, modifier: Modifier = Modifier) {
    val art by produceState<StickerArt?>(initialValue = stickers.cached(key, tint), key, tint) {
        value = stickers.load(key, tint)
    }
    Canvas(modifier) {
        val drawing = art ?: return@Canvas
        val scale = kotlin.math.min(size.width / drawing.width, size.height / drawing.height)
        val drawnWidth = drawing.width * scale
        val drawnHeight = drawing.height * scale
        val left = (size.width - drawnWidth) / 2f
        val top = (size.height - drawnHeight) / 2f
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawPicture(drawing.picture, RectF(left, top, left + drawnWidth, top + drawnHeight))
        }
    }
}

/**
 * A sticker to choose: its drawing, large, with nothing round it until a pen
 * is pointed at it or a finger is on it, when it sits on a patch of tone and
 * turns a little, as a sticker does when it starts to come off its sheet.
 *
 * @param turn how far it turns when pointed at, in degrees; neighbours turn opposite ways.
 */
@Composable
private fun StickerTile(
    sticker: Sticker,
    tint: Int,
    stickers: StickerSource,
    inset: Dp,
    turn: Float,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val tilt by animateFloatAsState(
        targetValue = if (hovered || pressed) turn else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 520f),
        label = "sticker tilt",
    )
    Box(
        Modifier
            .aspectRatio(1f)
            .background(
                when {
                    pressed -> Tone.Pressed
                    hovered -> Tone.Field
                    else -> Color.Transparent
                },
                TileShape,
            )
            .clip(TileShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = sticker.name },
    ) {
        StickerPicture(
            sticker.key,
            tint,
            stickers,
            Modifier.fillMaxSize().padding(inset).graphicsLayer { rotationZ = tilt },
        )
    }
}

/** How far the sticker at [index] turns when pointed at. */
private fun turnAt(index: Int): Float = if (index % 2 == 0) -STICKER_TURN else STICKER_TURN

private const val STICKER_TURN = 7f

/**
 * The room left round a sticker's drawing in its tile. A picture brings its
 * own margin; an arrow is drawn to the edge of its box and needs room made.
 */
private fun StickerPack.inset(): Dp = if (tintable) 10.dp else 2.dp

/**
 * Lets a scrolling list dissolve at an edge where it goes on, instead of
 * being cut straight across by the card. Where it ends, it ends crisp.
 */
private fun Modifier.fadedWhereItGoesOn(state: LazyGridState, edge: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val band = edge.toPx().coerceAtMost(size.height / 2f)
        if (state.canScrollBackward) {
            drawRect(
                brush = Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = band),
                size = Size(size.width, band),
                blendMode = BlendMode.DstIn,
            )
        }
        if (state.canScrollForward) {
            val top = size.height - band
            drawRect(
                brush = Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = top, endY = size.height),
                topLeft = Offset(0f, top),
                size = Size(size.width, band),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/**
 * How far a card opening over the tray has come into place: 0 as it opens,
 * 1 when it stands where it belongs.
 */
@Composable
internal fun rememberCardRise(): Animatable<Float, AnimationVector1D> {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(rise) { rise.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 520f)) }
    return rise
}

/**
 * Stands a card part of the way into place: a little low and a little small,
 * as if grown out of the tool under it, or, for a card [hanging] from the bar
 * at the top, a little high, as if let down from it. Only where it stands
 * changes. It is never faded, so it can be read from its first frame.
 */
internal fun Modifier.risingCard(
    rise: Animatable<Float, AnimationVector1D>,
    hanging: Boolean = false,
): Modifier = graphicsLayer {
    val left = 1f - rise.value
    translationY = left * 18.dp.toPx() * (if (hanging) -1f else 1f)
    val scale = 1f - left * 0.05f
    scaleX = scale
    scaleY = scale
    transformOrigin = TransformOrigin(0.5f, if (hanging) 0f else 1f)
}

/**
 * The paper card: the colour of the page in view, then its ruling, each a
 * tile to choose. It hangs from the paper button in the bar at the top. It is
 * only as tall as what it holds, and stays open while papers are tried, so
 * one can be laid over another.
 */
@Composable
internal fun PaperPanel(paper: Paper, onPaper: (Paper) -> Unit, onDismiss: () -> Unit) {
    PickerCard(PaperCardWidth, height = null, onDismiss = onDismiss, hanging = true) {
        Box(Modifier.fillMaxWidth().height(44.dp)) {
            Text(
                stringResource(R.string.tray_paper),
                style = CardTitle,
                color = Tone.Ink,
                modifier = Modifier.align(Alignment.Center),
            )
            HeadButton(
                BanshoIcons.Close,
                stringResource(R.string.panel_close),
                Modifier.align(Alignment.CenterEnd),
                onDismiss,
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.panel_colour), style = CardLabel, color = Tone.Body, modifier = Modifier.weight(1f))
            Row(Modifier.selectableGroup()) {
                for (tone in PaperTone.entries) {
                    Swatch(
                        color = Color(tone.argb),
                        selected = tone == paper.tone,
                        label = tone.label(),
                        onClick = { onPaper(paper.copy(tone = tone)) },
                        diameter = 24.dp,
                    )
                }
            }
        }
        Text(
            stringResource(R.string.paper_ruling),
            style = CardLabel,
            color = Tone.Body,
            modifier = Modifier.padding(top = 10.dp, bottom = 10.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(bottom = 18.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (template in PaperTemplate.entries) {
                RulingTile(template, paper.tone, chosen = template == paper.template, Modifier.weight(1f)) {
                    onPaper(paper.copy(template = template))
                }
            }
        }
    }
}

/** A ruling to choose: a small sheet in the page's own colour, ruled that way, with its name under it. */
@Composable
private fun RulingTile(
    template: PaperTemplate,
    tone: PaperTone,
    chosen: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val name = template.label()
    Column(
        modifier
            .background(if (chosen) Tone.AccentSoft else Tone.Surface, Corners.Control)
            .border(if (chosen) 2.dp else 1.dp, if (chosen) Tone.Accent else Tone.Line, Corners.Control)
            .clip(Corners.Control)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics {
                contentDescription = name
                selected = chosen
            }
            .padding(top = 10.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(
            Modifier
                .size(width = 36.dp, height = 46.dp)
                .background(Color(tone.argb), RoundedCornerShape(4.dp))
                .border(1.dp, Tone.Line, RoundedCornerShape(4.dp)),
        ) {
            drawPattern(template, Rect(Offset.Zero, Size(size.width, size.height)), Color(tone.rulingArgb), Color(tone.accentRulingArgb))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            name,
            style = TileName,
            color = if (chosen) Tone.AccentPressed else Tone.Body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Hangs a card under the button that opened it, centred on the button as far as the screen allows. */
private class BelowAnchor(private val gap: Int, private val room: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val card = popupContentSize.width - room * 2
        val middle = anchorBounds.left + anchorBounds.width / 2
        val edge = room / 2
        val left = (middle - card / 2).coerceIn(edge, max(edge, windowSize.width - card - edge))
        return IntOffset(left - room, anchorBounds.bottom + gap - room)
    }
}

/** Stands a card above the tool that opened it, centred on the tool as far as the screen allows. */
private class AboveToolAnchor(private val gap: Int, private val room: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val card = popupContentSize.width - room * 2
        val middle = anchorBounds.left + anchorBounds.width / 2
        val edge = room / 2
        val left = (middle - card / 2).coerceIn(edge, max(edge, windowSize.width - card - edge))
        val top = anchorBounds.top - gap - popupContentSize.height + room
        return IntOffset(left - room, max(-room, top))
    }
}

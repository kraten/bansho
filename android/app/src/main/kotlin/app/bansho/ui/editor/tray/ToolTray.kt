/*
 * The layout, measurements, colours and behaviour of this tray follow the
 * edgeless toolbar of AFFiNE (https://github.com/toeverything/AFFiNE),
 * Copyright (c) 2022-present TOEVERYTHING PTE. LTD. and its affiliates, used
 * under the MIT licence. See THIRD_PARTY_NOTICES.md.
 */
package app.bansho.ui.editor.tray

import android.graphics.BlurMaskFilter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.core.graphics.withSave
import app.bansho.R
import app.bansho.editor.Defaults
import app.bansho.editor.EraserMode
import app.bansho.editor.InkPreset
import app.bansho.editor.Tool
import app.bansho.editor.ToolState
import app.bansho.model.LineType
import app.bansho.model.Paper
import app.bansho.model.ShapeKind
import app.bansho.stickers.StickerSource
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.theme.Tone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlinx.coroutines.launch

/** The tray's own colours, light. */
internal object TrayColors {
    private val dark: Boolean get() = Tone.isDark

    val Panel: Color get() = if (dark) Color(0xFF282725) else Color(0xFFFBFBFC)
    val Border: Color get() = if (dark) Color(0xFF3B3A37) else Color(0xFFE3E2E4)
    val Icon: Color get() = if (dark) Color(0xFFABA7A0) else Color(0xFF77757D)
    val IconDisabled: Color get() = if (dark) Color(0xFF5E5C58) else Color(0xFFB3B3B3)
    val IconPrimary: Color get() = if (dark) Color(0xFFF1EFEA) else Color(0xFF141414)
    val Primary: Color get() = if (dark) Color(0xFF5DB2F5) else Color(0xFF1E96EB)
    val Hover: Color get() = if (dark) Color(0x17FFFFFF) else Color(0x0A000000)
    val Text: Color get() = if (dark) Color(0xFFF1EFEA) else Color(0xFF121212)

    /** Quiet text, clear enough to read as a sentence at this size. */
    val TextQuiet: Color get() = if (dark) Color(0xFFB0ACA5) else Color(0xFF5F5E66)
    val InsideBorder: Color get() = if (dark) Color(0xFF3B3A37) else Color(0xFFE6E6E6)
    val DotEdge: Color get() = if (dark) Color(0x40FFFFFF) else Color(0x1A000000)
    val Shadow: Color get() = if (dark) Color(0x80000000) else Color(0x24000000)
}

private val TrayHeight = 64.dp
private val TrayMargin = 16.dp
private val TrayShape = RoundedCornerShape(16.dp)
private val MenuHeight = 40.dp
private val MenuInset = 20.dp
internal val SeniorWidth = 96.dp

/**
 * The slots of the text key and the picture print. Each is set so the gaps
 * between drawings along the tray stay even: about ten points.
 */
private val TextSlotWidth = 52.dp
private val PictureSlotWidth = 61.dp
private val TrayEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

/** How far up from the bottom of the canvas the tray reaches when its menu is shut. */
internal val TrayReach = TrayHeight + TrayMargin

/** How far up it reaches with a menu open above it. */
internal val TrayReachWithMenu = TrayReach + MenuHeight

private enum class TrayMenu { NONE, TOOL, STICKERS, PAPER, INSERT }

/**
 * The tool tray: a strip floating at the foot of the page that holds every
 * tool, with the options of the one in hand sliding out from behind it.
 *
 * To the left of the rule sit the small tools: the lasso, undo and redo. To
 * its right the tools stand in the tray with only their working ends showing,
 * and the one in hand stands a little taller. Tapping the tool in hand opens
 * or shuts its menu; tapping another picks it up and shows what it offers.
 * The last two are not tools to hold. The sticker and the arrow open a panel
 * of stickers and arrows to put on the page; the cards at the far end open
 * the papers for the page itself.
 */
@Composable
internal fun ToolTray(
    tools: ToolState,
    canUndo: Boolean,
    canRedo: Boolean,
    paper: Paper?,
    stickers: StickerSource,
    setTools: ((ToolState) -> ToolState) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onPaper: (Paper) -> Unit,
    onSticker: (String, Int) -> Unit,
    onClearPage: () -> Unit,
    modifier: Modifier = Modifier,
    onPicture: () -> Unit = {},
    onWeb: (url: String, preview: Boolean) -> Unit = { _, _ -> },
    onTable: (rows: Int, columns: Int) -> Unit = { _, _ -> },
) {
    var open by rememberSaveable { mutableStateOf(TrayMenu.NONE) }
    // What the sticker panel was last showing, so that it opens where it was left.
    val panel = rememberSaveable(saver = StickerPanelState.Saver) { StickerPanelState() }
    val pick: (Tool) -> Unit = { tool ->
        if (tools.tool != tool) {
            setTools { it.copy(tool = tool) }
            open = TrayMenu.TOOL
        } else {
            open = if (open == TrayMenu.TOOL) TrayMenu.NONE else TrayMenu.TOOL
        }
    }
    // What slides out from behind the tray: the options of the tool in hand, or nothing at all.
    val shown: Tool? = if (open == TrayMenu.TOOL) tools.tool else null
    val overshoot = with(LocalDensity.current) { 10.dp.roundToPx() }

    Layout(
        modifier = modifier.padding(start = TrayMargin, end = TrayMargin, bottom = TrayMargin),
        content = {
            // The menu lives in a window just above the tray, so that it is
            // seen to rise from behind the tray's upper edge.
            Box(
                Modifier.clipToBounds().padding(horizontal = MenuInset),
                contentAlignment = Alignment.BottomStart,
            ) {
                AnimatedContent(
                    targetState = shown,
                    transitionSpec = {
                        val rise = slideInVertically(tween(230, easing = TrayEase)) { it + overshoot }
                        val sink = slideOutVertically(tween(230, easing = TrayEase)) { it + overshoot }
                        (rise togetherWith sink).using(SizeTransform(clip = false) { _, _ -> snap() })
                    },
                    contentAlignment = Alignment.BottomStart,
                    label = "tray menu",
                ) { target ->
                    if (target != null) {
                        SlideMenu(
                            trailing = if (target == Tool.LASSO) {
                                null
                            } else {
                                { SettingsButton(target, tools, setTools, onClearPage) }
                            },
                        ) { ToolMenu(target, tools, setTools) }
                    } else {
                        Box(Modifier)
                    }
                }
            }
            TrayBody(
                tools = tools,
                canUndo = canUndo,
                canRedo = canRedo,
                pick = pick,
                pickShape = { shape ->
                    if (shape == null || (tools.tool == Tool.SHAPE && tools.shapeKind == shape)) {
                        // The slot itself, or the shape already in use: as for any other tool.
                        pick(Tool.SHAPE)
                    } else {
                        // A shape picked straight from the tray is ready to draw with. Picking the tool
                        // up shows its options, as for any tool; changing shape leaves them as they are.
                        if (tools.tool != Tool.SHAPE) open = TrayMenu.TOOL
                        setTools { it.copy(tool = Tool.SHAPE, shapeKind = shape) }
                    }
                },
                onUndo = onUndo,
                onRedo = onRedo,
            ) {
                StickersTool(
                    shown = when {
                        open != TrayMenu.STICKERS -> -1
                        panel.group == StickerPanelState.ARROWS -> StickerStand.ARROW
                        else -> StickerStand.FACE
                    },
                    // While arrows are being drawn, the arrow stands raised, as a tool in hand does.
                    holding = if (tools.tool == Tool.ARROW) StickerStand.ARROW else -1,
                    arrowTint = panel.arrowTint,
                    stickers = stickers,
                    onOpen = { which ->
                        // The sticker and the arrow each open their own part; the room round them, the last one seen.
                        when (which) {
                            StickerStand.FACE -> panel.group = StickerPanelState.STICKERS
                            StickerStand.ARROW -> panel.group = StickerPanelState.ARROWS
                        }
                        open = TrayMenu.STICKERS
                    },
                ) {
                    StickerPanel(
                        stickers = stickers,
                        state = panel,
                        onSticker = { key, tint ->
                            // The sticker lands selected on the page; the panel steps out of its way.
                            open = TrayMenu.NONE
                            onSticker(key, tint)
                        },
                        arrowType = if (tools.tool == Tool.ARROW) tools.arrowType else null,
                        onLine = { type ->
                            // A line to draw: the arrow tool is picked up, in the colour chosen for arrows.
                            val tint = panel.arrowTint
                            setTools { state ->
                                val preset = state.arrow
                                val coloured = when {
                                    tint == 0 -> preset
                                    tint in preset.colors -> preset.copy(colorIndex = preset.colors.indexOf(tint))
                                    else -> preset.withColorAt(preset.colorIndex, tint)
                                }
                                state.copy(tool = Tool.ARROW, arrowType = type, arrow = coloured)
                            }
                            open = TrayMenu.TOOL
                        },
                        onDismiss = { open = TrayMenu.NONE },
                    )
                }
                // A picture is not held but brought in: the print opens the system's picker.
                SlotTool(
                    label = stringResource(R.string.tray_picture),
                    picked = false,
                    role = Role.Button,
                    onClick = {
                        open = TrayMenu.NONE
                        onPicture()
                    },
                    width = PictureSlotWidth,
                ) { lift -> PictureArt(lift, Modifier.fillMaxSize()) }
                // Links, videos and tables: a web card leaning the other way from the print.
                Box(Modifier.fillMaxHeight()) {
                    SlotTool(
                        label = stringResource(R.string.tray_insert),
                        picked = open == TrayMenu.INSERT,
                        role = Role.Button,
                        onClick = { open = if (open == TrayMenu.INSERT) TrayMenu.NONE else TrayMenu.INSERT },
                        width = PictureSlotWidth,
                    ) { lift -> EmbedArt(lift, Modifier.fillMaxSize()) }
                    if (open == TrayMenu.INSERT) {
                        InsertPanel(
                            onWeb = { url, preview ->
                                open = TrayMenu.NONE
                                onWeb(url, preview)
                            },
                            onTable = { rows, columns ->
                                open = TrayMenu.NONE
                                onTable(rows, columns)
                            },
                            onDismiss = { open = TrayMenu.NONE },
                        )
                    }
                }
                if (paper != null) {
                    Box(Modifier.fillMaxHeight()) {
                        SlotTool(
                            label = stringResource(R.string.tray_paper),
                            picked = open == TrayMenu.PAPER,
                            role = Role.Button,
                            onClick = { open = if (open == TrayMenu.PAPER) TrayMenu.NONE else TrayMenu.PAPER },
                        ) { lift -> PaperCardsArt(lift, Modifier.fillMaxSize()) }
                        // The panel is a child of the tool it belongs to, so it opens standing over that tool.
                        if (open == TrayMenu.PAPER) PaperPanel(paper, onPaper) { open = TrayMenu.NONE }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val tray = measurables[1].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val windowHeight = (MenuHeight + 1.dp).roundToPx()
        val window = measurables[0].measure(Constraints.fixed(tray.width, windowHeight))
        layout(tray.width, windowHeight + tray.height) {
            window.place(0, 0)
            tray.place(0, windowHeight)
        }
    }
}

// ---- The tray itself ------------------------------------------------------------------

@Composable
private fun TrayBody(
    tools: ToolState,
    canUndo: Boolean,
    canRedo: Boolean,
    pick: (Tool) -> Unit,
    pickShape: (ShapeKind?) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    panelTools: @Composable () -> Unit,
) {
    val label = stringResource(R.string.tools_label)
    Row(
        Modifier
            .castTrayShadow(16.dp)
            .clip(TrayShape)
            .background(TrayColors.Panel)
            .drawWithContent {
                drawContent()
                // The edge is drawn last so the tools standing in the tray are cut cleanly by it.
                val line = 1.dp.toPx()
                drawRoundRect(
                    color = TrayColors.Border,
                    topLeft = Offset(line / 2f, line / 2f),
                    size = Size(size.width - line, size.height - line),
                    cornerRadius = CornerRadius(16.dp.toPx() - line / 2f),
                    style = Stroke(line),
                )
            }
            // A touch on the tray is never a stroke on the page beneath it.
            .pointerInput(Unit) { detectTapGestures { } }
            .height(TrayHeight)
            // Only ever scrolls where the screen is narrower than the tray.
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            QuickTool(
                icon = TrayIcons.Lasso,
                label = stringResource(R.string.tool_lasso),
                onClick = { pick(Tool.LASSO) },
                picked = tools.tool == Tool.LASSO,
                role = Role.RadioButton,
            )
            QuickTool(TrayIcons.Undo, stringResource(R.string.editor_undo), onUndo, enabled = canUndo)
            QuickTool(TrayIcons.Redo, stringResource(R.string.editor_redo), onRedo, enabled = canRedo)
        }
        Box(Modifier.padding(horizontal = 8.dp).width(8.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(TrayColors.Border))
        }
        Row(Modifier.fillMaxHeight().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (tool in listOf(Tool.PEN, Tool.BALLPOINT, Tool.HIGHLIGHTER)) {
                val ink = Color(tools.preset(tool)?.color ?: Defaults.INK_BLACK)
                StandingTool(tool.label(), tools.tool == tool, { pick(tool) }, width = 36.dp) {
                    when (tool) {
                        Tool.PEN -> PencilArt(ink)
                        Tool.BALLPOINT -> BallpointArt(ink)
                        else -> HighlighterArt(ink)
                    }
                }
            }
            StandingTool(Tool.ERASER.label(), tools.tool == Tool.ERASER, { pick(Tool.ERASER) }, width = 49.dp) {
                EraserArt()
            }
        }
        ShapesTool(picked = tools.tool == Tool.SHAPE, kind = tools.shapeKind, onPick = pickShape)
        StandingTool(Tool.TEXT.label(), tools.tool == Tool.TEXT, { pick(Tool.TEXT) }, width = TextSlotWidth) {
            // Set a little left of the middle: the slot keeps the gap to the sticker beyond it.
            TextKeyArt(Color(tools.text.color), Modifier.offset(x = (-7).dp))
        }
        // The tools that open a panel instead of being picked up: stickers, then paper.
        panelTools()
    }
}

/** One of the small tools left of the rule: a bare icon that turns blue while it is in hand. */
@Composable
private fun QuickTool(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    picked: Boolean = false,
    role: Role = Role.Button,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val tint by animateColorAsState(
        targetValue = when {
            !enabled -> TrayColors.IconDisabled
            picked -> TrayColors.Primary
            hovered -> TrayColors.IconPrimary
            else -> TrayColors.Icon
        },
        animationSpec = tween(150),
        label = "quick tool tint",
    )
    val patch by animateColorAsState(
        targetValue = if (enabled && (pressed || hovered)) TrayColors.Hover else Color.Transparent,
        animationSpec = tween(150),
        label = "quick tool patch",
    )
    Box(
        Modifier
            .size(36.dp)
            .background(patch, RoundedCornerShape(4.dp))
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = role,
                onClickLabel = label,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
                if (role == Role.RadioButton) selected = picked
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
    }
}

/**
 * A pen or the eraser, standing in the tray with its lower end below the edge.
 * At rest it sits eight units down. It stands up when a pen hovers over it or
 * a finger presses it, and stays standing while it is the tool in hand.
 */
@Composable
private fun StandingTool(
    label: String,
    picked: Boolean,
    onClick: () -> Unit,
    width: Dp,
    art: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val sunk by animateDpAsState(
        targetValue = if (picked || pressed || hovered) 0.dp else 8.dp,
        animationSpec = tween(300, easing = EaseInOut),
        label = "tool stand",
    )
    val patch by animateColorAsState(
        targetValue = if (picked) TrayColors.Hover else Color.Transparent,
        animationSpec = tween(200),
        label = "tool patch",
    )
    Box(
        Modifier
            .width(width)
            .fillMaxHeight()
            .background(patch)
            .clickable(interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = label
                selected = picked
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(Modifier.offset { IntOffset(0, sunk.roundToPx()) }) { art() }
    }
}

/** A tool that fills a whole slot of the tray with a drawing, which lifts while it is in hand. */
@Composable
private fun SlotTool(
    label: String,
    picked: Boolean,
    role: Role,
    onClick: () -> Unit,
    width: Dp = SeniorWidth,
    art: @Composable (lift: Float) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    // Pointed at, the drawing stirs; pressed or open, it rises all the way.
    val lift by animateFloatAsState(
        targetValue = when {
            picked || pressed -> 1f
            hovered -> HOVER_LIFT
            else -> 0f
        },
        animationSpec = tween(300, easing = EaseInOut),
        label = "slot lift",
    )
    val patch by animateColorAsState(
        targetValue = if (picked) TrayColors.Hover else Color.Transparent,
        animationSpec = tween(200),
        label = "slot patch",
    )
    Box(
        Modifier
            .width(width)
            .fillMaxHeight()
            .background(patch)
            .clickable(interactionSource = interaction, indication = null, role = role, onClick = onClick)
            .semantics {
                contentDescription = label
                selected = picked
            },
    ) {
        art(lift)
    }
}

/** How far a drawing in a slot rises when a pen is only pointed at it. */
private const val HOVER_LIFT = 0.55f

/**
 * The shapes tool: three shapes standing in one slot. Each is a way to pick
 * the tool up with that shape already chosen, with no menu to open first. A
 * shape rises when a pen is pointed at it or a finger is on it, and the one
 * in use stays raised, in front of the others.
 *
 * @param onPick called with the shape that was touched, or null when the slot
 *   was touched between the shapes.
 */
@Composable
private fun ShapesTool(picked: Boolean, kind: ShapeKind, onPick: (ShapeKind?) -> Unit) {
    val density = LocalDensity.current.density
    var hovered by remember { mutableIntStateOf(-1) }
    var pressed by remember { mutableIntStateOf(-1) }
    val inUse = if (picked) TrayShapes.indexOf(kind) else -1
    val lifts = List(TrayShapes.size) { shape ->
        animateFloatAsState(
            targetValue = if (shape == hovered || shape == pressed || shape == inUse) 1f else 0f,
            animationSpec = tween(300, easing = EaseInOut),
            label = "shape lift",
        )
    }
    val front = when {
        pressed >= 0 -> pressed
        hovered >= 0 -> hovered
        else -> inUse
    }
    val currentFront by rememberUpdatedState(front)
    val currentOnPick by rememberUpdatedState(onPick)
    val patch by animateColorAsState(
        targetValue = if (picked) TrayColors.Hover else Color.Transparent,
        animationSpec = tween(200),
        label = "shapes patch",
    )
    val label = stringResource(R.string.tool_shape)

    // Which shape lies under a point of the slot, as it stands at this moment.
    fun shapeAt(position: Offset, size: IntSize): Int = ShapeStand.shapeAt(
        x = (position.x - size.width / 2f) / density,
        y = (position.y - size.height / 2f) / density,
        lifts = FloatArray(lifts.size) { lifts[it].value },
        front = currentFront,
    )

    Box(
        Modifier
            .width(SeniorWidth)
            .fillMaxHeight()
            .background(patch)
            .pointerInput(Unit) {
                // A pen held over the slot: the shape under its point rises to meet it.
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        when (event.type) {
                            PointerEventType.Enter, PointerEventType.Move ->
                                if (event.changes.none { it.pressed }) {
                                    hovered = shapeAt(event.changes.first().position, size)
                                }
                            PointerEventType.Exit -> hovered = -1
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { position ->
                        pressed = shapeAt(position, size)
                        tryAwaitRelease()
                        pressed = -1
                    },
                    onTap = { position -> currentOnPick(TrayShapes.getOrNull(shapeAt(position, size))) },
                )
            }
            .semantics {
                contentDescription = label
                selected = picked
                role = Role.RadioButton
                onClick(label) {
                    currentOnPick(null)
                    true
                }
            },
    ) {
        ShapesArt(lifts[0].value, lifts[1].value, lifts[2].value, front, Modifier.fillMaxSize())
        // Each shape is named for a screen reader at a spot where it shows whichever of the
        // three is raised in front. Touches fall through to the slot.
        val marks = listOf(
            Triple(8f, -12f, ShapeKind.RECTANGLE),
            Triple(-28f, 24f, ShapeKind.ELLIPSE),
            Triple(18f, 15f, ShapeKind.TRIANGLE),
        )
        for ((x, y, shape) in marks) {
            val name = stringResource(R.string.tray_shape, shape.label())
            Box(
                Modifier
                    .align(Alignment.Center)
                    .offset(x.dp, y.dp)
                    .size(20.dp)
                    .semantics {
                        contentDescription = name
                        role = Role.RadioButton
                        selected = picked && kind == shape
                        onClick(name) {
                            currentOnPick(shape)
                            true
                        }
                    },
            )
        }
    }
}

/** The shapes that stand in the tray, by their place in the drawing. The line and the arrow are in the menu. */
private val TrayShapes = listOf(ShapeKind.RECTANGLE, ShapeKind.ELLIPSE, ShapeKind.TRIANGLE)

@Composable
internal fun Tool.label(): String = stringResource(
    when (this) {
        Tool.PEN -> R.string.tool_pen
        Tool.BALLPOINT -> R.string.tool_ballpoint
        Tool.HIGHLIGHTER -> R.string.tool_highlighter
        Tool.ERASER -> R.string.tool_eraser
        Tool.LASSO -> R.string.tool_lasso
        Tool.SHAPE -> R.string.tool_shape
        Tool.TEXT -> R.string.tool_text
        Tool.ARROW -> R.string.tool_arrow
    },
)

/** The shadow under the tray: six units down, softened over sixteen. */
private fun Modifier.castTrayShadow(corner: Dp, onlyBelowTop: Boolean = true): Modifier = drawBehind {
    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = TrayColors.Shadow.toArgb()
        paint.maskFilter = BlurMaskFilter((8.dp.toPx() - 0.5f) / 0.57735f, BlurMaskFilter.Blur.NORMAL)
        val radius = corner.toPx()
        val drop = 6.dp.toPx()
        val reach = 48.dp.toPx()
        canvas.nativeCanvas.withSave {
            // Nothing is cast upward: a menu standing on the tray must stay clean.
            if (onlyBelowTop) clipRect(-reach, 0f, size.width + reach, size.height + reach)
            drawRoundRect(0f, drop, size.width, size.height + drop, radius, radius, paint)
        }
    }
}

// ---- The menu that slides out ---------------------------------------------------------

/**
 * A strip of options standing on the tray's upper edge. If its contents are
 * wider than the tray allows they scroll, and a round button at either end
 * says so and moves them on by a screenful. Whatever is given as [trailing]
 * stays at the far end and never scrolls away.
 */
@Composable
private fun SlideMenu(trailing: (@Composable () -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    Row(
        Modifier
            .height(MenuHeight + 1.dp)
            .castTrayShadow(8.dp)
            .drawBehind { drawMenuPlate() }
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(start = 10.dp),
    ) {
        Box(Modifier.weight(1f, fill = false).fillMaxHeight()) {
            Row(
                Modifier.fillMaxHeight().horizontalScroll(scroll).padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
            if (scroll.canScrollBackward) {
                SlideButton(
                    label = stringResource(R.string.tray_scroll_back),
                    forward = false,
                    modifier = Modifier.align(Alignment.CenterStart).offset(x = (-12).dp),
                ) { scope.launch { scroll.animateScrollBy(-scroll.viewportSize * 0.8f) } }
            }
            if (scroll.canScrollForward) {
                SlideButton(
                    label = stringResource(R.string.tray_scroll_on),
                    forward = true,
                    modifier = Modifier.align(Alignment.CenterEnd).offset(x = 4.dp),
                ) { scope.launch { scroll.animateScrollBy(scroll.viewportSize * 0.8f) } }
            }
        }
        if (trailing != null) {
            Row(Modifier.fillMaxHeight().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(end = 8.dp).size(1.dp, 24.dp).background(TrayColors.Border))
                trailing()
            }
        }
    }
}

/** The menu's plate: rounded above, open below where it meets the tray. */
private fun DrawScope.drawMenuPlate() {
    val radius = 8.dp.toPx()
    val line = 1.dp.toPx()
    val plate = Path().apply {
        moveTo(0f, size.height)
        lineTo(0f, radius)
        arcTo(Rect(0f, 0f, radius * 2f, radius * 2f), 180f, 90f, false)
        lineTo(size.width - radius, 0f)
        arcTo(Rect(size.width - radius * 2f, 0f, size.width, radius * 2f), 270f, 90f, false)
        lineTo(size.width, size.height)
        close()
    }
    drawPath(plate, TrayColors.Panel)
    val half = line / 2f
    val edge = Path().apply {
        moveTo(half, size.height)
        lineTo(half, radius)
        arcTo(Rect(half, half, radius * 2f - half, radius * 2f - half), 180f, 90f, false)
        lineTo(size.width - radius, half)
        arcTo(Rect(size.width - radius * 2f + half, half, size.width - half, radius * 2f - half), 270f, 90f, false)
        lineTo(size.width - half, size.height)
    }
    drawPath(edge, TrayColors.Border, style = Stroke(line))
}

@Composable
private fun SlideButton(label: String, forward: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            drawCircle(TrayColors.Panel)
            drawCircle(TrayColors.Border, radius = size.minDimension / 2f - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
            val reach = 3.dp.toPx()
            val turn = if (forward) 1f else -1f
            val chevron = Path().apply {
                moveTo(center.x - reach / 2f * turn, center.y - reach)
                lineTo(center.x + reach / 2f * turn, center.y)
                lineTo(center.x - reach / 2f * turn, center.y + reach)
            }
            drawPath(
                chevron,
                TrayColors.Icon,
                style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

@Composable
private fun MenuDivider() {
    Box(Modifier.padding(horizontal = 9.dp).size(1.dp, 24.dp).background(TrayColors.Border))
}

/** The options of one tool that are used most. The rest are on its settings card. */
@Composable
private fun ToolMenu(tool: Tool, tools: ToolState, setTools: ((ToolState) -> ToolState) -> Unit) {
    when (tool) {
        Tool.PEN, Tool.BALLPOINT, Tool.HIGHLIGHTER, Tool.SHAPE, Tool.TEXT, Tool.ARROW -> {
            val preset = tools.preset(tool) ?: return
            if (tool == Tool.SHAPE) {
                ShapeKinds(tools.shapeKind) { kind -> setTools { it.copy(shapeKind = kind) } }
                MenuDivider()
            }
            if (tool == Tool.ARROW) {
                Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (type in LineType.entries) {
                        val chosen = type == tools.arrowType
                        MenuGlyph(type.label(), chosen, { setTools { it.copy(arrowType = type) } }) {
                            arrowTypeGlyph(type, if (chosen) TrayColors.IconPrimary else TrayColors.Icon)
                        }
                    }
                }
                MenuDivider()
            }
            StepSlider(
                names = List(preset.sizes.size) {
                    stringResource(if (tool == Tool.TEXT) R.string.text_size else R.string.tool_width, it + 1)
                },
                picked = preset.sizeIndex,
                onPick = { index -> setTools { it.withPreset(tool, preset.copy(sizeIndex = index)) } },
            )
            MenuDivider()
            ColourRow(
                preset = preset,
                palette = if (tool == Tool.HIGHLIGHTER) Defaults.HIGHLIGHT_PALETTE else Defaults.PALETTE,
                onPick = { index -> setTools { it.withPreset(tool, preset.copy(colorIndex = index)) } },
                onEdit = { index, argb -> setTools { it.withPreset(tool, preset.withColorAt(index, argb)) } },
            )
        }
        Tool.ERASER -> {
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MenuChoice(stringResource(R.string.eraser_whole), tools.eraserMode == EraserMode.STROKE) {
                    setTools { it.copy(eraserMode = EraserMode.STROKE) }
                }
                MenuChoice(stringResource(R.string.eraser_precise), tools.eraserMode == EraserMode.PRECISE) {
                    setTools { it.copy(eraserMode = EraserMode.PRECISE) }
                }
            }
            MenuDivider()
            StepSlider(
                names = List(ToolState.ERASER_RADII.size) { stringResource(R.string.eraser_size, it + 1) },
                picked = tools.eraserSizeIndex,
                onPick = { index -> setTools { it.copy(eraserSizeIndex = index) } },
            )
        }
        Tool.LASSO -> Text(
            stringResource(R.string.lasso_hint),
            style = MenuText,
            color = TrayColors.TextQuiet,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

private val MenuText = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)

/** Opens the card that holds every setting of the tool in hand. */
@Composable
private fun SettingsButton(
    tool: Tool,
    tools: ToolState,
    setTools: ((ToolState) -> ToolState) -> Unit,
    onClearPage: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.tray_tool_settings)
    Box {
        Box(
            Modifier
                .size(28.dp)
                .background(if (open) TrayColors.Hover else Color.Transparent, RoundedCornerShape(4.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClickLabel = label,
                ) { open = !open }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                BanshoIcons.Tune,
                contentDescription = null,
                tint = if (open) TrayColors.IconPrimary else TrayColors.Icon,
                modifier = Modifier.size(20.dp),
            )
        }
        if (open) ToolPanel(tool, tools, setTools, onClearPage, onDismiss = { open = false })
    }
}

/** A worded choice in a menu. The one in force sits on a patch of tone. */
@Composable
private fun MenuChoice(text: String, picked: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(28.dp)
            .background(if (picked) TrayColors.Hover else Color.Transparent, RoundedCornerShape(4.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics { selected = picked }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MenuText.copy(fontWeight = if (picked) FontWeight.Medium else FontWeight.Normal),
            color = if (picked) TrayColors.Text else TrayColors.TextQuiet,
            maxLines = 1,
        )
    }
}

/**
 * A stepped slider: a row of points on a hairline with a knob on the
 * one chosen. A tap on a point picks it; the knob can also be dragged along.
 */
@Composable
internal fun StepSlider(names: List<String>, picked: Int, onPick: (Int) -> Unit) {
    val count = names.size
    val step = 16.dp
    val current by rememberUpdatedState(picked)
    val pick by rememberUpdatedState(onPick)
    val knob by animateFloatAsState(picked.toFloat(), tween(120), label = "slider knob")
    Box(
        Modifier
            .width(step * count)
            .height(MenuHeight)
            .pointerInput(count) {
                detectHorizontalDragGestures { change, _ ->
                    val index = (change.position.x / step.toPx()).toInt().coerceIn(0, count - 1)
                    if (index != current) pick(index)
                    change.consume()
                }
            }
            .drawBehind {
                val pitch = step.toPx()
                val y = size.height / 2f
                val line = 1.dp.toPx()
                val knobX = pitch / 2f + knob * pitch
                drawLine(TrayColors.InsideBorder, Offset(pitch / 2f, y), Offset(size.width - pitch / 2f, y), line)
                drawLine(TrayColors.IconPrimary, Offset(pitch / 2f, y), Offset(knobX, y), line)
                for (index in 0 until count) {
                    val reached = index <= picked
                    drawCircle(
                        color = if (reached) TrayColors.IconPrimary else TrayColors.InsideBorder,
                        radius = 4.dp.toPx(),
                        center = Offset(pitch / 2f + index * pitch, y),
                    )
                }
                drawCircle(TrayColors.IconPrimary, radius = 7.dp.toPx(), center = Offset(knobX, y))
            },
    ) {
        Row(Modifier.selectableGroup()) {
            names.forEachIndexed { index, name ->
                Box(
                    Modifier
                        .size(step, MenuHeight)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.RadioButton,
                        ) { onPick(index) }
                        .semantics {
                            contentDescription = name
                            selected = index == picked
                        },
                )
            }
        }
    }
}

/**
 * The colours a tool keeps at hand. Tapping the one in use opens the wider
 * palette, and a pick from that replaces the colour in this place.
 */
@Composable
private fun ColourRow(
    preset: InkPreset,
    palette: List<Int>,
    onPick: (Int) -> Unit,
    onEdit: (Int, Int) -> Unit,
) {
    var editing by remember { mutableIntStateOf(-1) }
    Row(
        Modifier.padding(horizontal = 2.dp).selectableGroup(),
        // Ten apart keeps all of them in view beside the settings button.
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        preset.colors.forEachIndexed { index, argb ->
            val chosen = index == preset.colorIndex
            Box {
                ColourDot(
                    color = Color(argb),
                    picked = chosen,
                    label = stringResource(R.string.tool_colour, index + 1),
                    onClick = { if (chosen) editing = index else onPick(index) },
                )
                if (editing == index) {
                    PalettePopup(
                        colors = palette,
                        current = argb,
                        onChoose = { picked ->
                            onEdit(index, picked)
                            editing = -1
                        },
                        onDismiss = { editing = -1 },
                    )
                }
            }
        }
    }
}

/** A colour to pick: a dot with a hair of edge, ringed in blue when it is the one in use. */
@Composable
internal fun ColourDot(
    color: Color,
    picked: Boolean,
    label: String,
    onClick: () -> Unit,
    dot: Dp = 16.dp,
) {
    Canvas(
        Modifier
            .size(dot + 4.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.RadioButton,
                onClickLabel = label,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
                selected = picked
            },
    ) {
        val radius = dot.toPx() / 2f
        drawCircle(color, radius)
        val hair = 0.5.dp.toPx()
        drawCircle(TrayColors.DotEdge, radius - hair / 2f, style = Stroke(hair))
        if (picked) {
            val ring = 1.5.dp.toPx()
            drawCircle(TrayColors.Primary, radius + 5.5.dp.toPx() - ring / 2f, style = Stroke(ring))
        }
    }
}

private val PopupMargin = 20.dp

/** The wider palette, in a small light panel that opens above the colour it will replace. */
@Composable
private fun PalettePopup(colors: List<Int>, current: Int, onChoose: (Int) -> Unit, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val position = remember(density) {
        with(density) { AboveAnchor(gap = 14.dp.roundToPx(), margin = PopupMargin.roundToPx()) }
    }
    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        // The margin is room for the panel's shadow, which a popup would otherwise crop.
        Box(Modifier.padding(PopupMargin)) {
            Column(
                Modifier
                    .castTrayShadow(8.dp, onlyBelowTop = false)
                    .background(TrayColors.Panel, RoundedCornerShape(8.dp))
                    .drawWithContent {
                        drawContent()
                        val line = 1.dp.toPx()
                        drawRoundRect(
                            TrayColors.Border,
                            Offset(line / 2f, line / 2f),
                            Size(size.width - line, size.height - line),
                            CornerRadius(8.dp.toPx() - line / 2f),
                            Stroke(line),
                        )
                    }
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.tool_colour_choose),
                    style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
                    color = TrayColors.TextQuiet,
                )
                colors.chunked(PALETTE_COLUMNS).forEachIndexed { row, rowColors ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowColors.forEachIndexed { column, argb ->
                            ColourDot(
                                color = Color(argb),
                                picked = argb == current,
                                label = stringResource(R.string.tool_palette_colour, row * PALETTE_COLUMNS + column + 1),
                                onClick = { onChoose(argb) },
                                dot = 22.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val PALETTE_COLUMNS = 5

/** Centres a popup above what it belongs to, kept inside the window. */
private class AboveAnchor(private val gap: Int, private val margin: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val centred = anchorBounds.left + anchorBounds.width / 2 - popupContentSize.width / 2
        val x = centred.coerceIn(-margin, max(-margin, windowSize.width - popupContentSize.width + margin))
        val y = anchorBounds.top - gap - popupContentSize.height + margin
        return IntOffset(x, max(0, y))
    }
}

// ---- Shapes and paper -----------------------------------------------------------------

/** A small icon in a menu that can be picked: it sits on a patch of tone when it is. */
@Composable
private fun MenuGlyph(label: String, picked: Boolean, onClick: () -> Unit, draw: DrawScope.() -> Unit) {
    Box(
        Modifier
            .size(24.dp)
            .background(if (picked) TrayColors.Hover else Color.Transparent, RoundedCornerShape(4.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.RadioButton,
                onClickLabel = label,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
                selected = picked
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp), onDraw = draw)
    }
}

@Composable
private fun ShapeKinds(picked: ShapeKind, onPick: (ShapeKind) -> Unit) {
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        for (kind in ShapeKind.entries) {
            val chosen = kind == picked
            MenuGlyph(kind.label(), chosen, { onPick(kind) }) {
                shapeGlyph(kind, if (chosen) TrayColors.IconPrimary else TrayColors.Icon)
            }
        }
    }
}

/** Each shape as a line drawing on a 20 unit square. */
internal fun DrawScope.shapeGlyph(kind: ShapeKind, color: Color) {
    val unit = size.width / 20f
    val weight = 1.5f * unit
    val stroke = Stroke(weight, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun at(x: Float, y: Float) = Offset(x * unit, y * unit)
    when (kind) {
        ShapeKind.LINE -> drawLine(color, at(3.5f, 16.5f), at(16.5f, 3.5f), weight, StrokeCap.Round)
        ShapeKind.ARROW -> {
            drawLine(color, at(3.5f, 16.5f), at(16f, 4f), weight, StrokeCap.Round)
            val head = Path().apply {
                moveTo(9.5f * unit, 3.75f * unit)
                lineTo(16.25f * unit, 3.75f * unit)
                lineTo(16.25f * unit, 10.5f * unit)
            }
            drawPath(head, color, style = stroke)
        }
        ShapeKind.RECTANGLE -> drawRoundRect(
            color,
            topLeft = at(2.75f, 4.75f),
            size = Size(14.5f * unit, 10.5f * unit),
            cornerRadius = CornerRadius(1.5f * unit),
            style = stroke,
        )
        ShapeKind.ELLIPSE -> drawOval(color, topLeft = at(2.5f, 4.25f), size = Size(15f * unit, 11.5f * unit), style = stroke)
        ShapeKind.TRIANGLE -> {
            val path = Path().apply {
                moveTo(10f * unit, 3.5f * unit)
                lineTo(17.25f * unit, 16f * unit)
                lineTo(2.75f * unit, 16f * unit)
                close()
            }
            drawPath(path, color, style = stroke)
        }
        ShapeKind.DIAMOND -> {
            val path = Path().apply {
                moveTo(10f * unit, 2.75f * unit)
                lineTo(17.25f * unit, 10f * unit)
                lineTo(10f * unit, 17.25f * unit)
                lineTo(2.75f * unit, 10f * unit)
                close()
            }
            drawPath(path, color, style = stroke)
        }
    }
}

@Composable
internal fun ShapeKind.label(): String = stringResource(
    when (this) {
        ShapeKind.LINE -> R.string.shape_line
        ShapeKind.ARROW -> R.string.shape_arrow
        ShapeKind.RECTANGLE -> R.string.shape_rectangle
        ShapeKind.ELLIPSE -> R.string.shape_ellipse
        ShapeKind.TRIANGLE -> R.string.shape_triangle
        ShapeKind.DIAMOND -> R.string.shape_diamond
    },
)

// ---- Icons ----------------------------------------------------------------------------

/** The tray's small icons: thin even lines on a 24 unit grid. */
private object TrayIcons {
    val Undo = icon("TrayUndo") {
        line {
            moveTo(8.5f, 5.5f)
            lineTo(4.5f, 9.5f)
            lineTo(8.5f, 13.5f)
        }
        line {
            moveTo(4.75f, 9.5f)
            horizontalLineTo(14.25f)
            arcTo(4.75f, 4.75f, 0f, false, true, 14.25f, 19f)
            horizontalLineTo(10f)
        }
    }

    val Redo = icon("TrayRedo") {
        line {
            moveTo(15.5f, 5.5f)
            lineTo(19.5f, 9.5f)
            lineTo(15.5f, 13.5f)
        }
        line {
            moveTo(19.25f, 9.5f)
            horizontalLineTo(9.75f)
            arcTo(4.75f, 4.75f, 0f, false, false, 9.75f, 19f)
            horizontalLineTo(14f)
        }
    }

    /** A loop of rope with its tail hanging: draw round a thing to pick it up. */
    /**
     * The lasso: a loop drawn in dashes, the way a selection is marked on the
     * page, with the rope's end hanging from it and a knot at its tip.
     */
    val Lasso = icon("TrayLasso") {
        line {
            // Nine dashes round a slightly tilted loop, leaving a gap where the rope leaves it.
            val dashes = 9
            for (dash in 0 until dashes) {
                val from = LASSO_GAP_ANGLE + (2.0 * PI - LASSO_GAP) * dash / dashes
                val to = from + (2.0 * PI - LASSO_GAP) / dashes * 0.58
                for (step in 0..5) {
                    val angle = from + (to - from) * step / 5
                    val x = (LASSO_X + LASSO_RX * cos(angle) * LASSO_COS - LASSO_RY * sin(angle) * LASSO_SIN).toFloat()
                    val y = (LASSO_Y + LASSO_RX * cos(angle) * LASSO_SIN + LASSO_RY * sin(angle) * LASSO_COS).toFloat()
                    if (step == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
        }
        line {
            // The rope, from the gap in the loop down to the knot.
            moveTo(7.9f, 14.1f)
            curveTo(6.2f, 15.6f, 6.1f, 18.1f, 8.3f, 19.1f)
        }
        solid { dot(9.9f, 19.4f, 1.55f) }
    }

    private const val LASSO_X = 13.3
    private const val LASSO_Y = 9.2
    private const val LASSO_RX = 7.4
    private const val LASSO_RY = 5.1
    // The loop's tilt, a little anticlockwise: cos and sin of -0.18 radians. Constants, because the icon
    // is built before any plain value below it in this object is set.
    private const val LASSO_COS = 0.98384
    private const val LASSO_SIN = -0.17903
    private const val LASSO_GAP = 0.55
    private const val LASSO_GAP_ANGLE = 2.35 + LASSO_GAP / 2

    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private fun ImageVector.Builder.line(block: PathBuilder.() -> Unit) {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.6f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    private fun ImageVector.Builder.solid(block: PathBuilder.() -> Unit) {
        path(fill = SolidColor(Color.Black), pathBuilder = block)
    }

    private fun PathBuilder.dot(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcToRelative(r, r, 0f, true, true, 2 * r, 0f)
        arcToRelative(r, r, 0f, true, true, -2 * r, 0f)
        close()
    }
}

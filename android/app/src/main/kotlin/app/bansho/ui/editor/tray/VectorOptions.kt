package app.bansho.ui.editor.tray

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.withTranslation
import app.bansho.R
import app.bansho.editor.Defaults
import app.bansho.editor.StyleEdit
import app.bansho.editor.Tool
import app.bansho.editor.ToolState
import app.bansho.editor.VectorDrafts
import app.bansho.ink.SelectionLook
import app.bansho.ink.VectorItem
import app.bansho.ink.VectorPainter
import app.bansho.model.FillStyle
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.ShapeKind
import app.bansho.model.StrokeStyle
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.Tone
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val OptionLabel = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
private val OptionValue = TextStyle(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)

/**
 * How a shape or a line looks, as the options show it: the values, and which
 * of the options apply. [widthIndex] is -1 when no width offered is the one in use.
 */
internal data class LookState(
    val look: VectorStyle,
    val widths: List<Float>,
    val widthIndex: Int,
    /** Arrowheads apply: lines are among what is set. */
    val lines: Boolean,
    /** Backgrounds apply: shapes are among what is set. */
    val boxes: Boolean,
    /** Edges apply: shapes with corners are among what is set. */
    val roundable: Boolean,
    val startHead: LineHead? = null,
    val endHead: LineHead? = null,
)

/** One change made on the options. */
internal sealed interface LookEdit {
    data class Background(val argb: Int) : LookEdit
    data class Fill(val fill: FillStyle) : LookEdit
    data class Width(val width: Float) : LookEdit
    data class Line(val style: StrokeStyle) : LookEdit
    data class Sloppiness(val roughness: Int) : LookEdit
    data class Edges(val round: Boolean) : LookEdit
    data class Opacity(val opacity: Int) : LookEdit
    data class StartHead(val head: LineHead) : LookEdit
    data class EndHead(val head: LineHead) : LookEdit
}

/**
 * The options of a shape's or a line's look, what a whiteboard offers, set
 * out the way the rest of the app's cards are. Each choice is a small drawing
 * of itself; the chosen one sits on the accent's tint. Used by the tools'
 * cards, for what they draw next, and by the selection's, for what is drawn.
 */
@Composable
internal fun LookOptions(state: LookState, onEdit: (LookEdit) -> Unit) {
    val look = state.look
    var anyBackground by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (state.lines) {
            Section(stringResource(R.string.panel_arrowheads)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HeadRow(stringResource(R.string.panel_arrow_start), state.startHead, atStart = true) { onEdit(LookEdit.StartHead(it)) }
                    HeadRow(stringResource(R.string.panel_arrow_end), state.endHead, atStart = false) { onEdit(LookEdit.EndHead(it)) }
                }
            }
        }
        if (state.boxes) {
            Section(stringResource(R.string.panel_background)) {
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Defaults.BACKGROUNDS.forEachIndexed { index, argb ->
                        BackgroundDot(
                            argb = argb,
                            picked = look.fillColor == argb || (argb == 0 && !look.hasFill),
                            label = if (argb == 0) {
                                stringResource(R.string.background_none)
                            } else {
                                stringResource(R.string.background_colour, index)
                            },
                        ) { onEdit(LookEdit.Background(argb)) }
                    }
                    AnyColourDot(
                        current = look.fillColor,
                        offered = !look.hasFill || look.fillColor in Defaults.BACKGROUNDS,
                        open = anyBackground,
                        onClick = { anyBackground = !anyBackground },
                        dot = 30.dp,
                    )
                }
                if (anyBackground) {
                    ColourPicker(
                        initial = if (look.hasFill) look.fillColor else Defaults.BACKGROUNDS[3],
                        onPick = { onEdit(LookEdit.Background(it)) },
                    )
                }
            }
            if (look.hasFill) {
                Section(stringResource(R.string.panel_fill)) {
                    Tiles(
                        options = listOf(FillStyle.HACHURE, FillStyle.CROSS_HATCH, FillStyle.SOLID),
                        picked = look.fillStyle,
                        label = { fillLabel(it) },
                        glyph = { fill, color -> fillGlyph(fill, color, Color(look.fillColor).copy(alpha = 1f)) },
                    ) { onEdit(LookEdit.Fill(it)) }
                }
            }
        }
        Section(stringResource(R.string.panel_stroke_width)) {
            Tiles(
                options = state.widths.indices.toList(),
                picked = state.widthIndex,
                label = { widthLabel(it) },
                glyph = { index, color -> widthGlyph(index, color) },
            ) { onEdit(LookEdit.Width(state.widths[it])) }
        }
        Section(stringResource(R.string.panel_stroke_style)) {
            Tiles(
                options = StrokeStyle.entries,
                picked = look.strokeStyle,
                label = { strokeStyleLabel(it) },
                glyph = { style, color -> strokeStyleGlyph(style, color) },
            ) { onEdit(LookEdit.Line(it)) }
        }
        Section(stringResource(R.string.panel_sloppiness)) {
            Tiles(
                options = listOf(0, 1, 2),
                picked = look.roughness,
                label = { sloppinessLabel(it) },
                glyph = { roughness, color -> sloppinessGlyph(roughness, color) },
            ) { onEdit(LookEdit.Sloppiness(it)) }
        }
        if (state.roundable) {
            Section(stringResource(R.string.panel_edges)) {
                Tiles(
                    options = listOf(false, true),
                    picked = look.roundEdges,
                    label = { stringResource(if (it) R.string.edges_round else R.string.edges_sharp) },
                    glyph = { round, color -> edgesGlyph(round, color) },
                ) { onEdit(LookEdit.Edges(it)) }
            }
        }
        Opacity(look.opacity) { onEdit(LookEdit.Opacity(it)) }
    }
}

/** The look of what the shape tool or the arrow tool draws next. */
@Composable
internal fun VectorOptions(tool: Tool, tools: ToolState, setTools: ((ToolState) -> ToolState) -> Unit) {
    val preset = tools.preset(tool) ?: return
    val state = LookState(
        look = tools.vectorStyle(tool),
        widths = preset.sizes,
        widthIndex = preset.sizeIndex,
        lines = tool == Tool.ARROW,
        boxes = tool == Tool.SHAPE,
        roundable = tool == Tool.SHAPE && tools.shapeKind in RoundableShapes,
        startHead = tools.arrowStart,
        endHead = tools.arrowEnd,
    )
    LookOptions(state) { edit ->
        setTools { now ->
            when (edit) {
                is LookEdit.Width -> {
                    val sizes = now.preset(tool)?.sizes.orEmpty()
                    val index = sizes.indexOf(edit.width)
                    if (index < 0) now else now.withPreset(tool, now.preset(tool)!!.copy(sizeIndex = index))
                }
                is LookEdit.StartHead -> now.copy(arrowStart = edit.head)
                is LookEdit.EndHead -> now.copy(arrowEnd = edit.head)
                else -> now.withLook(tool) { it.withEdit(edit) }
            }
        }
    }
}

/** The style with one change made; changes to the width and the heads are not the style's and leave it alone. */
internal fun VectorStyle.withEdit(edit: LookEdit): VectorStyle = when (edit) {
    is LookEdit.Background -> copy(fillColor = edit.argb)
    is LookEdit.Fill -> copy(fillStyle = edit.fill)
    is LookEdit.Width -> copy(strokeWidth = edit.width)
    is LookEdit.Line -> copy(strokeStyle = edit.style)
    is LookEdit.Sloppiness -> copy(roughness = edit.roughness)
    is LookEdit.Edges -> copy(roundEdges = edit.round)
    is LookEdit.Opacity -> copy(opacity = edit.opacity)
    is LookEdit.StartHead, is LookEdit.EndHead -> this
}

/**
 * The look of the shapes and lines selected, to change in place: the same
 * options as their tools offer, with the kind of shape or line first. What
 * the selected ones do not share is shown with nothing picked.
 */
@Composable
internal fun SelectionStyle(look: SelectionLook, onEdit: (StyleEdit) -> Unit) {
    Column(
        Modifier.width(320.dp).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (look.boxes && !look.lines) {
            Section(stringResource(R.string.panel_shape)) {
                Tiles(
                    options = BoxShapes.map { it.first }.toList<VectorKind?>(),
                    picked = look.kind,
                    label = { kind -> BoxShapes.firstOrNull { it.first == kind }?.second?.label().orEmpty() },
                    glyph = { kind, color -> BoxShapes.firstOrNull { it.first == kind }?.let { shapeGlyph(it.second, color, look.style.backgroundOrNull()) } },
                    tileWidth = 52.dp,
                ) { kind -> if (kind != null) onEdit(StyleEdit.Kind(kind)) }
            }
        }
        if (look.lines && !look.boxes) {
            Section(stringResource(R.string.panel_arrow_type)) {
                Tiles(
                    options = LineType.entries.toList<LineType?>(),
                    picked = look.lineType,
                    label = { it?.label().orEmpty() },
                    glyph = { type, color -> if (type != null) arrowTypeGlyph(type, color) },
                ) { type -> if (type != null) onEdit(StyleEdit.Type(type)) }
            }
        }
        Section(stringResource(R.string.panel_stroke)) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Defaults.PEN.colors.withIndex().chunked(5).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        for ((index, argb) in row) {
                            ColourDot(
                                color = Color(argb),
                                picked = argb == look.style.strokeColor,
                                label = stringResource(R.string.tool_colour, index + 1),
                                onClick = { onEdit(StyleEdit.Stroke(argb)) },
                                dot = 28.dp,
                            )
                        }
                    }
                }
                AnyColour(
                    current = look.style.strokeColor,
                    offered = look.style.strokeColor in Defaults.PEN.colors,
                    onPick = { onEdit(StyleEdit.Stroke(it)) },
                    dot = 24.dp,
                )
            }
        }
        LookOptions(
            LookState(
                look = look.style,
                widths = Defaults.VECTOR_WIDTHS,
                widthIndex = Defaults.VECTOR_WIDTHS.indexOf(look.style.strokeWidth),
                lines = look.lines,
                boxes = look.boxes,
                roundable = look.roundable,
                startHead = look.startHead,
                endHead = look.endHead,
            ),
        ) { edit ->
            onEdit(
                when (edit) {
                    is LookEdit.Background -> StyleEdit.Background(edit.argb)
                    is LookEdit.Fill -> StyleEdit.Fill(edit.fill)
                    is LookEdit.Width -> StyleEdit.Width(edit.width)
                    is LookEdit.Line -> StyleEdit.Line(edit.style)
                    is LookEdit.Sloppiness -> StyleEdit.Sloppiness(edit.roughness)
                    is LookEdit.Edges -> StyleEdit.Edges(edit.round)
                    is LookEdit.Opacity -> StyleEdit.Opacity(edit.opacity)
                    is LookEdit.StartHead -> StyleEdit.StartHead(edit.head)
                    is LookEdit.EndHead -> StyleEdit.EndHead(edit.head)
                },
            )
        }
    }
}

/** The shapes a shape can be changed into, with the tool's drawing and name for each. */
private val BoxShapes = listOf(
    VectorKind.RECTANGLE to ShapeKind.RECTANGLE,
    VectorKind.DIAMOND to ShapeKind.DIAMOND,
    VectorKind.ELLIPSE to ShapeKind.ELLIPSE,
    VectorKind.TRIANGLE to ShapeKind.TRIANGLE,
)

/** The shapes that have corners to round. */
private val RoundableShapes = setOf(ShapeKind.RECTANGLE, ShapeKind.DIAMOND, ShapeKind.TRIANGLE)

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = OptionLabel, color = Tone.Body)
        content()
    }
}

/** Choices as small tiles in a row, each a drawing of itself. */
@Composable
internal fun <T> Tiles(
    options: List<T>,
    picked: T,
    label: @Composable (T) -> String,
    glyph: DrawScope.(T, Color) -> Unit,
    modifier: Modifier = Modifier,
    tileWidth: androidx.compose.ui.unit.Dp = TileWidth,
    onPick: (T) -> Unit,
) {
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in options) {
            val chosen = option == picked
            val name = label(option)
            Box(
                Modifier
                    .size(tileWidth, TileHeight)
                    .clip(Corners.Control)
                    .background(if (chosen) Tone.AccentSoft else Tone.Field)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.RadioButton,
                    ) { onPick(option) }
                    .semantics {
                        contentDescription = name
                        selected = chosen
                    },
                contentAlignment = Alignment.Center,
            ) {
                val ink = if (chosen) Tone.Accent else Tone.Body
                Canvas(Modifier.size(24.dp)) { glyph(option, ink) }
            }
        }
    }
}

private val TileWidth = 48.dp
private val TileHeight = 40.dp

@Composable
private fun HeadRow(label: String, picked: LineHead?, atStart: Boolean, onPick: (LineHead) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = OptionValue, color = Tone.Quiet, modifier = Modifier.size(40.dp, 20.dp))
        Tiles(
            options = LineHead.entries.toList<LineHead?>(),
            picked = picked,
            label = { if (it == null) "" else headLabel(it) },
            glyph = { head, color -> if (head != null) headGlyph(head, atStart, color) },
            tileWidth = 40.dp,
            onPick = { if (it != null) onPick(it) },
        )
    }
}

/** A background swatch; the first stands for none, and shows the paper through. */
@Composable
private fun BackgroundDot(argb: Int, picked: Boolean, label: String, onClick: () -> Unit) {
    Canvas(
        Modifier
            .size(34.dp)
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
        val radius = 15.dp.toPx()
        if (argb == 0) {
            // A small chequer, as where there is nothing to see.
            val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, radius)) }
            clipPath(circle) {
                drawRect(Tone.Surface)
                val cell = 5.dp.toPx()
                var y = center.y - radius
                var row = 0
                while (y < center.y + radius) {
                    var x = center.x - radius + if (row % 2 == 0) 0f else cell
                    while (x < center.x + radius) {
                        drawRect(Tone.Pressed, Offset(x, y), Size(cell, cell))
                        x += cell * 2
                    }
                    y += cell
                    row++
                }
            }
        } else {
            drawCircle(Color(argb), radius)
        }
        drawCircle(TrayColors.DotEdge, radius - 0.25.dp.toPx(), style = Stroke(0.5.dp.toPx()))
        if (picked) drawCircle(Tone.Accent, radius + 3.5.dp.toPx(), style = Stroke(1.5.dp.toPx()))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Opacity(value: Int, onChange: (Int) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.panel_opacity), style = OptionLabel, color = Tone.Body, modifier = Modifier.weight(1f))
            Box(
                Modifier.background(Tone.Field, Corners.Pill).padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("$value", style = OptionValue, color = Tone.Ink)
            }
        }
        val label = stringResource(R.string.panel_opacity)
        val slider = rememberSliderState(value.toFloat(), 0, 0f..100f)
        SideEffect { if (slider.value.roundToInt() != value) slider.value = value.toFloat() }
        Slider(
            state = slider,
            onValueChange = { moved ->
                slider.value = moved
                onChange(moved.roundToInt())
            },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            colors = SliderDefaults.colors(
                thumbColor = Tone.Accent,
                activeTrackColor = Tone.Accent,
                inactiveTrackColor = Tone.AccentSoft,
            ),
        )
    }
}

// ---- What the tool will draw ------------------------------------------------------------------

private val SamplePainter = VectorPainter()

/** What the shape or arrow tool will draw, in its true sketched look, fitted to the window. */
internal fun DrawScope.drawVectorSample(tool: Tool, tools: ToolState) {
    val unit = min(size.width / 300f, size.height / 80f)
    val (x0, y0, x1, y1) = when {
        tool == Tool.ARROW || tools.shapeKind == ShapeKind.LINE || tools.shapeKind == ShapeKind.ARROW ->
            listOf(60f, if (tools.arrowType == LineType.ELBOW && tool == Tool.ARROW) 18f else 52f, 240f, if (tools.arrowType == LineType.ELBOW && tool == Tool.ARROW) 62f else 28f)
        else -> listOf(105f, 12f, 195f, 68f)
    }
    val draft = VectorDrafts.drag(tools, tool, "sample", "sample", 0L, SAMPLE_SEED, x0, y0, x1, y1)
    val item = VectorItem(draft)
    val left = (size.width - 300f * unit) / 2f
    val top = (size.height - 80f * unit) / 2f
    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.withTranslation(left, top) {
            scale(unit, unit)
            item.matrix?.let { concat(it) }
            synchronized(SamplePainter) { SamplePainter.draw(this, item) }
        }
    }
}

private const val SAMPLE_SEED = 20_241_209

// ---- Names -------------------------------------------------------------------------------------

@Composable
private fun widthLabel(index: Int): String = stringResource(
    when (index) {
        0 -> R.string.width_thin
        1 -> R.string.width_bold
        else -> R.string.width_extra_bold
    },
)

@Composable
private fun strokeStyleLabel(style: StrokeStyle): String = stringResource(
    when (style) {
        StrokeStyle.SOLID -> R.string.style_solid
        StrokeStyle.DASHED -> R.string.style_dashed
        StrokeStyle.DOTTED -> R.string.style_dotted
    },
)

@Composable
private fun sloppinessLabel(roughness: Int): String = stringResource(
    when (roughness) {
        0 -> R.string.sloppiness_architect
        1 -> R.string.sloppiness_artist
        else -> R.string.sloppiness_cartoonist
    },
)

@Composable
private fun fillLabel(fill: FillStyle): String = stringResource(
    when (fill) {
        FillStyle.HACHURE -> R.string.fill_hachure
        FillStyle.CROSS_HATCH -> R.string.fill_cross_hatch
        FillStyle.SOLID -> R.string.fill_solid
    },
)

@Composable
internal fun headLabel(head: LineHead): String = stringResource(
    when (head) {
        LineHead.NONE -> R.string.head_none
        LineHead.ARROW -> R.string.head_arrow
        LineHead.TRIANGLE -> R.string.head_triangle
        LineHead.DOT -> R.string.head_dot
        LineHead.BAR -> R.string.head_bar
    },
)

@Composable
internal fun LineType.label(): String = stringResource(
    when (this) {
        LineType.STRAIGHT -> R.string.arrow_straight
        LineType.CURVED -> R.string.arrow_curved
        LineType.ELBOW -> R.string.arrow_elbow
    },
)

// ---- Glyphs: each on a square 24 units across -------------------------------------------------

private fun DrawScope.at(x: Float, y: Float): Offset = Offset(x * size.width / 24f, y * size.height / 24f)

private fun DrawScope.u(value: Float): Float = value * size.width / 24f

private fun DrawScope.glyphStroke(width: Float = 1.6f) = Stroke(u(width), cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.widthGlyph(index: Int, color: Color) {
    val weight = when (index) {
        0 -> 1.2f
        1 -> 2.4f
        else -> 4f
    }
    drawLine(color, at(5f, 12f), at(19f, 12f), u(weight), StrokeCap.Round)
}

private fun DrawScope.strokeStyleGlyph(style: StrokeStyle, color: Color) {
    val effect = when (style) {
        StrokeStyle.SOLID -> null
        StrokeStyle.DASHED -> PathEffect.dashPathEffect(floatArrayOf(u(3.6f), u(2.6f)), 0f)
        StrokeStyle.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(0.01f, u(2.6f)), 0f)
    }
    drawLine(color, at(4.5f, 12f), at(19.5f, 12f), u(2f), StrokeCap.Round, pathEffect = effect)
}

/** A short scribble: once for a steady hand, a looser one for an artist, doubled for a cartoonist. */
private fun DrawScope.sloppinessGlyph(roughness: Int, color: Color) {
    fun wave(dy: Float, swing: Float, tilt: Float): Path = Path().apply {
        moveTo(at(4f, 15f + dy).x, at(4f, 15f + dy).y)
        val steps = 24
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            val x = 4f + 16f * t
            val y = 15f + dy - 6f * t * tilt + swing * sin(t * PI * 2).toFloat()
            lineTo(at(x, y).x, at(x, y).y)
        }
    }
    when (roughness) {
        0 -> drawPath(wave(0f, 1.6f, 0.4f), color, style = glyphStroke())
        1 -> drawPath(wave(0f, 3f, 0.5f), color, style = glyphStroke(2f))
        else -> {
            drawPath(wave(-1.4f, 3f, 0.5f), color, style = glyphStroke(1.6f))
            drawPath(wave(1.2f, 2.6f, 0.62f), color, style = glyphStroke(1.6f))
        }
    }
}

/** A corner of a box drawn in dots, and its edge: square or rounded. */
private fun DrawScope.edgesGlyph(round: Boolean, color: Color) {
    val dots = PathEffect.dashPathEffect(floatArrayOf(0.01f, u(2.4f)), 0f)
    drawRect(color, at(5f, 5f), Size(u(14f), u(14f)), style = Stroke(u(1.2f), cap = StrokeCap.Round, pathEffect = dots))
    val corner = Path().apply {
        moveTo(at(5f, 19f).x, at(5f, 19f).y)
        if (round) {
            lineTo(at(5f, 10f).x, at(5f, 10f).y)
            quadraticTo(at(5f, 5f).x, at(5f, 5f).y, at(10f, 5f).x, at(10f, 5f).y)
        } else {
            lineTo(at(5f, 5f).x, at(5f, 5f).y)
        }
        lineTo(at(19f, 5f).x, at(19f, 5f).y)
    }
    drawPath(corner, color, style = glyphStroke(2f))
}

/**
 * A way of filling, drawn in the [background] colour it will fill with: solid,
 * or lines of it a shade deeper, so pale washes still show on the tile.
 */
private fun DrawScope.fillGlyph(fill: FillStyle, color: Color, background: Color) {
    val box = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(u(5f), u(5f), u(19f), u(19f), CornerRadius(u(2.5f)))) }
    val lines = lerp(background, Color.Black, 0.22f)
    when (fill) {
        FillStyle.SOLID -> drawPath(box, background)
        else -> clipPath(box) {
            var x = -24f
            while (x < 24f) {
                drawLine(lines, at(x, 24f), at(x + 24f, 0f), u(1.4f))
                if (fill == FillStyle.CROSS_HATCH) drawLine(lines, at(x, 0f), at(x + 24f, 24f), u(1.4f))
                x += 4.2f
            }
        }
    }
    drawPath(box, color, style = glyphStroke(1.4f))
}

/** A short line with the head at its start or its end. */
private fun DrawScope.headGlyph(head: LineHead, atStart: Boolean, color: Color) {
    val tipX = if (atStart) 4.5f else 19.5f
    val tailX = if (atStart) 19.5f else 4.5f
    val back = if (atStart) 1f else -1f
    if (head == LineHead.NONE) {
        drawLine(color.copy(alpha = 0.55f), at(tipX - back * 1.5f, 12f), at(tailX, 12f), u(1.6f), StrokeCap.Round)
        // A small cross where a head would be.
        val c = at(tipX - back * 1.5f, 12f)
        val r = u(1.8f)
        drawLine(color, Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r), u(1.3f), StrokeCap.Round)
        drawLine(color, Offset(c.x - r, c.y + r), Offset(c.x + r, c.y - r), u(1.3f), StrokeCap.Round)
        return
    }
    drawLine(color, at(tipX, 12f), at(tailX, 12f), u(1.6f), StrokeCap.Round)
    when (head) {
        LineHead.ARROW -> {
            drawLine(color, at(tipX, 12f), at(tipX + back * 5f, 8f), u(1.6f), StrokeCap.Round)
            drawLine(color, at(tipX, 12f), at(tipX + back * 5f, 16f), u(1.6f), StrokeCap.Round)
        }
        LineHead.TRIANGLE -> {
            val triangle = Path().apply {
                moveTo(at(tipX, 12f).x, at(tipX, 12f).y)
                lineTo(at(tipX + back * 6f, 8.2f).x, at(tipX + back * 6f, 8.2f).y)
                lineTo(at(tipX + back * 6f, 15.8f).x, at(tipX + back * 6f, 15.8f).y)
                close()
            }
            drawPath(triangle, color)
        }
        LineHead.DOT -> drawCircle(color, u(2.8f), at(tipX + back * 1.5f, 12f))
        LineHead.BAR -> drawLine(color, at(tipX, 7.5f), at(tipX, 16.5f), u(1.6f), StrokeCap.Round)
        LineHead.NONE -> Unit
    }
}

/** The three kinds of arrow: straight, curved and elbowed, each pointing up and to the right. */
internal fun DrawScope.arrowTypeGlyph(type: LineType, color: Color) {
    val stroke = glyphStroke(1.7f)
    when (type) {
        LineType.STRAIGHT -> {
            drawLine(color, at(5.5f, 18.5f), at(18f, 6f), u(1.7f), StrokeCap.Round)
            arrowHead(at(18f, 6f), -45f, color)
        }
        LineType.CURVED -> {
            val path = Path().apply {
                moveTo(at(5.5f, 19f).x, at(5.5f, 19f).y)
                cubicTo(at(6f, 11f).x, at(6f, 11f).y, at(11f, 7f).x, at(11f, 7f).y, at(18.5f, 7f).x, at(18.5f, 7f).y)
            }
            drawPath(path, color, style = stroke)
            arrowHead(at(18.5f, 7f), 0f, color)
        }
        LineType.ELBOW -> {
            val path = Path().apply {
                moveTo(at(5f, 18.5f).x, at(5f, 18.5f).y)
                lineTo(at(11.5f, 18.5f).x, at(11.5f, 18.5f).y)
                lineTo(at(11.5f, 7f).x, at(11.5f, 7f).y)
                lineTo(at(18.5f, 7f).x, at(18.5f, 7f).y)
            }
            drawPath(path, color, style = stroke)
            arrowHead(at(18.5f, 7f), 0f, color)
        }
    }
}

/** An open arrowhead at [tip], pointing at [degrees] (0 is right, -90 is up). */
private fun DrawScope.arrowHead(tip: Offset, degrees: Float, color: Color) {
    val length = u(4.6f)
    for (side in floatArrayOf(-1f, 1f)) {
        val angle = Math.toRadians((degrees + 180f + side * 38f).toDouble())
        val end = Offset(tip.x + length * kotlin.math.cos(angle).toFloat(), tip.y + length * kotlin.math.sin(angle).toFloat())
        drawLine(color, tip, end, u(1.7f), StrokeCap.Round)
    }
}

/** The arrow types as tiles, for the card of the arrow tool. */
@Composable
internal fun ArrowTypeTiles(picked: LineType, onPick: (LineType) -> Unit) {
    Tiles(
        options = LineType.entries,
        picked = picked,
        label = { it.label() },
        glyph = { type, color -> arrowTypeGlyph(type, color) },
        onPick = onPick,
    )
}

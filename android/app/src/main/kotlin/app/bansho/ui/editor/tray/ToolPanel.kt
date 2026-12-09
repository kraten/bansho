package app.bansho.ui.editor.tray

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.bansho.R
import app.bansho.editor.Defaults
import app.bansho.editor.EraserMode
import app.bansho.editor.InkPreset
import app.bansho.editor.Tool
import app.bansho.editor.ToolState
import app.bansho.model.ShapeKind
import app.bansho.ui.components.IconAction
import app.bansho.ui.components.floatShadow
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.Tone
import kotlin.math.max
import kotlin.math.roundToInt

private val PanelMargin = 22.dp
private val PanelLabel = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
private val PanelValue = TextStyle(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)

/** The finest and widest line each tool may be set to, in page points. */
internal fun Tool.sizeRange(): ClosedFloatingPointRange<Float> = when (this) {
    Tool.HIGHLIGHTER -> 4f..36f
    Tool.SHAPE -> 0.4f..8f
    Tool.BALLPOINT -> 0.3f..5f
    // Letter sizes, in page points: from a footnote to a heading.
    Tool.TEXT -> 8f..96f
    else -> 0.3f..6f
}

/**
 * Everything that can be set about one tool, on a card that opens above the
 * tray: a picture of the line it will draw, its thickness to a fine degree,
 * its colours with the whole palette to swap them from, and whatever is
 * particular to the tool.
 */
@Composable
internal fun ToolPanel(
    tool: Tool,
    tools: ToolState,
    setTools: ((ToolState) -> ToolState) -> Unit,
    onClearPage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val position = remember(density) {
        with(density) { AbovePanelAnchor(gap = 20.dp.roundToPx(), margin = PanelMargin.roundToPx()) }
    }
    val roomAbove = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } - 176.dp
    val rise = rememberCardRise()
    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        // The margin is room for the card's shadow, which a popup would otherwise crop.
        Box(Modifier.padding(PanelMargin)) {
            Column(
                Modifier
                    .width(332.dp)
                    .heightIn(max = max(280f, roomAbove.value).dp)
                    .risingCard(rise)
                    .floatShadow(28.dp, drop = 8.dp, blur = 18.dp)
                    .background(Tone.Surface, Corners.Sheet)
                    .border(1.dp, Tone.Line, Corners.Sheet)
                    .clip(Corners.Sheet)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PanelHeader(tool.label(), onDismiss)
                when (tool) {
                    Tool.PEN, Tool.BALLPOINT, Tool.HIGHLIGHTER, Tool.SHAPE, Tool.TEXT -> {
                        val preset = tools.preset(tool) ?: return@Column
                        Preview { drawSample(tool, tools, preset) }
                        if (tool == Tool.SHAPE) {
                            ShapeCards(tools.shapeKind) { kind -> setTools { it.copy(shapeKind = kind) } }
                        }
                        Thickness(
                            label = stringResource(if (tool == Tool.TEXT) R.string.panel_text_size else R.string.panel_thickness),
                            whole = tool == Tool.TEXT,
                            value = preset.size,
                            range = tool.sizeRange(),
                            onChange = { size ->
                                setTools { it.withPreset(tool, preset.withSizeAt(preset.sizeIndex, size)) }
                            },
                        )
                        PanelRule()
                        Colours(
                            preset = preset,
                            palette = if (tool == Tool.HIGHLIGHTER) Defaults.HIGHLIGHT_PALETTE else Defaults.PALETTE,
                            onPick = { index -> setTools { it.withPreset(tool, preset.copy(colorIndex = index)) } },
                            onSwap = { argb ->
                                setTools { it.withPreset(tool, preset.withColorAt(preset.colorIndex, argb)) }
                            },
                        )
                    }
                    Tool.ERASER -> {
                        Preview { drawEraserSample(tools) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.panel_size),
                                style = PanelLabel,
                                color = Tone.Body,
                                modifier = Modifier.weight(1f),
                            )
                            StepSlider(
                                names = List(ToolState.ERASER_RADII.size) { stringResource(R.string.eraser_size, it + 1) },
                                picked = tools.eraserSizeIndex,
                                onPick = { index -> setTools { it.copy(eraserSizeIndex = index) } },
                            )
                        }
                        SwitchRow(
                            label = stringResource(R.string.panel_erase_whole),
                            checked = tools.eraserMode == EraserMode.STROKE,
                            onChange = { whole ->
                                setTools { it.copy(eraserMode = if (whole) EraserMode.STROKE else EraserMode.PRECISE) }
                            },
                        )
                        PanelRule()
                        Text(
                            stringResource(R.string.panel_clear_page),
                            style = PanelLabel,
                            color = Tone.Danger,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(Corners.Control)
                                .clickable(role = Role.Button) {
                                    onClearPage()
                                    onDismiss()
                                }
                                .padding(vertical = 12.dp),
                        )
                    }
                    Tool.LASSO -> Unit
                }
            }
        }
    }
}

@Composable
private fun PanelHeader(title: String, onClose: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(44.dp)) {
        Text(
            title,
            style = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
            color = Tone.Ink,
            modifier = Modifier.align(Alignment.Center),
        )
        val label = stringResource(R.string.panel_close)
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .size(32.dp)
                .background(Tone.Field, CircleShape)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = label, onClick = onClose)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(BanshoIcons.Close, contentDescription = null, tint = Tone.Body, modifier = Modifier.size(16.dp))
        }
    }
}

/** A window onto dotted paper, in which the tool shows what it will do. */
@Composable
private fun Preview(draw: DrawScope.() -> Unit) {
    Canvas(Modifier.fillMaxWidth().height(80.dp).clip(Corners.Control).background(Tone.Surface)) {
        val pitch = 22.dp.toPx()
        val dot = 1.1.dp.toPx()
        var y = pitch / 2f
        while (y < size.height) {
            var x = pitch / 2f
            while (x < size.width) {
                drawCircle(Tone.Line, dot, Offset(x, y))
                x += pitch
            }
            y += pitch
        }
        draw()
    }
}

/** How many dp one page point is drawn as in a preview: about what it measures on a page at rest. */
private const val POINT_IN_DP = 1.35f

private fun DrawScope.drawSample(tool: Tool, tools: ToolState, preset: InkPreset) {
    val color = Color(preset.color)
    if (tool == Tool.TEXT) {
        drawTextSample(color, preset.size)
        return
    }
    val weight = (preset.size * POINT_IN_DP).dp.toPx()
    if (tool == Tool.SHAPE) {
        drawShapeSample(tools.shapeKind, color, weight)
        return
    }
    val left = size.width * 0.2f
    val right = size.width * 0.8f
    val mid = size.height / 2f
    val swing = size.height * 0.26f
    val wave = Path().apply {
        moveTo(left, mid + swing * 0.5f)
        cubicTo(
            left + (right - left) * 0.3f, mid - swing * 1.6f,
            left + (right - left) * 0.5f, mid - swing * 1.2f,
            left + (right - left) * 0.62f, mid + swing * 0.6f,
        )
        cubicTo(
            left + (right - left) * 0.7f, mid + swing * 1.5f,
            left + (right - left) * 0.86f, mid + swing * 0.9f,
            right, mid,
        )
    }
    val highlighter = tool == Tool.HIGHLIGHTER
    drawPath(
        wave,
        color = if (highlighter) color.copy(alpha = 0.55f) else color,
        style = Stroke(
            width = weight,
            cap = if (highlighter) StrokeCap.Butt else StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
    )
}

/** Words at the size and in the colour they will be typed, as large as the window allows. */
private fun DrawScope.drawTextSample(color: Color, size: Float) {
    val paint = android.text.TextPaint(android.text.TextPaint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        textSize = (size * POINT_IN_DP).dp.toPx().coerceAtMost(this@drawTextSample.size.height * 0.62f)
        typeface = android.graphics.Typeface.DEFAULT
    }
    val words = TextSample
    val width = paint.measureText(words).coerceAtMost(this.size.width * 0.9f)
    val x = (this.size.width - width) / 2f
    val y = this.size.height / 2f - (paint.descent() + paint.ascent()) / 2f
    drawIntoCanvas { it.nativeCanvas.drawText(words, x, y, paint) }
}

/** What the text tool's card writes to show its size and colour. */
private const val TextSample = "Aa Bb Cc"

private fun DrawScope.drawShapeSample(kind: ShapeKind, color: Color, weight: Float) {
    val box = Size(size.height * 1.1f, size.height * 0.58f)
    val origin = Offset((size.width - box.width) / 2f, (size.height - box.height) / 2f)
    val stroke = Stroke(weight, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val start = Offset(origin.x, origin.y + box.height)
    val end = Offset(origin.x + box.width, origin.y)
    when (kind) {
        ShapeKind.LINE -> drawLine(color, start, end, weight, StrokeCap.Round)
        ShapeKind.ARROW -> {
            drawLine(color, start, end, weight, StrokeCap.Round)
            val reach = 13.dp.toPx()
            val head = Path().apply {
                moveTo(end.x - reach, end.y)
                lineTo(end.x, end.y)
                lineTo(end.x, end.y + reach)
            }
            drawPath(head, color, style = stroke)
        }
        ShapeKind.RECTANGLE -> drawRect(color, origin, box, style = stroke)
        ShapeKind.ELLIPSE -> drawOval(color, origin, box, style = stroke)
        ShapeKind.TRIANGLE -> {
            val path = Path().apply {
                moveTo(origin.x + box.width / 2f, origin.y)
                lineTo(origin.x + box.width, origin.y + box.height)
                lineTo(origin.x, origin.y + box.height)
                close()
            }
            drawPath(path, color, style = stroke)
        }
    }
}

private fun DrawScope.drawEraserSample(tools: ToolState) {
    val radius = (tools.eraserRadius * POINT_IN_DP).dp.toPx()
    drawCircle(Tone.AccentSoft, radius, center)
    drawCircle(Tone.Accent, radius, center, style = Stroke(2.dp.toPx()))
}

/** A value in a quiet pill, as the figure beside a setting. */
@Composable
private fun ValuePill(text: String) {
    Box(
        Modifier.background(Tone.Field, Corners.Pill).padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = PanelValue, color = Tone.Ink)
    }
}

/** Thickness to a fine degree: its figure, and a slider with a step down and a step up at its ends. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Thickness(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    whole: Boolean = false,
) {
    val step = (range.endInclusive - range.start) / 40f
    val locale = LocalConfiguration.current.locales[0]
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = PanelLabel, color = Tone.Body, modifier = Modifier.weight(1f))
            ValuePill(String.format(locale, if (whole) "%.0f" else "%.1f", value))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconAction(
                BanshoIcons.Minus,
                stringResource(R.string.panel_thinner),
                onClick = { onChange((value - step).coerceIn(range)) },
                enabled = value > range.start,
            )
            // Positional: value, steps (0 means continuous), range.
            val slider = rememberSliderState(value.coerceIn(range), 0, range)
            // The steps at either end move the value from outside; the slider follows.
            SideEffect { if (slider.value != value.coerceIn(range)) slider.value = value.coerceIn(range) }
            Slider(
                state = slider,
                onValueChange = { moved ->
                    slider.value = moved
                    onChange(moved)
                },
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                colors = SliderDefaults.colors(
                    thumbColor = Tone.Accent,
                    activeTrackColor = Tone.Accent,
                    inactiveTrackColor = Tone.AccentSoft,
                ),
            )
            IconAction(
                BanshoIcons.Plus,
                stringResource(R.string.panel_thicker),
                onClick = { onChange((value + step).coerceIn(range)) },
                enabled = value < range.endInclusive,
            )
        }
    }
}

@Composable
private fun PanelRule() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Tone.Line))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = PanelLabel, color = Tone.Body, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.semantics { contentDescription = label },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Tone.OnAccent,
                checkedTrackColor = Tone.Accent,
                uncheckedThumbColor = Tone.Quiet,
                uncheckedTrackColor = Tone.Field,
                uncheckedBorderColor = Tone.Quiet,
            ),
        )
    }
}

/** The shapes, as cards to choose from. The one in hand is outlined and tinted. */
@Composable
private fun ShapeCards(picked: ShapeKind, onPick: (ShapeKind) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (kind in ShapeKind.entries) {
            val chosen = kind == picked
            val name = kind.label()
            Box(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .background(if (chosen) Tone.AccentSoft else Tone.Surface, Corners.Control)
                    .border(if (chosen) 2.dp else 1.dp, if (chosen) Tone.Accent else Tone.Line, Corners.Control)
                    .clip(Corners.Control)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.RadioButton,
                    ) { onPick(kind) }
                    .semantics {
                        contentDescription = name
                        selected = chosen
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(22.dp)) { shapeGlyph(kind, if (chosen) Tone.Accent else Tone.Body) }
            }
        }
    }
}

/**
 * The colours a tool keeps at hand, and under them the whole palette: a tap
 * there swaps the colour in use for another.
 */
@Composable
private fun Colours(preset: InkPreset, palette: List<Int>, onPick: (Int) -> Unit, onSwap: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.panel_colour), style = PanelLabel, color = Tone.Body)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            preset.colors.withIndex().chunked(PANEL_COLUMNS).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for ((index, argb) in row) {
                        ColourDot(
                            color = Color(argb),
                            picked = index == preset.colorIndex,
                            label = stringResource(R.string.tool_colour, index + 1),
                            onClick = { onPick(index) },
                            dot = 30.dp,
                        )
                    }
                }
            }
        }
        Text(
            stringResource(R.string.panel_swap),
            style = PanelValue,
            color = Tone.Quiet,
            modifier = Modifier.padding(top = 6.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            palette.withIndex().chunked(PANEL_COLUMNS).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for ((index, argb) in row) {
                        ColourDot(
                            color = Color(argb),
                            picked = argb == preset.color,
                            label = stringResource(R.string.tool_palette_colour, index + 1),
                            onClick = { onSwap(argb) },
                            dot = 24.dp,
                        )
                    }
                }
            }
        }
    }
}

private const val PANEL_COLUMNS = 5

/** Stands the panel above the tray, its right edge over the button that opened it, inside the window. */
private class AbovePanelAnchor(private val gap: Int, private val margin: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val wanted = anchorBounds.right - popupContentSize.width + margin + (anchorBounds.width * 0.5f).roundToInt()
        val x = wanted.coerceIn(-margin + 12, max(-margin + 12, windowSize.width - popupContentSize.width + margin - 12))
        val y = anchorBounds.top - gap - popupContentSize.height + margin
        return IntOffset(x, max(0, y))
    }
}

package app.bansho.ui.editor.tray

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bansho.R
import java.util.Locale

/** The hues round the wheel, red to red, for the hue bar. */
private val Hues = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { Color.hsv(it, 1f, 1f) }

private val FieldHeight = 128.dp
private val HueHeight = 26.dp

/**
 * The way to any colour, at the end of a row of colours: a dot ringed in
 * every hue. When the colour in use is not one of the row's, it is that
 * colour, ringed, and it counts as the one picked.
 */
@Composable
internal fun AnyColourDot(current: Int, offered: Boolean, open: Boolean, onClick: () -> Unit, dot: Dp = 24.dp) {
    val label = stringResource(if (open) R.string.colour_any_close else R.string.colour_any)
    val custom = !offered
    Canvas(
        Modifier
            .size(dot + 4.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
                selected = custom
            },
    ) {
        val radius = dot.toPx() / 2f
        val band = (radius * 0.3f).coerceAtLeast(2.dp.toPx())
        drawCircle(Brush.sweepGradient(Hues, center), radius - band / 2f, style = Stroke(band))
        drawCircle(if (custom) Color(current) else TrayColors.Panel, radius - band - 1.dp.toPx())
        if (custom) {
            val ring = 1.5.dp.toPx()
            drawCircle(TrayColors.Primary, radius + 5.5.dp.toPx() - ring / 2f, style = Stroke(ring))
        }
    }
}

/**
 * Any colour at all, for when a palette has not got it: a field of the
 * shades of one hue, light to the left, dark below, the hues beneath it, and
 * the colour so far beside its code. The colour is given to [onPick] when the
 * pen or finger lifts, so a drag across the field is one change, not dozens.
 */
@Composable
internal fun ColourPicker(initial: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    var hue by remember { mutableFloatStateOf(0f) }
    var saturation by remember { mutableFloatStateOf(0f) }
    var value by remember { mutableFloatStateOf(0f) }
    val chosen = Color.hsv(hue, saturation, value)
    // Taken from outside only when it differs from what is shown, so a grey keeps the hue it was made from.
    LaunchedEffect(initial) {
        if (chosen.toArgb() != initial) {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(initial, hsv)
            hue = hsv[0]
            saturation = hsv[1]
            value = hsv[2]
        }
    }
    val pick by rememberUpdatedState { onPick(Color.hsv(hue, saturation, value).toArgb()) }
    val code = hexOf(chosen)
    val fieldLabel = stringResource(R.string.colour_field)
    val hueLabel = stringResource(R.string.colour_hue)

    Column(modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(FieldHeight)
                .semantics {
                    contentDescription = fieldLabel
                    stateDescription = code
                }
                .pointerInput(Unit) {
                    track(
                        onMove = { at ->
                            saturation = (at.x / size.width).coerceIn(0f, 1f)
                            value = 1f - (at.y / size.height).coerceIn(0f, 1f)
                        },
                        onLift = { pick() },
                    )
                },
        ) {
            val corner = CornerRadius(10.dp.toPx())
            val field = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, corner))
            }
            clipPath(field) {
                drawRect(Color.hsv(hue, 1f, 1f))
                drawRect(Brush.horizontalGradient(listOf(Color.White, Color.White.copy(alpha = 0f))))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            }
            drawPath(field, TrayColors.DotEdge, style = Stroke(1.dp.toPx()))
            thumb(Offset(saturation * size.width, (1f - value) * size.height), chosen)
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(HueHeight)
                .semantics {
                    contentDescription = hueLabel
                    stateDescription = "${hue.toInt()}°"
                }
                .pointerInput(Unit) {
                    track(
                        onMove = { at -> hue = (at.x / size.width).coerceIn(0f, 1f) * 359.9f },
                        onLift = { pick() },
                    )
                },
        ) {
            val bar = 12.dp.toPx()
            val top = (size.height - bar) / 2f
            drawRoundRect(
                Brush.horizontalGradient(Hues),
                topLeft = Offset(0f, top),
                size = Size(size.width, bar),
                cornerRadius = CornerRadius(bar / 2f),
            )
            thumb(Offset(hue / 360f * size.width, size.height / 2f), Color.hsv(hue, 1f, 1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Canvas(Modifier.size(22.dp)) {
                drawCircle(chosen)
                drawCircle(TrayColors.DotEdge, size.minDimension / 2f - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
            }
            Text(
                code,
                style = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
                color = TrayColors.Text,
            )
        }
    }
}

/** A ring on the field or the bar where the colour is: white, with a thin dark edge so it shows on white. */
private fun DrawScope.thumb(at: Offset, fill: Color) {
    val radius = 9.dp.toPx()
    drawCircle(fill, radius, at)
    drawCircle(Color.White, radius, at, style = Stroke(2.5.dp.toPx()))
    drawCircle(Color.Black.copy(alpha = 0.28f), radius + 1.75.dp.toPx(), at, style = Stroke(1.dp.toPx()))
}

/** Follows one finger or pen from down to lift, keeping the drag for itself so nothing scrolls under it. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.track(onMove: (Offset) -> Unit, onLift: () -> Unit) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        onMove(down.position)
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            change.consume()
            onMove(change.position)
        }
        onLift()
    }
}

private fun hexOf(colour: Color): String = String.format(Locale.ROOT, "#%06X", colour.toArgb() and 0xFFFFFF)

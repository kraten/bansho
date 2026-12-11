package app.bansho.ui.library

import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import app.bansho.ui.theme.CoverColors
import app.bansho.ui.theme.Tone
import kotlin.random.Random

/**
 * Where in its drift the wash is held, 0 to 1, for a picture of the screen.
 * Null lets it drift.
 */
internal val LocalWashHeld = staticCompositionLocalOf<Float?> { null }

/** How far down the screen the colour reaches, from the very top. */
private val HeadWashHeight = 300.dp

/** At most this many colours, so each keeps a field of its own. */
private const val MOST_COLOURS = 4

/**
 * The head of the library, washed in the colours of what is on the shelf:
 * a soft field of each, hung from above the top edge, laid round the colour
 * wheel so neighbours blend cleanly, with a fine grain so the falloff never
 * bands. It is the library's own, so no two look alike, and it changes as the
 * shelf does. It belongs to the page, so it slides away with the shelf, at
 * half the shelf's pace, and is gone well before the second row.
 */
@Composable
internal fun HeadArtLayer(colours: List<Color>, scrolledBy: () -> Float) {
    val night = Tone.isDark
    // The fields drift, slowly enough to be felt more than watched, unless the system's animations are off.
    val context = LocalContext.current
    val still = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val held = LocalWashHeld.current
    val drift = if (still || held != null) {
        null
    } else {
        rememberInfiniteTransition(label = "wash").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(DRIFT_MILLIS, easing = LinearEasing)),
            label = "drift",
        )
    }
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(HeadWashHeight)
            .graphicsLayer {
                val gone = (scrolledBy() / size.height).coerceIn(0f, 1f)
                translationY = -gone * size.height * 0.5f
                alpha = 1f - gone
                // Drawn apart from the screen, so the fade can take the colour away with it.
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithCache {
                val fields = fieldsFor(colours)
                val grain = grainBrush()
                val fade = Brush.verticalGradient(
                    0f to Color.Black,
                    0.30f to Color.Black,
                    0.45f to Color.Black.copy(alpha = 0.86f),
                    0.57f to Color.Black.copy(alpha = 0.64f),
                    0.68f to Color.Black.copy(alpha = 0.40f),
                    0.78f to Color.Black.copy(alpha = 0.20f),
                    0.87f to Color.Black.copy(alpha = 0.07f),
                    0.94f to Color.Black.copy(alpha = 0.015f),
                    1f to Color.Transparent,
                )
                val brushes = fields.map { fieldBrush(it, if (night) 0.30f else 0.42f, night) }
                onDrawBehind {
                    // Read here, so the drift redraws the wash and recomposes nothing.
                    val turn = (drift?.value ?: held ?: 0f) * 2f * PI.toFloat()
                    fields.forEachIndexed { index, field -> drawField(field, brushes[index], turn, index) }
                    drawRect(grain, alpha = if (night) 0.035f else 0.045f)
                    drawRect(fade, blendMode = BlendMode.DstIn)
                }
            },
    )
}

/**
 * The colours the head is washed with: those of the notebooks and folders
 * first on the shelf, taken in turn from each so neither takes every place,
 * each once, at most four, in order round the colour wheel. An empty shelf
 * has two of the cover colours, so a new library is not bare.
 */
internal fun headColoursOf(state: LibraryUiState): List<Color> {
    val picked = LinkedHashSet<Color>()
    val notebooks = state.notebooks.map { CoverColors[it.notebook.cover.mod(CoverColors.size)] }
    val folders = state.folders.map { it.folder.tint().back }
    for (index in 0 until maxOf(notebooks.size, folders.size)) {
        notebooks.getOrNull(index)?.let { picked += it }
        folders.getOrNull(index)?.let { picked += it }
        if (picked.size >= MOST_COLOURS) break
    }
    if (picked.isEmpty()) {
        picked += CoverColors[2]
        picked += CoverColors[3]
    }
    return picked.take(MOST_COLOURS).sortedBy { hueOf(it) }
}

/** Where a colour sits round the wheel, 0 to 360, red first. */
internal fun hueOf(colour: Color): Float {
    val high = maxOf(colour.red, colour.green, colour.blue)
    val low = minOf(colour.red, colour.green, colour.blue)
    val span = high - low
    if (span == 0f) return 0f
    val hue = when (high) {
        colour.red -> ((colour.green - colour.blue) / span).mod(6f)
        colour.green -> (colour.blue - colour.red) / span + 2f
        else -> (colour.red - colour.green) / span + 4f
    }
    return hue * 60f
}

/** One colour's field, an ellipse hung from above the top edge. */
private class Field(val colour: Color, val centre: Offset, val radiusX: Float, val radiusY: Float)

/** Where the fields hang across the width, for one to four colours. */
private val Spreads = listOf(
    listOf(0.64f),
    listOf(0.46f, 0.82f),
    listOf(0.34f, 0.62f, 0.88f),
    listOf(0.20f, 0.44f, 0.68f, 0.90f),
)

private fun CacheDrawScope.fieldsFor(colours: List<Color>): List<Field> {
    if (colours.isEmpty()) return emptyList()
    val shown = colours.take(Spreads.size)
    val spread = Spreads[shown.size - 1]
    return shown.mapIndexed { index, colour ->
        Field(
            colour = colour,
            centre = Offset(size.width * spread[index], (-36).dp.toPx()),
            // Narrower when there are more, so each meets only its neighbours.
            radiusX = size.width * if (shown.size > 2) 0.28f else 0.34f,
            radiusY = 236.dp.toPx(),
        )
    }
}

/** By night a colour is lifted toward the ink, so it glows rather than muddies the dark. */
private fun Color.liftedForNight(): Color = lerp(this, Color.White, 0.35f)

private fun fieldBrush(field: Field, strength: Float, night: Boolean): Brush {
    val colour = if (night) field.colour.liftedForNight() else field.colour
    return Brush.radialGradient(
        0f to colour.copy(alpha = strength),
        0.25f to colour.copy(alpha = strength * 0.86f),
        0.45f to colour.copy(alpha = strength * 0.60f),
        0.62f to colour.copy(alpha = strength * 0.34f),
        0.78f to colour.copy(alpha = strength * 0.13f),
        0.90f to colour.copy(alpha = strength * 0.035f),
        1f to colour.copy(alpha = 0f),
        center = field.centre,
        radius = field.radiusX,
    )
}

/** One full drift of the wash: long, so it is felt more than watched. */
private const val DRIFT_MILLIS = 32_000

/**
 * Draws a field where the drift has carried it at [turn], a full circle per
 * drift. Each field sways across and bobs on a beat of its own, out of step
 * with its neighbours, and breathes a little stronger and weaker; every motion
 * is a whole number of waves per drift, so the loop has no seam.
 */
private fun DrawScope.drawField(field: Field, brush: Brush, turn: Float, index: Int) {
    val step = index * 1.9f
    val across = sin(turn + step) * size.width * 0.035f
    val down = cos(turn * 2f + step) * 10.dp.toPx()
    val breath = 0.9f + 0.1f * sin(turn + step + 1.2f)
    translate(across, down) {
        scale(1f, field.radiusY / field.radiusX, pivot = field.centre) {
            drawCircle(brush, field.radiusX, field.centre, alpha = breath)
        }
    }
}

/** A tile of fine grain, light and dark specks, repeated over the colour so its falloff never bands. */
private fun grainBrush(): Brush {
    val side = 128
    val random = Random(7)
    val pixels = IntArray(side * side) {
        val speck = if (random.nextBoolean()) 0xFFFFFF else 0x000000
        (random.nextInt(256) shl 24) or speck
    }
    val bitmap = Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
    return ShaderBrush(ImageShader(bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}

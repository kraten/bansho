package app.bansho.ui.library

import android.graphics.Bitmap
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
                onDrawBehind {
                    val strength = if (night) 0.30f else 0.42f
                    fields.forEach { drawField(it, strength, night) }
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

private fun DrawScope.drawField(field: Field, strength: Float, night: Boolean) {
    val colour = if (night) field.colour.liftedForNight() else field.colour
    val brush = Brush.radialGradient(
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
    scale(1f, field.radiusY / field.radiusX, pivot = field.centre) {
        drawCircle(brush, field.radiusX, field.centre)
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

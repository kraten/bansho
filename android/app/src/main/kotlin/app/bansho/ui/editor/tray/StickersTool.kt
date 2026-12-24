package app.bansho.ui.editor.tray

import android.graphics.BlurMaskFilter
import android.graphics.Canvas as PlatformCanvas
import android.graphics.Color as PlatformColor
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import app.bansho.R
import app.bansho.stickers.StickerArt
import app.bansho.stickers.StickerMarks
import app.bansho.stickers.StickerSource
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Where the sticker and the arrow stand, each in a slot of its own, in units
 * measured from the middle of its slot. Like every tool in the tray they stand
 * with their lower ends below its edge, and rise a little when pointed at.
 */
internal object StickerStand {
    const val FACE = 0
    const val ARROW = 1

    /**
     * The width of each one's slot. With where each stands in it, they keep the
     * gaps even: about ten points from the table before the sticker, between the
     * sticker and the arrow, and from the arrow to the tray's end.
     */
    fun width(which: Int): Dp = if (which == FACE) 85.dp else 59.dp

    // The sticker is a pig drawn in the middle of a square, looking over an edge of its own
    // that lies 78 parts in 100 down the square. That edge is kept under the tray's.
    private const val FACE_SIDE = 80f
    private const val FACE_X = 1f
    private const val FACE_TOP = -22f
    private const val ARROW_SIDE = 42f
    private const val ARROW_X = -2f
    private const val ARROW_TOP = -4f

    /** How far either rises when it is pointed at, or while its card is open. */
    private const val RISE = 8f

    fun side(which: Int): Float = if (which == FACE) FACE_SIDE else ARROW_SIDE

    fun left(which: Int): Float = if (which == FACE) FACE_X - FACE_SIDE / 2f else ARROW_X - ARROW_SIDE / 2f

    fun top(which: Int, lift: Float): Float = (if (which == FACE) FACE_TOP else ARROW_TOP) - RISE * lift
}

/**
 * The sticker or the arrow, standing in its own slot of the tray, shown as a
 * sticker cut from its sheet. It is not a tool to hold: touching it opens its
 * card, the stickers or the arrows. It rises when a pen points at it, a finger
 * presses it, or its card is open, and the arrow while arrows are drawn. The
 * arrow is drawn in the colour arrows are placed in, the way a pen in the
 * tray shows its ink.
 *
 * @param which [StickerStand.FACE] or [StickerStand.ARROW].
 * @param panel its card, composed here while it is open so that it stands over this slot.
 */
@Composable
internal fun StickersTool(
    which: Int,
    open: Boolean,
    arrowTint: Int,
    stickers: StickerSource,
    onOpen: () -> Unit,
    holding: Boolean = false,
    panel: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    var putDown by rememberPutDown(hovered)
    val lift by animateFloatAsState(
        targetValue = if (open || holding || pressed || (hovered && !putDown)) 1f else 0f,
        animationSpec = tween(300, easing = EaseInOut),
        label = "sticker lift",
    )
    val patch by animateFloatAsState(if (open) 1f else 0f, tween(200), label = "stickers patch")
    val label = stringResource(if (which == StickerStand.FACE) R.string.tray_stickers else R.string.tray_arrows)
    // The drawing is read when the app starts, so it is nearly always in hand already.
    val art by produceState(
        if (which == StickerStand.FACE) stickers.cached(StickerMarks.FACE) else stickers.cached(StickerMarks.ARROW, arrowTint),
        stickers,
        arrowTint,
    ) {
        value = if (which == StickerStand.FACE) stickers.load(StickerMarks.FACE) else stickers.load(StickerMarks.ARROW, arrowTint)
    }
    // Shown as a sticker cut from its sheet: a white border round it and a soft shadow under it.
    val cut = rememberDieCut(art, which)

    Box(Modifier.fillMaxHeight()) {
        Box(
            Modifier
                .width(StickerStand.width(which))
                .fillMaxHeight()
                .slotShade { patch }
                .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                    putDown = holding && hovered
                    onOpen()
                }
                .semantics {
                    contentDescription = label
                    selected = open
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val drawn = art
                when {
                    cut != null -> stand(cut, which, lift)
                    // Until its cut-out is ready, the bare drawing stands in for it.
                    drawn != null -> stand(drawn, which, lift)
                }
            }
        }
        // The card is a child of the tool it belongs to, so it opens standing over that tool.
        if (open) panel()
    }
}

/** Draws the sticker or the arrow in its place in the slot, fitted whole into its square. */
private fun DrawScope.stand(art: StickerArt, which: Int, lift: Float) {
    val unit = 1.dp.toPx()
    val side = StickerStand.side(which) * unit
    val scale = min(side / art.width, side / art.height)
    val drawnWidth = art.width * scale
    val drawnHeight = art.height * scale
    val left = size.width / 2f + StickerStand.left(which) * unit + (side - drawnWidth) / 2f
    val top = size.height / 2f + StickerStand.top(which, lift) * unit + (side - drawnHeight) / 2f
    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.drawPicture(art.picture, RectF(left, top, left + drawnWidth, top + drawnHeight))
    }
}

/** A drawing made into a sticker, with the room its border and shadow take on every side. */
private class DieCut(val image: ImageBitmap, val margin: Int)

/** Draws the sticker or the arrow, cut out as a sticker, in its place in the slot. */
private fun DrawScope.stand(cut: DieCut, which: Int, lift: Float) {
    val unit = 1.dp.toPx()
    val left = size.width / 2f + StickerStand.left(which) * unit - cut.margin
    val top = size.height / 2f + StickerStand.top(which, lift) * unit - cut.margin
    // Whole pixels across, so the cut-out is never smeared sideways; it may rest between two up and down as it rises.
    drawImage(cut.image, topLeft = Offset(left.roundToInt().toFloat(), top))
}

/**
 * The drawing for the sticker or the arrow as a sticker cut from its sheet. It is made
 * once for the size it stands at, and kept. It is small, a few milliseconds'
 * work, so it is made at once: the tray is whole from its first frame, with
 * nothing popping in a moment later.
 */
@Composable
private fun rememberDieCut(art: StickerArt?, which: Int): DieCut? {
    val density = LocalDensity.current.density
    return remember(art, which, density) {
        art?.let {
            dieCut(
                art = it,
                side = (StickerStand.side(which) * density).roundToInt(),
                border = BORDER * density,
                blur = SHADOW_BLUR * density,
                drop = SHADOW_DROP * density,
            )
        }
    }
}

private const val BORDER = 2.5f
private const val SHADOW_BLUR = 3.5f
private const val SHADOW_DROP = 1.5f
private const val SHADOW_COLOR = 0x38101828

/**
 * Makes a sticker of a drawing: the drawing itself, on a white sheet that
 * follows its outline a little way out, with a soft shadow falling straight
 * down from the sheet. This is how a sticker cut from its backing looks, and
 * how the tools beside it in the tray are lit.
 *
 * @param side the square the drawing is fitted into, in pixels.
 */
private fun dieCut(art: StickerArt, side: Int, border: Float, blur: Float, drop: Float): DieCut {
    val margin = ceil(border + blur + drop).toInt() + 1
    val extent = side + margin * 2
    val scale = min(side / art.width, side / art.height)
    val drawnWidth = art.width * scale
    val drawnHeight = art.height * scale
    val left = margin + (side - drawnWidth) / 2f
    val top = margin + (side - drawnHeight) / 2f

    val drawing = createBitmap(extent, extent)
    PlatformCanvas(drawing).drawPicture(art.picture, RectF(left, top, left + drawnWidth, top + drawnHeight))

    // The sheet: the drawing's own outline in white, stamped round a small circle so that it grows by the border.
    val outline = drawing.extractAlpha()
    val white = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = PlatformColor.WHITE }
    val sheet = createBitmap(extent, extent)
    val onSheet = PlatformCanvas(sheet)
    val stamps = 28
    for (stamp in 0 until stamps) {
        val angle = 2.0 * PI * stamp / stamps
        onSheet.drawBitmap(outline, (cos(angle) * border).toFloat(), (sin(angle) * border).toFloat(), white)
    }
    onSheet.drawBitmap(outline, 0f, 0f, white)

    // The shadow: the sheet's outline, blurred and let fall.
    val offset = IntArray(2)
    val soft = Paint().apply { maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) }
    val shadow = sheet.extractAlpha(soft, offset)
    val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SHADOW_COLOR }

    val result = createBitmap(extent, extent)
    val canvas = PlatformCanvas(result)
    canvas.drawBitmap(shadow, offset[0].toFloat(), offset[1] + drop, shade)
    canvas.drawBitmap(sheet, 0f, 0f, null)
    canvas.drawBitmap(drawing, 0f, 0f, null)
    outline.recycle()
    shadow.recycle()
    sheet.recycle()
    drawing.recycle()
    return DieCut(result.asImageBitmap(), margin)
}

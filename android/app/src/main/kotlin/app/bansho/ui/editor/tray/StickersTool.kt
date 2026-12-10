package app.bansho.ui.editor.tray

import android.graphics.BlurMaskFilter
import android.graphics.Canvas as PlatformCanvas
import android.graphics.Color as PlatformColor
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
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
 * Where the two things in the stickers slot stand, in units measured from the
 * middle of the slot: a sticker to the left, an arrow to its right and a
 * little in front. Like every tool in the tray they stand with their lower
 * ends below its edge, and rise a little when pointed at. The drawing and the
 * test for which of them a pen is over share these.
 */
internal object StickerStand {
    const val FACE = 0
    const val ARROW = 1

    /**
     * The slot is a little wider than the others, to hold two things side by side. Its width and
     * where the two stand in it are set so that the gap from the shapes before it and the gap to
     * the paper cards after it are the same, and as wide as the one between the eraser and the
     * shapes: about ten points between drawings.
     */
    val Width = 110.dp

    // The sticker is a pig drawn in the middle of a square, looking over an edge of its own
    // that lies 78 parts in 100 down the square. That edge is kept under the tray's.
    private const val FACE_SIDE = 80f
    private const val FACE_X = -24.75f
    private const val FACE_TOP = -22f
    private const val ARROW_SIDE = 42f
    private const val ARROW_X = 25.25f
    private const val ARROW_TOP = -4f

    /** How far either of them rises when it is pointed at, or when its part of the panel is open. */
    private const val RISE = 8f

    /** Left of this line a touch is for the sticker, right of it for the arrow. */
    private const val DIVIDE = 5.25f

    fun side(which: Int): Float = if (which == FACE) FACE_SIDE else ARROW_SIDE

    fun left(which: Int): Float = if (which == FACE) FACE_X - FACE_SIDE / 2f else ARROW_X - ARROW_SIDE / 2f

    fun top(which: Int, lift: Float): Float = (if (which == FACE) FACE_TOP else ARROW_TOP) - RISE * lift

    /** Which of the two a point of the slot belongs to. Every point belongs to one of them. */
    fun at(x: Float): Int = if (x < DIVIDE) FACE else ARROW
}

/**
 * The stickers tool: a sticker and an arrow standing in one slot of the tray.
 * It is not a tool to hold. Touching it opens the panel of stickers and
 * arrows: the sticker opens it at the stickers, the arrow at the arrows. Each
 * of the two rises when a pen is pointed at it, and the arrow is drawn in the
 * colour arrows are placed in, the way a pen in the tray shows its ink.
 *
 * @param shown which of the two has its part of the panel open, or -1 while
 *   the panel is shut.
 * @param onOpen called with [StickerStand.FACE] or [StickerStand.ARROW], or
 *   with -1 when it is opened by a screen reader, which has no place to point.
 * @param panel the panel itself, composed while it is open so that it stands
 *   over this tool.
 */
@Composable
internal fun StickersTool(
    shown: Int,
    arrowTint: Int,
    stickers: StickerSource,
    onOpen: (which: Int) -> Unit,
    holding: Int = -1,
    panel: @Composable () -> Unit,
) {
    val density = LocalDensity.current.density
    val open = shown >= 0
    var hovered by remember { mutableIntStateOf(-1) }
    var pressed by remember { mutableIntStateOf(-1) }
    val lifts = List(2) { which ->
        animateFloatAsState(
            targetValue = if (which == hovered || which == pressed || which == shown || which == holding) 1f else 0f,
            animationSpec = tween(300, easing = EaseInOut),
            label = "sticker lift",
        )
    }
    val front = when {
        pressed >= 0 -> pressed
        hovered >= 0 -> hovered
        else -> shown
    }
    val currentOnOpen by rememberUpdatedState(onOpen)
    val patch by animateColorAsState(
        targetValue = if (open) TrayColors.Hover else Color.Transparent,
        animationSpec = tween(200),
        label = "stickers patch",
    )
    val label = stringResource(R.string.tray_stickers)
    // Both drawings are read when the app starts, so they are nearly always in hand already.
    val face by produceState(stickers.cached(StickerMarks.FACE), stickers) {
        value = stickers.load(StickerMarks.FACE)
    }
    val arrow by produceState(stickers.cached(StickerMarks.ARROW, arrowTint), stickers, arrowTint) {
        value = stickers.load(StickerMarks.ARROW, arrowTint)
    }
    // Each is shown as a sticker cut from its sheet: a white border round it and a soft shadow under it.
    val cuts = listOf(rememberDieCut(face, StickerStand.FACE), rememberDieCut(arrow, StickerStand.ARROW))

    fun at(position: Offset, size: IntSize): Int = StickerStand.at((position.x - size.width / 2f) / density)

    Box(Modifier.fillMaxHeight()) {
        Box(
            Modifier
                .width(StickerStand.Width)
                .fillMaxHeight()
                .background(patch)
                .pointerInput(Unit) {
                    // A pen held over the slot: whichever of the two is under its point rises to meet it.
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            when (event.type) {
                                PointerEventType.Enter, PointerEventType.Move ->
                                    if (event.changes.none { it.pressed }) {
                                        hovered = at(event.changes.first().position, size)
                                    }
                                PointerEventType.Exit -> hovered = -1
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = { position ->
                            pressed = at(position, size)
                            tryAwaitRelease()
                            pressed = -1
                        },
                        onTap = { position -> currentOnOpen(at(position, size)) },
                    )
                }
                .semantics {
                    contentDescription = label
                    selected = open
                    role = Role.Button
                    onClick(label) {
                        currentOnOpen(-1)
                        true
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // The one in front is drawn last.
                val order = if (front == StickerStand.FACE) {
                    intArrayOf(StickerStand.ARROW, StickerStand.FACE)
                } else {
                    intArrayOf(StickerStand.FACE, StickerStand.ARROW)
                }
                for (which in order) {
                    val cut = cuts[which]
                    val art = if (which == StickerStand.FACE) face else arrow
                    when {
                        cut != null -> stand(cut, which, lifts[which].value)
                        // Until its cut-out is ready, the bare drawing stands in for it.
                        art != null -> stand(art, which, lifts[which].value)
                    }
                }
            }
        }
        // The panel is a child of the tool it belongs to, so it opens standing over that tool.
        if (open) panel()
    }
}

/** Draws one of the two in its place in the slot, fitted whole into its square. */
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

/** Draws one of the two, cut out as a sticker, in its place in the slot. */
private fun DrawScope.stand(cut: DieCut, which: Int, lift: Float) {
    val unit = 1.dp.toPx()
    val left = size.width / 2f + StickerStand.left(which) * unit - cut.margin
    val top = size.height / 2f + StickerStand.top(which, lift) * unit - cut.margin
    // Whole pixels across, so the cut-out is never smeared sideways; it may rest between two up and down as it rises.
    drawImage(cut.image, topLeft = Offset(left.roundToInt().toFloat(), top))
}

/**
 * The drawing for one of the two as a sticker cut from its sheet. It is made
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

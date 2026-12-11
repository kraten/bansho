/*
 * The pencil, highlighter, eraser and shape drawings in this file are adapted
 * from the edgeless toolbar of AFFiNE (https://github.com/toeverything/AFFiNE),
 * Copyright (c) 2022-present TOEVERYTHING PTE. LTD. and its affiliates, used
 * under the MIT licence. See THIRD_PARTY_NOTICES.md. The ballpoint was drawn
 * for Bansho to sit beside them.
 */
package app.bansho.ui.editor.tray

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.withTranslation
import app.bansho.model.PaperTemplate
import app.bansho.model.VectorStyle
import app.bansho.ui.theme.Tone
import kotlin.math.abs

private fun pathOf(data: String): Path = PathParser().parsePathString(data).toPath()

/**
 * Draws in the artwork's own units, one unit to a dp, cut off at the edge of
 * its frame the way an inline SVG is. The tools are longer than their frames
 * on purpose: only the working end shows above the tray.
 */
private inline fun DrawScope.frame(width: Float, height: Float, block: DrawScope.() -> Unit) {
    clipRect {
        scale(size.width / width, size.height / height, pivot = Offset.Zero) { block() }
    }
}

/** A soft shadow under [path], matching an SVG drop shadow of the given standard deviation. */
private fun DrawScope.castShadow(path: Path, color: Color, deviation: Float, dy: Float = 0f) {
    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = color.toArgb()
        // Android measures a blur by its radius, SVG by its standard deviation.
        paint.maskFilter = BlurMaskFilter((deviation - 0.5f) / 0.57735f, BlurMaskFilter.Blur.NORMAL)
        canvas.nativeCanvas.withTranslation(0f, dy) { drawPath(path.asAndroidPath(), paint) }
    }
}

private val Shade = Color.Black
private val Clear = Color.Transparent

// ---- Pencil ---------------------------------------------------------------------------

private object Pencil {
    val strips = listOf(
        pathOf("M8 38.8965L12.2828 37.4689V106.538H8V38.8965Z"),
        pathOf("M12.2832 36.993H17.5177V106.538H12.2832V36.993Z"),
        pathOf("M17.5176 36.993H22.7521V106.538H17.5176V36.993Z"),
        pathOf("M22.752 30.9448L27.0347 38.8965V106.538H22.752V30.9448Z"),
    )
    val cone = pathOf(
        "M16.5909 2.88078C16.8233 1.90625 18.2099 1.90623 18.4423 2.88075L19.896 8.97414L22.2755 18.9483" +
            "L27.0345 38.8965L23.9871 38.0231C23.1982 37.7969 22.3511 37.9039 21.6431 38.3189L18.023 40.4414" +
            "C17.7107 40.6245 17.3238 40.6245 17.0115 40.4414L13.0218 38.1023C12.5499 37.8256 11.9851 37.7543 " +
            "11.4592 37.905L8 38.8965L12.7583 18.9483L15.1374 8.97414L16.5909 2.88078Z",
    )
    val lead = pathOf("M16.7391 2.26209C16.9345 1.44293 18.1 1.44293 18.2954 2.26209L20.3725 10.969H14.6621L16.7391 2.26209Z")
    val outline = Path().apply {
        addPath(cone)
        addRect(Rect(8f, 37f, 27.03f, 106.5f))
    }
    val coneShade = Brush.linearGradient(
        0f to Shade.copy(alpha = 0.1f),
        0.3125f to Clear,
        1f to Clear,
        start = Offset(22.1949f, 19.2552f),
        end = Offset(11.0983f, 21.5941f),
    )
}

/** Light and dark laid over the four strips of a barrel, so a flat colour reads as round. */
private val BarrelTints = listOf(Color.White.copy(alpha = 0.1f), Clear, Shade.copy(alpha = 0.1f), Shade.copy(alpha = 0.2f))

/** The pencil. Its barrel and lead take the colour it writes in. */
@Composable
internal fun PencilArt(ink: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(36.dp, 60.dp)) {
        frame(36f, 60f) {
            castShadow(Pencil.outline, Shade.copy(alpha = 0.2f), deviation = 4f, dy = 4f)
            Pencil.strips.forEachIndexed { index, strip ->
                drawPath(strip, ink)
                if (BarrelTints[index] != Clear) drawPath(strip, BarrelTints[index])
            }
            drawPath(Pencil.cone, Color(0xFFF1F1F1))
            drawPath(Pencil.cone, Pencil.coneShade)
            drawPath(Pencil.lead, ink)
            nightEdge(Pencil.outline, ink)
        }
    }
}

/**
 * On the dark tray a pen holding dark ink would sink into it: by night its
 * barrel gets a faint light edge, as a lamp catches the edge of a dark pen.
 */
private fun DrawScope.nightEdge(outline: Path, ink: Color) {
    if (!Tone.isDark || ink.luminance() > DARK_INK) return
    drawPath(outline, Color.White.copy(alpha = 0.3f), style = Stroke(1f))
}

/** Inks darker than this need the night edge to be seen on the dark tray. */
private const val DARK_INK = 0.25f

// ---- Ballpoint ------------------------------------------------------------------------

private object Ballpoint {
    val cone = pathOf("M10.4 30L15.95 8.6C16.3 7.25 18.7 7.25 19.05 8.6L24.6 30H10.4Z")
    val point = pathOf("M16.25 8.7L17.1 5.2H17.9L18.75 8.7H16.25Z")
    val outline = Path().apply {
        addPath(cone)
        addRect(Rect(8f, 30f, 27.03f, 106.5f))
    }
    val strips = listOf(8f to 12.28f, 12.28f to 17.52f, 17.52f to 22.75f, 22.75f to 27.03f)
    val coneShade = Brush.linearGradient(
        0f to Shade.copy(alpha = 0.12f),
        0.4f to Clear,
        1f to Clear,
        start = Offset(23.5f, 19f),
        end = Offset(11.5f, 21f),
    )
}

/** A ballpoint in the pencil's manner: the same barrel, a metal cone and a ball of ink. */
@Composable
internal fun BallpointArt(ink: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(36.dp, 60.dp)) {
        frame(36f, 60f) {
            castShadow(Ballpoint.outline, Shade.copy(alpha = 0.2f), deviation = 4f, dy = 4f)
            Ballpoint.strips.forEachIndexed { index, (left, right) ->
                val topLeft = Offset(left, 33.5f)
                val size = Size(right - left, 73f)
                drawRect(ink, topLeft, size)
                if (BarrelTints[index] != Clear) drawRect(BarrelTints[index], topLeft, size)
            }
            // The collar between barrel and cone.
            drawRect(Color(0xFFD6D7DB), Offset(8f, 30f), Size(19.03f, 3.5f))
            drawRect(Color.White.copy(alpha = 0.55f), Offset(9.6f, 30f), Size(2.4f, 3.5f))
            drawRect(Shade.copy(alpha = 0.12f), Offset(22.75f, 30f), Size(4.28f, 3.5f))
            drawPath(Ballpoint.cone, Color(0xFFF1F1F1))
            drawPath(Ballpoint.cone, Ballpoint.coneShade)
            drawPath(Ballpoint.point, Color(0xFFB4B5BB))
            drawCircle(ink, radius = 1.15f, center = Offset(17.5f, 4.45f))
            nightEdge(Ballpoint.outline, ink)
        }
    }
}

// ---- Highlighter ----------------------------------------------------------------------

private object Highlighter {
    val tip = pathOf(
        "M11.4922 5.7205C11.4922 5.2902 11.7675 4.90814 12.1756 4.77193L16.1689 3.43934" +
            "C16.8165 3.22323 17.4855 3.70522 17.4855 4.38792V12H11.4922V5.7205Z",
    )
    val neck = pathOf(
        "M9.24747 11.5H19.7525V13.3774C19.7525 19.0605 20.9635 24.6784 23.3049 29.8568L24.5 32.5H4.5" +
            "L5.69508 29.8568C8.03645 24.6784 9.24747 19.0605 9.24747 13.3774V11.5Z",
    )
    val outline = Path().apply {
        addPath(tip)
        addPath(neck)
        addRect(Rect(4.5f, 32.5f, 24.5f, 108f))
    }
    val bodyShade = Brush.horizontalGradient(
        0f to Clear,
        0.53f to Clear,
        1f to Shade.copy(alpha = 0.1f),
        startX = 4.5f,
        endX = 24.5f,
    )
    val neckShade = Brush.linearGradient(
        0.112839f to Clear,
        0.634555f to Clear,
        1f to Shade.copy(alpha = 0.1f),
        start = Offset(8.38889f, 23.5f),
        end = Offset(20.6608f, 21.5398f),
    )
    val bandShade = Brush.horizontalGradient(
        0f to Clear,
        0.835f to Shade.copy(alpha = 0.198f),
        1f to Shade.copy(alpha = 0.154f),
        startX = 4.5f,
        endX = 24.5f,
    )
}

/** The highlighter: a pale body with its tip and one band in the ink colour. */
@Composable
internal fun HighlighterArt(ink: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(29.dp, 63.dp)) {
        frame(29f, 63f) {
            castShadow(Highlighter.outline, Shade.copy(alpha = 0.25f), deviation = 2f, dy = 4f)
            drawPath(Highlighter.tip, ink)
            // The tip's upper face sits in a little shade.
            clipRect(11.4f, 3.3f, 17.5f, 5.2f) { drawPath(Highlighter.tip, Shade.copy(alpha = 0.2f)) }
            val body = Offset(4.5f, 32.5f)
            val bodySize = Size(20f, 75.5f)
            drawRect(Color(0xFFF3F3F3), body, bodySize)
            drawRect(Highlighter.bodyShade, body, bodySize)
            drawPath(Highlighter.neck, Color(0xFFFAFAFA))
            drawPath(Highlighter.neck, Highlighter.neckShade)
            val band = Offset(4.5f, 37f)
            val bandSize = Size(20f, 8f)
            drawRect(ink, band, bandSize)
            drawRect(Highlighter.bandShade, band, bandSize)
        }
    }
}

// ---- Eraser ---------------------------------------------------------------------------

private object Eraser {
    val rubber = Path().apply { addRoundRect(RoundRect(Rect(6f, 2f, 38f, 61f), CornerRadius(5.75f))) }
    val rubberEdge = Path().apply { addRoundRect(RoundRect(Rect(6.5f, 2.5f, 37.5f, 60.5f), CornerRadius(5.25f))) }
    val gleam = Path().apply { addRoundRect(RoundRect(Rect(32.75f, 4.45f, 36.2f, 22.85f), CornerRadius(1.725f))) }
    val sleeveShadow = pathOf("M4 60H40V22C40 18.6863 37.3137 16 34 16H10C6.68629 16 4 18.6863 4 22V60Z")
    val left = pathOf(
        "M16.5 16.5H11H9.37046C8.79521 16.5 8.29403 16.8921 8.15566 17.4505L8.14174 17.5067" +
            "C7.93847 18.3269 7.27583 18.9534 6.44553 19.1105C5.89708 19.2142 5.5 19.6934 5.5 20.2516" +
            "V21.75V27.5V39V61.5H16.5V16.5Z",
    )
    val right = pathOf(
        "M27.5 16.5H33H34.6295C35.2048 16.5 35.706 16.8921 35.8443 17.4505L35.8583 17.5067" +
            "C36.0615 18.3269 36.7242 18.9534 37.5545 19.1105C38.1029 19.2142 38.5 19.6934 38.5 20.2516" +
            "V21.75V27.5V39V61.5H27.5V16.5Z",
    )
    val middle = Path().apply { addRect(Rect(16.5f, 16.5f, 27.5f, 61.5f)) }
    val darken = Brush.verticalGradient(0f to Clear, 1f to Shade.copy(alpha = 0.2f), startY = 16f, endY = 62f)
    val lighten = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.2f), 1f to Clear, startY = 16f, endY = 62f)
}

/** The eraser: pale rubber in a sleeve of three stripes. */
@Composable
internal fun EraserArt(modifier: Modifier = Modifier) {
    Canvas(modifier.size(44.dp, 49.dp)) {
        frame(44f, 49f) {
            castShadow(Eraser.rubber, Color(0x2E424149), deviation = 2f, dy = 4f)
            drawPath(Eraser.rubber, Color(0xFFF1F1F1))
            drawPath(Eraser.rubberEdge, Color(0xFFE3E2E4), style = Stroke(1f))
            castShadow(Eraser.gleam, Color.White.copy(alpha = 0.78f), deviation = 1.15f)
            castShadow(Eraser.sleeveShadow, Color(0x38343434), deviation = 2f)
            val edge = Stroke(1f)
            drawPath(Eraser.left, Color(0xFF173654))
            drawPath(Eraser.left, Eraser.darken)
            drawPath(Eraser.left, Color(0xFFE7E7E7), style = edge)
            drawPath(Eraser.right, Color(0xFF1E96EB))
            drawPath(Eraser.right, Eraser.lighten)
            drawPath(Eraser.right, Color(0xFFE7E7E7), style = edge)
            drawPath(Eraser.middle, Color(0xFFEFFAFF))
            drawPath(Eraser.middle, Eraser.darken)
            drawPath(Eraser.middle, Color(0xFFE7E7E7), style = edge)
        }
    }
}

// ---- Shapes ---------------------------------------------------------------------------

/** The shapes' own colour, while the shape tool has no background colour chosen. */
private val ShapeYellow = Color(0xFFFCD34D)

/** Colours this pale would melt into the white tray, so they get an edge of their own deeper tone. */
private const val PALE_SHAPE = 0.8f

/** What the tray's shapes are painted in: the background new shapes will have, or their own yellow. */
internal fun trayShapeFill(look: VectorStyle): Color =
    if (look.hasFill) Color(look.fillColor).copy(alpha = 1f) else ShapeYellow

private fun DrawScope.paintShape(path: Path, fill: Color) {
    drawPath(path, fill)
    if (fill.luminance() > PALE_SHAPE) drawPath(path, lerp(fill, Color.Black, 0.18f), style = Stroke(1.2f))
}
private val trianglePath = pathOf("M0.8 49.2L31 0.8L61.2 49.2H0.8Z")

/** The three shapes of the tray, in the order they stand: square behind, circle, triangle in front. */
internal const val SHAPE_SQUARE = 0
internal const val SHAPE_CIRCLE = 1
internal const val SHAPE_TRIANGLE = 2

/**
 * Where the three shapes stand in their slot, in units measured from the
 * middle of the slot, and how far each rises when it is pointed at or in
 * hand. The drawing and the test for which shape a pen is over share these.
 */
internal object ShapeStand {
    // The tray is 64 tall and these count from its middle: raised, the square's top stays 8 below the tray's edge.
    const val SQUARE_LEFT = -29f
    private const val SQUARE_TOP = -16f
    const val SQUARE_SIDE = 40f
    private const val SQUARE_RISE = 8f
    private const val CIRCLE_X = -20f
    private const val CIRCLE_Y = 29f
    private const val CIRCLE_RADIUS = 24f
    private const val CIRCLE_RISE = 16f
    const val CIRCLE_LEFT = CIRCLE_X - CIRCLE_RADIUS
    const val TRIANGLE_LEFT = -13f
    private const val TRIANGLE_TOP = -2f
    private const val TRIANGLE_RISE = 18f

    fun squareTop(lift: Float) = SQUARE_TOP - SQUARE_RISE * lift

    fun circleTop(lift: Float) = CIRCLE_Y - CIRCLE_RADIUS - CIRCLE_RISE * lift

    fun triangleTop(lift: Float) = TRIANGLE_TOP - TRIANGLE_RISE * lift

    /**
     * Which shape lies under a point, the one in front first, or -1 for none.
     *
     * @param lifts how far each shape has risen, 0 to 1, by its index.
     * @param front the shape drawn over the others just now, or -1.
     */
    fun shapeAt(x: Float, y: Float, lifts: FloatArray, front: Int): Int {
        val order = if (front in 0..2) {
            intArrayOf(front, SHAPE_TRIANGLE, SHAPE_CIRCLE, SHAPE_SQUARE)
        } else {
            intArrayOf(SHAPE_TRIANGLE, SHAPE_CIRCLE, SHAPE_SQUARE)
        }
        for (shape in order) if (covers(shape, x, y, lifts[shape])) return shape
        return -1
    }

    private fun covers(shape: Int, x: Float, y: Float, lift: Float): Boolean = when (shape) {
        SHAPE_SQUARE -> {
            val top = squareTop(lift)
            x in SQUARE_LEFT..(SQUARE_LEFT + SQUARE_SIDE) && y in top..(top + SQUARE_SIDE)
        }
        SHAPE_CIRCLE -> {
            val dx = x - CIRCLE_X
            val dy = y - (CIRCLE_Y - CIRCLE_RISE * lift)
            dx * dx + dy * dy <= CIRCLE_RADIUS * CIRCLE_RADIUS
        }
        else -> {
            // The triangle's point is at the top middle of its box, 62 wide and 50 tall.
            val top = triangleTop(lift) + 0.8f
            val down = y - top
            down in 0f..48.4f && abs(x - (TRIANGLE_LEFT + 31f)) <= down / 48.4f * 30.2f
        }
    }
}

/**
 * The three shapes, standing in their slot, in the background colour new
 * shapes will be filled with. Each has its own lift, from
 * 0 at rest to 1 when it is raised, and [front] names the one drawn over the
 * others (or -1 to leave them as they stand).
 */
@Composable
internal fun ShapesArt(
    square: Float,
    circle: Float,
    triangle: Float,
    front: Int,
    modifier: Modifier = Modifier,
    fill: Color = ShapeYellow,
) {
    Canvas(modifier) {
        val unit = 1.dp.toPx()
        clipRect(left = -10f * unit, right = size.width + 10f * unit) {
            translate(size.width / 2f, size.height / 2f) {
                scale(unit, unit, pivot = Offset.Zero) {
                    val shadow = Shade.copy(alpha = 0.2f)
                    val order = when (front) {
                        SHAPE_SQUARE -> intArrayOf(SHAPE_CIRCLE, SHAPE_TRIANGLE, SHAPE_SQUARE)
                        SHAPE_CIRCLE -> intArrayOf(SHAPE_SQUARE, SHAPE_TRIANGLE, SHAPE_CIRCLE)
                        else -> intArrayOf(SHAPE_SQUARE, SHAPE_CIRCLE, SHAPE_TRIANGLE)
                    }
                    for (shape in order) {
                        when (shape) {
                            // Rounded square, a little smaller than the circle beside it.
                            SHAPE_SQUARE -> translate(ShapeStand.SQUARE_LEFT, ShapeStand.squareTop(square)) {
                                val path = Path().apply {
                                    val side = ShapeStand.SQUARE_SIDE
                                    addRoundRect(RoundRect(Rect(0.5f, 0.5f, side - 0.5f, side - 0.5f), CornerRadius(4.5f)))
                                }
                                castShadow(path, shadow, deviation = 2.5f)
                                paintShape(path, fill)
                            }
                            // Circle, 48 across.
                            SHAPE_CIRCLE -> translate(ShapeStand.CIRCLE_LEFT, ShapeStand.circleTop(circle)) {
                                val path = Path().apply { addOval(Rect(0.5f, 0.5f, 47.5f, 47.5f)) }
                                castShadow(path, shadow, deviation = 2.5f)
                                paintShape(path, fill)
                            }
                            // Triangle, 62 by 50.
                            else -> translate(ShapeStand.TRIANGLE_LEFT, ShapeStand.triangleTop(triangle)) {
                                castShadow(trianglePath, shadow, deviation = 2.5f)
                                paintShape(trianglePath, fill)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The three shapes raised together by the same share, for pictures of the tray. */
@Composable
internal fun ShapesArt(lift: Float, modifier: Modifier = Modifier) = ShapesArt(lift, lift, lift, -1, modifier)

// ---- Paper ------------------------------------------------------------------------------

/**
 * The marks of a page template, small, as the ruling tiles of the paper card
 * show them. [bounds] is the sheet to fill.
 */
internal fun DrawScope.drawPattern(template: PaperTemplate, bounds: Rect, rule: Color, margin: Color) {
    val inset = bounds.width * 0.14f
    val left = bounds.left + inset
    val right = bounds.right - inset
    val top = bounds.top + inset
    val bottom = bounds.bottom - inset
    val weight = (bounds.width / 34f).coerceAtLeast(0.6f)
    when (template) {
        PaperTemplate.BLANK -> Unit
        PaperTemplate.RULED -> {
            val gap = (bottom - top) / 5f
            for (line in 1..5) {
                val y = top + gap * line - gap / 2f
                drawLine(rule, Offset(left, y), Offset(right, y), weight, StrokeCap.Round)
            }
        }
        PaperTemplate.GRID -> {
            val columns = 4
            val cell = (right - left) / columns
            val rows = ((bottom - top) / cell).toInt()
            val height = rows * cell
            val start = top + (bottom - top - height) / 2f
            for (column in 0..columns) {
                val x = left + cell * column
                drawLine(rule, Offset(x, start), Offset(x, start + height), weight)
            }
            for (row in 0..rows) {
                val y = start + cell * row
                drawLine(rule, Offset(left, y), Offset(right, y), weight)
            }
        }
        PaperTemplate.DOTS -> {
            val columns = 4
            val cell = (right - left) / (columns - 1)
            val rows = ((bottom - top) / cell).toInt() + 1
            val start = top + (bottom - top - (rows - 1) * cell) / 2f
            for (row in 0 until rows) {
                for (column in 0 until columns) {
                    drawCircle(rule, weight * 1.1f, Offset(left + cell * column, start + cell * row))
                }
            }
        }
        PaperTemplate.CORNELL -> {
            // As the page itself has it: a title band, the cue column beside the notes, the summary at the foot.
            val head = top + (bottom - top) * 0.16f
            val foot = top + (bottom - top) * 0.76f
            val cue = left + (right - left) * 0.3f
            val gap = (foot - head) / 4f
            for (line in 1..3) {
                val y = head + gap * line
                drawLine(rule, Offset(left, y), Offset(right, y), weight, StrokeCap.Round)
            }
            drawLine(rule, Offset(left, foot + gap), Offset(right, foot + gap), weight, StrokeCap.Round)
            drawLine(margin, Offset(left, head), Offset(right, head), weight, StrokeCap.Round)
            drawLine(margin, Offset(cue, head), Offset(cue, foot), weight, StrokeCap.Round)
            drawLine(margin, Offset(left, foot), Offset(right, foot), weight, StrokeCap.Round)
        }
    }
}

// ---- Text and pictures -----------------------------------------------------------------

private val KeyTop = Color(0xFFFFFFFF)
private val KeyTopFoot = Color(0xFFF0F1F4)
private val KeySide = Color(0xFFD6D9E0)
private val KeyEdge = Color(0xFFD0D4DB)

/**
 * The text tool: a key off a keyboard, its letter printed in the colour words
 * will be typed in. It stands in the tray like the pens, its foot below the edge.
 */
@Composable
internal fun TextKeyArt(ink: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val letter = remember(measurer, ink) {
        measurer.measure(
            "T",
            TextStyle(color = ink, fontSize = 24.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
        )
    }
    Canvas(modifier.size(40.dp, 52.dp)) {
        val unit = 1.dp.toPx()
        val face = Size(40f * unit, 40f * unit)
        val depth = 5f * unit
        val round = CornerRadius(9f * unit)
        val key = Path().apply { addRoundRect(RoundRect(Rect(Offset(0f, depth), face), round)) }
        castShadow(key, Shade.copy(alpha = 0.18f), deviation = 3f * unit, dy = 2f * unit)
        // The side of the key, seen below its face.
        drawRoundRect(KeySide, topLeft = Offset(0f, depth), size = face, cornerRadius = round)
        drawRoundRect(
            Brush.verticalGradient(listOf(KeyTop, KeyTopFoot), startY = 0f, endY = face.height),
            size = face,
            cornerRadius = round,
        )
        drawRoundRect(KeyEdge, size = face, cornerRadius = round, style = Stroke(1f * unit))
        drawText(
            letter,
            topLeft = Offset((face.width - letter.size.width) / 2f, (face.height - letter.size.height) / 2f),
        )
    }
}

private val PrintEdge = Color(0xFFE2E3E6)
private val SkyTop = Color(0xFF8EC2FF)
private val SkyFoot = Color(0xFFD8ECFF)
private val Sun = Color(0xFFFFD45C)
private val HillFar = Color(0xFF7CCB97)
private val HillNear = Color(0xFF4FA672)

/**
 * The picture tool: a photograph printed with a white border, standing a
 * little askew in its slot. It rises as a pen points at it.
 */
@Composable
internal fun PictureArt(lift: Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = 1.dp.toPx()
        // Its slot leaves room on the right only: the print stands against the left side.
        translate(29f * unit, size.height / 2f + (22f - 12f * lift) * unit) {
            rotate(-7f + 3f * lift, pivot = Offset.Zero) {
                scale(unit, unit, pivot = Offset.Zero) { print() }
            }
        }
    }
}

/**
 * A link card cut from its sheet: a pale preview with a chain mark on it and
 * two lines of words beneath, leaning the other way from the print beside it.
 * It stands for links: web addresses, with or without their preview, videos
 * among them, and in time the pages a link leads to.
 */
@Composable
internal fun LinkArt(lift: Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = 1.dp.toPx()
        translate(28f * unit, size.height / 2f + (22f - 12f * lift) * unit) {
            rotate(6f - 3f * lift, pivot = Offset.Zero) {
                scale(unit, unit, pivot = Offset.Zero) { linkCard() }
            }
        }
    }
}

private fun DrawScope.linkCard() {
    val width = 52f
    val height = 50f
    translate(-width / 2f, -height / 2f) {
        val card = Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, width, height), CornerRadius(5f))) }
        castShadow(card, Shade.copy(alpha = 0.18f), deviation = 2.5f, dy = 1.5f)
        drawPath(card, Color.White)
        drawPath(card, PrintEdge, style = Stroke(1f))
        val preview = Rect(4f, 4f, width - 4f, 31f)
        drawRoundRect(LinkPreview, topLeft = preview.topLeft, size = preview.size, cornerRadius = CornerRadius(3f))
        // The chain mark: two rounded links, each through the other, laid along the diagonal.
        rotate(-45f, pivot = preview.center) {
            val cx = preview.center.x
            val cy = preview.center.y
            val ring = Stroke(width = 2.6f, cap = StrokeCap.Round)
            drawRoundRect(LinkMark, Offset(cx - 11.5f, cy - 4.25f), Size(14f, 8.5f), CornerRadius(4.25f), style = ring)
            drawRoundRect(LinkMark, Offset(cx - 2.5f, cy - 4.25f), Size(14f, 8.5f), CornerRadius(4.25f), style = ring)
        }
        drawRoundRect(LinkWords, topLeft = Offset(5f, 36f), size = Size(30f, 3.4f), cornerRadius = CornerRadius(1.7f))
        drawRoundRect(LinkWordsQuiet, topLeft = Offset(5f, 42f), size = Size(20f, 3f), cornerRadius = CornerRadius(1.5f))
    }
}

private val LinkPreview = Color(0xFFE4EFFA)
private val LinkMark = Color(0xFF1E7FD0)
// The words are tonal steps of the card's own blue, not ink: a sketch of a card, not its text.
private val LinkWords = Color(0xFF9DB8D6)
private val LinkWordsQuiet = Color(0xFFD0DDEA)

/**
 * A table card cut from its sheet: a grid of cells with its heading row
 * shaded, leaning back the way the print does. It stands for adding a table.
 */
@Composable
internal fun TableArt(lift: Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = 1.dp.toPx()
        translate(37f * unit, size.height / 2f + (22f - 12f * lift) * unit) {
            rotate(-5f + 2.5f * lift, pivot = Offset.Zero) {
                scale(unit, unit, pivot = Offset.Zero) { tableCard() }
            }
        }
    }
}

private fun DrawScope.tableCard() {
    val width = 52f
    val height = 48f
    translate(-width / 2f, -height / 2f) {
        val card = Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, width, height), CornerRadius(5f))) }
        castShadow(card, Shade.copy(alpha = 0.18f), deviation = 2.5f, dy = 1.5f)
        drawPath(card, Color.White)
        drawPath(card, PrintEdge, style = Stroke(1f))
        val grid = Rect(5f, 5f, width - 5f, height - 5f)
        val columns = 3
        val rows = 4
        val cellWidth = grid.width / columns
        val cellHeight = grid.height / rows
        // The heading row, shaded, its upper corners rounded to the grid's.
        drawRoundRect(TableHead, topLeft = grid.topLeft, size = Size(grid.width, cellHeight), cornerRadius = CornerRadius(2f))
        drawRect(TableHead, topLeft = Offset(grid.left, grid.top + 2f), size = Size(grid.width, cellHeight - 2f))
        for (column in 1 until columns) {
            val x = grid.left + cellWidth * column
            drawLine(TableRule, Offset(x, grid.top), Offset(x, grid.bottom), 1f)
        }
        for (row in 1 until rows) {
            val y = grid.top + cellHeight * row
            drawLine(TableRule, Offset(grid.left, y), Offset(grid.right, y), 1f)
        }
        drawRoundRect(TableRule, topLeft = grid.topLeft, size = grid.size, cornerRadius = CornerRadius(2f), style = Stroke(1f))
        // A word in each heading.
        for (column in 0 until columns) {
            val x = grid.left + cellWidth * column + 3f
            drawRoundRect(TableWords, Offset(x, grid.top + cellHeight / 2f - 1.3f), Size(cellWidth - 7f, 2.6f), CornerRadius(1.3f))
        }
    }
}

private val TableHead = Color(0xFFDCE9F6)
private val TableRule = Color(0xFFB4C9DD)

/** The heading words: a deeper step of the heading's blue. */
private val TableWords = Color(0xFF8DAED0)

private fun DrawScope.print() {
    val width = 50f
    val height = 58f
    translate(-width / 2f, -height / 2f) {
        val card = Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, width, height), CornerRadius(3f))) }
        castShadow(card, Shade.copy(alpha = 0.18f), deviation = 2.5f, dy = 1.5f)
        drawPath(card, Color.White)
        drawPath(card, PrintEdge, style = Stroke(1f))
        val border = 4.5f
        val photo = Rect(border, border, width - border, height - border * 3f)
        clipRect(photo.left, photo.top, photo.right, photo.bottom) {
            drawRect(Brush.verticalGradient(listOf(SkyTop, SkyFoot), startY = photo.top, endY = photo.bottom))
            drawCircle(Sun, radius = 5.5f, center = Offset(photo.right - 11f, photo.top + 11f))
            val far = Path().apply {
                moveTo(photo.left, photo.bottom - 12f)
                cubicTo(photo.left + 10f, photo.bottom - 24f, photo.left + 20f, photo.bottom - 22f, photo.left + 30f, photo.bottom - 12f)
                lineTo(photo.right, photo.bottom - 16f)
                lineTo(photo.right, photo.bottom)
                lineTo(photo.left, photo.bottom)
                close()
            }
            drawPath(far, HillFar)
            val near = Path().apply {
                moveTo(photo.left, photo.bottom - 4f)
                cubicTo(photo.left + 16f, photo.bottom - 14f, photo.right - 14f, photo.bottom - 18f, photo.right, photo.bottom - 8f)
                lineTo(photo.right, photo.bottom)
                lineTo(photo.left, photo.bottom)
                close()
            }
            drawPath(near, HillNear)
        }
    }
}

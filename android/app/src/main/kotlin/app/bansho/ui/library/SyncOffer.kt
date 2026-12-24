package app.bansho.ui.library

import android.graphics.BlurMaskFilter
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bansho.R
import app.bansho.sync.GoogleDrive
import app.bansho.ui.components.TextAction
import app.bansho.ui.components.floatShadow
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.Tone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The two moments the library offers to sync, each said in its own words. */
enum class SyncOfferKind {
    /** An empty library, for someone who already uses Bansho on another device. */
    BRING_OVER,

    /** A few notebooks written, kept nowhere but this device. */
    KEEP_EVERYWHERE,
}

/**
 * The offer to sync: a card that rises at the foot of the library, in the
 * create button's place until it is put away. Three notebooks stand fanned in
 * the middle of an orbit, the same ring that marks sync at the top of the
 * library, with a light that keeps travelling round them. Under them, what
 * sync does, Google's own button to start, and a quiet way to put it away.
 */
@Composable
internal fun SyncOfferCard(
    kind: SyncOfferKind,
    connecting: Boolean,
    failure: GoogleDrive.Failure?,
    onConnect: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (title, body) = when (kind) {
        SyncOfferKind.BRING_OVER -> R.string.sync_offer_bring_title to R.string.sync_offer_bring_body
        SyncOfferKind.KEEP_EVERYWHERE -> R.string.sync_offer_keep_title to R.string.sync_offer_keep_body
    }
    // It rises into place when it first appears: drawn from the start, only its place moves.
    val rise = remember(kind) { Animatable(1f) }
    LaunchedEffect(kind) { rise.animateTo(0f, tween(420, easing = FastOutSlowInEasing)) }
    Column(
        modifier
            .graphicsLayer { translationY = rise.value * RiseBy.toPx() }
            .floatShadow(OfferCorner)
            .background(Tone.Surface, OfferShape)
            .border(1.dp, Tone.Line, OfferShape)
            .padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        NotebooksInOrbit(Modifier.size(ArtWidth.dp, ArtHeight.dp))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(title), style = OfferTitle, color = Tone.Ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(body),
            style = BanshoType.Body,
            color = Tone.Body,
            textAlign = TextAlign.Center,
        )
        if (failure != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(failureText(failure)),
                style = BanshoType.Note,
                color = Tone.Danger,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(18.dp))
        ContinueWithGoogle(connecting, onConnect, Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        TextAction(stringResource(R.string.action_not_now), onDismiss, color = Tone.Quiet)
    }
}

/**
 * Google's own button, in the shape and colours its branding asks for: dark on
 * a light card and light on a dark one, with the real G from Play services at
 * its native size and no box behind it.
 */
@Composable
private fun ContinueWithGoogle(connecting: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val onDark = !Tone.isDark
    val fill = when {
        onDark && pressed -> GoogleDarkPressed
        onDark -> GoogleDarkFill
        pressed -> GoogleLightPressed
        else -> GoogleLightFill
    }
    Row(
        modifier
            .height(48.dp)
            .clip(CircleShape)
            .background(fill, CircleShape)
            .border(1.dp, if (onDark) GoogleDarkEdge else GoogleLightEdge, CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = !connecting,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painterResource(com.google.android.gms.base.R.drawable.googleg_standard_color_18),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(if (connecting) R.string.sync_connecting else R.string.sync_continue_with_google),
            style = BanshoType.Action.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
            color = if (onDark) GoogleDarkText else GoogleLightText,
            maxLines = 1,
        )
    }
}

// Google's button colours, from its sign-in branding guidelines.
private val GoogleDarkFill = Color(0xFF131314)
private val GoogleDarkPressed = Color(0xFF2B2B2D)
private val GoogleDarkEdge = Color(0xFF8E918F)
private val GoogleDarkText = Color(0xFFE3E3E3)
private val GoogleLightFill = Color(0xFFFFFFFF)
private val GoogleLightPressed = Color(0xFFF1F3F4)
private val GoogleLightEdge = Color(0xFF747775)
private val GoogleLightText = Color(0xFF1F1F1F)

private val OfferCorner = 24.dp
private val OfferShape = RoundedCornerShape(OfferCorner)

/** How far below its place the card starts as it rises in. */
private val RiseBy = 32.dp

/** The card's title: the greeting's serif. */
private val OfferTitle = BanshoType.Title.copy(fontSize = 20.sp, lineHeight = 26.sp)

/**
 * Three notebooks fanned in the middle of a tilted orbit. The ring's far half
 * passes behind them and its near half in front, and a small light runs round
 * it with a short trail, slipping behind the notebooks and out again. The
 * notebooks are always drawn; only the light moves, and the front notebook
 * breathes up and down by a hair.
 */
@Composable
private fun NotebooksInOrbit(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "notebooks in orbit")
    val turn by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(ORBIT_MILLIS, easing = LinearEasing)),
        label = "orbit turn",
    )
    val dark = Tone.isDark
    val ring = Tone.Quiet
    val light = Tone.Accent
    val paper = if (dark) Color(0xFFE9E6DF) else Color(0xFFFBFAF6)
    val shadow = Color.Black.copy(alpha = if (dark) 0.45f else 0.16f)
    val back = FolderTints[0]
    val side = FolderTints[5]
    val front = FolderTints[1]
    Canvas(modifier) {
        scale(size.width / ArtWidth, size.height / ArtHeight, pivot = Offset.Zero) {
            val angle = turn * 2f * PI.toFloat()
            // The far half of the ring, and the light if it is behind.
            orbitHalf(far = true, ring.copy(alpha = 0.28f))
            lightTrail(angle, light, farSide = true)
            cover(back, paper, shadow, Offset(98f, 60f), -13f)
            cover(side, paper, shadow, Offset(142f, 60f), 13f)
            cover(front, paper, shadow, Offset(120f, 55f + sin(angle * 2f) * 1.2f), 0f, label = true)
            // The near half of the ring, then the light if it is in front.
            orbitHalf(far = false, ring.copy(alpha = 0.55f))
            lightTrail(angle, light, farSide = false)
        }
    }
}

/** A point on the orbit at [angle]: an ellipse tilted by [ORBIT_TILT] around the art's centre. */
private fun orbitPoint(angle: Float): Offset {
    val x = ORBIT_RX * cos(angle)
    val y = ORBIT_RY * sin(angle)
    val tilt = ORBIT_TILT * PI.toFloat() / 180f
    return Offset(
        ORBIT_CENTRE.x + x * cos(tilt) - y * sin(tilt),
        ORBIT_CENTRE.y + x * sin(tilt) + y * cos(tilt),
    )
}

/** Half the orbit: the far half runs above the centre (behind the notebooks), the near half below. */
private fun DrawScope.orbitHalf(far: Boolean, colour: Color) {
    val path = Path()
    val start = if (far) PI.toFloat() else 0f
    val steps = 48
    for (i in 0..steps) {
        val p = orbitPoint(start + PI.toFloat() * i / steps)
        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    drawPath(path, colour, style = Stroke(width = 1.4f, cap = StrokeCap.Round))
}

/**
 * The light and its trail, only the parts on one side of the ring: the far
 * side is drawn before the notebooks, the near side after, so it passes
 * behind them. Nearer means a little larger, as if seen in depth.
 */
private fun DrawScope.lightTrail(angle: Float, colour: Color, farSide: Boolean) {
    for (k in TRAIL downTo 0) {
        val a = angle - k * 0.11f
        // sin < 0 is the far half (above the centre on screen).
        val isFar = sin(a) < 0f
        if (isFar != farSide) continue
        val depth = (sin(a) + 1f) / 2f
        val radius = (3.2f + 1.4f * depth) * (1f - k * 0.13f)
        val p = orbitPoint(a)
        val strength = if (k == 0) 1f else 0.5f * (1f - k / (TRAIL + 1f))
        drawCircle(colour.copy(alpha = strength * (0.55f + 0.45f * depth)), radius, p)
        if (k == 0) drawCircle(Color.White.copy(alpha = 0.75f), radius * 0.32f, p + Offset(-radius * 0.3f, -radius * 0.3f))
    }
}

/**
 * One notebook cover, standing at [centre] turned by [degrees]: pages
 * peeking out on the open side, a darker spine, a soft light along the top
 * and a tight shadow cast down and to the right, as from one light above.
 */
private fun DrawScope.cover(
    tint: FolderTint,
    paper: Color,
    shadow: Color,
    centre: Offset,
    degrees: Float,
    label: Boolean = false,
) {
    val w = COVER_W
    val h = COVER_H
    withTransform({
        translate(centre.x, centre.y)
        rotate(degrees, pivot = Offset.Zero)
    }) {
        val body = Rect(-w / 2f, -h / 2f, w / 2f, h / 2f)
        // The shadow: blurred, small, offset down and right.
        drawIntoCanvas { canvas ->
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = shadow.toArgb()
                // The canvas is already scaled to the art's units, and so is the blur.
                maskFilter = BlurMaskFilter(4.5f, BlurMaskFilter.Blur.NORMAL)
            }
            canvas.nativeCanvas.drawRoundRect(body.left + 1.5f, body.top + 3.5f, body.right + 1.5f, body.bottom + 3.5f, 5f, 5f, paint)
        }
        // The pages, peeking out past the cover on the open side.
        drawRoundRect(paper, Offset(body.left + 3f, body.top + 2f), Size(w, h - 4f), CornerRadius(4f))
        drawRoundRect(lerp(paper, Color.Black, 0.08f), Offset(body.right - 1f, body.top + 2.5f), Size(2.4f, h - 5f), CornerRadius(1f))
        // The cover, lit a touch from above, with the spine darker down its bound side.
        drawRoundRect(
            Brush.verticalGradient(listOf(lerp(tint.card, Color.White, 0.14f), tint.card), body.top, body.bottom),
            body.topLeft,
            body.size,
            CornerRadius(5f),
        )
        val spine = Path().apply {
            addRoundRect(
                RoundRect(
                    Rect(body.left, body.top, body.left + 8f, body.bottom),
                    topLeft = CornerRadius(5f),
                    bottomLeft = CornerRadius(5f),
                ),
            )
        }
        drawPath(spine, tint.back)
        drawLine(Color.White.copy(alpha = 0.4f), Offset(body.left + 9f, body.top + 1f), Offset(body.right - 4f, body.top + 1f), 1f, StrokeCap.Round)
        if (label) {
            drawRoundRect(Color.White.copy(alpha = 0.92f), Offset(body.left + 15f, body.top + 12f), Size(22f, 11f), CornerRadius(2.5f))
            drawLine(tint.ink.copy(alpha = 0.55f), Offset(body.left + 19f, body.top + 17.5f), Offset(body.left + 32f, body.top + 17.5f), 1.4f, StrokeCap.Round)
        }
    }
}

private const val ArtWidth = 240f
private const val ArtHeight = 112f
private const val COVER_W = 46f
private const val COVER_H = 60f
private const val ORBIT_RX = 104f
private const val ORBIT_RY = 21f
private const val ORBIT_TILT = -7f
private const val ORBIT_MILLIS = 5600
private const val TRAIL = 5
private val ORBIT_CENTRE = Offset(120f, 62f)

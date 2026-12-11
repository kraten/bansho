package app.bansho.ui.library

import android.text.format.DateUtils
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bansho.R
import app.bansho.data.sync.CloudSync
import app.bansho.ui.components.floatShadow
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.Tone

/** How sync stands, boiled down to what the mark at the head of the library shows. */
internal enum class SyncLook { SYNCED, WAITING, SYNCING, OFFLINE, TROUBLE }

internal fun syncLook(status: CloudSync.Status): SyncLook = when {
    status.problem == CloudSync.Problem.OFFLINE -> SyncLook.OFFLINE
    status.problem != null -> SyncLook.TROUBLE
    status.syncing -> SyncLook.SYNCING
    status.lastSync == null -> SyncLook.WAITING
    else -> SyncLook.SYNCED
}

/**
 * How sync stands, in one short line, and the colour to say it in: the same
 * words the mark reads out and the Sync dialog shows under the account.
 */
@Composable
internal fun syncLine(status: CloudSync.Status, now: Long = System.currentTimeMillis()): Pair<String, Color> {
    val problem = status.problem
    if (problem != null) {
        val text = when (problem) {
            CloudSync.Problem.SIGN_IN -> R.string.sync_problem_sign_in
            CloudSync.Problem.OFFLINE -> R.string.sync_problem_offline
            CloudSync.Problem.FULL -> R.string.sync_problem_full
            CloudSync.Problem.UPDATE -> R.string.sync_problem_update
            CloudSync.Problem.FAILED -> R.string.sync_problem_failed
        }
        return stringResource(text) to if (problem == CloudSync.Problem.OFFLINE) Tone.Quiet else Tone.Danger
    }
    if (status.syncing) return stringResource(R.string.sync_working) to Tone.Quiet
    if (status.waitingFiles > 0) {
        return pluralStringResource(R.plurals.sync_waiting_files, status.waitingFiles, status.waitingFiles) to Tone.Quiet
    }
    val last = status.lastSync ?: return stringResource(R.string.sync_not_yet) to Tone.Quiet
    val ago = if (now - last < DateUtils.MINUTE_IN_MILLIS) {
        stringResource(R.string.sync_just_now)
    } else {
        DateUtils.getRelativeTimeSpanString(last, now, DateUtils.MINUTE_IN_MILLIS, 0).toString()
    }
    return stringResource(R.string.sync_up_to_date, ago) to Tone.Quiet
}

/**
 * The mark that floats at the head of the library beside search once an
 * account is connected. A cloud with a tick when everything is up, arrows
 * that keep passing each other while a sync runs, and a short word beside it
 * only when something needs the person. Tapping it opens the Sync dialog.
 */
@Composable
internal fun SyncPill(status: CloudSync.Status, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val look = syncLook(status)
    val word = when (status.problem) {
        null -> null
        CloudSync.Problem.OFFLINE -> R.string.sync_mark_offline
        CloudSync.Problem.SIGN_IN -> R.string.sync_mark_sign_in
        CloudSync.Problem.FULL -> R.string.sync_mark_full
        CloudSync.Problem.UPDATE -> R.string.sync_mark_update
        CloudSync.Problem.FAILED -> R.string.sync_mark_failed
    }
    val (line, _) = syncLine(status)
    val label = stringResource(R.string.sync_mark_label, line)
    val colour = when (look) {
        SyncLook.TROUBLE -> Tone.Danger
        SyncLook.OFFLINE -> Tone.Body
        else -> Tone.Ink
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier
            .floatShadow(PillHeight / 2)
            .height(PillHeight)
            .widthIn(min = PillHeight)
            .background(if (pressed) Tone.Field else Tone.Surface, Corners.Pill)
            .border(1.dp, Tone.Line, Corners.Pill)
            .clip(Corners.Pill)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(start = 12.dp, end = if (word == null) 12.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SyncGlyph(look, colour, size = 24.dp)
        if (word != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(word),
                style = BanshoType.Action,
                color = colour,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The pill's height, the same as the search pill it sits beside. */
private val PillHeight = 48.dp

/**
 * The orbit: a ring on the same 24-unit grid and 2-unit round stroke as the
 * rest of Bansho's icons. It closes with a tick when everything is up, an arc
 * runs round a faint ring while a sync runs, the ring breaks into dashes when
 * offline, and holds a mark when something needs the person.
 */
@Composable
internal fun SyncGlyph(look: SyncLook, colour: Color, size: Dp, modifier: Modifier = Modifier) {
    // The arc is always drawn; while a sync runs it only turns.
    val turn = if (look == SyncLook.SYNCING) {
        val transition = rememberInfiniteTransition(label = "sync orbit")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
            label = "sync orbit angle",
        )
        angle
    } else {
        0f
    }
    Canvas(modifier.size(size)) {
        scale(this.size.width / GRID, this.size.height / GRID, pivot = Offset.Zero) {
            drawOrbit(look, colour, turn)
        }
    }
}

private fun DrawScope.drawOrbit(look: SyncLook, colour: Color, turn: Float) {
    val centre = Offset(12f, 12f)
    val line = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (look) {
        SyncLook.SYNCED -> {
            drawCircle(colour, RING, centre, style = line)
            drawPath(tick, colour, style = line)
        }
        SyncLook.WAITING, SyncLook.SYNCING -> {
            drawCircle(colour.copy(alpha = TRACK_ALPHA), RING, centre, style = line)
            rotate(turn, centre) {
                drawArc(
                    colour,
                    startAngle = -90f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = Offset(12f - RING, 12f - RING),
                    size = Size(RING * 2, RING * 2),
                    style = line,
                )
            }
        }
        SyncLook.OFFLINE -> drawCircle(
            colour,
            RING,
            centre,
            style = Stroke(width = 2f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.2f, 3.4f))),
        )
        SyncLook.TROUBLE -> {
            drawCircle(colour, RING, centre, style = line)
            drawLine(colour, Offset(12f, 8.2f), Offset(12f, 12.6f), 2f, StrokeCap.Round)
            drawCircle(colour, radius = 1.15f, center = Offset(12f, 15.8f))
        }
    }
}

private const val GRID = 24f

/** The ring's radius in grid units: the ring stands 8 from its centre, as in the menu's icon. */
private const val RING = 8f

/** How strongly the ring's track shows under the arc that runs round it. */
private const val TRACK_ALPHA = 0.25f

/** The tick that closes the ring, the same as the menu's icon. */
private val tick = Path().apply {
    moveTo(8.6f, 12.2f)
    lineTo(10.9f, 14.5f)
    lineTo(15.4f, 9.9f)
}

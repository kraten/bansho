package app.bansho.ui.library

import android.text.format.DateUtils
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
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
 * The cloud and what is inside it, drawn on the same 24-unit grid and 2-unit
 * round stroke as the rest of Bansho's icons.
 */
@Composable
internal fun SyncGlyph(look: SyncLook, colour: Color, size: Dp, modifier: Modifier = Modifier) {
    // The arrows keep passing each other while a sync runs; they are always drawn, only their place moves.
    val passing = if (look == SyncLook.SYNCING) {
        val transition = rememberInfiniteTransition(label = "sync arrows")
        val shift by transition.animateFloat(
            initialValue = -ARROW_TRAVEL,
            targetValue = ARROW_TRAVEL,
            animationSpec = infiniteRepeatable(tween(650, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "sync arrow shift",
        )
        shift
    } else {
        0f
    }
    Canvas(modifier.size(size)) {
        scale(this.size.width / GRID, this.size.height / GRID, pivot = Offset.Zero) {
            // The cloud's weight sits in its flat base, a unit below the grid's middle: lift it to sit centred.
            translate(top = -1f) { drawCloud(look, colour, passing) }
        }
    }
}

private fun DrawScope.drawCloud(look: SyncLook, colour: Color, passing: Float) {
    val stroke = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(cloud, colour, style = stroke)
    when (look) {
        SyncLook.SYNCED -> drawPath(tick, colour, style = stroke)
        SyncLook.WAITING, SyncLook.SYNCING -> arrows(colour, stroke, passing)
        SyncLook.OFFLINE -> drawLine(colour, Offset(4.5f, 5f), Offset(19.5f, 20f), 2f, StrokeCap.Round)
        SyncLook.TROUBLE -> {
            drawLine(colour, Offset(12f, 11.2f), Offset(12f, 14.4f), 2f, StrokeCap.Round)
            drawCircle(colour, radius = 1.15f, center = Offset(12f, 17f))
        }
    }
}

private fun DrawScope.arrows(colour: Color, stroke: Stroke, passing: Float) {
    translate(top = -passing) { drawPath(upArrow, colour, style = stroke) }
    translate(top = passing) { drawPath(downArrow, colour, style = stroke) }
}

private const val GRID = 24f

/** How far each arrow travels either way while a sync runs, in grid units: kept clear of the cloud's edge. */
private const val ARROW_TRAVEL = 0.7f

/** The cloud of [app.bansho.ui.icons.BanshoIcons.Sync], so the mark and the menu speak the same shape. */
private val cloud = svg("M7 19 A3.6 3.6 0 0 1 6.6 11.9 A5.5 5.5 0 0 1 17.2 10.6 A4.2 4.2 0 0 1 17 19 Z")

/** A tick on the middle of the cloud's inside. */
private val tick = svg("M9.2 14.4 L11.2 16.3 L14.9 12.4")

// Set in from the cloud's sides so that, at either end of their travel, the arrows never touch its edge.
private val upArrow = svg("M10 16 V11.6 M8.7 12.9 L10 11.6 L11.3 12.9")

private val downArrow = svg("M14 11.6 V16 M12.7 14.7 L14 16 L15.3 14.7")

private fun svg(data: String): Path = PathParser().parsePathString(data).toPath()

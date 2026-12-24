package app.bansho.ui.editor.tray

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bansho.R
import app.bansho.handwriting.WriteToType
import app.bansho.handwriting.WriteToType.Download
import app.bansho.ui.components.BanshoButton
import app.bansho.ui.components.BanshoDialog
import app.bansho.ui.components.ButtonWeight
import app.bansho.ui.components.TextAction
import app.bansho.ui.components.floatShadow
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Tone
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Writing to type as the text tool's card and the note over the page show
 * it: how it stands, and the way to turn it on or off. Null where it is not
 * offered.
 */
internal class WriteToTypeControl(
    val state: WriteToType.State,
    /** How far the reader's download has come. Read only where it is shown, as it changes twice a second. */
    val download: StateFlow<Download> = MutableStateFlow(Download()),
    /** Whether the person turned it on just now, and so waits to hear how that went. */
    val awaited: Boolean = false,
    /** They have seen how it went. */
    val told: () -> Unit = {},
    val turn: (Boolean) -> Unit,
)

internal val LocalWriteToType = staticCompositionLocalOf<WriteToTypeControl?> { null }

/**
 * The switch for writing to type, with a line on how it stands, or how much
 * of its reader has come. Turning it on first says, under it, what it
 * fetches and that Google's reader sends usage data; only an agreement turns
 * it on.
 */
@Composable
internal fun WriteToTypeRow(control: WriteToTypeControl) {
    var asking by remember { mutableStateOf(false) }
    val on = control.state != WriteToType.State.OFF
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SwitchRow(stringResource(R.string.write_to_type), on) { wanted ->
            if (wanted) asking = true else control.turn(false)
        }
        when (control.state) {
            WriteToType.State.OFF -> Standing(R.string.write_to_type_off)
            WriteToType.State.PREPARING, WriteToType.State.DOWNLOADING -> ReaderDownload(control, Modifier.padding(vertical = 4.dp))
            WriteToType.State.READY -> Standing(R.string.write_to_type_ready)
            WriteToType.State.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                Standing(R.string.write_to_type_failed, Tone.Danger, Modifier.weight(1f))
                TextAction(stringResource(R.string.sync_try_again), { control.turn(true) }, color = Tone.Accent)
            }
        }
    }
    // What it fetches and sends, in the card itself, under the switch: only an agreement turns it on.
    if (asking) {
        Column(
            Modifier.padding(top = 4.dp).background(Tone.Field, RoundedCornerShape(12.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                stringResource(R.string.write_to_type_notice),
                style = PanelValue.copy(fontWeight = FontWeight.Normal, lineHeight = 19.sp),
                color = Tone.Body,
            )
            WhatIsSent(R.string.write_to_type_sent)
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextAction(stringResource(R.string.write_to_type_decline), { asking = false })
                BanshoButton(
                    stringResource(R.string.write_to_type_accept),
                    {
                        asking = false
                        control.turn(true)
                    },
                    weight = ButtonWeight.PRIMARY,
                )
            }
        }
    }
}

@Composable
private fun Standing(words: Int, color: Color = Tone.Quiet, modifier: Modifier = Modifier) {
    Text(stringResource(words), style = PanelValue, color = color, modifier = modifier)
}

/**
 * How much of the reader has come: a bar that fills as it lands, and moves
 * from end to end until something has, from the moment it is turned on.
 */
@Composable
private fun ReaderDownload(control: WriteToTypeControl, modifier: Modifier = Modifier) {
    val coming by control.download.collectAsState()
    // Before anything is asked for, what the last download left behind says nothing.
    val starting = control.state == WriteToType.State.PREPARING
    val download = if (starting) Download() else coming
    val part by animateFloatAsState(download.part, tween(500, easing = LinearEasing), label = "download")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.write_to_type_downloading), style = PanelValue, color = Tone.Ink)
        val bar = Modifier.fillMaxWidth().height(4.dp)
        if (download.bytes == 0L) {
            LinearProgressIndicator(bar, color = Tone.Accent, trackColor = Tone.Pressed)
        } else {
            LinearProgressIndicator({ part }, bar, color = Tone.Accent, trackColor = Tone.Pressed, drawStopIndicator = {})
        }
        val have = (download.bytes / MEGABYTE).toInt()
        val about = (Download.ABOUT / MEGABYTE).toInt()
        Text(
            when {
                starting -> stringResource(R.string.write_to_type_preparing)
                download.stalled -> stringResource(R.string.write_to_type_stalled)
                have < about -> stringResource(R.string.write_to_type_amount, have, about)
                else -> stringResource(R.string.write_to_type_nearly)
            },
            style = PanelValue,
            color = if (download.stalled) Tone.Danger else Tone.Quiet,
        )
    }
}

private const val MEGABYTE = 1_000_000L

/**
 * Over the page, from the moment writing to type is turned on until it can
 * be used: how much of the reader has come, then that it is ready, or that
 * it did not come and the way to try again. The last two leave by themselves.
 */
@Composable
internal fun WriteToTypeNote(control: WriteToTypeControl, modifier: Modifier = Modifier) {
    val state = control.state
    val news = control.awaited && (state == WriteToType.State.READY || state == WriteToType.State.FAILED)
    val coming = state == WriteToType.State.DOWNLOADING || control.awaited && state == WriteToType.State.PREPARING
    if (!coming && !news) return
    if (news) {
        LaunchedEffect(state) {
            delay(if (state == WriteToType.State.READY) 4_000 else 15_000)
            control.told()
        }
    }
    Box(
        modifier
            .padding(12.dp)
            .floatShadow(16.dp)
            .background(Tone.Surface, RoundedCornerShape(16.dp))
            .border(1.dp, Tone.Line, RoundedCornerShape(16.dp))
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        when (state) {
            WriteToType.State.PREPARING, WriteToType.State.DOWNLOADING ->
                ReaderDownload(control, Modifier.width(300.dp).padding(horizontal = 18.dp, vertical = 14.dp))
            WriteToType.State.READY -> Text(
                stringResource(R.string.write_to_type_now_ready),
                style = BanshoType.Action,
                color = Tone.Ink,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            )
            else -> Row(
                Modifier.widthIn(max = 460.dp).padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.write_to_type_failed),
                    style = BanshoType.Action,
                    color = Tone.Ink,
                    modifier = Modifier.weight(1f, fill = false),
                )
                TextAction(stringResource(R.string.sync_try_again), { control.turn(true) }, color = Tone.Accent)
            }
        }
    }
}

/** The rest of a short notice, for whoever wants it: exactly what Google's part sends. */
@Composable
private fun WhatIsSent(words: Int) {
    var open by remember { mutableStateOf(false) }
    if (open) {
        Text(
            stringResource(words),
            style = PanelValue.copy(fontWeight = FontWeight.Normal, lineHeight = 19.sp),
            color = Tone.Body,
            modifier = Modifier.padding(top = 8.dp),
        )
    } else {
        Text(
            stringResource(R.string.sent_question),
            style = PanelValue,
            color = Tone.Accent,
            modifier = Modifier
                .clickable(role = Role.Button) { open = true }
                .heightIn(min = 44.dp)
                .wrapContentHeight(),
        )
    }
}

/**
 * Asked once, the first time the pen writes beside a box of words: whether
 * to have that writing typed in. It says what turning it on fetches and what
 * Google's reader sends, as the text card does.
 */
@Composable
internal fun WriteToTypeOffer(onTurnOn: () -> Unit, onDismiss: () -> Unit) {
    BanshoDialog(
        title = stringResource(R.string.write_to_type_offer_title),
        onDismiss = onDismiss,
        actions = {
            TextAction(stringResource(R.string.write_to_type_decline), onDismiss)
            BanshoButton(stringResource(R.string.write_to_type_accept), onTurnOn, weight = ButtonWeight.PRIMARY)
        },
    ) {
        Text(stringResource(R.string.write_to_type_notice), style = BanshoType.Lead, color = Tone.Body)
        WhatIsSent(R.string.write_to_type_sent)
    }
}

/**
 * Asked once, before the first background is taken out: Google's subject
 * finder comes through Play services, which fetches it the first time, and
 * ML Kit sends Google usage diagnostics while it runs. The picture itself
 * stays on this tablet.
 */
@Composable
internal fun CutoutNotice(onAgree: () -> Unit, onDismiss: () -> Unit) {
    BanshoDialog(
        title = stringResource(R.string.cutout_notice_title),
        onDismiss = onDismiss,
        actions = {
            TextAction(stringResource(R.string.write_to_type_decline), onDismiss)
            BanshoButton(stringResource(R.string.cutout_agree), onAgree, weight = ButtonWeight.PRIMARY)
        },
    ) {
        Text(stringResource(R.string.cutout_notice), style = BanshoType.Lead, color = Tone.Body)
        WhatIsSent(R.string.cutout_sent)
    }
}

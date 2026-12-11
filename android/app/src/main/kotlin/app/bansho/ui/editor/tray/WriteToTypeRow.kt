package app.bansho.ui.editor.tray

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bansho.R
import app.bansho.handwriting.WriteToType
import app.bansho.ui.components.BanshoButton
import app.bansho.ui.components.BanshoDialog
import app.bansho.ui.components.ButtonWeight
import app.bansho.ui.components.TextAction
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Tone

/**
 * Writing to type as the text tool's card shows it: whether it is on, how
 * it stands, and the way to turn it on or off. Null where it is not offered.
 */
internal class WriteToTypeControl(
    val state: WriteToType.State,
    /** The language writing is read in, by name, for the notice. */
    val language: String,
    val turn: (Boolean) -> Unit,
)

internal val LocalWriteToType = staticCompositionLocalOf<WriteToTypeControl?> { null }

/**
 * The switch for writing to type, with a line on how it stands. Turning it
 * on first shows, under it, what it fetches and what Google's reader sends;
 * only an agreement turns it on.
 */
@Composable
internal fun WriteToTypeRow(control: WriteToTypeControl) {
    var asking by remember { mutableStateOf(false) }
    val on = control.state != WriteToType.State.OFF
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SwitchRow(stringResource(R.string.write_to_type), on) { wanted ->
            if (wanted) asking = true else control.turn(false)
        }
        Text(
            stringResource(
                when (control.state) {
                    WriteToType.State.OFF -> R.string.write_to_type_off
                    WriteToType.State.PREPARING -> R.string.write_to_type_preparing
                    WriteToType.State.READY -> R.string.write_to_type_ready
                    WriteToType.State.FAILED -> R.string.write_to_type_failed
                },
            ),
            style = PanelValue,
            color = if (control.state == WriteToType.State.FAILED) Tone.Danger else Tone.Quiet,
        )
    }
    // What it fetches and sends, in the card itself, under the switch: only an agreement turns it on.
    if (asking) {
        Column(
            Modifier.padding(top = 4.dp).background(Tone.Field, RoundedCornerShape(12.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.write_to_type_notice, control.language),
                style = PanelValue.copy(fontWeight = FontWeight.Normal, lineHeight = 19.sp),
                color = Tone.Body,
            )
            Row(
                Modifier.fillMaxWidth(),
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

/**
 * Asked once, the first time the pen writes beside a box of words: whether
 * to have that writing typed in. It says what turning it on fetches and what
 * Google's reader sends, as the text card does.
 */
@Composable
internal fun WriteToTypeOffer(language: String, onTurnOn: () -> Unit, onDismiss: () -> Unit) {
    BanshoDialog(
        title = stringResource(R.string.write_to_type_offer_title),
        onDismiss = onDismiss,
        actions = {
            TextAction(stringResource(R.string.write_to_type_decline), onDismiss)
            BanshoButton(stringResource(R.string.write_to_type_accept), onTurnOn, weight = ButtonWeight.PRIMARY)
        },
    ) {
        Text(
            stringResource(R.string.write_to_type_offer, language),
            style = BanshoType.Lead,
            color = Tone.Body,
        )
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
    }
}

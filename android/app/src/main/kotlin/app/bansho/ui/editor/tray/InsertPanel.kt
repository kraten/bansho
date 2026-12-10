package app.bansho.ui.editor.tray

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.bansho.R
import app.bansho.model.Links
import app.bansho.ui.components.BanshoButton
import app.bansho.ui.components.BanshoField
import app.bansho.ui.components.ButtonWeight
import app.bansho.ui.components.TextAction
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.theme.Tone
import kotlinx.coroutines.launch

/** The most rows and columns the table grid offers at a glance. */
private const val GRID_ROWS = 6
private const val GRID_COLUMNS = 8

/**
 * What can be added from the web: the card of the tray's link card. A web
 * address becomes a link, a preview card, or for YouTube a video that plays
 * in the YouTube app.
 */
@Composable
internal fun InsertPanel(
    onWeb: (url: String, preview: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val address = rememberTextFieldState()
    var preview by remember { mutableIntStateOf(1) }
    val clipboard = LocalClipboard.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val url = Links.cleanWeb(address.text.toString())
    val video = url != null && Links.youTubeId(url) != null

    PickerCard(372.dp, height = null, onDismiss = onDismiss) {
        Box(Modifier.fillMaxWidth().height(44.dp)) {
            Text(stringResource(R.string.insert_title), style = CardTitle, color = Tone.Ink, modifier = Modifier.align(Alignment.Center))
            HeadButton(BanshoIcons.Close, stringResource(R.string.panel_close), Modifier.align(Alignment.CenterEnd), onDismiss)
        }
        Text(stringResource(R.string.insert_web), style = CardLabel, color = Tone.Body, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BanshoField(
                state = address,
                placeholder = stringResource(R.string.insert_web_hint),
                modifier = Modifier.weight(1f),
                maxLength = Links.MAX_LENGTH,
                leading = { Icon(BanshoIcons.Link, contentDescription = null, tint = Tone.Quiet, modifier = Modifier.size(18.dp)) },
                onDone = { if (url != null) onWeb(url, preview == 1 || video) },
            )
            TextAction(
                stringResource(R.string.insert_paste),
                onClick = {
                    scope.launch {
                        val pasted = clipboard.getClipEntry()?.clipData?.getItemAt(0)?.text?.toString()
                        if (!pasted.isNullOrBlank()) address.edit { replace(0, length, pasted.trim()) }
                    }
                },
                color = Tone.Accent,
            )
        }
        Spacer(Modifier.height(10.dp))
        if (video) {
            Text(stringResource(R.string.insert_video_note), style = CardNote, color = Tone.Quiet)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.insert_preview), style = CardNote, color = Tone.Body, modifier = Modifier.weight(1f))
                val label = stringResource(R.string.insert_preview)
                Switch(
                    checked = preview == 1,
                    onCheckedChange = { preview = if (it) 1 else 0 },
                    modifier = Modifier.semantics { contentDescription = label },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Tone.OnAccent,
                        checkedTrackColor = Tone.Accent,
                        uncheckedThumbColor = Tone.Quiet,
                        uncheckedTrackColor = Tone.Field,
                        uncheckedBorderColor = Tone.Quiet,
                    ),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        BanshoButton(
            stringResource(if (video) R.string.insert_add_video else R.string.insert_add_link),
            onClick = { if (url != null) onWeb(url, preview == 1 || video) },
            weight = ButtonWeight.PRIMARY,
            enabled = url != null,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
    }
}

/** The card of the tray's table: a table is chosen by its size on a small grid, and lands on the page. */
@Composable
internal fun TablePanel(onTable: (rows: Int, columns: Int) -> Unit, onDismiss: () -> Unit) {
    PickerCard(372.dp, height = null, onDismiss = onDismiss) {
        Box(Modifier.fillMaxWidth().height(44.dp)) {
            Text(stringResource(R.string.table_title), style = CardTitle, color = Tone.Ink, modifier = Modifier.align(Alignment.Center))
            HeadButton(BanshoIcons.Close, stringResource(R.string.panel_close), Modifier.align(Alignment.CenterEnd), onDismiss)
        }
        Spacer(Modifier.height(6.dp))
        TableGrid(onTable)
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * A grid of small squares: the one a pen points at, or a finger presses,
 * fills with all those above and left of it, and the size is named. Lifting
 * there adds a table of that many rows and columns.
 */
@Composable
private fun TableGrid(onTable: (Int, Int) -> Unit) {
    var rows by remember { mutableIntStateOf(0) }
    var columns by remember { mutableIntStateOf(0) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.insert_table), style = CardLabel, color = Tone.Body, modifier = Modifier.weight(1f))
        Text(
            if (rows > 0) stringResource(R.string.insert_table_size, rows, columns) else stringResource(R.string.insert_table_hint),
            style = CardNote,
            color = Tone.Quiet,
        )
    }
    Spacer(Modifier.height(10.dp))
    // As wide as the card, each square a little wider than tall, as a table's cells are.
    val cellHeight = 28.dp
    val gap = 5.dp
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        for (r in 1..GRID_ROWS) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (c in 1..GRID_COLUMNS) {
                    val filled = r <= rows && c <= columns
                    val label = stringResource(R.string.insert_table_size, r, c)
                    Canvas(
                        Modifier
                            .weight(1f)
                            .height(cellHeight)
                            .pointerInput(r, c) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.type == PointerEventType.Enter || event.type == PointerEventType.Press) {
                                            rows = r
                                            columns = c
                                        }
                                    }
                                }
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClickLabel = label,
                            ) { onTable(r, c) }
                            .semantics { contentDescription = label },
                    ) {
                        drawRoundRect(
                            color = if (filled) Tone.AccentSoft else Tone.Field,
                            cornerRadius = CornerRadius(5.dp.toPx()),
                        )
                        if (filled) {
                            drawRoundRect(
                                color = Tone.Accent,
                                topLeft = Offset(0.75.dp.toPx(), 0.75.dp.toPx()),
                                size = Size(size.width - 1.5.dp.toPx(), size.height - 1.5.dp.toPx()),
                                cornerRadius = CornerRadius(5.dp.toPx()),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()),
                            )
                        }
                    }
                }
            }
        }
    }
}

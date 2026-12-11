package app.bansho.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bansho.R
import app.bansho.data.NotebookSummary
import app.bansho.data.linked.LinkedFolder
import app.bansho.data.sync.CloudSync
import app.bansho.data.sync.Progress
import app.bansho.model.Folder
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.settings.LibraryPrefs
import app.bansho.sync.GoogleDrive
import app.bansho.ui.components.BanshoButton
import app.bansho.ui.components.BanshoDialog
import app.bansho.ui.components.BanshoField
import app.bansho.ui.components.ButtonWeight
import app.bansho.ui.components.ChoiceRow
import app.bansho.ui.components.SectionLabel
import app.bansho.ui.components.Swatch
import app.bansho.ui.components.TextAction
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.CoverColors
import app.bansho.ui.theme.Tone
import android.text.format.DateUtils
import android.text.format.Formatter
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal sealed interface LibraryDialog {
    data object NewNotebook : LibraryDialog

    data object NewFolder : LibraryDialog

    data class Rename(val item: NotebookSummary) : LibraryDialog

    data class RenameFolder(val folder: Folder) : LibraryDialog

    data class Move(val item: NotebookSummary) : LibraryDialog

    data class MoveFolder(val folder: Folder) : LibraryDialog

    data class DeleteForever(val item: NotebookSummary) : LibraryDialog

    data object EmptyTrash : LibraryDialog

    data class DeleteFolder(val folder: Folder) : LibraryDialog

    data object Licences : LibraryDialog

    data object LinkedFolder : LibraryDialog

    data object Sync : LibraryDialog

    data object StopSync : LibraryDialog
}

@Composable
internal fun NewNotebookDialog(
    prefs: LibraryPrefs,
    onCreate: (title: String, paper: Paper, landscape: Boolean, letterSize: Boolean, cover: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val title = rememberTextFieldState()
    var template by remember { mutableStateOf(prefs.paper.template) }
    var tone by remember { mutableStateOf(prefs.paper.tone) }
    var landscape by remember { mutableStateOf(prefs.landscape) }
    var letter by remember { mutableStateOf(prefs.letterSize) }
    var cover by remember { mutableIntStateOf(prefs.cover.mod(CoverColors.size)) }
    val create = { onCreate(title.text.toString(), Paper(template, tone), landscape, letter, cover) }

    BanshoDialog(
        title = stringResource(R.string.dialog_new_notebook_title),
        onDismiss = onDismiss,
        maxWidth = 520.dp,
        actions = {
            TextAction(stringResource(R.string.action_cancel), onDismiss)
            BanshoButton(stringResource(R.string.action_create), create, weight = ButtonWeight.PRIMARY)
        },
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            BanshoField(
                state = title,
                placeholder = stringResource(R.string.untitled),
                modifier = Modifier.fillMaxWidth(),
                onDone = create,
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.dialog_paper))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (option in PaperTemplate.entries) {
                        PaperChoice(option, tone, selected = option == template) { template = option }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionLabel(stringResource(R.string.dialog_paper_tone))
                    Row {
                        for (option in PaperTone.entries) {
                            Swatch(
                                color = Color(option.argb),
                                selected = option == tone,
                                label = option.label(),
                                onClick = { tone = option },
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionLabel(stringResource(R.string.dialog_cover))
                    Row {
                        CoverColors.forEachIndexed { index, color ->
                            Swatch(
                                color = color,
                                selected = index == cover,
                                label = stringResource(R.string.cover_colour_label, index + 1),
                                onClick = { cover = index },
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.dialog_size))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChoiceRow(
                        options = listOf(stringResource(R.string.size_a4), stringResource(R.string.size_letter)),
                        selected = if (letter) 1 else 0,
                        onSelect = { letter = it == 1 },
                        modifier = Modifier.weight(1f),
                    )
                    ChoiceRow(
                        options = listOf(
                            stringResource(R.string.orientation_portrait),
                            stringResource(R.string.orientation_landscape),
                        ),
                        selected = if (landscape) 1 else 0,
                        onSelect = { landscape = it == 1 },
                        modifier = Modifier.weight(1.4f),
                    )
                }
            }
        }
    }
}

/** A small sheet showing a paper pattern, with its name under it. */
@Composable
internal fun PaperChoice(
    template: PaperTemplate,
    tone: PaperTone,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val name = template.label()
    Column(
        modifier = Modifier
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = name
                this.selected = selected
            }
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(54.dp, 72.dp)
                .then(if (selected) Modifier.border(2.dp, Tone.Accent) else Modifier)
                .padding(if (selected) 4.dp else 0.dp),
        ) {
            Canvas(Modifier.matchParentSize()) {
                drawRect(Color(tone.argb))
                val rule = Color(tone.rulingArgb)
                val accent = Color(tone.accentRulingArgb)
                val step = 8.dp.toPx()
                val hair = 1.dp.toPx()
                when (template) {
                    PaperTemplate.BLANK -> Unit
                    PaperTemplate.RULED -> {
                        var y = step * 1.6f
                        while (y < size.height - step * 0.6f) {
                            drawLine(rule, Offset(0f, y), Offset(size.width, y), hair)
                            y += step
                        }
                    }
                    PaperTemplate.GRID -> {
                        forEachStep(size.height, step) { y ->
                            drawLine(rule, Offset(0f, y), Offset(size.width, y), hair)
                        }
                        forEachStep(size.width, step) { x ->
                            drawLine(rule, Offset(x, 0f), Offset(x, size.height), hair)
                        }
                    }
                    PaperTemplate.DOTS -> {
                        forEachStep(size.height, step) { y ->
                            forEachStep(size.width, step) { x ->
                                drawCircle(accent, radius = hair * 0.9f, center = Offset(x, y))
                            }
                        }
                    }
                    PaperTemplate.CORNELL -> {
                        // As the page itself has it: a title band, the cue column beside the notes, the summary.
                        val head = step * 1.4f
                        val cue = size.width * 0.3f
                        val summary = size.height * 0.78f
                        var y = head + step
                        while (y < summary - step * 0.5f) {
                            drawLine(rule, Offset(0f, y), Offset(size.width, y), hair)
                            y += step
                        }
                        y = summary + step
                        while (y < size.height - step * 0.4f) {
                            drawLine(rule, Offset(0f, y), Offset(size.width, y), hair)
                            y += step
                        }
                        drawLine(accent, Offset(0f, head), Offset(size.width, head), hair * 1.5f)
                        drawLine(accent, Offset(cue, head), Offset(cue, summary), hair * 1.5f)
                        drawLine(accent, Offset(0f, summary), Offset(size.width, summary), hair * 1.5f)
                    }
                }
            }
        }
        Text(name, style = BanshoType.Note, color = if (selected) Tone.Ink else Tone.Quiet, maxLines = 1)
    }
}

/**
 * Calls [block] for evenly spaced positions across [extent], centred, with at
 * least half a step of margin at both ends so no mark is cut by the edge.
 */
private inline fun forEachStep(extent: Float, step: Float, block: (Float) -> Unit) {
    val count = ((extent - step) / step).toInt() + 1
    var position = (extent - (count - 1) * step) / 2f
    repeat(count) {
        block(position)
        position += step
    }
}

@Composable
internal fun PaperTemplate.label(): String = stringResource(
    when (this) {
        PaperTemplate.BLANK -> R.string.paper_blank
        PaperTemplate.RULED -> R.string.paper_ruled
        PaperTemplate.GRID -> R.string.paper_grid
        PaperTemplate.DOTS -> R.string.paper_dots
        PaperTemplate.CORNELL -> R.string.paper_cornell
    },
)

/** A dialog that asks for one line of text. */
@Composable
internal fun NameDialog(
    title: String,
    initial: String,
    placeholder: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val name = rememberTextFieldState(initial)
    val submit = { onConfirm(name.text.toString()) }
    BanshoDialog(
        title = title,
        onDismiss = onDismiss,
        actions = {
            TextAction(stringResource(R.string.action_cancel), onDismiss)
            BanshoButton(confirm, submit, weight = ButtonWeight.PRIMARY)
        },
    ) {
        BanshoField(
            state = name,
            placeholder = placeholder,
            modifier = Modifier.fillMaxWidth(),
            onDone = submit,
        )
    }
}

/** A dialog that asks before something that cannot be undone. */
@Composable
internal fun ConfirmDialog(
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = true,
) {
    BanshoDialog(
        title = title,
        onDismiss = onDismiss,
        actions = {
            TextAction(stringResource(R.string.action_cancel), onDismiss)
            BanshoButton(
                confirm,
                onConfirm,
                weight = if (danger) ButtonWeight.DANGER else ButtonWeight.PRIMARY,
            )
        },
    ) {
        Text(body, style = BanshoType.Body, color = Tone.Body)
    }
}

/**
 * Where something can be moved: the top of the library, then every folder as a
 * tree, each inside the one it lives in. Where it is now is ticked. A folder
 * cannot go into itself or into a folder inside it, so those are shown, to keep
 * the tree whole, but cannot be chosen.
 *
 * @param current the folder it is in now, or null at the top of the library.
 * @param excluded the folders it cannot be moved into.
 */
@Composable
internal fun MoveDialog(
    folders: List<Folder>,
    current: String?,
    excluded: Set<String>,
    onMove: (folderId: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val tree = remember(folders) { folderTree(folders) }
    val here = current?.takeIf { id -> folders.any { it.id == id } }
    BanshoDialog(
        title = stringResource(R.string.dialog_move_title),
        onDismiss = onDismiss,
        actions = { TextAction(stringResource(R.string.action_cancel), onDismiss) },
    ) {
        LazyColumn(Modifier.heightIn(max = 360.dp).selectableGroup()) {
            item {
                PlaceRow(
                    name = stringResource(R.string.folder_top_level),
                    icon = { Icon(BanshoIcons.Home, contentDescription = null, tint = Tone.Body, modifier = it) },
                    depth = 0,
                    chosen = here == null,
                    enabled = true,
                ) { onMove(null) }
            }
            items(tree, key = { it.folder.id }) { node ->
                val folder = node.folder
                PlaceRow(
                    name = folder.name,
                    icon = { FolderMark(folder.tint(), it) },
                    depth = node.depth,
                    chosen = folder.id == here,
                    enabled = folder.id !in excluded,
                ) { onMove(folder.id) }
            }
        }
    }
}

/** One place in the move dialog, set in by how deep it lies. */
@Composable
private fun PlaceRow(
    name: String,
    icon: @Composable (Modifier) -> Unit,
    depth: Int,
    chosen: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(Corners.Control)
            .clickable(enabled = enabled && !chosen, role = Role.RadioButton, onClick = onClick)
            .semantics { selected = chosen }
            .padding(start = 4.dp + 22.dp * depth.coerceAtMost(MAX_SHOWN_DEPTH), end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A place that cannot be chosen is drawn faint, its folder as well as its name.
        icon(Modifier.size(22.dp).alpha(if (enabled || chosen) 1f else 0.4f))
        Spacer(Modifier.width(12.dp))
        Text(
            name,
            style = BanshoType.Action,
            color = when {
                chosen -> Tone.Accent
                enabled -> Tone.Ink
                else -> Tone.Quiet.copy(alpha = 0.6f)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (chosen) {
            Spacer(Modifier.width(12.dp))
            Icon(BanshoIcons.Check, contentDescription = null, tint = Tone.Accent, modifier = Modifier.size(20.dp))
        }
    }
}

/** Past this depth a folder is set in no further, so a deep tree still fits its dialog. */
private const val MAX_SHOWN_DEPTH = 5

/** A small folder in a folder's own colours: its back board with the tab, and its front. */
@Composable
private fun FolderMark(tint: FolderTint, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val round = w * 0.12f
        drawRoundRect(
            tint.back,
            topLeft = Offset(w * 0.08f, h * 0.2f),
            size = Size(w * 0.84f, h * 0.62f),
            cornerRadius = CornerRadius(round),
        )
        drawRoundRect(
            tint.back,
            topLeft = Offset(w * 0.08f, h * 0.14f),
            size = Size(w * 0.36f, h * 0.2f),
            cornerRadius = CornerRadius(round),
        )
        drawRoundRect(
            tint.front,
            topLeft = Offset(w * 0.08f, h * 0.34f),
            size = Size(w * 0.84f, h * 0.48f),
            cornerRadius = CornerRadius(round),
        )
    }
}

/**
 * The folder the library is copied to: what it is for, before one is chosen,
 * and how it stands once it is.
 */
@Composable
internal fun LinkedFolderDialog(
    status: LinkedFolder.Status,
    onChoose: () -> Unit,
    onUnlink: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!status.linked) {
        BanshoDialog(
            title = stringResource(R.string.linked_folder_title_new),
            onDismiss = onDismiss,
            actions = {
                TextAction(stringResource(R.string.action_not_now), onDismiss)
                BanshoButton(stringResource(R.string.linked_folder_choose), onChoose, weight = ButtonWeight.PRIMARY)
            },
        ) {
            Text(stringResource(R.string.linked_folder_about), style = BanshoType.Body, color = Tone.Body)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.linked_folder_hint), style = BanshoType.Note, color = Tone.Quiet)
        }
        return
    }
    BanshoDialog(
        title = stringResource(R.string.linked_folder_title),
        onDismiss = onDismiss,
        actions = {
            TextAction(stringResource(R.string.linked_folder_stop), onUnlink, color = Tone.Danger)
            TextAction(stringResource(R.string.linked_folder_change), onChoose)
            BanshoButton(stringResource(R.string.action_done), onDismiss, weight = ButtonWeight.PRIMARY)
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(BanshoIcons.FolderLink, contentDescription = null, tint = Tone.Ink, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text(status.folderName.orEmpty(), style = BanshoType.Action, fontWeight = FontWeight.SemiBold, color = Tone.Ink)
                val (line, colour) = when {
                    status.problem == LinkedFolder.Problem.NO_ACCESS ->
                        stringResource(R.string.linked_folder_no_access) to Tone.Danger
                    status.problem == LinkedFolder.Problem.FAILED ->
                        stringResource(R.string.linked_folder_failed) to Tone.Danger
                    status.activity == LinkedFolder.Activity.COPYING ->
                        stringResource(R.string.linked_folder_copying) to Tone.Quiet
                    status.activity == LinkedFolder.Activity.BRINGING_IN ->
                        stringResource(R.string.linked_folder_bringing_in) to Tone.Quiet
                    else -> stringResource(R.string.linked_folder_up_to_date) to Tone.Quiet
                }
                Text(line, style = BanshoType.Note, color = colour)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.linked_folder_how), style = BanshoType.Body, color = Tone.Body)
    }
}

/**
 * Sync with the person's Google Drive: what it does, before an account is
 * connected, and how it stands once one is.
 */
@Composable
internal fun SyncDialog(
    status: CloudSync.Status,
    connecting: Boolean,
    failure: GoogleDrive.Failure?,
    onConnect: () -> Unit,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit,
    now: Long = System.currentTimeMillis(),
) {
    val account = status.account
    if (account == null) {
        BanshoDialog(
            title = stringResource(R.string.sync_title_new),
            onDismiss = onDismiss,
            actions = {
                TextAction(stringResource(R.string.action_not_now), onDismiss)
                BanshoButton(
                    stringResource(if (connecting) R.string.sync_connecting else R.string.sync_connect),
                    onConnect,
                    weight = ButtonWeight.PRIMARY,
                    enabled = !connecting,
                )
            },
        ) {
            Text(stringResource(R.string.sync_about), style = BanshoType.Body, color = Tone.Body)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.sync_hint), style = BanshoType.Note, color = Tone.Quiet)
            if (failure != null) {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(failureText(failure)), style = BanshoType.Note, color = Tone.Danger)
            }
        }
        return
    }
    val signIn = status.problem == CloudSync.Problem.SIGN_IN
    BanshoDialog(
        title = stringResource(R.string.sync_title),
        onDismiss = onDismiss,
        actions = {
            TextAction(stringResource(R.string.sync_disconnect), onDisconnect, color = Tone.Danger)
            if (signIn) {
                TextAction(stringResource(R.string.sync_sign_in), onConnect, enabled = !connecting)
            } else {
                TextAction(stringResource(R.string.sync_now), onSyncNow, enabled = !status.syncing)
            }
            BanshoButton(stringResource(R.string.action_done), onDismiss, weight = ButtonWeight.PRIMARY)
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(BanshoIcons.Sync, contentDescription = null, tint = Tone.Ink, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    account,
                    style = BanshoType.Action,
                    fontWeight = FontWeight.SemiBold,
                    color = Tone.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val (line, colour) = syncLine(status, now)
                Text(line, style = BanshoType.Note, color = colour)
                if (status.waitingFiles > 0 && status.problem == null && !status.syncing) {
                    Text(
                        pluralStringResource(R.plurals.sync_waiting_files, status.waitingFiles, status.waitingFiles),
                        style = BanshoType.Note,
                        color = Tone.Quiet,
                    )
                }
            }
        }
        val space = status.space
        val limit = space?.limit
        if (space != null && limit != null) {
            val context = LocalContext.current
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(
                    R.string.sync_space,
                    Formatter.formatShortFileSize(context, space.used),
                    Formatter.formatShortFileSize(context, limit),
                ),
                style = BanshoType.Note,
                color = Tone.Quiet,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.sync_when), style = BanshoType.Body, color = Tone.Body)
    }
}

/** How sync stands, in one line, and the colour to say it in. */
@Composable
private fun syncLine(status: CloudSync.Status, now: Long): Pair<String, Color> {
    val problem = status.problem
    if (problem != null) {
        val text = when (problem) {
            CloudSync.Problem.SIGN_IN -> R.string.sync_problem_sign_in
            CloudSync.Problem.OFFLINE -> R.string.sync_problem_offline
            CloudSync.Problem.FULL -> R.string.sync_problem_full
            CloudSync.Problem.UPDATE -> R.string.sync_problem_update
            CloudSync.Problem.FAILED -> R.string.sync_problem_failed
        }
        return stringResource(text) to Tone.Danger
    }
    if (status.syncing) {
        val progress = status.progress
        val counted = progress != null && progress.total > 0
        val text = when {
            progress == null -> stringResource(R.string.sync_working)
            progress.phase == Progress.Phase.LOOKING -> stringResource(R.string.sync_looking)
            !counted -> stringResource(R.string.sync_working)
            progress.phase == Progress.Phase.BRINGING_IN -> stringResource(R.string.sync_bringing_in, progress.done + 1, progress.total)
            progress.phase == Progress.Phase.FETCHING_FILES -> stringResource(R.string.sync_fetching_files, progress.done + 1, progress.total)
            progress.phase == Progress.Phase.SENDING_FILES -> stringResource(R.string.sync_sending_files, progress.done + 1, progress.total)
            progress.phase == Progress.Phase.SENDING -> stringResource(R.string.sync_sending, minOf(progress.done + 1, progress.total), progress.total)
            else -> stringResource(R.string.sync_working)
        }
        return text to Tone.Quiet
    }
    val last = status.lastSync ?: return stringResource(R.string.sync_not_yet) to Tone.Quiet
    val ago = if (now - last < DateUtils.MINUTE_IN_MILLIS) {
        stringResource(R.string.sync_just_now)
    } else {
        DateUtils.getRelativeTimeSpanString(last, now, DateUtils.MINUTE_IN_MILLIS, 0).toString()
    }
    return stringResource(R.string.sync_up_to_date, ago) to Tone.Quiet
}

private fun failureText(failure: GoogleDrive.Failure): Int = when (failure) {
    GoogleDrive.Failure.NO_PLAY_SERVICES -> R.string.sync_failure_no_play
    GoogleDrive.Failure.NOT_REGISTERED -> R.string.sync_failure_not_registered
    GoogleDrive.Failure.OFFLINE -> R.string.sync_failure_offline
    GoogleDrive.Failure.CANCELLED, GoogleDrive.Failure.REFUSED -> R.string.sync_failure_refused
}

/**
 * The licences: the app's own, and the notices of the work by others that it
 * includes, read from the copy every APK carries in its assets.
 */
@Composable
internal fun LicencesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val notices by produceState(initialValue = emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            try {
                context.assets.open(NOTICES_ASSET).bufferedReader().use { it.readLines() }
            } catch (missing: IOException) {
                emptyList()
            }
        }
    }
    BanshoDialog(
        title = stringResource(R.string.library_licences),
        onDismiss = onDismiss,
        actions = { TextAction(stringResource(R.string.action_close), onDismiss, color = Tone.Ink) },
    ) {
        LazyColumn(Modifier.heightIn(max = 480.dp)) {
            items(noticeParagraphs(notices)) { (heading, text) ->
                Text(
                    text,
                    style = if (heading) BanshoType.Action else BanshoType.Note,
                    fontWeight = if (heading) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (heading) Tone.Ink else Tone.Body,
                    modifier = Modifier.padding(top = if (heading) 14.dp else 8.dp),
                )
            }
        }
    }
}

/**
 * The notices file is Markdown, wrapped by hand: its lines are joined back
 * into paragraphs, its headings set apart (the title, which the dialog shows,
 * left out), list items started on their own and quotes shown as plain text.
 *
 * @return each paragraph, and whether it is a heading.
 */
internal fun noticeParagraphs(lines: List<String>): List<Pair<Boolean, String>> {
    val out = ArrayList<Pair<Boolean, String>>()
    val current = StringBuilder()
    fun flush() {
        if (current.isNotBlank()) out += false to current.toString().trim()
        current.clear()
    }
    for (raw in lines) {
        val line = raw.trimEnd()
        val bare = line.trimStart('>', ' ')
        when {
            line.startsWith("# ") -> flush()
            line.startsWith("#") -> {
                flush()
                out += true to line.trimStart('#', ' ')
            }
            bare.isEmpty() -> flush()
            bare.startsWith("- ") -> {
                flush()
                current.append("\u2022 ").append(bare.drop(2))
            }
            else -> {
                if (current.isNotEmpty()) current.append(' ')
                current.append(bare)
            }
        }
    }
    flush()
    return out.map { (heading, text) -> heading to text.replace("`", "") }
}

/** Where the notices of the work by others are in the app's assets: put there by the build, from the repository. */
internal const val NOTICES_ASSET = "legal/THIRD_PARTY_NOTICES.md"

/** Renders whichever dialog is open. */
@Composable
internal fun LibraryDialogHost(
    dialog: LibraryDialog?,
    state: LibraryUiState,
    on: LibraryCallbacks,
    show: (LibraryDialog) -> Unit = {},
    onDismiss: () -> Unit,
) {
    when (dialog) {
        null -> Unit
        LibraryDialog.NewNotebook -> NewNotebookDialog(
            prefs = state.prefs,
            onCreate = { title, paper, landscape, letter, cover ->
                onDismiss()
                on.createNotebook(title, paper, landscape, letter, cover)
            },
            onDismiss = onDismiss,
        )
        LibraryDialog.NewFolder -> NameDialog(
            title = stringResource(R.string.dialog_new_folder_title),
            initial = "",
            placeholder = stringResource(R.string.folder_default_name),
            confirm = stringResource(R.string.action_create),
            onConfirm = {
                onDismiss()
                on.createFolder(it)
            },
            onDismiss = onDismiss,
        )
        is LibraryDialog.Rename -> NameDialog(
            title = stringResource(R.string.dialog_rename_title),
            initial = dialog.item.notebook.title,
            placeholder = stringResource(R.string.untitled),
            confirm = stringResource(R.string.action_save),
            onConfirm = {
                onDismiss()
                on.rename(dialog.item.notebook.id, it)
            },
            onDismiss = onDismiss,
        )
        is LibraryDialog.RenameFolder -> NameDialog(
            title = stringResource(R.string.dialog_rename_folder_title),
            initial = dialog.folder.name,
            placeholder = stringResource(R.string.folder_default_name),
            confirm = stringResource(R.string.action_save),
            onConfirm = {
                onDismiss()
                on.renameFolder(dialog.folder.id, it)
            },
            onDismiss = onDismiss,
        )
        is LibraryDialog.Move -> MoveDialog(
            folders = state.allFolders,
            current = dialog.item.notebook.folderId,
            excluded = emptySet(),
            onMove = {
                onDismiss()
                on.move(dialog.item.notebook.id, it)
            },
            onDismiss = onDismiss,
        )
        is LibraryDialog.MoveFolder -> MoveDialog(
            folders = state.allFolders,
            current = dialog.folder.parentId,
            excluded = remember(state.allFolders, dialog.folder.id) {
                folderAndInside(state.allFolders, dialog.folder.id)
            },
            onMove = {
                onDismiss()
                on.moveFolder(dialog.folder.id, it)
            },
            onDismiss = onDismiss,
        )
        is LibraryDialog.DeleteForever -> ConfirmDialog(
            title = stringResource(R.string.dialog_delete_forever_title),
            body = stringResource(R.string.dialog_delete_forever_body, dialog.item.notebook.title),
            confirm = stringResource(R.string.notebook_delete_forever),
            onConfirm = {
                onDismiss()
                on.deleteForever(dialog.item.notebook.id)
            },
            onDismiss = onDismiss,
        )
        LibraryDialog.EmptyTrash -> ConfirmDialog(
            title = stringResource(R.string.dialog_empty_trash_title),
            body = pluralStringResource(R.plurals.dialog_empty_trash_body, state.trashCount, state.trashCount),
            confirm = stringResource(R.string.library_empty_trash_action),
            onConfirm = {
                onDismiss()
                on.emptyTrash()
            },
            onDismiss = onDismiss,
        )
        LibraryDialog.Licences -> LicencesDialog(onDismiss)
        LibraryDialog.Sync -> SyncDialog(
            status = state.cloud,
            connecting = state.connecting,
            failure = state.connectFailure,
            onConnect = on.connectDrive,
            onSyncNow = on.syncNow,
            onDisconnect = { show(LibraryDialog.StopSync) },
            onDismiss = {
                onDismiss()
                on.dismissConnectFailure()
            },
        )
        LibraryDialog.StopSync -> ConfirmDialog(
            title = stringResource(R.string.sync_stop_title),
            body = stringResource(R.string.sync_stop_body),
            confirm = stringResource(R.string.sync_disconnect),
            onConfirm = {
                onDismiss()
                on.disconnectDrive()
            },
            onDismiss = { show(LibraryDialog.Sync) },
        )
        LibraryDialog.LinkedFolder -> LinkedFolderDialog(
            status = state.linked,
            onChoose = {
                onDismiss()
                on.chooseLinkedFolder()
            },
            onUnlink = {
                onDismiss()
                on.unlinkFolder()
            },
            onDismiss = onDismiss,
        )
        is LibraryDialog.DeleteFolder -> ConfirmDialog(
            title = stringResource(R.string.dialog_delete_folder_title),
            body = stringResource(R.string.dialog_delete_folder_body),
            confirm = stringResource(R.string.folder_delete),
            onConfirm = {
                onDismiss()
                on.deleteFolder(dialog.folder.id)
            },
            onDismiss = onDismiss,
        )
    }
}

package app.bansho.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.bansho.R
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.ui.components.BanshoDialog
import app.bansho.ui.components.BanshoMenu
import app.bansho.ui.components.BanshoMenuItem
import app.bansho.ui.components.ButtonWeight
import app.bansho.ui.components.IconAction
import app.bansho.ui.components.BanshoButton
import app.bansho.ui.components.SectionLabel
import app.bansho.ui.components.Swatch
import app.bansho.ui.components.TextAction
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.library.PaperChoice
import app.bansho.ui.library.label
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.Tone

/**
 * Every page of the notebook at once, on a sheet over the editor. Tapping a
 * page goes to it; each page has a menu for adding, copying, moving, re-papering
 * and deleting.
 */
@Composable
internal fun PagesOverview(
    pages: List<PageInfo>,
    current: Int,
    thumbnails: ThumbnailSource,
    on: EditorCallbacks,
    onClose: () -> Unit,
    locked: Boolean = false,
) {
    var paperFor by remember { mutableStateOf<PageInfo?>(null) }
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = (current - 3).coerceAtLeast(0))

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(horizontal = 20.dp, vertical = 28.dp)
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .background(Tone.Surface, Corners.Sheet)
                .clip(Corners.Sheet),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.pages_title),
                    style = BanshoType.Title,
                    color = Tone.Ink,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (!locked) {
                    IconAction(BanshoIcons.Plus, stringResource(R.string.pages_add_last), onClick = {
                        on.addPage(pages.lastIndex)
                    })
                }
                IconAction(BanshoIcons.Close, stringResource(R.string.pages_close), onClick = onClose)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Tone.Line))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(132.dp),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 24.dp, end = 12.dp, top = 20.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
                    PageThumb(
                        page = page,
                        current = index == current,
                        thumbnails = thumbnails,
                        onOpen = {
                            on.goToPage(index)
                            onClose()
                        },
                        menu = if (locked) {
                            null
                        } else {
                            { dismiss ->
                            BanshoMenuItem(stringResource(R.string.page_add_after), icon = BanshoIcons.AddPage, onClick = {
                                dismiss()
                                on.addPage(index)
                            })
                            BanshoMenuItem(stringResource(R.string.page_duplicate), icon = BanshoIcons.Copy, onClick = {
                                dismiss()
                                on.duplicatePage(index)
                            })
                            BanshoMenuItem(
                                stringResource(R.string.page_move_up),
                                icon = BanshoIcons.ArrowUp,
                                enabled = index > 0,
                                onClick = {
                                    dismiss()
                                    on.movePage(index, index - 1)
                                },
                            )
                            BanshoMenuItem(
                                stringResource(R.string.page_move_down),
                                icon = BanshoIcons.ArrowDown,
                                enabled = index < pages.lastIndex,
                                onClick = {
                                    dismiss()
                                    on.movePage(index, index + 1)
                                },
                            )
                            BanshoMenuItem(stringResource(R.string.menu_paper), icon = BanshoIcons.Paper, onClick = {
                                dismiss()
                                paperFor = page
                            })
                            BanshoMenuItem(
                                stringResource(R.string.page_delete),
                                icon = BanshoIcons.Trash,
                                danger = true,
                                enabled = pages.size > 1,
                                onClick = {
                                    dismiss()
                                    on.deletePage(index)
                                },
                            )
                        }
                        },
                    )
                }
            }
        }
    }

    paperFor?.let { page ->
        PagePaperDialog(
            current = page.paper,
            onApply = { paper ->
                paperFor = null
                on.setPaper(page.number - 1, paper)
            },
            onDismiss = { paperFor = null },
        )
    }
}

@Composable
private fun PageThumb(
    page: PageInfo,
    current: Boolean,
    thumbnails: ThumbnailSource,
    onOpen: () -> Unit,
    menu: (@Composable (dismiss: () -> Unit) -> Unit)?,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val picture by produceState<Bitmap?>(initialValue = null, page.id, page.version) {
        value = thumbnails.load(page.id, page.version) ?: value
    }
    val description = stringResource(
        if (current) R.string.page_current else R.string.editor_page_number,
        page.number,
    )
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(end = 12.dp)
                .aspectRatio((page.size.width / page.size.height).coerceIn(0.4f, 2.5f))
                .background(Color(page.paper.tone.argb), Corners.Small)
                // The page in view wears the accent; the others a hairline, so a white page shows on the white sheet.
                .border(if (current) 2.dp else 1.dp, if (current) Tone.Accent else Tone.Line, Corners.Small)
                .clip(Corners.Small)
                .clickable(role = Role.Button, onClick = onOpen)
                .semantics {
                    contentDescription = description
                    selected = current
                },
        ) {
            picture?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                page.number.toString(),
                style = BanshoType.Note,
                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                color = if (current) Tone.Accent else Tone.Quiet,
                modifier = Modifier.weight(1f).padding(start = 2.dp),
            )
            // A locked notebook's pages can be looked at and opened, but not changed.
            if (menu != null) {
                Box {
                    IconAction(
                        BanshoIcons.More,
                        stringResource(R.string.page_options, page.number),
                        onClick = { menuOpen = true },
                        tint = Tone.Quiet,
                    )
                    BanshoMenu(menuOpen, onDismiss = { menuOpen = false }) { menu { menuOpen = false } }
                }
            }
        }
    }
}

/** Lets the paper of one page be changed after the fact. */
@Composable
internal fun PagePaperDialog(current: Paper, onApply: (Paper) -> Unit, onDismiss: () -> Unit) {
    var template by remember { mutableStateOf(current.template) }
    var tone by remember { mutableStateOf(current.tone) }
    BanshoDialog(
        title = stringResource(R.string.page_paper_title),
        onDismiss = onDismiss,
        maxWidth = 480.dp,
        actions = {
            TextAction(stringResource(R.string.action_cancel), onDismiss)
            BanshoButton(
                stringResource(R.string.paper_apply),
                onClick = { onApply(Paper(template, tone)) },
                weight = ButtonWeight.PRIMARY,
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (option in PaperTemplate.entries) {
                    PaperChoice(option, tone, selected = option == template) { template = option }
                }
            }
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
        }
    }
}

package app.bansho.ui.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.bansho.R
import app.bansho.model.Links
import app.bansho.model.TableElement
import app.bansho.ui.components.BanshoButton
import app.bansho.ui.components.BanshoField
import app.bansho.ui.components.BanshoMenuItem
import app.bansho.ui.components.ButtonWeight
import app.bansho.ui.components.ChoiceRow
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Tone

/**
 * Where the selection leads: a page of this notebook, or a web address.
 * A tap on its chain mark, or on it while the notebook is locked for reading,
 * then goes there.
 */
@Composable
internal fun LinkCard(current: String?, pages: List<PageInfo>, onLink: (String?) -> Unit) {
    var web by remember { mutableIntStateOf(if (Links.isWeb(current)) 1 else 0) }
    val linkedPage = Links.pageOf(current)
    Column(Modifier.width(300.dp).padding(horizontal = 6.dp)) {
        Text(
            stringResource(R.string.link_title),
            style = BanshoType.Name,
            color = Tone.Ink,
            modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 10.dp),
        )
        ChoiceRow(
            listOf(stringResource(R.string.link_page), stringResource(R.string.link_web)),
            selected = web,
            onSelect = { web = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        )
        Spacer(Modifier.height(8.dp))
        if (web == 0) {
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                for (page in pages) {
                    BanshoMenuItem(
                        stringResource(R.string.link_page_number, page.number),
                        icon = BanshoIcons.Page,
                        onClick = { onLink(Links.toPage(page.id)) },
                        checked = page.id == linkedPage,
                    )
                }
            }
        } else {
            val address = rememberTextFieldState(if (Links.isWeb(current)) current.orEmpty() else "")
            val url = Links.cleanWeb(address.text.toString())
            Column(Modifier.padding(horizontal = 6.dp)) {
                BanshoField(
                    state = address,
                    placeholder = stringResource(R.string.insert_web_hint),
                    modifier = Modifier.fillMaxWidth(),
                    maxLength = Links.MAX_LENGTH,
                    leading = { Icon(BanshoIcons.Link, contentDescription = null, tint = Tone.Quiet, modifier = Modifier.size(18.dp)) },
                    onDone = { if (url != null) onLink(url) },
                )
                Spacer(Modifier.height(8.dp))
                BanshoButton(
                    stringResource(R.string.link_apply),
                    onClick = { if (url != null) onLink(url) },
                    weight = ButtonWeight.PRIMARY,
                    enabled = url != null && url != current,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (current != null) {
            Spacer(Modifier.height(4.dp))
            BanshoMenuItem(stringResource(R.string.link_remove), icon = BanshoIcons.Unlink, onClick = { onLink(null) }, danger = true)
        }
    }
}

/** The rows, columns and heading of a table selected alone. The card stays open, so a table can grow a step at a time. */
@Composable
internal fun TableCard(table: TableElement, onEdit: ((TableElement) -> TableElement) -> Unit) {
    Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max)) {
        BanshoMenuItem(
            stringResource(R.string.table_add_row),
            icon = BanshoIcons.RowAdd,
            onClick = { onEdit { it.withRowAdded(it.rows - 1) } },
            enabled = table.rows < TableElement.MAX_ROWS,
        )
        BanshoMenuItem(
            stringResource(R.string.table_add_column),
            icon = BanshoIcons.ColumnAdd,
            onClick = { onEdit { it.withColumnAdded(it.columns - 1) } },
            enabled = table.columns < TableElement.MAX_COLUMNS,
        )
        BanshoMenuItem(
            stringResource(R.string.table_remove_row),
            icon = BanshoIcons.RowRemove,
            onClick = { onEdit { it.withRowRemoved(it.rows - 1) } },
            enabled = table.rows > 1,
        )
        BanshoMenuItem(
            stringResource(R.string.table_remove_column),
            icon = BanshoIcons.ColumnRemove,
            onClick = { onEdit { it.withColumnRemoved(it.columns - 1) } },
            enabled = table.columns > 1,
        )
        BanshoMenuItem(
            stringResource(R.string.table_header),
            icon = BanshoIcons.Heading,
            onClick = { onEdit { it.copy(header = !it.header) } },
            checked = table.header,
        )
    }
}

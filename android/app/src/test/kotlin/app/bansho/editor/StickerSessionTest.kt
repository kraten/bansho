package app.bansho.editor

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.bansho.data.BanshoData
import app.bansho.data.db.BanshoDatabase
import app.bansho.ink.PageEntry
import app.bansho.ink.PageItems
import app.bansho.ink.StickerItem
import app.bansho.model.Affine
import app.bansho.model.Ids
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.StickerElement
import app.bansho.stickers.StickerShelf
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A sticker's life in an open notebook, against the real storage and the real
 * sticker shelf: placed, undone, redone, moved, and found again on reopening.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class StickerSessionTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var data: BanshoData
    private lateinit var scope: CoroutineScope
    private val shelf = StickerShelf(context.assets)
    private val items = PageItems(shelf)

    @Before
    fun setUp() {
        data = BanshoData(context, BanshoDatabase.inMemory(context))
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        // The database lives in memory and goes with the test; only the save loop needs stopping.
        scope.cancel()
    }

    private suspend fun open(notebookId: String): EditorSession {
        val session = EditorSession(notebookId, data.documents, items, loader = scope, writer = scope)
        session.open()
        assertThat(session.status).isEqualTo(EditorSession.Status.READY)
        session.requestLoad(0)
        withTimeout(10_000) { while (session.pages[0].load != PageEntry.Load.LOADED) delay(10) }
        return session
    }

    private fun sticker(pageId: String, z: Long, key: String = "cheeky-piggies/ok"): StickerItem {
        val art = shelf.art(key)!!
        val (width, height) = shelf.placedSize(key, art)
        return StickerItem(
            StickerElement(Ids.next(), pageId, z, key, width, height, Affine.translation(200f, 300f)),
            art,
        )
    }

    @Test
    fun `a sticker is placed undone redone moved and found again on reopening`() = runBlocking<Unit> {
        val notebook = data.library.createNotebook("Stickers", null, Paper.DEFAULT, PageSize.A4, 0)
        val session = open(notebook.id)
        val entry = session.pages.single()
        val placed = sticker(entry.id, session.nextZ())

        session.addInk(entry, listOf(placed))
        session.flush()
        assertThat(entry.elements).containsExactly(placed)
        assertThat(data.documents.elements(entry.id)).containsExactly(placed.model)
        assertThat(session.canUndo).isTrue()

        session.undo()
        session.flush()
        assertThat(entry.elements).isEmpty()
        assertThat(data.documents.elements(entry.id)).isEmpty()

        session.redo()
        session.flush()
        assertThat(data.documents.elements(entry.id)).containsExactly(placed.model)

        // Dragged and made twice the size: one edit, as the selection commits it.
        val grown = placed.withTransform(placed.model.transform.then(Affine.scale(2f, 2f, 200f, 300f)))
        session.replaceInk(entry, listOf(placed), listOf(grown))
        session.flush()
        assertThat(grown.model.bounds.width).isWithin(0.01f).of(placed.model.bounds.width * 2f)
        session.close()

        val reopened = open(notebook.id)
        val found = reopened.pages.single().elements.single()
        assertThat(found).isInstanceOf(StickerItem::class.java)
        assertThat(found.model).isEqualTo(grown.model)
        // The drawing is the shelf's own, read once and shared.
        assertThat((found as StickerItem).art).isSameInstanceAs(shelf.art("cheeky-piggies/ok"))
    }

    @Test
    fun `an arrow given a colour keeps it when the notebook is reopened`() = runBlocking<Unit> {
        val notebook = data.library.createNotebook("Arrows", null, Paper.DEFAULT, PageSize.A4, 0)
        val session = open(notebook.id)
        val entry = session.pages.single()
        val green = 0xFF1F7A54.toInt()
        val key = "arrows/arrow-5"
        val plain = StickerItem(StickerElement(Ids.next(), entry.id, session.nextZ(), key, 60f, 50f), shelf.art(key)!!)
        session.addInk(entry, listOf(plain))
        // Recoloured, as the selection bar does it: the same sticker under the same id, drawn anew.
        val coloured = StickerItem(plain.model.copy(tint = green), shelf.art(key, green)!!)
        session.replaceInk(entry, listOf(plain), listOf(coloured))
        session.flush()
        session.close()

        val found = open(notebook.id).pages.single().elements.single() as StickerItem
        assertThat(found.model.id).isEqualTo(plain.id)
        assertThat(found.model.tint).isEqualTo(green)
        assertThat(found.art).isSameInstanceAs(shelf.art(key, green))
        assertThat(found.art).isNotSameInstanceAs(shelf.art(key))

        assertThat((data.documents.elements(entry.id).single() as StickerElement).tint).isEqualTo(green)
    }

    @Test
    fun `a page copied with a sticker on it gets a sticker of its own`() = runBlocking<Unit> {
        val notebook = data.library.createNotebook("Copies", null, Paper.DEFAULT, PageSize.A4, 0)
        val session = open(notebook.id)
        val entry = session.pages.single()
        val placed = sticker(entry.id, session.nextZ(), "paper/star")
        session.addInk(entry, listOf(placed))

        assertThat(session.duplicatePage(0)).isEqualTo(1)
        session.flush()
        val copy = data.documents.elements(session.pages[1].id).single() as StickerElement
        assertThat(copy.id).isNotEqualTo(placed.id)
        assertThat(copy.sticker).isEqualTo("paper/star")
        assertThat(copy.transform).isEqualTo(placed.model.transform)
        assertThat(data.documents.elements(entry.id)).containsExactly(placed.model)
    }

    @Test
    fun `a sticker this version does not carry is not shown and not lost`() = runBlocking<Unit> {
        val notebook = data.library.createNotebook("From elsewhere", null, Paper.DEFAULT, PageSize.A4, 0)
        val pageId = data.documents.pages(notebook.id).single().id
        // Written by some later version, from a pack that does not ship with this one.
        val unknown = StickerElement(Ids.next(), pageId, 5, "future-pack/comet", 100f, 100f)
        data.documents.applyEdit(notebook.id, emptyList(), listOf(unknown))

        val session = open(notebook.id)
        val entry = session.pages.single()
        assertThat(entry.elements).isEmpty()

        // Working on the page around it leaves it exactly as it was.
        val placed = sticker(entry.id, session.nextZ())
        session.addInk(entry, listOf(placed))
        session.undo()
        session.redo()
        session.flush()
        assertThat(data.documents.elements(pageId)).containsExactly(unknown, placed.model)
    }
}

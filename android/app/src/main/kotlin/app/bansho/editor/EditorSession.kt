package app.bansho.editor

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.bansho.data.DocumentRepository
import app.bansho.ink.PageEntry
import app.bansho.ink.PageItem
import app.bansho.ink.PageItems
import app.bansho.ink.pictureFile
import app.bansho.model.Ids
import app.bansho.model.Notebook
import app.bansho.model.OrderKey
import app.bansho.model.Page
import app.bansho.model.Paper
import app.bansho.model.UndoStack
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The open notebook: its pages, the ink in memory, undo history and saving.
 *
 * Everything here runs on the main thread. A change is applied to memory at
 * once (so the screen never waits for storage), recorded for undo, and queued
 * for the database. The queue is drained in order by [writer], a scope that
 * outlives the editor screen, so leaving the notebook never drops a write.
 */
internal class EditorSession(
    val notebookId: String,
    private val documents: DocumentRepository,
    private val items: PageItems,
    private val loader: CoroutineScope,
    private val writer: CoroutineScope,
) {
    enum class Status { LOADING, READY, MISSING }

    interface Listener {
        /** Pages were added, removed, reordered or resized. */
        fun onPagesChanged()

        /** The ink of one page changed. */
        fun onInkChanged(entry: PageEntry)

        /** The paper or background of one page changed. */
        fun onBackgroundChanged(entry: PageEntry)

        /** A picture or PDF that a page was drawn without is here now. Nothing on the page has changed. */
        fun onFilesArrived(entry: PageEntry)

        /** A page's ink was dropped from memory. */
        fun onUnloaded(entry: PageEntry)
    }

    var status by mutableStateOf(Status.LOADING)
        private set
    var notebook by mutableStateOf<Notebook?>(null)
        private set

    /** Rises whenever the page list changes, so Compose can observe it. */
    var pagesVersion by mutableIntStateOf(0)
        private set

    /** Rises whenever any ink changes. Drives thumbnail refresh. */
    var inkVersion by mutableIntStateOf(0)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** True after a write to storage failed. The editor shows a warning. */
    var saveFailed by mutableStateOf(false)
        private set

    val pages = ArrayList<PageEntry>()

    private val listeners = ArrayList<Listener>()
    private val history = UndoStack<Edit>()
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private var lastZ = 0L
    private var focusFirst = 0
    private var focusLast = 0
    private var live: LiveEdit? = null

    init {
        writer.launch {
            for (task in queue) {
                try {
                    task()
                } catch (failure: Exception) {
                    Log.e(TAG, "Saving failed", failure)
                    saveFailed = true
                }
            }
        }
    }

    fun addListener(listener: Listener) {
        listeners += listener
    }

    fun removeListener(listener: Listener) {
        listeners -= listener
    }

    suspend fun open() {
        val loaded = documents.notebook(notebookId)
        if (loaded == null || loaded.trashedAt != null) {
            status = Status.MISSING
            return
        }
        val stored = documents.pages(notebookId)
        pages.clear()
        stored.mapTo(pages, ::PageEntry)
        if (pages.isEmpty()) {
            // A notebook always has a page to write on.
            val page = Page(Ids.next(), notebookId, OrderKey.FIRST, loaded.pageSize, loaded.paper, null)
            pages += PageEntry(page).apply { load = PageEntry.Load.LOADED }
            enqueue(null) { documents.savePage(page) }
        }
        notebook = loaded
        status = Status.READY
        pagesVersion++
        listeners.forEach { it.onPagesChanged() }
    }

    /** Waits until everything queued so far has reached storage. */
    suspend fun flush() {
        val done = CompletableDeferred<Unit>()
        // After close() nothing more can be queued, and nothing is waiting either.
        if (queue.trySend { done.complete(Unit) }.isFailure) return
        done.await()
    }

    /** Stops the save queue once it has drained. Call when the editor closes. */
    fun close() {
        queue.close()
    }

    fun indexOf(pageId: String): Int = pages.indexOfFirst { it.id == pageId }

    /** A stacking value above everything this session has seen. */
    fun nextZ(): Long {
        lastZ = max(lastZ + 1, System.currentTimeMillis() shl 16)
        return lastZ
    }

    // ---- Loading ink ---------------------------------------------------------------

    /** Tells the session which pages are on screen, so their ink is kept and loaded. */
    fun setFocus(first: Int, last: Int) {
        focusFirst = first
        focusLast = last
        for (index in (first - PRELOAD)..(last + PRELOAD)) requestLoad(index)
    }

    fun requestLoad(index: Int) {
        val entry = pages.getOrNull(index) ?: return
        if (entry.load != PageEntry.Load.NOT_LOADED) return
        entry.load = PageEntry.Load.LOADING
        loader.launch {
            val models = documents.elements(entry.id)
            val built = withContext(Dispatchers.Default) {
                models.mapNotNull(items::create)
            }
            if (entry.load != PageEntry.Load.LOADING || entry !in pages) return@launch
            // Ink written while the page was loading is already in the list;
            // what comes from storage is older and goes underneath it.
            val known = entry.elements.mapTo(HashSet()) { it.id }
            val merged = (built.filter { it.id !in known } + entry.elements).sortedBy { it.model.z }
            entry.elements.clear()
            entry.elements.addAll(merged)
            entry.load = PageEntry.Load.LOADED
            entry.mutated()
            built.maxOfOrNull { it.model.z }?.let { lastZ = max(lastZ, it) }
            inkVersion++
            listeners.forEach { it.onInkChanged(entry) }
            evictFarPages()
        }
    }

    /** Drops the ink of pages far from the screen so a long notebook stays light. */
    private fun evictFarPages() {
        val loaded = pages.withIndex().filter { it.value.load == PageEntry.Load.LOADED }
        if (loaded.size <= MAX_LOADED) return
        val candidates = loaded
            .filter { (index, entry) ->
                entry.pendingWrites == 0 && entry.hidden.isEmpty() &&
                    index !in (focusFirst - PRELOAD)..(focusLast + PRELOAD)
            }
            .sortedByDescending { (index, _) -> distanceFromFocus(index) }
        for ((_, entry) in candidates.take(loaded.size - MAX_LOADED)) {
            entry.elements.clear()
            entry.load = PageEntry.Load.NOT_LOADED
            entry.mutated()
            listeners.forEach { it.onUnloaded(entry) }
        }
    }

    private fun distanceFromFocus(index: Int): Int =
        if (index < focusFirst) focusFirst - index else abs(index - focusLast)

    // ---- Ink edits -----------------------------------------------------------------

    /** Adds finished strokes, or a sticker, to a page as one undo step. */
    fun addInk(entry: PageEntry, added: List<PageItem>) {
        if (added.isEmpty()) return
        commit(Edit.Ink(entry.id, emptyList(), added))
    }

    /** Replaces ink on a page as one undo step: recolour, move, delete, duplicate. */
    fun replaceInk(entry: PageEntry, removed: List<PageItem>, added: List<PageItem>) {
        if (removed.isEmpty() && added.isEmpty()) return
        commit(Edit.Ink(entry.id, removed, added))
    }

    /** Removes everything written on a page, as one step that can be undone. */
    fun clearPage(index: Int) {
        val entry = pages.getOrNull(index) ?: return
        if (entry.elements.isEmpty()) return
        replaceInk(entry, entry.elements.toList(), emptyList())
    }

    /**
     * Starts an edit that is shown while it happens (an eraser drag) but only
     * becomes one undo step, and only reaches storage, when [endLive] commits it.
     */
    fun beginLive() {
        endLive(commit = true)
        live = LiveEdit()
    }

    /** Applies one step of the live edit to memory. */
    fun applyLive(entry: PageEntry, removed: List<PageItem>, added: List<PageItem>) {
        val edit = live ?: return
        edit.record(entry.id, removed, added)
        entry.replace(removed, added)
        inkVersion++
        listeners.forEach { it.onInkChanged(entry) }
    }

    fun endLive(commit: Boolean) {
        val edit = live ?: return
        live = null
        val net = edit.net()
        if (net.isEmpty()) return
        if (commit) {
            // Memory already shows the result; record it and save it.
            history.record(if (net.size == 1) net.first() else Edit.Batch(net))
            for (ink in net) persistInk(ink.pageId, ink.removed, ink.added)
            refreshUndoState()
        } else {
            for (ink in net.asReversed()) applyInkToMemory(ink.pageId, ink.added, ink.removed)
        }
    }

    // ---- Page edits ----------------------------------------------------------------

    /** Adds a blank page after [afterIndex] (or first, when it is -1). */
    fun addPage(afterIndex: Int, paper: Paper? = null): Int {
        val reference = pages.getOrNull(afterIndex.coerceAtLeast(0))?.page
        val book = notebook ?: return -1
        val page = Page(
            id = Ids.next(),
            notebookId = notebookId,
            orderKey = keyBetween(afterIndex, afterIndex + 1),
            // A page added inside a PDF keeps the size of its neighbour.
            size = reference?.size ?: book.pageSize,
            paper = paper ?: if (reference?.pdf != null || reference == null) book.paper else reference.paper,
            pdf = null,
        )
        val entry = PageEntry(page).apply { load = PageEntry.Load.LOADED }
        commit(Edit.InsertPage(afterIndex + 1, entry))
        return afterIndex + 1
    }

    /** A copy of the page and its ink, placed right after it. */
    fun duplicatePage(index: Int): Int {
        val source = pages.getOrNull(index) ?: return -1
        if (source.load != PageEntry.Load.LOADED) return -1
        val page = source.page.copy(id = Ids.next(), orderKey = keyBetween(index, index + 1))
        val entry = PageEntry(page).apply { load = PageEntry.Load.LOADED }
        for (element in source.elements) {
            entry.elements += element.duplicated(Ids.next(), page.id, nextZ(), element.model.transform)
        }
        commit(Edit.InsertPage(index + 1, entry))
        return index + 1
    }

    /** Deletes a page. The last remaining page cannot be deleted. */
    fun deletePage(index: Int): Boolean {
        val entry = pages.getOrNull(index) ?: return false
        if (pages.size <= 1) return false
        commit(Edit.RemovePage(index, entry))
        return true
    }

    fun movePage(from: Int, to: Int) {
        if (from == to || from !in pages.indices || to !in pages.indices) return
        val entry = pages[from]
        // Neighbours at the destination, once the page has been lifted out.
        val remaining = pages.filterIndexed { i, _ -> i != from }
        val before = remaining.getOrNull(to - 1)?.page?.orderKey
        val after = remaining.getOrNull(to)?.page?.orderKey
        val key = newKey(before, after)
        commit(Edit.MovePage(entry.id, from, to, entry.page.orderKey, key))
    }

    fun setPaper(index: Int, paper: Paper) {
        val entry = pages.getOrNull(index) ?: return
        if (entry.page.paper == paper) return
        commit(Edit.ChangePaper(entry.id, entry.page.paper, paper))
    }

    private fun keyBetween(lowerIndex: Int, upperIndex: Int): String =
        newKey(pages.getOrNull(lowerIndex)?.page?.orderKey, pages.getOrNull(upperIndex)?.page?.orderKey)

    private fun newKey(lower: String?, upper: String?): String = when {
        lower == null && upper == null -> OrderKey.FIRST
        upper == null -> OrderKey.after(lower)
        lower == null -> OrderKey.before(upper)
        // Two devices can mint the same key; then there is no room between them.
        lower >= upper -> OrderKey.after(lower)
        else -> OrderKey.between(lower, upper)
    }

    // ---- Changes from elsewhere --------------------------------------------------

    /**
     * Shows changes that reached storage from outside this screen, through a
     * linked folder: pages that are new, and the ink of [pageIds] as storage now
     * holds it. While [busy] says the user is in the middle of something, or a
     * page still has edits on their way to storage, it waits and tries again,
     * so nothing the user is doing is ever pulled from under them.
     */
    fun bringIn(pageIds: Set<String>, pageListChanged: Boolean, busy: () -> Boolean) {
        loader.launch {
            var pagesDone = !pageListChanged
            repeat(BRING_IN_TRIES) {
                flush()
                if (!pagesDone) pagesDone = addStoredPages()
                if (!busy() && reloadInk(pageIds)) return@launch
                delay(BRING_IN_WAIT_MILLIS)
            }
        }
    }

    /**
     * Shows the pictures and PDFs in [hashes], whose files have just come from
     * another device, where pages were drawn without them. Only the drawing
     * changes: nothing is edited, saved or put on the undo history, so it need
     * not wait for the person to finish what they are doing.
     */
    fun filesArrived(hashes: Set<String>) {
        loader.launch {
            // A photograph takes a while to decode, and the pen may be down.
            withContext(Dispatchers.IO) { items.filesArrived(hashes) }
            // Pages not in memory have thumbnails too, so storage is asked about those.
            val stored = documents.picturesIn(notebookId).filter { it.pictureFile in hashes }.mapTo(HashSet()) { it.pageId }
            var shown = false
            for (entry in pages) {
                val onPaper = entry.page.pdf?.blobHash in hashes
                val onPage = entry.id in stored || entry.elements.any { it.model.pictureFile in hashes }
                if (!onPaper && !onPage) continue
                if (onPaper) entry.backgroundChanged()
                if (onPage) entry.mutated()
                shown = true
                listeners.forEach { it.onFilesArrived(entry) }
            }
            if (shown) inkVersion++
        }
    }

    /** Adds the pages storage has and memory lacks, each in its place. */
    private suspend fun addStoredPages(): Boolean {
        val stored = documents.pages(notebookId)
        if (live != null) return false
        val known = pages.mapTo(HashSet()) { it.id }
        val fresh = stored.filter { it.id !in known }
        if (fresh.isEmpty()) return true
        for (page in fresh) {
            val at = pages.indexOfFirst { it.page.orderKey > page.orderKey || (it.page.orderKey == page.orderKey && it.id > page.id) }
            pages.add(if (at < 0) pages.size else at, PageEntry(page))
        }
        pagesChanged()
        return true
    }

    /** Swaps in storage's ink for the given pages. False when one of them is busy and it must wait. */
    private suspend fun reloadInk(pageIds: Set<String>): Boolean {
        for (id in pageIds) {
            val entry = pages.firstOrNull { it.id == id } ?: continue
            // A page not in memory reads storage when it is next shown; one being read must finish first.
            if (entry.load == PageEntry.Load.NOT_LOADED) continue
            if (entry.load == PageEntry.Load.LOADING) return false
            val models = documents.elements(id)
            val built = withContext(Dispatchers.Default) { models.mapNotNull(items::create) }
            if (entry !in pages || entry.load != PageEntry.Load.LOADED) continue
            if (entry.pendingWrites > 0 || entry.hidden.isNotEmpty() || live != null) return false
            entry.elements.clear()
            entry.elements.addAll(built.sortedBy { it.model.z })
            entry.mutated()
            built.maxOfOrNull { it.model.z }?.let { lastZ = max(lastZ, it) }
            inkVersion++
            listeners.forEach { it.onInkChanged(entry) }
        }
        return true
    }

    // ---- Undo ----------------------------------------------------------------------

    fun undo() {
        endLive(commit = true)
        val edit = history.takeUndo() ?: return
        apply(edit.inverted())
        refreshUndoState()
    }

    fun redo() {
        endLive(commit = true)
        val edit = history.takeRedo() ?: return
        apply(edit)
        refreshUndoState()
    }

    private fun commit(edit: Edit) {
        endLive(commit = true)
        apply(edit)
        history.record(edit)
        refreshUndoState()
    }

    private fun refreshUndoState() {
        canUndo = history.canUndo
        canRedo = history.canRedo
    }

    private fun apply(edit: Edit) {
        when (edit) {
            is Edit.Ink -> {
                applyInkToMemory(edit.pageId, edit.removed, edit.added)
                persistInk(edit.pageId, edit.removed, edit.added)
            }
            is Edit.Batch -> edit.edits.forEach(::apply)
            is Edit.InsertPage -> insertPage(edit.index, edit.entry)
            is Edit.RemovePage -> removePage(edit.entry)
            is Edit.MovePage -> {
                val entry = pages.firstOrNull { it.id == edit.pageId } ?: return
                pages.remove(entry)
                pages.add(edit.to.coerceIn(0, pages.size), entry)
                entry.page = entry.page.copy(orderKey = edit.toKey)
                val page = entry.page
                enqueue(entry) { documents.savePage(page) }
                pagesChanged()
            }
            is Edit.ChangePaper -> {
                val entry = pages.firstOrNull { it.id == edit.pageId } ?: return
                entry.page = entry.page.copy(paper = edit.after)
                entry.backgroundChanged()
                // Highlighter colour depends on whether the paper is dark.
                entry.mutated()
                val page = entry.page
                enqueue(entry) { documents.savePage(page) }
                inkVersion++
                listeners.forEach { it.onBackgroundChanged(entry) }
            }
        }
    }

    private fun applyInkToMemory(pageId: String, removed: List<PageItem>, added: List<PageItem>) {
        val entry = pages.firstOrNull { it.id == pageId } ?: return
        // Ink of an unloaded page lives only in storage; there is nothing to update here.
        if (entry.load == PageEntry.Load.NOT_LOADED) return
        entry.replace(removed, added)
        added.maxOfOrNull { it.model.z }?.let { lastZ = max(lastZ, it) }
        inkVersion++
        listeners.forEach { it.onInkChanged(entry) }
    }

    private fun persistInk(pageId: String, removed: List<PageItem>, added: List<PageItem>) {
        val removedIds = removed.map { it.id }
        val saved = added.map { it.model }
        enqueue(pages.firstOrNull { it.id == pageId }) {
            documents.applyEdit(notebookId, removedIds, saved)
        }
    }

    private fun insertPage(index: Int, entry: PageEntry) {
        pages.add(index.coerceIn(0, pages.size), entry)
        val page = entry.page
        val ink = entry.elements.map { it.model }
        enqueue(entry) {
            documents.savePage(page)
            // Restores the ink too when this is the undo of a page deletion.
            documents.applyEdit(notebookId, emptyList(), ink)
        }
        pagesChanged()
    }

    private fun removePage(entry: PageEntry) {
        if (!pages.remove(entry)) return
        val page = entry.page
        enqueue(null) { documents.deletePage(page) }
        pagesChanged()
    }

    private fun pagesChanged() {
        pagesVersion++
        inkVersion++
        listeners.forEach { it.onPagesChanged() }
    }

    private fun enqueue(entry: PageEntry?, task: suspend () -> Unit) {
        if (entry != null) entry.pendingWrites++
        queue.trySend {
            try {
                task()
            } finally {
                if (entry != null) entry.pendingWrites--
            }
        }
    }

    // ---- Edit types ----------------------------------------------------------------

    private sealed interface Edit {
        fun inverted(): Edit

        class Ink(val pageId: String, val removed: List<PageItem>, val added: List<PageItem>) : Edit {
            override fun inverted() = Ink(pageId, added, removed)
        }

        class Batch(val edits: List<Ink>) : Edit {
            override fun inverted() = Batch(edits.asReversed().map { it.inverted() })
        }

        class InsertPage(val index: Int, val entry: PageEntry) : Edit {
            override fun inverted() = RemovePage(index, entry)
        }

        class RemovePage(val index: Int, val entry: PageEntry) : Edit {
            override fun inverted() = InsertPage(index, entry)
        }

        class MovePage(
            val pageId: String,
            val from: Int,
            val to: Int,
            val fromKey: String,
            val toKey: String,
        ) : Edit {
            override fun inverted() = MovePage(pageId, to, from, toKey, fromKey)
        }

        class ChangePaper(val pageId: String, val before: Paper, val after: Paper) : Edit {
            override fun inverted() = ChangePaper(pageId, after, before)
        }
    }

    /**
     * Collects the steps of a live edit and reduces them to their net effect:
     * which elements that existed beforehand are gone, and which new ones remain.
     * A piece created and erased again within the same drag never reaches storage.
     */
    private class LiveEdit {
        private class PerPage {
            val removedOriginals = LinkedHashMap<String, PageItem>()
            val addedNow = LinkedHashMap<String, PageItem>()
        }

        private val byPage = LinkedHashMap<String, PerPage>()

        fun record(pageId: String, removed: List<PageItem>, added: List<PageItem>) {
            val page = byPage.getOrPut(pageId, ::PerPage)
            for (element in removed) {
                if (page.addedNow.remove(element.id) == null) page.removedOriginals[element.id] = element
            }
            for (element in added) page.addedNow[element.id] = element
        }

        fun net(): List<Edit.Ink> = byPage.mapNotNull { (pageId, page) ->
            if (page.removedOriginals.isEmpty() && page.addedNow.isEmpty()) {
                null
            } else {
                Edit.Ink(pageId, page.removedOriginals.values.toList(), page.addedNow.values.toList())
            }
        }
    }

    private companion object {
        const val TAG = "BanshoEditor"

        /** Pages on each side of the screen whose ink is loaded ahead of time. */
        const val PRELOAD = 2

        /** Pages whose ink may be in memory at once. */
        const val MAX_LOADED = 24

        /** How long changes from elsewhere wait for the user to finish, at most: ten minutes. */
        const val BRING_IN_WAIT_MILLIS = 500L
        const val BRING_IN_TRIES = 1_200
    }
}

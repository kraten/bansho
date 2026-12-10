package app.bansho.mcp

import app.bansho.model.Affine
import app.bansho.model.Bounds
import app.bansho.model.Element
import app.bansho.model.HlcClock
import app.bansho.model.Ids
import app.bansho.model.ImageElement
import app.bansho.model.Links
import app.bansho.model.OrderKey
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.StickerElement
import app.bansho.model.StrokeElement
import app.bansho.model.TableElement
import app.bansho.model.TextElement
import app.bansho.model.VectorElement
import app.bansho.model.WebElement
import app.bansho.model.folder.ElementRecord
import app.bansho.model.folder.FolderFormat
import app.bansho.model.folder.FolderTree
import app.bansho.model.folder.FolderView
import app.bansho.model.folder.NotebookRecord
import app.bansho.model.folder.PageRecord
import app.bansho.model.geometry.Arrange
import app.bansho.model.geometry.Layers
import app.bansho.model.withLink
import kotlin.math.max

/** Something Claude asked for that cannot be done, said so it can try again differently. */
class NotesException(message: String) : Exception(message)

/**
 * The notebooks in a linked folder, as Claude reaches them: found by title,
 * pages by number, and every change written as one set to the folder's inbox,
 * where the app picks it up.
 */
class Notes(
    val tree: FolderTree,
    private val author: String = AUTHOR,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    /** A notebook with what the library shows beside it. */
    class Listed(val notebook: NotebookRecord, val pages: Int, val folder: String?)

    /** One page of a notebook, found. */
    class Found(val view: FolderView, val notebook: NotebookRecord, val page: Page, val number: Int)

    fun read(): FolderView = FolderView.read(tree)

    fun list(query: String? = null): List<Listed> {
        val view = read()
        return view.liveNotebooks()
            .filter { query.isNullOrBlank() || it.title.contains(query.trim(), ignoreCase = true) }
            .map { Listed(it, view.livePages(it.id).size, folderPath(view, it.folderId)) }
    }

    /** The notebook [query] names: by id, by its whole title, or by a part of the title only it has. */
    fun notebook(view: FolderView, query: String): NotebookRecord {
        val wanted = query.trim()
        val live = view.liveNotebooks()
        live.firstOrNull { it.id == wanted }?.let { return it }
        val exact = live.filter { it.title.equals(wanted, ignoreCase = true) }
        if (exact.size == 1) return exact.single()
        val partial = exact.ifEmpty { live.filter { it.title.contains(wanted, ignoreCase = true) } }
        return when (partial.size) {
            1 -> partial.single()
            0 -> throw NotesException("There is no notebook called \"$query\". list_notebooks shows them all.")
            else -> throw NotesException(
                "\"$query\" matches ${partial.size} notebooks: " +
                    partial.joinToString("; ") { "\"${it.title}\" (id ${it.id})" } + ". Use the id.",
            )
        }
    }

    fun page(notebookQuery: String, number: Int): Found {
        val view = read()
        val notebook = notebook(view, notebookQuery)
        val pages = view.livePages(notebook.id)
        if (number !in 1..pages.size) {
            throw NotesException("\"${notebook.title}\" has ${pages.size} page${if (pages.size == 1) "" else "s"}: there is no page $number.")
        }
        return Found(view, notebook, pages[number - 1], number)
    }

    /** The bytes of a stored file a notebook uses, when the app has copied it into the folder. */
    fun file(view: FolderView, notebookId: String, hash: String): ByteArray? =
        view.filePath(notebookId, hash)?.let(tree::read)

    fun folderPath(view: FolderView, folderId: String?): String? {
        val names = ArrayList<String>()
        var id = folderId
        val seen = HashSet<String>()
        while (id != null && seen.add(id)) {
            val folder = view.folders[id]?.takeIf { !it.deleted } ?: break
            names += folder.name
            id = folder.parentId
        }
        return names.asReversed().joinToString(" / ").ifEmpty { null }
    }

    // ---- Changes --------------------------------------------------------------------

    /** Makes a notebook with one empty page. */
    fun createNotebook(title: String, paper: Paper, size: PageSize, folderName: String?): Pair<NotebookRecord, Page> {
        val view = read()
        val clean = title.filterNot { it.isISOControl() }.trim().take(MAX_TITLE)
        if (clean.isEmpty()) throw NotesException("A notebook needs a title.")
        val folderId = folderName?.takeIf { it.isNotBlank() }?.let { name ->
            val matches = view.folders.values.filter { !it.deleted && it.name.equals(name.trim(), ignoreCase = true) }
            when (matches.size) {
                1 -> matches.single().id
                0 -> throw NotesException("There is no folder called \"$name\". Leave folder out to put the notebook at the top of the library.")
                else -> throw NotesException("Several folders are called \"$name\".")
            }
        }
        val clock = clock(view)
        val now = wallClock()
        val stamp = clock.tick()
        val notebook = NotebookRecord(
            id = Ids.next(now),
            title = clean,
            folderId = folderId,
            cover = (view.notebooks.size % COVERS),
            paper = paper,
            pageSize = size,
            favorite = false,
            createdAt = now,
            contentAt = now,
            trashedAt = null,
            stamp = stamp,
        )
        val page = Page(Ids.next(now), notebook.id, OrderKey.FIRST, size, paper, null)
        submit(FolderFormat.Changes(author, notebooks = listOf(notebook), pages = listOf(PageRecord(page, clock.tick()))))
        return notebook to page
    }

    /** Adds an empty page after page [after] (at the end when null) and returns its number. */
    fun addPage(notebookQuery: String, after: Int?, paper: Paper?): Int {
        val view = read()
        val notebook = notebook(view, notebookQuery)
        val pages = view.livePages(notebook.id)
        val at = (after ?: pages.size).coerceIn(0, pages.size)
        val before = pages.getOrNull(at - 1)
        val next = pages.getOrNull(at)
        val key = when {
            before == null && next == null -> OrderKey.FIRST
            next == null -> OrderKey.after(before!!.orderKey)
            before == null -> OrderKey.before(next.orderKey)
            before.orderKey >= next.orderKey -> OrderKey.after(before.orderKey)
            else -> OrderKey.between(before.orderKey, next.orderKey)
        }
        val reference = before ?: next
        val page = Page(
            id = Ids.next(wallClock()),
            notebookId = notebook.id,
            orderKey = key,
            size = reference?.size ?: notebook.pageSize,
            paper = paper ?: reference?.paper?.takeIf { reference.pdf == null } ?: notebook.paper,
            pdf = null,
        )
        submit(FolderFormat.Changes(author, pages = listOf(PageRecord(page, clock(view).tick()))))
        return at + 1
    }

    /** Puts marks on a page. Returns what was made, in the order asked. */
    fun draw(found: Found, marks: List<Mark>): List<List<Element>> {
        val existing = found.view.elements(found.page.id)
        val clock = clock(found.view)
        var z = max(existing.maxOfOrNull { it.z } ?: 0L, wallClock() shl 16)
        val drawing = Drawing(found.page.id, newId = { Ids.next(wallClock()) }, nextZ = { ++z })
        val made = marks.mapIndexed { i, mark ->
            try {
                val leads = mark.link?.let { linkOf(found, it) }
                drawing.build(mark).map { if (leads != null) it.withLink(leads) else it }
            } catch (wrong: NotesException) {
                throw NotesException("Element ${i + 1} (${mark.type}): ${wrong.message}")
            } catch (wrong: IllegalArgumentException) {
                throw NotesException("Element ${i + 1} (${mark.type}): ${wrong.message}")
            }
        }
        val records = made.flatten().map { ElementRecord(it.id, it.pageId, clock.tick(), it) }
        if (records.isNotEmpty()) submit(FolderFormat.Changes(author, elements = records))
        return made
    }

    /**
     * Where [words] say to lead: "page 3" (a page of this notebook), a web
     * address, or "none" for nowhere (null).
     */
    fun linkOf(found: Found, words: String): String? {
        val said = words.trim()
        if (said.equals("none", ignoreCase = true) || said.isEmpty()) return null
        PAGE_WORDS.matchEntire(said)?.let { match ->
            val number = match.groupValues[1].toInt()
            val pages = found.view.livePages(found.notebook.id)
            val page = pages.getOrNull(number - 1)
                ?: throw NotesException("\"${found.notebook.title}\" has no page $number to lead to.")
            return Links.toPage(page.id)
        }
        return Links.cleanWeb(said) ?: throw NotesException("\"$words\" is neither a web address nor a page such as \"page 3\".")
    }

    /** Makes things lead to [link], or to nowhere when null. Returns how many changed. */
    fun link(found: Found, ids: List<String>, link: String?): Int {
        val chosen = found.view.elements(found.page.id).filter { it.id in ids }
        if (chosen.isEmpty()) throw NotesException("Nothing on page ${found.number} has those ids. list_elements shows the ids.")
        val changed = chosen.filter { it.link != link }
        if (changed.isEmpty()) return 0
        val clock = clock(found.view)
        submit(FolderFormat.Changes(author, elements = changed.map { ElementRecord(it.id, it.pageId, clock.tick(), it.withLink(link)) }))
        return changed.size
    }

    /** Removes elements by id, or everything lying wholly inside [region]. Returns how many went. */
    fun erase(found: Found, ids: List<String>, region: Bounds?): Int {
        val elements = found.view.elements(found.page.id)
        val doomed = elements.filter { it.id in ids || (region != null && inside(it.bounds, region)) }
        val unknown = ids.filter { id -> elements.none { it.id == id } }
        if (unknown.isNotEmpty() && doomed.isEmpty()) {
            throw NotesException("Nothing on page ${found.number} has the id ${unknown.first()}. list_elements shows the ids.")
        }
        if (doomed.isEmpty()) return 0
        val clock = clock(found.view)
        submit(FolderFormat.Changes(author, elements = doomed.map { ElementRecord(it.id, it.pageId, clock.tick(), null) }))
        return doomed.size
    }

    /**
     * Turns elements by [degrees] clockwise about the middle of them all, then
     * moves them by ([dx], [dy]) page points, as one. Returns how many moved.
     */
    fun move(found: Found, ids: List<String>, dx: Float, dy: Float, degrees: Float = 0f): Int {
        if (!dx.isFinite() || !dy.isFinite() || !degrees.isFinite()) throw NotesException("dx, dy and turn must be numbers")
        val chosen = found.view.elements(found.page.id).filter { it.id in ids }
        if (chosen.isEmpty()) throw NotesException("Nothing on page ${found.number} has those ids. list_elements shows the ids.")
        val clock = clock(found.view)
        val around = chosen.map { it.bounds }.reduce(Bounds::union)
        val turn = Affine.rotation(
            Math.toRadians(degrees.toDouble()).toFloat(),
            (around.left + around.right) / 2f,
            (around.top + around.bottom) / 2f,
        )
        val change = turn.then(Affine.translation(dx, dy))
        val moved = chosen.map { element ->
            val transform = element.transform.then(change)
            ElementRecord(element.id, element.pageId, clock.tick(), element.withTransform(transform))
        }
        submit(FolderFormat.Changes(author, elements = moved))
        return moved.size
    }

    /** Moves elements back or forth in the stack of what is on the page. Returns how many changed places. */
    fun arrange(found: Found, ids: List<String>, action: Arrange): Int {
        val elements = found.view.elements(found.page.id)
        if (elements.none { it.id in ids }) throw NotesException("Nothing on page ${found.number} has those ids. list_elements shows the ids.")
        val changes = Layers.arrange(elements, ids.toSet(), action)
        if (changes.isEmpty()) return 0
        val clock = clock(found.view)
        val records = elements.filter { it.id in changes }.map { element ->
            ElementRecord(element.id, element.pageId, clock.tick(), element.withZ(changes.getValue(element.id)))
        }
        submit(FolderFormat.Changes(author, elements = records))
        return records.count { it.id in ids }
    }

    /** Changes the words, size, colour or font of a text box. */
    fun editText(found: Found, id: String, words: String?, size: Float?, colour: Int?, font: String? = null): TextElement {
        val text = found.view.elements(found.page.id).firstOrNull { it.id == id }
            ?: throw NotesException("Nothing on page ${found.number} has the id $id.")
        if (text !is TextElement) throw NotesException("$id is not a text box: only typed words can be edited.")
        val newWords = words ?: text.text
        if (newWords.isBlank()) throw NotesException("A text box needs words. Use erase to remove it.")
        val newSize = (size ?: text.fontSize).coerceIn(TextElement.MIN_FONT_SIZE, TextElement.MAX_FONT_SIZE)
        val edited = text.copy(
            text = newWords,
            fontSize = newSize,
            color = colour ?: text.color,
            height = TextMeasure.height(newWords, text.width, newSize).coerceIn(TextElement.MIN_SIDE, TextElement.MAX_SIDE),
            font = font ?: text.font,
        )
        submit(FolderFormat.Changes(author, elements = listOf(ElementRecord(id, text.pageId, clock(found.view).tick(), edited))))
        return edited
    }

    private fun submit(changes: FolderFormat.Changes) {
        FolderView.writeChanges(tree, changes)
    }

    /** A clock that stamps every change above anything in the folder, so the app takes it as newest. */
    private fun clock(view: FolderView) = HlcClock(initial = view.latestStamp, wallClock = wallClock)

    private fun inside(bounds: Bounds, region: Bounds) =
        bounds.left >= region.left && bounds.top >= region.top && bounds.right <= region.right && bounds.bottom <= region.bottom

    private fun Element.withZ(z: Long): Element = when (this) {
        is StrokeElement -> copy(z = z)
        is TextElement -> copy(z = z)
        is StickerElement -> copy(z = z)
        is ImageElement -> copy(z = z)
        is VectorElement -> copy(z = z)
        is WebElement -> copy(z = z)
        is TableElement -> copy(z = z)
    }

    private fun Element.withTransform(transform: Affine): Element = when (this) {
        is StrokeElement -> copy(transform = transform)
        is TextElement -> copy(transform = transform)
        is StickerElement -> copy(transform = transform)
        is ImageElement -> copy(transform = transform)
        is VectorElement -> copy(transform = transform)
        is WebElement -> copy(transform = transform)
        is TableElement -> copy(transform = transform)
    }

    companion object {
        const val AUTHOR = "Claude, through the Bansho connector"
        private const val MAX_TITLE = 120
        private val PAGE_WORDS = Regex("(?i)page\\s*(\\d{1,5})")

        /** How many cover colours the app has; a new notebook takes the next one round. */
        private const val COVERS = 6
    }
}

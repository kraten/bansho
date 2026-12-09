package app.bansho.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import app.bansho.data.NotebookSummary
import app.bansho.model.Folder
import app.bansho.model.Notebook
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.Ruling
import app.bansho.settings.LibraryPrefs
import app.bansho.ui.library.CoverSource
import app.bansho.ui.library.FolderItem
import app.bansho.ui.library.LibrarySection
import app.bansho.ui.library.LibraryUiState
import kotlin.math.sin

/** Made-up library content for screenshot and interaction tests. */
internal object Fixtures {
    private const val NOW = 1_780_000_000_000L
    private const val HOUR = 3_600_000L

    fun notebook(
        id: String,
        title: String,
        pages: Int,
        cover: Int,
        paper: Paper = Paper(PaperTemplate.RULED, PaperTone.WHITE),
        size: PageSize = PageSize.A4,
        favourite: Boolean = false,
        hoursAgo: Long = 2,
        trashed: Boolean = false,
    ) = NotebookSummary(
        notebook = Notebook(
            id = id,
            title = title,
            folderId = null,
            cover = cover,
            paper = paper,
            pageSize = size,
            favorite = favourite,
            createdAt = NOW - 400 * HOUR,
            updatedAt = NOW - hoursAgo * HOUR,
            openedAt = NOW - hoursAgo * HOUR,
            trashedAt = if (trashed) NOW - hoursAgo * HOUR else null,
        ),
        pageCount = pages,
        firstPageId = "$id-p1",
        contentAt = System.currentTimeMillis() - hoursAgo * HOUR,
    )

    val notebooks = listOf(
        notebook("n1", "Organic Chemistry", 48, 0, favourite = true, hoursAgo = 1),
        notebook("n2", "Linear Algebra", 31, 3, Paper(PaperTemplate.GRID, PaperTone.WHITE), hoursAgo = 5),
        notebook("n3", "Thermodynamics, problem sets", 12, 1, Paper(PaperTemplate.DOTS, PaperTone.IVORY), hoursAgo = 26),
        notebook("n4", "Lab journal", 7, 2, Paper(PaperTemplate.CORNELL, PaperTone.MIST), hoursAgo = 50),
        notebook("n5", "Sketches", 3, 4, Paper(PaperTemplate.BLANK, PaperTone.WHITE), PageSize.A4.rotated(), hoursAgo = 80),
        notebook("n6", "Night reading", 9, 5, Paper(PaperTemplate.RULED, PaperTone.NIGHT), hoursAgo = 200),
    )

    val folders = listOf(
        FolderItem(Folder("f1", "Semester 2", null, NOW, NOW), 5, folderCount = 2),
        FolderItem(Folder("f2", "Exam prep", null, NOW, NOW, colour = 5), 1),
    )

    val populated = LibraryUiState(
        loading = false,
        section = LibrarySection.NOTEBOOKS,
        folders = folders,
        notebooks = notebooks,
        allFolders = folders.map { it.folder },
        prefs = LibraryPrefs(),
        trashCount = 2,
    )

    val firstRun = LibraryUiState(loading = false, libraryEmpty = true)

    val insideFolder = populated.copy(
        path = listOf(folders[0].folder),
        folders = emptyList(),
        notebooks = notebooks.take(3),
    )

    val trash = LibraryUiState(
        loading = false,
        section = LibrarySection.TRASH,
        notebooks = listOf(
            notebook("t1", "Old drafts", 4, 2, hoursAgo = 30, trashed = true),
            notebook("t2", "Scratch", 1, 5, hoursAgo = 300, trashed = true),
        ),
        trashCount = 2,
    )

    /**
     * Covers drawn with plain canvas calls: the paper pattern plus wavy lines
     * standing in for handwriting. The real renderer needs the ink engine's
     * native code, which is not available to tests on a desktop JVM.
     */
    val covers = object : CoverSource {
        private val made = HashMap<String, Bitmap>()

        override fun cached(notebookId: String, contentAt: Long): Bitmap? = made[notebookId] ?: draw(notebookId)

        override suspend fun load(notebookId: String, contentAt: Long): Bitmap? = cached(notebookId, contentAt)

        private fun draw(notebookId: String): Bitmap? {
            val item = (notebooks + trash.notebooks).firstOrNull { it.notebook.id == notebookId } ?: return null
            val bitmap = pagePicture(item.notebook.paper, item.notebook.pageSize, seed = notebookId.hashCode())
            made[notebookId] = bitmap
            return bitmap
        }
    }

    /** A page with ruling and stand-in handwriting, [width] pixels wide. */
    fun pagePicture(paper: Paper, size: PageSize, seed: Int, width: Int = 420): Bitmap {
        val scale = width / size.width
        val bitmap = Bitmap.createBitmap(width, (size.height * scale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        canvas.drawColor(paper.tone.argb)
        val ruling = Ruling.of(paper.template, size)
        val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
            color = paper.tone.rulingArgb
        }
        if (ruling.lines.isNotEmpty()) canvas.drawLines(ruling.lines, rule)
        rule.color = paper.tone.accentRulingArgb
        if (ruling.accentLines.isNotEmpty()) canvas.drawLines(ruling.accentLines, rule)
        if (ruling.dotSpacing > 0f) {
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paper.tone.accentRulingArgb }
            var y = ruling.dotOriginY
            while (y < size.height) {
                var x = ruling.dotOriginX
                while (x < size.width) {
                    canvas.drawCircle(x, y, 0.9f, dot)
                    x += ruling.dotSpacing
                }
                y += ruling.dotSpacing
            }
        }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
            strokeCap = Paint.Cap.ROUND
            color = if (paper.tone.dark) 0xFFF3F1E7.toInt() else 0xFF1C2120.toInt()
        }
        var state = seed
        fun next(): Float {
            state = state * 1103515245 + 12345
            return ((state ushr 16) and 0x7fff) / 32767f
        }
        val lines = 6 + (next() * 5).toInt()
        for (line in 0 until lines) {
            val y = 96f + line * 48f
            if (y > size.height - 120f) break
            val length = size.width * (0.35f + next() * 0.45f)
            val path = Path()
            var x = 70f
            path.moveTo(x, y)
            val wobble = 4f + next() * 5f
            val pitch = 9f + next() * 6f
            while (x < 70f + length) {
                x += 5f
                path.lineTo(x, y + sin(x / pitch) * wobble * (0.6f + next() * 0.4f))
            }
            canvas.drawPath(path, ink)
        }
        return bitmap
    }
}

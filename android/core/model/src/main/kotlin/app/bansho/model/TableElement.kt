package app.bansho.model

/**
 * A table of typed words: rows and columns of cells, each holding words that
 * wrap within its column.
 *
 * [rowHeights] are the heights the rows stood at when last laid out: a row is
 * as tall as its tallest cell, and never shorter than one line, so where the
 * table reaches is known before anything is measured again.
 *
 * @property cells the words of each cell, row by row: [rows] times [columns] of them.
 * @property header the first row is a heading row, set bold on a light ground.
 * @property color the colour of the words and the rules, as ARGB.
 */
data class TableElement(
    override val id: String,
    override val pageId: String,
    override val z: Long,
    val rows: Int,
    val columns: Int,
    val columnWidths: FloatArray,
    val rowHeights: FloatArray,
    val cells: List<String>,
    val fontSize: Float,
    val header: Boolean,
    val color: Int,
    override val transform: Affine = Affine.IDENTITY,
    override val link: String? = null,
) : Element {
    init {
        require(rows in 1..MAX_ROWS && columns in 1..MAX_COLUMNS) { "a table of $rows by $columns" }
        require(columnWidths.size == columns && rowHeights.size == rows && cells.size == rows * columns) { "a table's sizes do not match" }
    }

    val width: Float get() = columnWidths.sum()
    val height: Float get() = rowHeights.sum()

    fun cell(row: Int, column: Int): String = cells[row * columns + column]

    /** The left edge of [column] and the top of [row], in the table's own space. */
    fun columnLeft(column: Int): Float = (0 until column).sumOf { columnWidths[it].toDouble() }.toFloat()

    fun rowTop(row: Int): Float = (0 until row).sumOf { rowHeights[it].toDouble() }.toFloat()

    /** The cell at ([x], [y]) in the table's own space, as (row, column), or null outside it. */
    fun cellAt(x: Float, y: Float): Pair<Int, Int>? {
        if (x < 0f || y < 0f || x > width || y > height) return null
        var column = 0
        var left = 0f
        while (column < columns - 1 && x > left + columnWidths[column]) {
            left += columnWidths[column]
            column++
        }
        var row = 0
        var top = 0f
        while (row < rows - 1 && y > top + rowHeights[row]) {
            top += rowHeights[row]
            row++
        }
        return row to column
    }

    fun withCell(row: Int, column: Int, text: String): TableElement =
        copy(cells = cells.toMutableList().also { it[row * columns + column] = text })

    /** The table with a row added after [after] (-1 for first), its cells empty. */
    fun withRowAdded(after: Int): TableElement {
        if (rows >= MAX_ROWS) return this
        val at = (after + 1).coerceIn(0, rows)
        val newCells = cells.toMutableList()
        repeat(columns) { newCells.add(at * columns, "") }
        val heights = rowHeights.toMutableList().also { it.add(at, rowHeights.getOrElse(after.coerceAtLeast(0)) { minRowHeight(fontSize) }) }
        return copy(rows = rows + 1, rowHeights = heights.toFloatArray(), cells = newCells)
    }

    fun withRowRemoved(row: Int): TableElement {
        if (rows <= 1 || row !in 0 until rows) return this
        val newCells = cells.filterIndexed { i, _ -> i / columns != row }
        return copy(rows = rows - 1, rowHeights = rowHeights.filterIndexed { i, _ -> i != row }.toFloatArray(), cells = newCells)
    }

    /** The table with a column added after [after] (-1 for first), as wide as its neighbour. */
    fun withColumnAdded(after: Int): TableElement {
        if (columns >= MAX_COLUMNS) return this
        val at = (after + 1).coerceIn(0, columns)
        val newCells = ArrayList<String>((columns + 1) * rows)
        for (r in 0 until rows) {
            for (c in 0..columns) {
                newCells += when {
                    c < at -> cell(r, c)
                    c == at -> ""
                    else -> cell(r, c - 1)
                }
            }
        }
        val widths = columnWidths.toMutableList().also { it.add(at, columnWidths.getOrElse(after.coerceAtLeast(0)) { DEFAULT_COLUMN }) }
        return copy(columns = columns + 1, columnWidths = widths.toFloatArray(), cells = newCells)
    }

    fun withColumnRemoved(column: Int): TableElement {
        if (columns <= 1 || column !in 0 until columns) return this
        val newCells = cells.filterIndexed { i, _ -> i % columns != column }
        return copy(columns = columns - 1, columnWidths = columnWidths.filterIndexed { i, _ -> i != column }.toFloatArray(), cells = newCells)
    }

    override val bounds: Bounds by lazy(LazyThreadSafetyMode.PUBLICATION) {
        Bounds(0f, 0f, width, height).transformed(transform)
    }

    override fun equals(other: Any?): Boolean =
        other is TableElement && other.id == id && other.pageId == pageId && other.z == z && other.rows == rows &&
            other.columns == columns && other.columnWidths.contentEquals(columnWidths) &&
            other.rowHeights.contentEquals(rowHeights) && other.cells == cells && other.fontSize == fontSize &&
            other.header == header && other.color == color && other.transform == transform && other.link == link

    override fun hashCode(): Int = 31 * id.hashCode() + cells.hashCode()

    companion object {
        const val MAX_ROWS = 60
        const val MAX_COLUMNS = 20
        const val MAX_CELL_BYTES = 4_000
        const val DEFAULT_COLUMN = 110f
        const val MIN_COLUMN = 24f
        const val MAX_COLUMN = 2000f

        /** Room round the words of a cell, in page points. */
        const val PADDING = 6f

        /** The shortest a row can be: one line of words and the room round it. */
        fun minRowHeight(fontSize: Float): Float = fontSize * 1.25f + PADDING * 2f

        /** A new, empty table. */
        fun blank(id: String, pageId: String, z: Long, rows: Int, columns: Int, fontSize: Float, color: Int, transform: Affine) =
            TableElement(
                id = id,
                pageId = pageId,
                z = z,
                rows = rows,
                columns = columns,
                columnWidths = FloatArray(columns) { DEFAULT_COLUMN },
                rowHeights = FloatArray(rows) { minRowHeight(fontSize) },
                cells = List(rows * columns) { "" },
                fontSize = fontSize,
                header = true,
                color = color,
                transform = transform,
            )
    }
}

/**
 * Binary encoding of what a [TableElement] stores besides its place, version 1.
 *
 * ```
 * byte   version   always 1
 * byte   rows
 * byte   columns
 * byte   flags     bit 0: heading row
 * float  fontSize
 * float  each column's width, then each row's height
 * string each cell, row by row: a 16-bit length and UTF-8
 * ```
 */
object TableCodec {
    const val VERSION = 1

    fun encode(table: TableElement): ByteArray {
        val out = Bytes.Writer()
        out.byte(VERSION)
        out.byte(table.rows)
        out.byte(table.columns)
        out.byte(if (table.header) 1 else 0)
        out.float(table.fontSize)
        table.columnWidths.forEach(out::float)
        table.rowHeights.forEach(out::float)
        table.cells.forEach(out::string)
        return out.toByteArray()
    }

    /** @throws MalformedElementException when the bytes are not a table this version can read. */
    fun decode(bytes: ByteArray, id: String, pageId: String, z: Long, color: Int, transform: Affine, link: String?): TableElement {
        val input = Bytes.Reader(bytes)
        if (input.byte() != VERSION) throw MalformedElementException("unknown version")
        val rows = input.byte()
        val columns = input.byte()
        if (rows !in 1..TableElement.MAX_ROWS || columns !in 1..TableElement.MAX_COLUMNS) {
            throw MalformedElementException("a table of $rows by $columns")
        }
        val header = input.byte() and 1 != 0
        val fontSize = input.float()
        val widths = FloatArray(columns) { input.float() }
        val heights = FloatArray(rows) { input.float() }
        val cells = List(rows * columns) { input.string() }
        input.end()
        if (!fontSize.isFinite() || (widths.toList() + heights.toList()).any { !it.isFinite() || it <= 0f }) {
            throw MalformedElementException("a size that is not a number")
        }
        return TableElement(
            id = id,
            pageId = pageId,
            z = z,
            rows = rows,
            columns = columns,
            columnWidths = FloatArray(columns) { widths[it].coerceIn(TableElement.MIN_COLUMN, TableElement.MAX_COLUMN) },
            rowHeights = FloatArray(rows) { heights[it].coerceIn(TableElement.minRowHeight(4f), TextElement.MAX_SIDE) },
            cells = cells,
            fontSize = fontSize.coerceIn(TextElement.MIN_FONT_SIZE, TextElement.MAX_FONT_SIZE),
            header = header,
            // Words are never drawn invisible.
            color = if (color ushr 24 == 0) 0xFF000000.toInt() else color,
            transform = transform,
            link = link,
        )
    }
}

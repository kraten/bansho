/// A table of typed words: rows and columns of cells, each holding words that
/// wrap within its column. The same as Android's `TableElement`.
///
/// `rowHeights` are the heights the rows stood at when last laid out: a row is
/// as tall as its tallest cell, and never shorter than one line, so where the
/// table reaches is known before anything is measured again.
public struct TableElement: Equatable, Hashable, Sendable {
    public var id: String
    public var pageId: String
    public var z: Int64
    public var rows: Int
    public var columns: Int
    public var columnWidths: [Float]
    public var rowHeights: [Float]
    /// The words of each cell, row by row: `rows` times `columns` of them.
    public var cells: [String]
    public var fontSize: Float
    /// The first row is a heading row, set bold on a light ground.
    public var header: Bool
    /// The colour of the words and the rules, as ARGB.
    public var color: UInt32
    public var transform: Affine
    public var link: String?

    public init(
        id: String,
        pageId: String,
        z: Int64,
        rows: Int,
        columns: Int,
        columnWidths: [Float],
        rowHeights: [Float],
        cells: [String],
        fontSize: Float,
        header: Bool,
        color: UInt32,
        transform: Affine = .identity,
        link: String? = nil
    ) {
        precondition((1...Self.maxRows).contains(rows) && (1...Self.maxColumns).contains(columns), "a table of \(rows) by \(columns)")
        precondition(columnWidths.count == columns && rowHeights.count == rows && cells.count == rows * columns, "a table's sizes do not match")
        self.id = id
        self.pageId = pageId
        self.z = z
        self.rows = rows
        self.columns = columns
        self.columnWidths = columnWidths
        self.rowHeights = rowHeights
        self.cells = cells
        self.fontSize = fontSize
        self.header = header
        self.color = color
        self.transform = transform
        self.link = link
    }

    public var width: Float { columnWidths.reduce(0, +) }
    public var height: Float { rowHeights.reduce(0, +) }

    public func cell(_ row: Int, _ column: Int) -> String { cells[row * columns + column] }

    /// The left edge of `column`, in the table's own space.
    public func columnLeft(_ column: Int) -> Float { Float(columnWidths.prefix(column).reduce(0.0) { $0 + Double($1) }) }

    /// The top of `row`, in the table's own space.
    public func rowTop(_ row: Int) -> Float { Float(rowHeights.prefix(row).reduce(0.0) { $0 + Double($1) }) }

    /// The cell at (`x`, `y`) in the table's own space, or nil outside it.
    public func cellAt(_ x: Float, _ y: Float) -> (row: Int, column: Int)? {
        if x < 0 || y < 0 || x > width || y > height { return nil }
        var column = 0
        var left: Float = 0
        while column < columns - 1, x > left + columnWidths[column] {
            left += columnWidths[column]
            column += 1
        }
        var row = 0
        var top: Float = 0
        while row < rows - 1, y > top + rowHeights[row] {
            top += rowHeights[row]
            row += 1
        }
        return (row, column)
    }

    public func withCell(_ row: Int, _ column: Int, _ text: String) -> TableElement {
        var out = self
        out.cells[row * columns + column] = text
        return out
    }

    /// The table with a row added after `after` (-1 for first), its cells empty.
    public func withRowAdded(_ after: Int) -> TableElement {
        if rows >= Self.maxRows { return self }
        let at = (after + 1).kCoerceIn(0, rows)
        var out = self
        out.cells.insert(contentsOf: [String](repeating: "", count: columns), at: at * columns)
        let source = max(after, 0)
        out.rowHeights.insert(source < rowHeights.count ? rowHeights[source] : Self.minRowHeight(fontSize), at: at)
        out.rows = rows + 1
        return out
    }

    public func withRowRemoved(_ row: Int) -> TableElement {
        if rows <= 1 || !(0..<rows).contains(row) { return self }
        var out = self
        out.cells = cells.enumerated().filter { $0.offset / columns != row }.map(\.element)
        out.rowHeights.remove(at: row)
        out.rows = rows - 1
        return out
    }

    /// The table with a column added after `after` (-1 for first), as wide as its neighbour.
    public func withColumnAdded(_ after: Int) -> TableElement {
        if columns >= Self.maxColumns { return self }
        let at = (after + 1).kCoerceIn(0, columns)
        var newCells: [String] = []
        newCells.reserveCapacity((columns + 1) * rows)
        for r in 0..<rows {
            for c in 0...columns {
                newCells.append(c < at ? cell(r, c) : (c == at ? "" : cell(r, c - 1)))
            }
        }
        var out = self
        let source = max(after, 0)
        out.columnWidths.insert(source < columnWidths.count ? columnWidths[source] : Self.defaultColumn, at: at)
        out.cells = newCells
        out.columns = columns + 1
        return out
    }

    public func withColumnRemoved(_ column: Int) -> TableElement {
        if columns <= 1 || !(0..<columns).contains(column) { return self }
        var out = self
        out.cells = cells.enumerated().filter { $0.offset % columns != column }.map(\.element)
        out.columnWidths.remove(at: column)
        out.columns = columns - 1
        return out
    }

    public var bounds: Bounds { Bounds(0, 0, width, height).transformed(transform) }

    public static let maxRows = 60
    public static let maxColumns = 20
    public static let maxCellBytes = 4_000
    public static let defaultColumn: Float = 110
    public static let minColumn: Float = 24
    public static let maxColumn: Float = 2000

    /// Room round the words of a cell, in page points.
    public static let padding: Float = 6

    /// The shortest a row can be: one line of words and the room round it.
    public static func minRowHeight(_ fontSize: Float) -> Float { fontSize * 1.25 + padding * 2 }

    /// A new, empty table.
    public static func blank(id: String, pageId: String, z: Int64, rows: Int, columns: Int, fontSize: Float, color: UInt32, transform: Affine) -> TableElement {
        TableElement(
            id: id,
            pageId: pageId,
            z: z,
            rows: rows,
            columns: columns,
            columnWidths: [Float](repeating: defaultColumn, count: columns),
            rowHeights: [Float](repeating: minRowHeight(fontSize), count: rows),
            cells: [String](repeating: "", count: rows * columns),
            fontSize: fontSize,
            header: true,
            color: color,
            transform: transform
        )
    }

    public static func == (l: TableElement, r: TableElement) -> Bool {
        l.id == r.id && l.pageId == r.pageId && l.z == r.z && l.rows == r.rows && l.columns == r.columns &&
            kSameFloats(l.columnWidths, r.columnWidths) && kSameFloats(l.rowHeights, r.rowHeights) &&
            l.cells == r.cells && l.fontSize == r.fontSize && l.header == r.header && l.color == r.color &&
            l.transform == r.transform && l.link == r.link
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(id)
        hasher.combine(cells)
    }
}

/// Binary encoding of what a ``TableElement`` stores besides its place,
/// version 1. Specified in `docs/spec/web-and-table-format.md`.
///
/// ```
/// byte   version   always 1
/// byte   rows
/// byte   columns
/// byte   flags     bit 0: heading row
/// float  fontSize
/// float  each column's width, then each row's height
/// string each cell, row by row: a 16-bit length and UTF-8
/// ```
public enum TableCodec {
    public static let version = 1

    public static func encode(_ table: TableElement) -> [UInt8] {
        var out = ByteCodec.Writer()
        out.byte(version)
        out.byte(table.rows)
        out.byte(table.columns)
        out.byte(table.header ? 1 : 0)
        out.float(table.fontSize)
        for width in table.columnWidths { out.float(width) }
        for height in table.rowHeights { out.float(height) }
        for cell in table.cells { out.string(cell) }
        return out.bytes
    }

    /// - Throws: ``ElementCodecError/malformed(_:)`` when the bytes are not a table this version can read.
    public static func decode(
        _ bytes: [UInt8],
        id: String,
        pageId: String,
        z: Int64,
        color: UInt32,
        transform: Affine,
        link: String?
    ) throws -> TableElement {
        var input = ByteCodec.Reader(bytes)
        guard try input.byte() == version else { throw ElementCodecError.malformed("unknown version") }
        let rows = try input.byte()
        let columns = try input.byte()
        guard (1...TableElement.maxRows).contains(rows), (1...TableElement.maxColumns).contains(columns) else {
            throw ElementCodecError.malformed("a table of \(rows) by \(columns)")
        }
        let header = try input.byte() & 1 != 0
        let fontSize = try input.float()
        var widths: [Float] = []
        for _ in 0..<columns { widths.append(try input.float()) }
        var heights: [Float] = []
        for _ in 0..<rows { heights.append(try input.float()) }
        var cells: [String] = []
        for _ in 0..<(rows * columns) { cells.append(try input.string()) }
        try input.end()
        guard fontSize.isFinite, (widths + heights).allSatisfy({ $0.isFinite && $0 > 0 }) else {
            throw ElementCodecError.malformed("a size that is not a number")
        }
        return TableElement(
            id: id,
            pageId: pageId,
            z: z,
            rows: rows,
            columns: columns,
            columnWidths: widths.map { $0.kCoerceIn(TableElement.minColumn, TableElement.maxColumn) },
            rowHeights: heights.map { $0.kCoerceIn(TableElement.minRowHeight(4), TextElement.maxSide) },
            cells: cells,
            fontSize: fontSize.kCoerceIn(TextElement.minFontSize, TextElement.maxFontSize),
            header: header,
            // Words are never drawn invisible.
            color: color >> 24 == 0 ? 0xFF00_0000 : color,
            transform: transform,
            link: link
        )
    }
}

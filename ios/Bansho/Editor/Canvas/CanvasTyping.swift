import BanshoModel
import UIKit

/// A box of words being typed on a page: a real text view, laid out at the
/// size of the page and scaled with it, standing exactly where the words will
/// stand once typing ends. Android's `InkCanvasView.Typing`.
final class Typing {
    let pageId: String
    /// The stored words being changed, hiddenIds while they are typed over, or nil for new words.
    let original: TextElement?
    /// Where the box stands on its page: its place and how much it was enlarged.
    let origin: Affine
    let boxWidth: Float
    let fontSize: Float
    let color: UInt32
    let field: TypingField
    /// The table cell being typed in, when it is one rather than a box of words.
    let cell: (table: TableElement, row: Int, column: Int)?
    let font: String
    let look: TextLook
    /// True while the box grows with its words, up to `maxWidth`, instead of wrapping at `boxWidth`.
    let autoWidth: Bool
    /// How wide a box that grows with its words may grow: to the page's margin.
    let maxWidth: Float

    init(pageId: String, original: TextElement?, origin: Affine, boxWidth: Float, fontSize: Float, color: UInt32, field: TypingField,
         cell: (table: TableElement, row: Int, column: Int)?, font: String, look: TextLook, autoWidth: Bool, maxWidth: Float) {
        self.pageId = pageId
        self.original = original
        self.origin = origin
        self.boxWidth = boxWidth
        self.fontSize = fontSize
        self.color = color
        self.field = field
        self.cell = cell
        self.font = font
        self.look = look
        self.autoWidth = autoWidth
        self.maxWidth = maxWidth
    }
}

/// The text view words are typed in. A touch this close to it, in view points, still belongs to it.
final class TypingField: UITextView {
    var reach: CGFloat = 14
    /// View points per unit of the field, so its reach is measured on screen.
    var viewScale: CGFloat = 1

    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        bounds.insetBy(dx: -reach / max(viewScale, 0.01), dy: -reach / max(viewScale, 0.01)).contains(point)
    }
}

extension EditorCanvasView: UITextViewDelegate {
    /// How far, in page points, a box of words keeps from the page's right edge as it grows.
    static let textMargin: Float = 24
    /// A tap this close to words, in page points, opens them.
    static let textHitSlop: Float = 6
    /// Some ten pages of prose; three bytes a character at most keeps it within what one box stores.
    static let maxTypedCharacters = 6000
    /// How far the frame round the box being typed in stands from the words.
    static let typingFrame: CGFloat = 6
    /// Room kept below the box being typed in when the keyboard pushes the page up.
    static let typingReveal: CGFloat = 28

    /// Opens words for typing where the text tool tapped: the words already there, a table's cell, or a new box.
    func openText(_ pageIndex: Int, _ x: Float, _ y: Float) {
        guard let page = session.pages[safe: pageIndex] else { return }
        clearSelection()
        let elements = session.elements(page.id)
        // A tap in a table types in the cell under it.
        if let table = elements.last(where: { $0.table != nil && $0.bounds.contains(x, y) })?.table,
           let inverse = table.transform.inverse(),
           let spot = table.cellAt(inverse.mapX(x, y), inverse.mapY(x, y)) {
            let origin = Affine.translation(table.columnLeft(spot.column) + TableElement.padding, table.rowTop(spot.row) + TableElement.padding).then(table.transform)
            startTyping(
                page.id, original: nil, origin: origin, boxWidth: table.columnWidths[spot.column] - TableElement.padding * 2,
                fontSize: table.fontSize, color: table.color, text: table.cell(spot.row, spot.column),
                cell: (table, spot.row, spot.column), look: TextLook(bold: table.header && spot.row == 0)
            )
            return
        }
        if let hit = elements.last(where: { $0.text != nil && $0.bounds.inflate(Self.textHitSlop).contains(x, y) })?.text {
            // A box that grows with its words may grow to the page's margin, measured in its own units.
            let room = (page.size.width - Self.textMargin - hit.bounds.left) / max(hit.transform.scaleFactor, 0.0001)
            startTyping(
                page.id, original: hit, origin: hit.transform, boxWidth: hit.width, fontSize: hit.fontSize, color: hit.color,
                text: hit.text, font: hit.font, look: hit.look, autoWidth: hit.autoWidth, maxWidth: max(hit.width, room)
            )
            return
        }
        let size = page.size
        let preset = editor.tools.text
        // A new box starts as narrow as a letter and grows as words are typed, to the page's margin,
        // where they wrap. Its width is set by hand afterwards, from the sides of its frame.
        let least = preset.size * 2
        let left = max(min(x, size.width - Self.textMargin - least), 0)
        let room = max(least, size.width - Self.textMargin - left)
        // The first line stands on the tap, as a line of writing would.
        let top = (y - preset.size * 0.9).clamped(0, max(0, size.height - preset.size))
        startTyping(
            page.id, original: nil, origin: Affine.translation(left, top), boxWidth: room, fontSize: preset.size, color: preset.color,
            text: "", font: editor.tools.textFont, autoWidth: true, maxWidth: room
        )
    }

    private func startTyping(
        _ pageId: String,
        original: TextElement?,
        origin: Affine,
        boxWidth: Float,
        fontSize: Float,
        color: UInt32,
        text: String,
        cell: (table: TableElement, row: Int, column: Int)? = nil,
        font: String = TextFonts.defaultId,
        look: TextLook = .plain,
        autoWidth: Bool = false,
        maxWidth: Float? = nil
    ) {
        let field = TypingField(usingTextLayoutManager: false)
        field.backgroundColor = .clear
        field.isScrollEnabled = false
        field.textContainerInset = .zero
        field.textContainer.lineFragmentPadding = 0
        field.layoutManager.usesFontLeading = false
        field.autocapitalizationType = .sentences
        field.tintColor = UIColor(argb: 0xFF3B_82F6)
        field.overrideUserInterfaceStyle = .light
        let attributes = TextLayouts.attributes(fontSize: CGFloat(fontSize), color: color, font: font, look: look)
        field.attributedText = NSAttributedString(string: text, attributes: attributes)
        field.typingAttributes = attributes
        field.delegate = self
        field.layer.anchorPoint = .zero
        typing = Typing(
            pageId: pageId, original: original, origin: origin, boxWidth: boxWidth, fontSize: fontSize, color: color, field: field,
            cell: cell, font: font, look: look, autoWidth: autoWidth, maxWidth: maxWidth ?? boxWidth
        )
        // The words being changed are hiddenIds on the page while the field shows them; a table being
        // typed in is drawn over the page without the words of that cell.
        if let original { setHidden([original.id], on: pageId) }
        if let cell { setHidden([cell.table.id], on: pageId) }
        addSubview(field)
        sizeTyping()
        placeTyping()
        updateDrawing()
        editor.typing = true
        field.becomeFirstResponder()
        field.selectedRange = NSRange(location: (text as NSString).length, length: 0)
        revealTyping()
        chromeChanged()
    }

    /// The field as large as its words: as wide as the box, or, growing with
    /// its words, from about a letter to the room the box has; as tall as the words stand.
    private func sizeTyping() {
        guard let now = typing else { return }
        let field = now.field
        var width = CGFloat(now.boxWidth)
        if now.autoWidth {
            let natural = TextLayouts.naturalWidth(field.text, fontSize: now.fontSize, font: now.font, look: now.look)
            width = CGFloat(natural.clamped((now.fontSize * 0.6).rounded(.up), max(now.maxWidth, 1)))
        }
        field.textContainer.size = CGSize(width: width, height: .greatestFiniteMagnitude)
        field.layoutManager.ensureLayout(for: field.textContainer)
        let used = field.layoutManager.usedRect(for: field.textContainer).height
        let height = max(used, CGFloat(now.fontSize) * TextLayouts.lineSpacing)
        field.bounds = CGRect(x: 0, y: 0, width: width, height: height)
    }

    /// Keeps the box being typed in on its words' place as the page is moved or zoomed.
    func placeTyping() {
        guard let now = typing, let index = session.indexOf(now.pageId) else { return }
        let scale = surface.zoomScale * CGFloat(now.origin.scaleFactor)
        let angle = CGFloat(atan2(now.origin.b, now.origin.a))
        now.field.viewScale = scale
        now.field.transform = CGAffineTransform(rotationAngle: angle).scaledBy(x: scale, y: scale)
        now.field.layer.position = viewPoint(page: index, now.origin.e, now.origin.f)
    }

    /// The box being typed in, as it stands in the view, with a little room round it.
    func typingBox(_ room: CGFloat = 0) -> CGRect? {
        guard let now = typing else { return nil }
        return now.field.frame.insetBy(dx: -room, dy: -room)
    }

    /// Keeps the box being typed in clear of the keyboard: the page moves up until the box shows.
    func revealTyping() {
        guard let box = typingBox(Self.typingReveal) else { return }
        let floor = min(keyboardTop, bounds.height) - surface.edgeInset
        if box.maxY > floor {
            surface.contentOffset.y += box.maxY - floor
            placeTyping()
        }
    }

    @objc func keyboardMoved(_ notification: Notification) {
        if notification.name == UIResponder.keyboardWillHideNotification {
            keyboardTop = .greatestFiniteMagnitude
            return
        }
        guard let frame = notification.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect, let window else { return }
        let local = convert(window.convert(frame, from: nil), from: window)
        keyboardTop = local.minY < bounds.height ? local.minY : .greatestFiniteMagnitude
        revealTyping()
    }

    func textViewDidChange(_ textView: UITextView) {
        sizeTyping()
        placeTyping()
        chromeChanged()
    }

    func textView(_ textView: UITextView, shouldChangeTextIn range: NSRange, replacementText text: String) -> Bool {
        let current = (textView.text as NSString).length
        return current - range.length + (text as NSString).length <= Self.maxTypedCharacters
    }

    /// Ends the typing. The words become one undo step: new words are added,
    /// changed words replace the old, and a box emptied is taken away.
    func commitText() {
        guard let now = typing else { return }
        typing = nil
        let text = now.field.text.replacingOccurrences(of: "\\s+$", with: "", options: .regularExpression)
        now.field.resignFirstResponder()
        now.field.removeFromSuperview()
        editor.typing = false
        updateDrawing()
        setHidden([], on: nil)
        defer { chromeChanged() }
        guard session.indexOf(now.pageId) != nil else { return }
        if let cell = now.cell {
            let current = session.elements(now.pageId).first { $0.id == cell.table.id }?.table ?? cell.table
            if current.cell(cell.row, cell.column) != text {
                let updated = Tables.fitted(current.withCell(cell.row, cell.column, text))
                edit(now.pageId, removed: [.table(current)], added: [.table(updated)])
            }
            return
        }
        let before = now.original
        if let before, before.text == text { return }
        var after: TextElement?
        if !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            after = TextLayouts.fitted(
                TextElement(
                    id: Ids.next(),
                    pageId: now.pageId,
                    z: before?.z ?? session.nextZ(),
                    text: text,
                    width: now.boxWidth,
                    height: now.fontSize,
                    fontSize: now.fontSize,
                    color: now.color,
                    transform: now.origin,
                    link: before?.link,
                    font: now.font,
                    look: now.look,
                    autoWidth: now.autoWidth
                ),
                maxWidth: now.maxWidth
            )
        }
        if before != nil || after != nil {
            edit(now.pageId, removed: before.map { [.text($0)] } ?? [], added: after.map { [.text($0)] } ?? [])
        }
    }
}

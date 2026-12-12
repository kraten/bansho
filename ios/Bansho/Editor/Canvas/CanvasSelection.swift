import BanshoModel
import UIKit

/// What is selected: on one page, the things themselves, and the box round them in page points.
struct Selection {
    var pageId: String
    var elements: [PageElement]
    var frame: SelectionFrame
}

/// While a selection is resized: what it can settle on (worked out once per
/// drag), and the guides showing where it settled, in page points.
struct SnapState {
    var targets: Snaps.Targets?
    var guideX: Float?
    var guideY: Float?
    var sameAs: Bounds?
    var label: String?
    var labelX: Float = 0
    var labelY: Float = 0

    mutating func clearGuides() {
        guideX = nil
        guideY = nil
        sameAs = nil
        label = nil
    }
}

extension EditorCanvasView {
    /// How near, in view points, a resize must come to a line or a size to settle on it.
    static let snapReach: Float = 8
    /// How near, as a share, a letter size must come to one on offer to settle on it.
    static let letterSizeShare: Float = 0.06
    /// Turned less than this, in radians, a selection counts as upright.
    static let upright: Float = 0.002
    static let selectionPadding: Float = 8
    static let minSelectionScale: Float = 0.2
    static let maxSelectionScale: Float = 6
    static let duplicateOffset: Float = 14

    func selectionPageIndex(_ selected: Selection) -> Int? { session.indexOf(selected.pageId) }

    // MARK: Selecting

    /// Selects `elements`. A new selection gets an upright box round them; one
    /// that was moved, turned or recoloured keeps the `frame` it had.
    func select(_ pageIndex: Int, _ elements: [PageElement], frame: SelectionFrame? = nil) {
        guard let page = session.pages[safe: pageIndex], !elements.isEmpty else { return }
        var bounds = Bounds.empty
        for element in elements { bounds = bounds.union(element.bounds) }
        let fitted: SelectionFrame
        if let frame {
            fitted = frame
        } else if elements.count == 1, let lone = elements[0].vector, lone.kind.isBox {
            fitted = SelectionFrame.hugging(lone.width, lone.height, lone.transform)
        } else if elements.count == 1, let words = elements[0].text {
            // A box of words is framed round its own outline, so its sides can be pulled to set its width.
            fitted = SelectionFrame.hugging(words.width, words.height, words.transform)
        } else {
            fitted = SelectionFrame.around(bounds)
        }
        selection = Selection(pageId: page.id, elements: elements, frame: fitted)
        selectionDelta = .identity
        // At rest a selection is drawn in its place in the stack, so moving it back and forth shows.
        if !hiddenIds.isEmpty, typing == nil {
            liftedInk = nil
            setHidden([], on: nil)
        }
        reportSelection()
        chromeChanged()
    }

    /// Ends the selection, leaving everything where it is.
    func clearSelection() {
        guard selection != nil else { return }
        dropSelection()
        chromeChanged()
    }

    func dropSelection() {
        guard let selected = selection else { return }
        selection = nil
        selectionDelta = .identity
        if !hiddenIds.isEmpty, typing == nil {
            liftedInk = nil
            setHidden([], on: nil)
        }
        _ = selected
        reportedBox = nil
        editor.selection = nil
    }

    /// Takes the selection off its page to be drawn over everything while it
    /// is carried, or puts it back in its place.
    func lift(_ up: Bool) {
        guard let selected = selection else { return }
        if up {
            let strokes = selected.elements.compactMap(\.stroke)
            liftedInk = nil
            if !strokes.isEmpty {
                var area = Bounds.empty
                for stroke in strokes { area = area.union(stroke.bounds) }
                let rect = CGRect(x: CGFloat(area.left), y: CGFloat(area.top), width: CGFloat(area.width), height: CGFloat(area.height)).insetBy(dx: -2, dy: -2)
                let scale = min(surface.zoomScale * (window?.screen.scale ?? 2), 6)
                if let image = InkPictures.image(strokes, area: rect, scale: scale) { liftedInk = (image, rect) }
            }
            setHidden(Set(selected.elements.map(\.id)), on: selected.pageId)
        } else {
            liftedInk = nil
            setHidden([], on: nil)
        }
        chromeChanged()
    }

    // MARK: Where the selection stands

    /// The selection's box as it stands in the view now, a little bigger than what it holds.
    func selectionViewFrame(_ selected: Selection) -> SelectionFrame {
        let frame = selected.frame.after(selectionDelta)
        let index = selectionPageIndex(selected) ?? 0
        let centre = viewPoint(page: index, frame.cx, frame.cy)
        let zoom = Float(surface.zoomScale)
        return SelectionFrame(
            cx: Float(centre.x),
            cy: Float(centre.y),
            halfW: frame.halfW * zoom + Self.selectionPadding,
            halfH: frame.halfH * zoom + Self.selectionPadding,
            angle: frame.angle
        )
    }

    /// What the editor's bar keeps clear of, in view points: the frame with
    /// its handle and knob, and what is selected as it is drawn.
    func selectionViewBox(_ selected: Selection) -> CGRect {
        var box = SelectionChrome.reach(selectionViewFrame(selected))
        var drawn = Bounds.empty
        for element in selected.elements { drawn = drawn.union(element.bounds) }
        if drawn.isEmpty { return box }
        drawn = drawn.transformed(selectionDelta)
        let index = selectionPageIndex(selected) ?? 0
        let a = viewPoint(page: index, drawn.left, drawn.top)
        let b = viewPoint(page: index, drawn.right, drawn.bottom)
        box = box.union(CGRect(x: a.x, y: a.y, width: b.x - a.x, height: b.y - a.y))
        return box
    }

    /// Tells the chrome where the selection is and what it holds.
    func reportSelection() {
        guard let selected = selection else {
            reportedBox = nil
            editor.selection = nil
            return
        }
        let box = selectionViewBox(selected)
        reportedBox = box
        let elements = selected.elements
        let chromeBox = chromeRect(box)
        let words = elements.compactMap(\.text)
        editor.selection = SelectionInfo(
            box: chromeBox,
            count: elements.count,
            canRecolour: elements.contains { $0.takesColour },
            look: SelectionLook.of(elements.compactMap(\.vector)),
            link: Set(elements.map(\.link)).count == 1 ? elements.first?.link : nil,
            table: elements.count == 1 ? elements[0].table : nil,
            words: words.isEmpty ? nil : SelectionWords(
                font: Set(words.map(\.font)).count == 1 ? words[0].font : nil,
                fontSize: words[0].fontSize,
                look: words[0].look
            ),
            picture: elements.count == 1 && elements[0].image != nil
        )
    }

    /// A rectangle of this view in the space the editor's chrome is laid out
    /// in: the window's, less its safe area, which the canvas reaches under.
    func chromeRect(_ rect: CGRect) -> CGRect {
        guard let window else { return rect }
        let inWindow = convert(rect, to: window)
        return inWindow.offsetBy(dx: -window.safeAreaInsets.left, dy: -window.safeAreaInsets.top)
    }

    /// The bar follows the selection wherever it goes on screen: dragged, turned, or carried along as the pages scroll and zoom.
    func followSelection() {
        guard let selected = selection else { return }
        if selectionViewBox(selected) != reportedBox { reportSelection() }
    }

    func loneLine(_ selected: Selection) -> VectorElement? {
        guard selected.elements.count == 1, let line = selected.elements[0].vector, line.kind == .line else { return nil }
        return line
    }

    func loneWords(_ selected: Selection) -> TextElement? {
        selected.elements.count == 1 ? selected.elements[0].text : nil
    }

    // MARK: Moving, sizing and turning

    func continueScale(_ point: CGPoint) {
        guard let selected = selection, let index = selectionPageIndex(selected) else { return }
        let frame = selected.frame
        let (px, py) = pagePoint(point, page: index)
        if selected.elements.count == 1, let lone = selected.elements[0].vector, lone.kind.isBox {
            // A lone shape is stretched by its corner to any width and height, its other corner staying put.
            selectionDelta = frame.stretchTo(px, py, least: VectorElement.minSide * 4)
            chromeChanged()
            return
        }
        // The corner across from the handle stays where it is.
        let anchorX = frame.pointX(-frame.halfW, -frame.halfH)
        let anchorY = frame.pointY(-frame.halfW, -frame.halfH)
        let startDiagonal = max(2 * hypotf(frame.halfW, frame.halfH), 1)
        let diagonal = hypotf(px - anchorX, py - anchorY)
        let factor = settleScale(selected, anchorX, anchorY, diagonal / startDiagonal).clamped(Self.minSelectionScale, Self.maxSelectionScale)
        selectionDelta = Affine.scale(factor, factor, pivotX: anchorX, pivotY: anchorY)
        chromeChanged()
    }

    /// A resize settled where it is worth settling. A lone box of words lands
    /// on the letter sizes the text tool offers, its size shown as it goes;
    /// anything else upright lands its far edges on the page's edges and
    /// margins and on the edges of what is around it, or takes the width or
    /// height of something there. A guide shows what it landed on.
    private func settleScale(_ selected: Selection, _ anchorX: Float, _ anchorY: Float, _ factor: Float) -> Float {
        snap.clearGuides()
        if let words = loneWords(selected) {
            let size = words.fontSize * hypotf(words.transform.a, words.transform.b)
            if size <= 0 { return factor }
            let settled = Snaps.letterSize(size * factor, sizes: Defaults.text.sizes, share: Self.letterSizeShare)
            snap.label = S.textSizePoints(Int(settled.rounded()))
            let frame = selected.frame
            snap.labelX = anchorX + (frame.pointX(frame.halfW, frame.halfH) - anchorX) * (settled / size)
            snap.labelY = anchorY + (frame.pointY(frame.halfW, frame.halfH) - anchorY) * (settled / size)
            return settled / size
        }
        if abs(selected.frame.angle) > Self.upright { return factor }
        var content = Bounds.empty
        for element in selected.elements { content = content.union(element.bounds) }
        let settled = Snaps.scale(anchorX: anchorX, anchorY: anchorY, content: content, factor: factor, targets: snapTargets(selected), reach: Self.snapReach * pagePerView)
        snap.guideX = settled.guideX
        snap.guideY = settled.guideY
        snap.sameAs = settled.sameAs
        return settled.value
    }

    /// What a resize can settle on: the page, and the things on it other than handwriting.
    func snapTargets(_ selected: Selection) -> Snaps.Targets {
        if let known = snap.targets { return known }
        let page = session.pages[selectionPageIndex(selected) ?? 0]
        let ids = Set(selected.elements.map(\.id))
        let others = session.elements(page.id).filter { !ids.contains($0.id) && !$0.isHandwriting }.map(\.bounds)
        let made = Snaps.targets(pageWidth: page.size.width, pageHeight: page.size.height, others: others)
        snap.targets = made
        return made
    }

    /// The resize is over: nothing more to settle on until the next.
    func endSnapping() {
        snap.clearGuides()
        snap.targets = nil
    }

    /// Turns the selection about its centre as the finger goes round it. Near
    /// upright, square or any eighth of a turn, it settles there.
    func continueTurn(_ point: CGPoint) {
        guard let selected = selection, let index = selectionPageIndex(selected) else { return }
        let frame = selected.frame
        let centre = viewPoint(page: index, frame.cx, frame.cy)
        let turn = SelectionFrame.snapped(frame.angle + atan2(Float(point.y - centre.y), Float(point.x - centre.x)) - turnStart) - frame.angle
        selectionDelta = Affine.rotation(turn, pivotX: frame.cx, pivotY: frame.cy)
        chromeChanged()
    }

    /// The move, size or turn is done: one undo step, and the selection stays selected where it went.
    func commitSelectionTransform() {
        endSnapping()
        guard let selected = selection else { return }
        let delta = selectionDelta
        selectionDelta = .identity
        if delta.isIdentity {
            lift(false)
            return
        }
        guard let index = selectionPageIndex(selected) else { return }
        let moved = selected.elements.map { $0.placed(by: $0.transform.then(delta)) }
        edit(selected.pageId, removed: selected.elements, added: moved)
        select(index, moved, frame: selected.frame.after(delta))
    }

    // MARK: A lone line's handles

    /// Where a line's handles stand on its page: its start, its middle and its
    /// end. The middle of a line of two points is halfway along it, ready to be
    /// pulled into a bend; an elbow's middle is the middle of its middle run.
    func lineHandles(_ line: VectorElement) -> [(Float, Float)] {
        let p = line.points
        let n = line.pointCount
        guard n >= 2 else { return [] }
        let middle: (Float, Float)
        if line.lineType == .elbow {
            let route = Sketcher.route(line)
            let a = route[route.count / 2 - 1]
            let b = route[route.count / 2]
            middle = ((a.x + b.x) / 2, (a.y + b.y) / 2)
        } else if n >= 3 {
            middle = (p[2 * (n / 2)], p[2 * (n / 2) + 1])
        } else {
            middle = ((p[0] + p[2]) / 2, (p[1] + p[3]) / 2)
        }
        let t = line.transform
        return [(p[0], p[1]), middle, (p[2 * n - 2], p[2 * n - 1])].map { (t.mapX($0.0, $0.1), t.mapY($0.0, $0.1)) }
    }

    /// The handles of the lone line selected, in the view; empty when the selection is anything else.
    func lineHandlesInView(_ selected: Selection) -> [CGPoint] {
        guard let line = loneLine(selected), let index = selectionPageIndex(selected) else { return [] }
        return lineHandles(line).map { viewPoint(page: index, $0.0, $0.1) }
    }

    /// Which of the lone line's handles is under a point of the view, or -1. The ends come before the middle.
    func lineHandle(at point: CGPoint, _ selected: Selection) -> Int {
        let handles = lineHandlesInView(selected)
        if handles.isEmpty { return -1 }
        for index in [0, 2, 1] where hypot(point.x - handles[index].x, point.y - handles[index].y) <= SelectionChrome.handleReach {
            return index
        }
        return -1
    }

    /// Moves the handle being dragged: an end goes where the finger is; the middle bends the line.
    func continuePoint(_ point: CGPoint) {
        guard let selected = selection, let original = pointOriginal, let index = selectionPageIndex(selected),
              let inverse = original.transform.inverse() else { return }
        let (px, py) = pagePoint(point, page: index)
        let x = inverse.mapX(px, py)
        let y = inverse.mapY(px, py)
        // Pulled by its middle, a straight line bends into a curve, not a corner.
        selection?.elements = [.vector(LineEdits.moveHandle(original, handle: pointIndex, x, y))]
        chromeChanged()
    }

    func commitPoint() {
        guard let selected = selection, let original = pointOriginal, let index = selectionPageIndex(selected) else { return }
        pointOriginal = nil
        guard let changed = selected.elements.first, changed != .vector(original) else {
            lift(false)
            return
        }
        edit(selected.pageId, removed: [.vector(original)], added: [changed])
        select(index, [changed])
    }

    // MARK: A box of words' width

    /// Sets the width of the box of words being pulled by a side, so its far
    /// side stays where it is and its words wrap within it. The width is then
    /// the box's own: it no longer follows its words.
    func continueWidth(_ point: CGPoint) {
        guard let selected = selection, let original = widthOriginal, let index = selectionPageIndex(selected),
              let inverse = original.transform.inverse() else { return }
        let (px, py) = pagePoint(point, page: index)
        let along = inverse.mapX(px, py)
        let least = max(original.fontSize * 1.5, TextElement.minSide)
        let settled = settleSide(selected, original, along)
        var resized = original
        if widthSide > 0 {
            resized.width = settled.clamped(least, TextElement.maxSide)
        } else {
            let left = settled.clamped(original.width - TextElement.maxSide, original.width - least)
            resized.width = original.width - left
            resized.transform = Affine.translation(left, 0).then(original.transform)
        }
        resized.autoWidth = false
        resized = TextLayouts.fitted(resized)
        selection?.elements = [.text(resized)]
        selection?.frame = SelectionFrame.hugging(resized.width, resized.height, resized.transform)
        chromeChanged()
    }

    /// Where the dragged side of an upright box of words settles, along its own
    /// width: on the page's edges and margins and the edges of what is around
    /// it, or, dragged by its right side, at the width of something there.
    private func settleSide(_ selected: Selection, _ model: TextElement, _ along: Float) -> Float {
        snap.clearGuides()
        let t = model.transform
        let scale = hypotf(t.a, t.b)
        if scale <= 0 || abs(t.b) > Self.upright * scale || t.a <= 0 { return along }
        let reach = Self.snapReach * pagePerView
        let targets = snapTargets(selected)
        if widthSide > 0 {
            let settled = Snaps.width(left: t.e, width: along * scale, targets: targets, reach: reach)
            snap.guideX = settled.guideX
            snap.sameAs = settled.sameAs
            return settled.value / scale
        }
        let settled = Snaps.edge(t.e + along * scale, targets: targets, reach: reach)
        snap.guideX = settled.guideX
        return (settled.value - t.e) / scale
    }

    func commitWidth() {
        endSnapping()
        let original = widthOriginal
        widthOriginal = nil
        guard let selected = selection, let original, let index = selectionPageIndex(selected),
              let resized = selected.elements.first else { return }
        if resized == .text(original) {
            lift(false)
            return
        }
        edit(selected.pageId, removed: [.text(original)], added: [resized])
        select(index, [resized])
    }

    func abortWidth() {
        endSnapping()
        let original = widthOriginal
        widthOriginal = nil
        guard selection != nil, let original else { return }
        selection?.elements = [.text(original)]
        selection?.frame = SelectionFrame.hugging(original.width, original.height, original.transform)
        lift(false)
    }

    // MARK: Finding things under a touch

    /// True when (`x`, `y`) lies on the thing itself: on its ink or outline, or in its box.
    func hits(_ element: PageElement, _ x: Float, _ y: Float, slop: Float) -> Bool {
        switch element {
        case let .stroke(stroke): Eraser.touches(stroke, Eraser.Sweep(x, y, x, y, slop))
        case let .vector(vector): Sketcher.hit(vector, x, y, slop)
        default: element.bounds.contains(x, y)
        }
    }

    /// The thing on a page at (`x`, `y`), the topmost: a shape, a line, a
    /// sticker, a box of words, a picture, a table or a card. Handwriting is
    /// left to the lasso, so writing over words never picks them up.
    func objectAt(_ pageIndex: Int, _ x: Float, _ y: Float) -> PageElement? {
        guard let page = session.pages[safe: pageIndex] else { return nil }
        let slop = Self.tapSlop * pagePerView
        return session.elements(page.id).last { !hiddenIds.contains($0.id) && !$0.isHandwriting && hits($0, x, y, slop: slop) }
    }

    /// What a tap at (`x`, `y`) on a page would open or play: a web card, or
    /// the mark of something that leads somewhere. With `wholeLinked`, a tap
    /// anywhere on such a thing counts, not only on its mark: as when reading.
    func targetAt(_ pageIndex: Int, _ x: Float, _ y: Float, wholeLinked: Bool) -> PageElement? {
        guard let page = session.pages[safe: pageIndex] else { return nil }
        let slop = Self.tapSlop * pagePerView
        return session.elements(page.id).last { element in
            if hiddenIds.contains(element.id) { return false }
            if let card = element.web {
                guard let inverse = card.transform.inverse() else { return false }
                let lx = inverse.mapX(x, y)
                let ly = inverse.mapY(x, y)
                return lx >= 0 && lx <= card.width && ly >= 0 && ly <= card.height
            }
            if element.link != nil {
                let badge = WebCards.badge(element.bounds).inflate(slop)
                return badge.contains(x, y) || (wholeLinked && hits(element, x, y, slop: slop))
            }
            return false
        }
    }

    /// A quick tap on a thing selects it, as the lasso's would. True when it did.
    func pickUpTapped(quick: Bool) -> Bool {
        if gestureMoved || !quick || dismissedSelection { return false }
        guard let target = objectAt(gesturePage, tapPageX, tapPageY) else { return false }
        select(gesturePage, [target])
        return true
    }

    /// Follows what was tapped: plays a video, opens a card's page, or goes where a thing leads.
    func activate(_ element: PageElement) {
        if let card = element.web {
            if card.kind == .video, let id = Links.youTubeId(card.url) {
                openLink("https://www.youtube.com/watch?v=\(id)")
            } else {
                openLink(card.url)
            }
        } else if let link = element.link {
            openLink(link)
        }
    }

    // MARK: Changing what is selected

    /// One undo step on a page, made by the canvas itself, so the selection is kept.
    func edit(_ pageId: String, removed: [PageElement], added: [PageElement]) {
        ownEdit = true
        session.replace(on: pageId, removed: removed, added: added)
        ownEdit = false
        syncUndo()
    }

    func deleteSelected() {
        guard let selected = selection else { return }
        dropSelection()
        edit(selected.pageId, removed: selected.elements, added: [])
        chromeChanged()
    }

    func duplicateSelected() {
        guard let selected = selection, let index = selectionPageIndex(selected) else { return }
        let offset = Affine.translation(Self.duplicateOffset, Self.duplicateOffset)
        let copies = selected.elements.map { $0.copied(id: Ids.next(), pageId: selected.pageId, z: session.nextZ(), transform: $0.transform.then(offset)) }
        dropSelection()
        edit(selected.pageId, removed: [], added: copies)
        select(index, copies, frame: selected.frame.after(offset))
    }

    func recolourSelected(_ argb: UInt32) {
        guard let selected = selection, let index = selectionPageIndex(selected) else { return }
        // Ink takes the colour, and so does line art (an arrow). A sticker that is a picture stays as it is.
        let changed = selected.elements.map { $0.recoloured(argb) }
        let before = zip(selected.elements, changed).filter { $0.1 != nil }.map(\.0)
        if before.isEmpty { return }
        let after = changed.compactMap { $0 }
        edit(selected.pageId, removed: before, added: after)
        select(index, zip(selected.elements, changed).map { $0.1 ?? $0.0 }, frame: selected.frame)
    }

    /// Changes how the boxes of words in the selection are set, as one undo step; the rest is left as it is.
    func restyleSelectedWords(_ change: WordsEdit) {
        guard let selected = selection, let index = selectionPageIndex(selected) else { return }
        let changed: [PageElement] = selected.elements.map { element in
            guard let words = element.text, words.edited(change) != words else { return element }
            return .text(TextLayouts.fitted(words.edited(change)))
        }
        let before = zip(selected.elements, changed).filter { $0.0 != $0.1 }
        if before.isEmpty { return }
        edit(selected.pageId, removed: before.map(\.0), added: before.map(\.1))
        // The boxes may have grown or shrunk with their words, so the frame is fitted round them again.
        select(index, changed)
    }

    /// Changes the look of the shapes and lines selected, as one undo step; the rest is left as it is.
    func restyleSelectedShapes(_ change: StyleEdit) {
        guard let selected = selection, let index = selectionPageIndex(selected) else { return }
        let changed: [PageElement] = selected.elements.map { element in
            guard let vector = element.vector else { return element }
            return .vector(vector.restyled(change))
        }
        let before = zip(selected.elements, changed).filter { $0.0 != $0.1 }
        if before.isEmpty { return }
        edit(selected.pageId, removed: before.map(\.0), added: before.map(\.1))
        // A line may change its course (a curve bows, an elbow turns), so its box is found afresh.
        let reshaped = before.contains { $0.1.vector?.kind == .line }
        select(index, changed, frame: reshaped ? nil : selected.frame)
    }

    /// Moves the selection back or forth in the stack of what is on its page. One undo step; it stays selected.
    func arrangeSelected(_ action: Arrange) {
        guard let selected = selection, let index = selectionPageIndex(selected) else { return }
        let ids = Set(selected.elements.map(\.id))
        let all = session.elements(selected.pageId)
        let changes = Layers.arrange(all, selected: ids, action: action)
        if changes.isEmpty { return }
        let before = all.filter { changes[$0.id] != nil }
        let after = before.map { $0.withZ(changes[$0.id]!) }
        edit(selected.pageId, removed: before, added: after)
        let restacked = Dictionary(uniqueKeysWithValues: after.map { ($0.id, $0) })
        select(index, selected.elements.map { restacked[$0.id] ?? $0 }, frame: selected.frame)
    }

    /// Makes everything selected lead to `link`, or to nowhere when nil. One undo step; it stays selected.
    func linkSelected(_ link: String?) {
        guard let selected = selection, let index = selectionPageIndex(selected) else { return }
        let before = selected.elements.filter { $0.link != link }
        if before.isEmpty { return }
        let after = before.map { $0.withLink(link) }
        edit(selected.pageId, removed: before, added: after)
        let replaced = Dictionary(uniqueKeysWithValues: after.map { ($0.id, $0) })
        select(index, selected.elements.map { replaced[$0.id] ?? $0 }, frame: selected.frame)
    }

    /// Changes the table selected alone: its rows, its columns, its heading. One undo step; it stays selected.
    func editSelectedTable(_ change: (TableElement) -> TableElement) {
        guard let selected = selection, selected.elements.count == 1, let table = selected.elements[0].table,
              let index = selectionPageIndex(selected) else { return }
        let changed = Tables.fitted(change(table))
        if changed == table { return }
        edit(selected.pageId, removed: [.table(table)], added: [.table(changed)])
        select(index, [.table(changed)])
    }
}


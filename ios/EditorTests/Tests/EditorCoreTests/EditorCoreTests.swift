import BanshoModel
import CoreGraphics
@testable import EditorCore
import Foundation
import Testing

private func stroke(_ id: String, z: Int64, x: Float = 0, y: Float = 0, page: String = "p1") -> PageElement {
    let points = StrokePoints(x: [x, x + 20, x + 40], y: [y, y, y], t: [0, 10, 20])
    return .stroke(StrokeElement(id: id, pageId: page, z: z, brush: BrushSpec(kind: .pen, colorArgb: 0xFF00_0000, size: 2), points: points))
}

private func box(_ id: String, z: Int64, x: Float = 0, y: Float = 0, page: String = "p1") -> PageElement {
    .vector(VectorElement(id: id, pageId: page, z: z, kind: .rectangle, style: VectorStyle(strokeColor: 0xFF00_0000), seed: 1, width: 60, height: 40, transform: Affine.translation(x, y)))
}

@MainActor
private func opened(_ contents: [PageElement] = [], pages: Int = 1) -> (EditorSession, MemoryNotebook) {
    let notebook = MemoryNotebook(title: "Test", pages: (1...pages).map { SessionPage(id: "p\($0)", orderKey: "a\($0)", size: .a4, paper: .default) })
    notebook.contents["p1"] = contents
    let session = EditorSession(storage: notebook)
    session.open()
    return (session, notebook)
}

@MainActor
struct SessionTests {
    @Test func addingIsOneStepThatUndoesAndRedoes() {
        let (session, notebook) = opened()
        session.add([stroke("a", z: 1), box("b", z: 2)], to: "p1")
        #expect(session.elements("p1").map(\.id) == ["a", "b"])
        #expect(notebook.contents["p1"]?.count == 2)
        session.undo()
        #expect(session.elements("p1").isEmpty)
        #expect(notebook.contents["p1"]?.isEmpty == true)
        #expect(session.canRedo)
        session.redo()
        #expect(session.elements("p1").map(\.id) == ["a", "b"])
    }

    @Test func piecesOfAReplacedThingGoBackWhereItWas() {
        let (session, _) = opened([stroke("a", z: 10), stroke("b", z: 20), stroke("c", z: 30)])
        // The pieces of an erased stroke share its z, and stand where it stood.
        session.replace(on: "p1", removed: [stroke("b", z: 20)], added: [stroke("b1", z: 20), stroke("b2", z: 20)])
        #expect(session.elements("p1").map(\.id) == ["a", "b1", "b2", "c"])
        session.undo()
        #expect(session.elements("p1").map(\.id) == ["a", "b", "c"])
    }

    @Test func aLiveEditIsShownAsItGoesAndIsOneStepWhenItEnds() {
        let (session, notebook) = opened([stroke("a", z: 10), stroke("b", z: 20)])
        let saves = notebook.saves["p1", default: 0]
        session.beginLive()
        session.applyLive(on: "p1", removed: [stroke("a", z: 10)], added: [stroke("a1", z: 10), stroke("a2", z: 10)])
        // A piece made and erased again in the same drag is never saved.
        session.applyLive(on: "p1", removed: [stroke("a2", z: 10)], added: [])
        session.applyLive(on: "p1", removed: [stroke("b", z: 20)], added: [])
        #expect(session.elements("p1").map(\.id) == ["a1"])
        #expect(notebook.saves["p1", default: 0] == saves)
        session.endLive(commit: true)
        #expect(notebook.saves["p1", default: 0] == saves + 1)
        #expect(notebook.contents["p1"]?.map(\.id) == ["a1"])
        session.undo()
        #expect(session.elements("p1").map(\.id) == ["a", "b"])
        #expect(!session.canUndo)
    }

    @Test func aLiveEditLetGoOfPutsEverythingBack() {
        let (session, notebook) = opened([stroke("a", z: 10)])
        session.beginLive()
        session.applyLive(on: "p1", removed: [stroke("a", z: 10)], added: [stroke("a1", z: 10)])
        session.endLive(commit: false)
        #expect(session.elements("p1").map(\.id) == ["a"])
        #expect(!session.canUndo)
        #expect(notebook.contents["p1"]?.map(\.id) == ["a"])
    }

    @Test func aCopiedPageHasCopiesOfEverythingOnIt() {
        let (session, notebook) = opened([stroke("a", z: 10), box("b", z: 20)])
        let index = session.duplicatePage(0)
        #expect(index == 1)
        let copy = session.pages[1]
        let copied = session.elements(copy.id)
        #expect(copied.count == 2)
        #expect(Set(copied.map(\.id)).isDisjoint(with: ["a", "b"]))
        #expect(copied.allSatisfy { $0.pageId == copy.id })
        #expect(copied.first?.stroke != nil && copied.last?.vector != nil)
        #expect(notebook.contents[copy.id]?.count == 2)
        session.undo()
        #expect(session.pages.count == 1)
    }

    @Test func aDeletedPageComesBackWithEverythingOnIt() {
        let (session, notebook) = opened([stroke("a", z: 10)], pages: 2)
        #expect(session.deletePage(0))
        #expect(session.pages.map(\.id) == ["p2"])
        session.undo()
        #expect(session.pages.map(\.id) == ["p1", "p2"])
        #expect(session.elements("p1").map(\.id) == ["a"])
        #expect(notebook.contents["p1"]?.map(\.id) == ["a"])
        // The last page cannot be deleted.
        let (single, _) = opened()
        #expect(!single.deletePage(0))
    }

    @Test func aClearedPageIsOneStep() {
        let (session, _) = opened([stroke("a", z: 10), box("b", z: 20)])
        session.clearPage(0)
        #expect(session.elements("p1").isEmpty)
        session.undo()
        #expect(session.elements("p1").count == 2)
    }

    @Test func newThingsStackAboveEverything() {
        let (session, _) = opened([stroke("a", z: Int64(Date.now.timeIntervalSince1970 * 1000) << 17)])
        let z = session.nextZ()
        #expect(z > session.elements("p1")[0].z)
        #expect(session.nextZ() > z)
    }
}

struct FrameTests {
    @Test func aTurnCarriesTheFrameAboutItsCentre() {
        let frame = SelectionFrame.around(Bounds(0, 0, 100, 50))
        let turned = frame.after(Affine.rotation(.pi / 2, pivotX: 50, pivotY: 25))
        #expect(abs(turned.cx - 50) < 1e-3 && abs(turned.cy - 25) < 1e-3)
        #expect(abs(turned.angle - .pi / 2) < 1e-4)
        #expect(abs(turned.halfW - 50) < 1e-3 && abs(turned.halfH - 25) < 1e-3)
        #expect(turned.degrees == 90)
    }

    @Test func stretchingKeepsTheFarCornerWhereItIs() {
        let frame = SelectionFrame.hugging(100, 50, Affine.translation(10, 20))
        let delta = frame.stretchTo(210, 120, least: 4)
        #expect(abs(delta.mapX(10, 20) - 10) < 1e-3 && abs(delta.mapY(10, 20) - 20) < 1e-3)
        #expect(abs(delta.mapX(110, 70) - 210) < 1e-3 && abs(delta.mapY(110, 70) - 120) < 1e-3)
        // Never smaller than the least it may be.
        let small = frame.stretchTo(0, 0, least: 4)
        #expect(abs(small.mapX(110, 70) - 14) < 1e-3)
    }

    @Test func aTurnSettlesNearAnEighth() {
        #expect(SelectionFrame.snapped(0.05) == 0)
        #expect(abs(SelectionFrame.snapped(.pi / 4 + 0.06) - .pi / 4) < 1e-6)
        #expect(SelectionFrame.snapped(0.3) == 0.3)
    }
}

struct LogicTests {
    @Test func aDragMakesAShapeInTheBoxItSpans() {
        var tools = ToolState()
        tools.tool = .shape
        tools.shapeKind = .ellipse
        let shape = VectorDrafts.drag(tools, tool: .shape, id: "s", pageId: "p", z: 1, seed: 3, 100, 80, 40, 20)
        #expect(shape.kind == .ellipse)
        #expect(shape.width == 60 && shape.height == 60)
        #expect(shape.transform == Affine.translation(40, 20))
    }

    @Test func aCurvedArrowStartsGentlyBowed() {
        var tools = ToolState()
        tools.tool = .arrow
        tools.arrowType = .curved
        let line = VectorDrafts.drag(tools, tool: .arrow, id: "l", pageId: "p", z: 1, seed: 3, 0, 0, 100, 0)
        #expect(line.kind == .line && line.pointCount == 3)
        #expect(line.endHead == .arrow)
        // To the left of the way it was drawn: up, for a line drawn rightwards.
        #expect(line.points[3] < 0 && abs(line.points[2] - 50) < 1e-3)
    }

    @Test func restylingKeepsToWhatApplies() {
        let shape = box("b", z: 1).vector!
        #expect(shape.restyled(.startHead(.arrow)) == shape)
        #expect(shape.restyled(.kind(.diamond)).kind == .diamond)
        #expect(shape.restyled(.width(99)).style.strokeWidth == VectorStyle.maxWidth)
        let line = VectorElement(id: "l", pageId: "p", z: 1, kind: .line, style: VectorStyle(strokeColor: 0xFF00_0000), seed: 1, points: [0, 0, 100, 0])
        #expect(line.restyled(.background(0xFFFF_0000)) == line)
        let curved = line.restyled(.type(.curved))
        #expect(curved.lineType == .curved && curved.pointCount == 3)
        let straight = curved.restyled(.type(.straight))
        #expect(straight.pointCount == 2 && straight.points == [0, 0, 100, 0])
    }

    @Test func theLookOfASelectionNamesOnlyWhatIsShared() {
        let a = box("a", z: 1).vector!
        var b = a
        b.kind = .ellipse
        #expect(SelectionLook.of([a, a])?.kind == .rectangle)
        #expect(SelectionLook.of([a, b])?.kind == nil)
        #expect(SelectionLook.of([b])?.roundable == false)
        #expect(SelectionLook.of([]) == nil)
    }

    @Test func wordsAreRestyledWithinWhatIsStored() {
        let words = TextElement(id: "t", pageId: "p", z: 1, text: "Hi", width: 40, height: 20, fontSize: 16, color: 0xFF00_0000)
        #expect(words.edited(.size(1000)).fontSize == TextElement.maxFontSize)
        #expect(words.edited(.bold(true)).look.bold)
        #expect(words.edited(.align(.center)).look.align == .center)
    }

    @Test func somethingPutOverInkIsDrawnOverIt() {
        // Ink first, then a shape over it: the shape is over the ink.
        #expect(InkLayers.over([stroke("a", z: 1, x: 10, y: 10), box("b", z: 2)]) == ["b"])
        // Ink written over the shape since: it lies beneath the ink.
        #expect(InkLayers.over([stroke("a", z: 1, x: 10, y: 10), box("b", z: 2), stroke("c", z: 3, x: 10, y: 20)]).isEmpty)
        // Nothing beneath it: it lies beneath the ink, where it changes nothing.
        #expect(InkLayers.over([box("b", z: 2), stroke("c", z: 3, x: 300, y: 300)]).isEmpty)
        // Touched by a pen writing now: beneath the ink at once.
        #expect(InkLayers.over([stroke("a", z: 1, x: 10, y: 10), box("b", z: 2)], demoted: ["b"]).isEmpty)
        // Ink hidden (carried as a selection) does not count.
        #expect(InkLayers.over([stroke("a", z: 1, x: 10, y: 10), box("b", z: 2)], hidden: ["a"]).isEmpty)
    }

    @Test func somethingBelowWhatMustStayUnderTheInkStaysUnderToo() {
        // b over ink a; c above b, overlapping it, with ink d over c. c must be under the ink, so b must be too,
        // or b would be drawn over c, which is above it.
        let elements = [stroke("a", z: 1, x: 10, y: 10), box("b", z: 2), box("c", z: 3, x: 20, y: 10), stroke("d", z: 4, x: 30, y: 30)]
        #expect(InkLayers.over(elements).isEmpty)
    }

    @Test func handwritingIsAStrokeNotDrawnAsAShape() {
        #expect(stroke("a", z: 1).isHandwriting)
        #expect(!box("b", z: 1).isHandwriting)
    }
}

@MainActor
struct PdfPageTests {
    private let pdf = PdfRef(blobHash: String(repeating: "a", count: 64), pageIndex: 3)

    private func onPdf() -> (EditorSession, MemoryNotebook) {
        let size = PageSize(width: 960, height: 540)
        let notebook = MemoryNotebook(title: "Slides", pages: [
            SessionPage(id: "p1", orderKey: "a1", size: size, paper: Paper(template: .blank, tone: .white), pdf: pdf),
            SessionPage(id: "p2", orderKey: "a2", size: .a4, paper: Paper(template: .grid, tone: .ivory)),
        ])
        let session = EditorSession(storage: notebook)
        session.open()
        return (session, notebook)
    }

    @Test func aCopyOfAPageKeepsItsPdf() {
        let (session, notebook) = onPdf()
        session.duplicatePage(0)
        #expect(session.pages.map(\.pdf) == [pdf, pdf, nil])
        #expect(notebook.pages.first { $0.id == session.pages[1].id }?.pdf == pdf)
    }

    @Test func aDeletedPageComesBackOnItsPdf() {
        let (session, notebook) = onPdf()
        session.deletePage(0)
        #expect(session.pages.map(\.pdf) == [nil])
        session.undo()
        #expect(session.pages.map(\.pdf) == [pdf, nil])
        #expect(notebook.pages.first { $0.id == "p1" }?.pdf == pdf)
    }

    @Test func aPageAddedInAPdfIsPlainAndTheSizeOfItsNeighbour() {
        let (session, _) = onPdf()
        session.addPage(after: 0)
        // On the notebook's own paper, not the white the PDF stands on.
        #expect(session.pages[1].pdf == nil && session.pages[1].size == PageSize(width: 960, height: 540) && session.pages[1].paper == .default)
        // Beside an ordinary page, its paper too.
        session.addPage(after: 2)
        #expect(session.pages[3].paper == Paper(template: .grid, tone: .ivory) && session.pages[3].size == .a4)
    }
}

/// Which pictures of a PDF page the screen asks for.
struct PdfPiecesTests {
    private let a4 = PageSize.a4
    private let screen = CGSize(width: 1180, height: 820)

    /// What an iPad shows at `zoom` with its top left corner at `x`, `y` of the notebook.
    private func seen(_ x: CGFloat, _ y: CGFloat, zoom: CGFloat) -> CGRect {
        CGRect(x: x, y: y, width: screen.width / zoom, height: screen.height / zoom)
    }

    @Test func theWholePageIsDrawnAtAFewWidths() {
        #expect(PdfPieces.wholeWidth(a4, shown: 100) == 512)
        #expect(PdfPieces.wholeWidth(a4, shown: 513) == 768)
        #expect(PdfPieces.wholeWidth(a4, shown: 9000) == 1152)
        // A till receipt of a page is not made as wide, or it would be as large as a poster.
        let long = PageSize(width: 100, height: 14_400)
        let width = PdfPieces.wholeWidth(long, shown: 9000)
        #expect(width >= 1 && CGFloat(width) * CGFloat(width) * 144 <= PdfPieces.wholePixels)
    }

    @Test func aPageSmallOnScreenIsDrawnWhole() throws {
        let part = try #require(PdfPieces.part(a4, origin: CGPoint(x: 16, y: 16), visible: seen(0, 0, zoom: 1), pixels: 2))
        #expect(abs(part.area.width - CGFloat(a4.width)) <= 1 && abs(part.area.height - CGFloat(a4.height)) <= 1)
        #expect(PdfPieces.serves(part, a4, origin: CGPoint(x: 16, y: 16), visible: seen(0, 400, zoom: 1), pixels: 2))
    }

    @Test(arguments: [0.5, 1, 1.7, 3, 5, 8, 10] as [CGFloat])
    func whatIsInViewIsCoveredSharplyWithoutALargePicture(zoom: CGFloat) throws {
        let origin = CGPoint(x: 16, y: 873), pixels = zoom * 2
        let visible = seen(90, 1100, zoom: zoom)
        let part = try #require(PdfPieces.part(a4, origin: origin, visible: visible, pixels: pixels))
        let page = CGRect(origin: origin, size: CGSize(width: CGFloat(a4.width), height: CGFloat(a4.height)))
        #expect(part.area.offsetBy(dx: origin.x, dy: origin.y).insetBy(dx: -0.01, dy: -0.01).contains(visible.intersection(page)))
        #expect(CGFloat(part.width * part.height) <= PdfPieces.partPixels * 1.01)
        // A pixel of the picture is a pixel of the screen, and falls on one.
        #expect(abs(CGFloat(part.width) / part.area.width - pixels) < 0.01)
        let left = (part.area.minX + origin.x) * pixels
        #expect(abs(left - left.rounded()) < 0.001)
        #expect(PdfPieces.serves(part, a4, origin: origin, visible: visible, pixels: pixels))
    }

    @Test func aPartIsMadeAgainBeforeItsEdgeShows() throws {
        let origin = CGPoint(x: 16, y: 16)
        let part = try #require(PdfPieces.part(a4, origin: origin, visible: seen(100, 100, zoom: 5), pixels: 10))
        #expect(PdfPieces.serves(part, a4, origin: origin, visible: seen(110, 105, zoom: 5), pixels: 10))
        // A fifth of a screen on: what is in view is still all there, but not for much longer.
        let moved = seen(100, 100 + 0.2 * 164, zoom: 5)
        #expect(part.area.offsetBy(dx: 16, dy: 16).contains(moved))
        #expect(!PdfPieces.serves(part, a4, origin: origin, visible: moved, pixels: 10))
        // Zoomed, it is no longer as sharp as the screen.
        #expect(!PdfPieces.serves(part, a4, origin: origin, visible: seen(100, 100, zoom: 6), pixels: 12))
    }

    @Test func aPageFarFromTheScreenHasNoPart() {
        #expect(PdfPieces.part(a4, origin: CGPoint(x: 16, y: 9000), visible: seen(0, 0, zoom: 1), pixels: 2) == nil)
        #expect(PdfPieces.part(a4, origin: .zero, visible: seen(0, 0, zoom: 1), pixels: 0) == nil)
    }

    @Test func aHugeScreenOfAPageIsDrawnLessSharpNotLarger() throws {
        let poster = PageSize(width: 5000, height: 5000)
        let part = try #require(PdfPieces.part(poster, origin: .zero, visible: CGRect(x: 0, y: 0, width: 5000, height: 5000), pixels: 2))
        #expect(CGFloat(part.width * part.height) <= PdfPieces.mostPixels)
        #expect(part.area.width == 5000)
    }
}

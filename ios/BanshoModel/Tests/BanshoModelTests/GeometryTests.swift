import Foundation
import Testing
@testable import BanshoModel

/// `java.util.Random`, as Android's tests use it: the 48-bit linear congruential generator.
struct JavaRandom {
    private var seed: Int64

    init(_ seed: Int64) {
        self.seed = (seed ^ 0x5_DEEC_E66D) & ((1 << 48) - 1)
    }

    private mutating func next(_ bits: Int) -> Int32 {
        seed = (seed &* 0x5_DEEC_E66D &+ 0xB) & ((1 << 48) - 1)
        return Int32(truncatingIfNeeded: seed >> Int64(48 - bits))
    }

    mutating func nextFloat() -> Float { Float(next(24)) / Float(1 << 24) }
}

/// A horizontal line from x = 0 to x = 100 at y = 50, one sample every 10 points.
private func horizontal(width: Float = 2, transform: Affine = .identity) -> StrokeElement {
    StrokeElement(
        id: "s",
        pageId: "p",
        z: 1,
        brush: BrushSpec(kind: .ballpoint, colorArgb: 0xFF00_0000, size: width),
        points: StrokePoints(
            x: (0..<11).map { Float($0) * 10 },
            y: [Float](repeating: 50, count: 11),
            t: (0..<11).map { Int32($0) * 10 },
            pressure: (0..<11).map { Float($0) / 10 },
            tool: .stylus
        ),
        transform: transform
    )
}

private func dot(_ x: Float, _ y: Float) -> StrokeElement {
    StrokeElement(id: "d", pageId: "p", z: 1, brush: BrushSpec(kind: .ballpoint, colorArgb: 0xFF00_0000, size: 2), points: StrokePoints(x: [x], y: [y], t: [0]))
}

private func tap(_ x: Float, _ y: Float, _ radius: Float) -> Eraser.Sweep { Eraser.Sweep(x, y, x, y, radius) }

private func near(_ a: Float, _ b: Float, _ within: Float) -> Bool { abs(a - b) <= within }

/// Android's `EraserTest`, case for case.
@Suite("Eraser")
struct EraserTests {
    @Test("touches when the eraser disc overlaps the line")
    func overlaps() { #expect(Eraser.touches(horizontal(), tap(45, 53, 4))) }

    @Test("does not touch when the disc stops short of the ink")
    func stopsShort() {
        // Line edge is at y = 51 (half of width 2). Disc reaches down to y = 51.5.
        #expect(!Eraser.touches(horizontal(), tap(45, 56, 4.5)))
    }

    @Test("brush width counts toward a touch")
    func brushWidth() {
        // Same disc as above, but a 12 point wide stroke reaches y = 56.
        #expect(Eraser.touches(horizontal(width: 12), tap(45, 58, 4.5)))
    }

    @Test("a fast sweep that crosses the line touches it")
    func fastSweep() { #expect(Eraser.touches(horizontal(), Eraser.Sweep(45, 0, 47, 100, 1))) }

    @Test("touch respects the element transform")
    func transformed() {
        let moved = horizontal(transform: .translation(0, 200))
        #expect(!Eraser.touches(moved, tap(45, 50, 4)))
        #expect(Eraser.touches(moved, tap(45, 250, 4)))
    }

    @Test("cut returns nil when nothing is under the eraser")
    func cutMisses() { #expect(Eraser.cut(horizontal(), tap(45, 80, 4)) == nil) }

    @Test("cutting the middle leaves two pieces ending at the eraser edge")
    func cutMiddle() throws {
        // Reach = eraser radius 4 + half width 1 = 5, centred on x = 45.
        let pieces = try #require(Eraser.cut(horizontal(), tap(45, 50, 4)))
        #expect(pieces.count == 2)
        #expect(near(pieces[0].x.first!, 0, 0.001))
        #expect(near(pieces[0].x.last!, 40, 0.01))
        #expect(near(pieces[1].x.first!, 50, 0.01))
        #expect(near(pieces[1].x.last!, 100, 0.001))
    }

    @Test("cut ends interpolate pressure and restart time at zero")
    func cutEnds() throws {
        let pieces = try #require(Eraser.cut(horizontal(), tap(45, 50, 2)))
        let left = pieces[0]
        let right = pieces[1]
        // Reach 3, so the cut runs from x = 42 to x = 48. Pressure is x / 100.
        #expect(near(left.x.last!, 42, 0.01))
        #expect(near(left.pressure!.last!, 0.42, 0.002))
        #expect(near(right.x.first!, 48, 0.01))
        #expect(near(right.pressure!.first!, 0.48, 0.002))
        #expect(right.t.first == 0)
        #expect(left.tool == .stylus)
        #expect(right.tool == .stylus)
        for i in 1..<right.size { #expect(right.t[i] >= right.t[i - 1]) }
    }

    @Test("cutting the start leaves one piece")
    func cutStart() throws {
        let pieces = try #require(Eraser.cut(horizontal(), tap(0, 50, 4)))
        #expect(pieces.count == 1)
        #expect(near(pieces[0].x.first!, 5, 0.01))
        #expect(near(pieces[0].x.last!, 100, 0.001))
    }

    @Test("a sweep along the whole line erases everything")
    func cutAll() { #expect(Eraser.cut(horizontal(), Eraser.Sweep(-5, 50, 105, 50, 3)) == []) }

    @Test("a wide cut spanning several samples leaves clean ends")
    func wideCut() throws {
        let pieces = try #require(Eraser.cut(horizontal(), Eraser.Sweep(30, 50, 70, 50, 4)))
        #expect(pieces.count == 2)
        #expect(near(pieces[0].x.last!, 25, 0.01))
        #expect(near(pieces[1].x.first!, 75, 0.01))
    }

    @Test("cut works in the element's own space when it is scaled")
    func scaled() throws {
        // Drawn twice as large: page x runs 0 to 200, page y = 100.
        let pieces = try #require(Eraser.cut(horizontal(transform: .scale(2, 2)), tap(90, 100, 8)))
        // Page reach = 8 + scaled half width 2 = 10, so the gap is page x 80 to 100, local x 40 to 50.
        #expect(pieces.count == 2)
        #expect(near(pieces[0].x.last!, 40, 0.02))
        #expect(near(pieces[1].x.first!, 50, 0.02))
    }

    @Test("a dot is erased whole or not at all")
    func dots() {
        #expect(Eraser.cut(dot(10, 10), tap(12, 10, 4)) == [])
        #expect(Eraser.cut(dot(10, 10), tap(30, 10, 4)) == nil)
        #expect(Eraser.touches(dot(10, 10), tap(12, 10, 4)))
    }

    @Test("tiny leftovers are dropped instead of becoming specks")
    func specks() {
        // Erase everything except the last 0.01 of a point.
        #expect(Eraser.cut(horizontal(), Eraser.Sweep(0, 50, 96.99, 50, 2)) == [])
    }

    @Test("orientation is interpolated the short way round")
    func orientation() throws {
        let turn = Float(2 * Double.pi)
        let points = StrokePoints(x: [0, 10], y: [0, 0], t: [0, 10], tilt: [0.2, 0.4], orientation: [turn - 0.1, 0.1], tool: .stylus)
        let stroke = StrokeElement(id: "o", pageId: "p", z: 0, brush: BrushSpec(kind: .pen, colorArgb: 0, size: 1), points: points)
        // Reach 1.5 around x = 5 leaves 0 to 3.5 and 6.5 to 10.
        let pieces = try #require(Eraser.cut(stroke, tap(5, 0, 1)))
        #expect(near(pieces[0].tilt!.last!, 0.27, 0.001))
        #expect(near(pieces[0].orientation!.last!, turn - 0.03, 0.001))
        #expect(near(pieces[1].orientation!.first!, 0.03, 0.001))
    }

    /// Long winding strokes, cut by an eraser wandering across them: the
    /// eraser that removes only what it covers must agree, every step, with
    /// the one that removes a whole stroke on whether it touched the stroke at all.
    @Test("cutting agrees with touching on long winding strokes")
    func agreesOnWindingStrokes() {
        var random = JavaRandom(7)
        for strokeIndex in 0..<12 {
            var x: Float = 300
            var y: Float = 400
            var heading = random.nextFloat() * 6
            var builder = StrokePoints.Builder(hasPressure: false, hasTilt: false, hasOrientation: false)
            for i in 0..<1500 {
                heading += (random.nextFloat() - 0.5) * 0.7
                x = (x + kcos(heading) * 1.6).kCoerceIn(10, 590)
                y = (y + ksin(heading) * 1.6).kCoerceIn(10, 830)
                builder.add(x, y, Int32(i * 4))
            }
            let stroke = StrokeElement(id: "s\(strokeIndex)", pageId: "p", z: 0, brush: BrushSpec(kind: .pen, colorArgb: 0, size: 1.4), points: builder.build())
            for _ in 0..<60 {
                let x0 = random.nextFloat() * 600
                let y0 = random.nextFloat() * 840
                let sweep = Eraser.Sweep(x0, y0, x0 + random.nextFloat() * 20 - 10, y0 + random.nextFloat() * 20 - 10, 4 + random.nextFloat() * 12)
                let cut = Eraser.cut(stroke, sweep)
                #expect((cut != nil) == Eraser.touches(stroke, sweep))
                if let cut {
                    // What is left never has more samples than there were, give or take the two new ends of each piece.
                    #expect(cut.reduce(0) { $0 + $1.size } <= stroke.points.size + 2 * cut.count)
                }
            }
        }
    }
}

/// Android's `LassoAndShapesTest`, case for case.
@Suite("Lasso and shapes")
struct LassoAndShapesTests {
    private func square(_ left: Float, _ top: Float, _ side: Float) -> Lasso {
        Lasso(xs: [left, left + side, left + side, left], ys: [top, top, top + side, top + side])
    }

    private func line(_ x0: Float, _ y0: Float, _ x1: Float, _ y1: Float, _ transform: Affine = .identity) -> StrokeElement {
        StrokeElement(id: "s", pageId: "p", z: 1, brush: BrushSpec(kind: .ballpoint, colorArgb: 0xFF00_0000, size: 1), points: Shapes.build(.line, x0, y0, x1, y1), transform: transform)
    }

    @Test("contains follows the even-odd rule on a concave loop")
    func evenOdd() {
        // A "U" shape: the notch between x 40 and 60, above y 60, is outside.
        let u = Lasso(xs: [0, 40, 40, 60, 60, 100, 100, 0], ys: [0, 0, 60, 60, 0, 0, 100, 100])
        #expect(u.contains(20, 30))
        #expect(u.contains(80, 30))
        #expect(u.contains(50, 80))
        #expect(!u.contains(50, 30))
        #expect(!u.contains(150, 30))
    }

    @Test("a stroke fully inside is selected and one outside is not")
    func selects() {
        let lasso = square(0, 0, 100)
        #expect(lasso.selects(line(10, 10, 90, 90)))
        #expect(!lasso.selects(line(110, 10, 190, 90)))
    }

    @Test("coverage is the share of length inside the loop")
    func coverage() {
        let lasso = square(0, 0, 100)
        // 40 of 160 points of length are inside.
        #expect(near(lasso.coverage(line(60, 50, 220, 50)), 0.25, 0.03))
        #expect(!lasso.selects(line(60, 50, 220, 50)))
    }

    @Test("selection uses the element transform")
    func usesTransform() {
        let lasso = square(0, 0, 100)
        #expect(!lasso.selects(line(10, 10, 90, 90, .translation(500, 0))))
        #expect(lasso.selects(line(510, 10, 590, 90, .translation(-500, 0))))
    }

    @Test("a dot counts when its centre is inside")
    func dotInside() {
        let dot = StrokeElement(id: "d", pageId: "p", z: 1, brush: BrushSpec(kind: .pen, colorArgb: 0xFF00_0000, size: 2), points: StrokePoints(x: [50], y: [50], t: [0]))
        #expect(square(0, 0, 100).coverage(dot) == 1)
    }

    @Test("a stray tap is not a usable lasso")
    func strayTap() {
        #expect(!square(10, 10, 1).isUsable)
        #expect(square(10, 10, 40).isUsable)
        #expect(!Lasso(xs: [0, 50], ys: [0, 50]).isUsable)
    }

    @Test("a line shape runs end to end with even spacing and rising time")
    func lineShape() {
        let points = Shapes.build(.line, 10, 20, 110, 20)
        #expect(points.x.first == 10)
        #expect(near(points.x.last!, 110, 0.001))
        #expect(points.pressure == nil)
        for i in 1..<points.size {
            #expect(points.x[i] - points.x[i - 1] <= Shapes.spacing + 0.001)
            #expect(points.t[i] > points.t[i - 1])
        }
    }

    @Test("a rectangle is closed and passes through all four corners")
    func rectangle() {
        // Dragged from bottom right to top left: the box is still normalised.
        let points = Shapes.build(.rectangle, 90, 70, 10, 30)
        #expect(points.x.first == points.x.last)
        #expect(points.y.first == points.y.last)
        for (cx, cy) in [(Float(10), Float(30)), (90, 30), (90, 70), (10, 70)] {
            #expect((0..<points.size).contains { abs(points.x[$0] - cx) < 0.001 && abs(points.y[$0] - cy) < 0.001 })
        }
        #expect(near(points.bounds.width, 80, 0.001))
        #expect(near(points.bounds.height, 40, 0.001))
    }

    @Test("an ellipse is closed and every sample lies on the curve")
    func ellipse() {
        let points = Shapes.build(.ellipse, 0, 0, 200, 100)
        #expect(near(points.x.last!, points.x.first!, 0.01))
        #expect(near(points.y.last!, points.y.first!, 0.01))
        for i in 0..<points.size {
            let nx = (points.x[i] - 100) / 100
            let ny = (points.y[i] - 50) / 50
            #expect(near(nx * nx + ny * ny, 1, 0.001))
        }
        for i in 1..<points.size {
            let dx = points.x[i] - points.x[i - 1]
            let dy = points.y[i] - points.y[i - 1]
            #expect((dx * dx + dy * dy).squareRoot() <= Shapes.spacing * 1.6)
        }
    }

    @Test("an arrow adds a head behind the tip")
    func arrow() {
        let shaft = Shapes.build(.line, 0, 0, 100, 0)
        let arrow = Shapes.build(.arrow, 0, 0, 100, 0)
        #expect(arrow.size > shaft.size)
        // Barbs spread to both sides of the shaft and never pass the tip.
        #expect(arrow.bounds.top < -3)
        #expect(arrow.bounds.bottom > 3)
        #expect(near(arrow.bounds.right, 100, 0.001))
    }

    @Test("a triangle is closed with its apex centred on top")
    func triangle() {
        let points = Shapes.build(.triangle, 0, 0, 60, 80)
        #expect(points.x.first == points.x.last)
        #expect(points.y.first == points.y.last)
        let apex = (0..<points.size).min { points.y[$0] < points.y[$1] }!
        #expect(near(points.x[apex], 30, 0.001))
        #expect(near(points.y[apex], 0, 0.001))
    }
}

/// Android's `LayersTest`, case for case.
@Suite("Layers")
struct LayersTests {
    /// A square at (`x`, `y`), 10 across, stacked at `z`.
    private func at(_ id: String, _ z: Int64, _ x: Float, _ y: Float = 0) -> PageElement {
        .sticker(StickerElement(id: id, pageId: "p", z: z, sticker: "faces/one", width: 10, height: 10, transform: .translation(x, y)))
    }

    private func order(_ elements: [PageElement], _ changes: [String: Int64]) -> [String] {
        elements.sorted { a, b in
            let za = changes[a.id] ?? a.z
            let zb = changes[b.id] ?? b.z
            return za != zb ? za < zb : a.id.kLess(b.id)
        }.map(\.id)
    }

    // a, b and c overlap one another; far is somewhere else on the page.
    private var page: [PageElement] { [at("a", 1000, 0), at("far", 2000, 500), at("b", 3000, 4), at("c", 4000, 8)] }

    @Test("to front and to back go all the way")
    func allTheWay() {
        let front = Layers.arrange(page, selected: ["a"], action: .toFront)
        #expect(order(page, front) == ["far", "b", "c", "a"])
        #expect(Set(front.keys) == ["a"])
        let back = Layers.arrange(page, selected: ["c"], action: .toBack)
        #expect(order(page, back) == ["c", "a", "far", "b"])
    }

    @Test("forward steps past the next thing it overlaps, not past something elsewhere")
    func forward() {
        let forward = Layers.arrange(page, selected: ["a"], action: .forward)
        // Past b, which it overlaps; far, in between in the stack, is not a step anyone could see.
        #expect(order(page, forward) == ["far", "b", "a", "c"])
        #expect(Set(forward.keys) == ["a"])
        let backward = Layers.arrange(page, selected: ["c"], action: .backward)
        #expect(order(page, backward) == ["a", "far", "c", "b"])
    }

    @Test("nothing moves when it is already there")
    func alreadyThere() {
        #expect(Layers.arrange(page, selected: ["c"], action: .toFront).isEmpty)
        #expect(Layers.arrange(page, selected: ["c"], action: .forward).isEmpty)
        #expect(Layers.arrange(page, selected: ["a"], action: .toBack).isEmpty)
        #expect(Layers.arrange(page, selected: Set(page.map(\.id)), action: .toFront).isEmpty)
    }

    @Test("a selection moves as one block keeping its order")
    func block() {
        #expect(order(page, Layers.arrange(page, selected: ["a", "b"], action: .toFront)) == ["far", "c", "a", "b"])
    }

    @Test("with no room between neighbours the page is numbered afresh")
    func afresh() {
        // Two pieces of one erased stroke share a value; going between them needs new numbers.
        let tied = [at("p1", 5000, 0), at("p2", 5000, 2), at("x", 9000, 4)]
        let changes = Layers.arrange(tied, selected: ["x"], action: .backward)
        #expect(order(tied, changes) == ["p1", "x", "p2"])
        #expect(Set(changes.values).count == changes.count)
    }
}

/// Android's `PictureEraserTest`, case for case.
@Suite("Picture eraser")
struct PictureEraserTests {
    let hash = String(repeating: "a", count: 64)
    var picture: ImageElement { ImageElement(id: Ids.next(), pageId: "p", z: 2, blob: hash, width: 200, height: 100, transform: .translation(50, 40)) }

    @Test("a rub across a picture is kept in its own box")
    func rub() throws {
        let erased = try #require(PictureEraser.erase(picture, [Eraser.Sweep(60, 60, 90, 60, 5), Eraser.Sweep(90, 60, 120, 70, 5)]))
        #expect(erased.erased == [Erasure(points: [10, 20, 40, 20, 70, 30], radius: 5)])
        #expect(erased.blob == hash)
    }

    @Test("the next frames of the same rub extend it")
    func extend() throws {
        let first = try #require(PictureEraser.erase(picture, [Eraser.Sweep(60, 60, 90, 60, 5)]))
        let second = try #require(PictureEraser.erase(first, [Eraser.Sweep(90, 60, 120, 60, 5)]))
        #expect(second.erased.count == 1)
        #expect(second.erased.first?.pointCount == 3)
    }

    @Test("a run that never reaches the picture changes nothing")
    func misses() { #expect(PictureEraser.erase(picture, [Eraser.Sweep(0, 0, 10, 0, 3)]) == nil) }

    @Test("a scaled picture takes the eraser at its own scale")
    func scaled() throws {
        var doubled = picture
        doubled.transform = .scale(2, 2)
        let erased = try #require(PictureEraser.erase(doubled, [Eraser.Sweep(40, 40, 60, 40, 6)]))
        #expect(erased.erased.first?.radius == 3)
        #expect(erased.erased.first?.points == [20, 20, 30, 20])
    }

    @Test("erasures survive being stored and a plain picture stays version one")
    func stored() throws {
        let erased = try #require(PictureEraser.erase(picture, [Eraser.Sweep(60, 60, 90, 60, 5)]))
        let bytes = try ImageCodec.encode(erased.blob, width: erased.width, height: erased.height, erased: erased.erased)
        #expect(bytes[0] == 2)
        #expect(try ImageCodec.decode(bytes).erased == erased.erased)
        #expect(try ImageCodec.encode(hash, width: 200, height: 100)[0] == 1)
        #expect(try ImageCodec.decode(ImageCodec.encode(hash, width: 200, height: 100)).erased.isEmpty)
    }

    @Test("damaged erasing is refused")
    func damaged() throws {
        let bytes = try ImageCodec.encode(hash, width: 200, height: 100, erased: [Erasure(points: [1, 2], radius: 3)])
        #expect(throws: ElementCodecError.self) { try ImageCodec.decode(Array(bytes.dropLast(3))) }
    }
}

/// Android's `ShapeInkTest`, case for case.
@Suite("Shape ink")
struct ShapeInkTests {
    let ink: UInt32 = 0xFF1E_1E1E
    let wash: UInt32 = 0xFFA5_D8FF

    private func box(fill: UInt32 = 0, fillStyle: VectorFillStyle = .solid, stroke: VectorStrokeStyle = .solid) -> VectorElement {
        VectorElement(
            id: Ids.next(), pageId: "p", z: 3, kind: .rectangle,
            style: VectorStyle(strokeColor: ink, fillColor: fill, fillStyle: fillStyle, strokeWidth: 2, strokeStyle: stroke, roughness: 1),
            seed: 11, width: 120, height: 80
        )
    }

    @Test("a solidly filled shape leaves its fill and becomes lines of its own ink")
    func solidFill() throws {
        let result = ShapeInk.of(box(fill: wash))
        #expect(!result.lines.isEmpty)
        #expect(Set(result.lines.map(\.brush.colorArgb)) == [ink])
        #expect(Set(result.lines.map(\.brush.size)) == [2])
        let fill = try #require(result.fill)
        #expect(fill.style.fillColor == wash)
        #expect(fill.style.strokeColor >> 24 == 0)
        #expect(!ShapeInk.hasLines(fill))
    }

    @Test("hachure is ink too, so nothing is left as a shape")
    func hachure() {
        let result = ShapeInk.of(box(fill: wash, fillStyle: .hachure))
        #expect(result.fill == nil)
        #expect(result.lines.map(\.brush.colorArgb).contains(wash))
    }

    @Test("a dashed outline comes apart into its dashes")
    func dashes() {
        let dashes = ShapeInk.of(box(stroke: .dashed)).lines
        // A 120 by 80 box has 400 points of outline: a dash of 8 and a gap of 10.5 make about 22 of them.
        #expect(dashes.count >= 18)
        for dash in dashes {
            var length: Float = 0
            for i in 1..<dash.points.size { length += khypot(dash.points.x[i] - dash.points.x[i - 1], dash.points.y[i] - dash.points.y[i - 1]) }
            #expect(length <= 8.5)
        }
    }

    @Test("an arrow's head becomes ink with its line")
    func arrowHead() {
        let arrow = VectorElement(id: Ids.next(), pageId: "p", z: 4, kind: .line, style: VectorStyle(strokeColor: ink, strokeWidth: 2, roughness: 0), seed: 5, points: [0, 0, 160, 40], endHead: .arrow)
        let result = ShapeInk.of(arrow)
        #expect(result.fill == nil)
        #expect(result.lines.count >= 2)
    }

    @Test("the precise eraser cuts only where it crosses a line")
    func preciseEraser() {
        let shape = box(fill: wash)
        // In the middle of the fill: the shape is touched, but none of its lines are.
        #expect(Sketcher.touches(shape, 60, 40, 61, 40, 4))
        #expect(!Sketcher.touchesLines(shape, 60, 40, 61, 40, 4))
        // Across its left side.
        #expect(Sketcher.touchesLines(shape, -10, 40, 10, 40, 4))
    }
}

/// Android's `SnapsTest`, case for case.
@Suite("Snaps")
struct SnapsTests {
    let photo = Bounds(100, 100, 300, 250)
    let other = Bounds(320, 400, 560, 520)
    var targets: Snaps.Targets { Snaps.targets(pageWidth: 595, pageHeight: 842, others: [other]) }

    @Test("a corner dragged near the margin lands on it")
    func margin() {
        // From the top left corner, the right side is 200 away; at 2.25 it would sit at 550, near the margin at 559.
        let settled = Snaps.scale(anchorX: 100, anchorY: 100, content: photo, factor: 2.25, targets: targets, reach: 12)
        #expect(settled.guideX == 559)
        #expect(near(100 + 200 * settled.value, 559, 0.01))
    }

    @Test("a corner dragged near another thing's width takes it")
    func otherWidth() {
        // 200 wide at 1.18 is 236; the other thing is 240 wide.
        let settled = Snaps.scale(anchorX: 100, anchorY: 100, content: photo, factor: 1.18, targets: targets, reach: 6)
        #expect(settled.sameAs == other)
        #expect(near(200 * settled.value, 240, 0.01))
    }

    @Test("far from anything the resize is left alone")
    func leftAlone() {
        #expect(Snaps.scale(anchorX: 100, anchorY: 100, content: photo, factor: 1.4, targets: targets, reach: 4) == Snaps.Settled(1.4))
    }

    @Test("a dragged side lands on a line or a width")
    func sides() {
        #expect(Snaps.edge(318, targets: targets, reach: 6).value == 320)
        #expect(Snaps.width(left: 100, width: 457, targets: targets, reach: 6).value == 459)
        #expect(Snaps.width(left: 50, width: 243, targets: targets, reach: 6).sameAs == other)
    }

    @Test("letter sizes settle on the sizes on offer")
    func letters() {
        let sizes: [Float] = [12, 16, 20, 26, 34, 44]
        #expect(Snaps.letterSize(19.4, sizes: sizes, share: 0.06) == 20)
        #expect(Snaps.letterSize(23, sizes: sizes, share: 0.06) == 23)
    }
}

/// The layout cases of Android's `LayoutAndPaperTest`.
@Suite("Page layout and camera")
struct LayoutTests {
    let a4 = PageSize.a4
    var layout: PageLayout { PageLayout([a4, a4, PageSize(width: 400, height: 300)], gap: 10) }

    @Test("pages stack with gaps and centre on the axis")
    func stack() {
        #expect(layout.top(0) == 0)
        #expect(layout.top(1) == 852)
        #expect(layout.top(2) == 1704)
        #expect(layout.totalHeight == 2004)
        #expect(layout.maxWidth == 595)
        #expect(layout.left(0) == -297.5)
        #expect(layout.left(2) == -200)
        #expect(layout.bounds == Bounds(-297.5, 0, 297.5, 2004))
    }

    @Test("page lookup ignores gaps and the space beside a narrow page")
    func lookup() {
        #expect(layout.pageAt(0, 100) == 0)
        #expect(layout.pageAt(0, 846) == -1)
        #expect(layout.pageAt(0, 900) == 1)
        #expect(layout.pageAt(0, 1800) == 2)
        #expect(layout.pageAt(250, 1800) == -1)
        #expect(layout.pageAt(0, -5) == -1)
        #expect(layout.pageAt(0, 5000) == -1)
    }

    @Test("nearest page resolves a point in a gap to the closer page")
    func nearest() {
        #expect(layout.nearestPage(844) == 0)
        #expect(layout.nearestPage(850) == 1)
        #expect(layout.nearestPage(-100) == 0)
        #expect(layout.nearestPage(9000) == 2)
    }

    @Test("visible pages covers exactly what overlaps the span")
    func visible() {
        #expect(layout.visiblePages(0, 500) == 0...0)
        #expect(layout.visiblePages(800, 900) == 0...1)
        #expect(layout.visiblePages(843, 851) == nil)
        #expect(layout.visiblePages(848, 3000) == 1...2)
        #expect(layout.visiblePages(-50, 5000) == 0...2)
        #expect(layout.visiblePages(2500, 2600) == nil)
    }

    @Test("an empty layout is safe to query")
    func empty() {
        let empty = PageLayout([])
        #expect(empty.pageCount == 0)
        #expect(empty.pageAt(0, 0) == -1)
        #expect(empty.visiblePages(0, 100) == nil)
        #expect(empty.bounds.isEmpty)
    }

    @Test("camera maps between document and view both ways")
    func cameraMaps() {
        let camera = Camera(scale: 2, offsetX: 100, offsetY: -40)
        #expect(camera.toViewX(50) == 200)
        #expect(camera.toViewY(50) == 60)
        #expect(camera.toDocX(200) == 50)
        #expect(camera.toDocY(60) == 50)
        #expect(camera.panned(5, -5) == Camera(scale: 2, offsetX: 105, offsetY: -45))
    }

    @Test("zoom keeps the document point under the focus fixed")
    func zoom() {
        let camera = Camera(scale: 1.5, offsetX: 30, offsetY: -200)
        let docX = camera.toDocX(640)
        let docY = camera.toDocY(400)
        let zoomed = camera.zoomedTo(4, focusX: 640, focusY: 400)
        #expect(zoomed.scale == 4)
        #expect(near(zoomed.toViewX(docX), 640, 0.01))
        #expect(near(zoomed.toViewY(docY), 400, 0.01))
    }

    @Test("content narrower than the view is centred and pinned to the top inset")
    func narrow() {
        let clamped = Camera(scale: 1, offsetX: 999, offsetY: 999).clamped(Bounds(-100, 0, 100, 300), viewWidth: 1000, viewHeight: 800, insetTop: 60)
        #expect(clamped.offsetX == 500)
        #expect(clamped.offsetY == 60)
    }

    @Test("content larger than the view stops at its edges")
    func large() {
        let content = Bounds(-300, 0, 300, 2000)
        // Scale 2: content is 1200 by 4000 on a 1000 by 800 view.
        let topLeft = Camera(scale: 2, offsetX: 5000, offsetY: 5000).clamped(content, viewWidth: 1000, viewHeight: 800, insetTop: 60, insetBottom: 20, insetSide: 10)
        let bottomRight = Camera(scale: 2, offsetX: -9000, offsetY: -9000).clamped(content, viewWidth: 1000, viewHeight: 800, insetTop: 60, insetBottom: 20, insetSide: 10)
        #expect(topLeft.toViewX(-300) == 10)
        #expect(topLeft.toViewY(0) == 60)
        #expect(bottomRight.toViewX(300) == 990)
        #expect(bottomRight.toViewY(2000) == 780)
    }

    @Test("fit width scale fills the space between the side insets")
    func fitWidth() {
        #expect(Camera.fitWidthScale(595, viewWidth: 1210, insetSide: 10) == 2)
        #expect(Camera.fitWidthScale(0, viewWidth: 1000) == 1)
    }

    @Test("across, pages stand side by side from the left, each centred on the tallest")
    func across() {
        let layout = PageLayout([a4, a4.rotated(), a4], gap: 10, horizontal: true)
        #expect(layout.left(0) == 0)
        #expect(layout.left(1) == a4.width + 10)
        #expect(layout.left(2) == a4.width + 10 + a4.height + 10)
        #expect(layout.totalWidth == a4.width * 2 + a4.height + 20)
        #expect(layout.totalHeight == a4.height)
        // The page on its side is shorter: it stands in the middle of the row's height.
        #expect(layout.top(0) == 0)
        #expect(layout.top(1) == (a4.height - a4.width) / 2)
        // A point is found by where it is across, and a gap between pages holds no page.
        #expect(layout.pageAt(a4.width + 20, a4.height / 2) == 1)
        #expect(layout.pageAt(a4.width + 5, a4.height / 2) == -1)
        #expect(layout.nearestPageAt(a4.width + 6, 0) == 1)
        #expect(layout.visiblePages(a4.width - 5, a4.width + 40) == 0...1)
        #expect(layout.bounds.right == layout.totalWidth)
    }

    @Test("a swipe across turns the page when pulled far enough or flicked, and never past either end")
    func swipe() {
        func turn(_ page: Int, over: Float, velocity: Float = 0) -> Int {
            PageTurn.afterSwipe(page: page, pageCount: 3, over: over, far: 200, slop: 10, velocity: velocity, flick: 1000)
        }
        // Pulled far enough, either way.
        #expect(turn(1, over: -250) == 2)
        #expect(turn(1, over: 250) == 0)
        // Not far enough, and slowly: it stays.
        #expect(turn(1, over: -120, velocity: -300) == 1)
        // Not far, but flicked the same way: it turns.
        #expect(turn(1, over: -40, velocity: -1500) == 2)
        // Flicked back against the pull: it stays.
        #expect(turn(1, over: -40, velocity: 1500) == 1)
        // A shaky finger turns nothing, however fast.
        #expect(turn(1, over: -5, velocity: -3000) == 1)
        // There is nothing before the first page or after the last.
        #expect(turn(0, over: 400) == 0)
        #expect(turn(2, over: -400) == 2)
    }
}

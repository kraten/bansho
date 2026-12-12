import Foundation
import Testing
@testable import BanshoModel

/// The shapes Android's Sketcher drew for `KotlinGolden/sketcher.json` (see
/// `SketcherDump.kt.txt`), made again here.
enum SketcherCases {
    static let ink: UInt32 = 0xFF1E_1E1E

    static func box(_ name: String, _ kind: VectorKind, _ style: VectorStyle, _ seed: Int32, _ w: Float, _ h: Float) -> (String, VectorElement) {
        (name, VectorElement(id: name, pageId: "p", z: 0, kind: kind, style: style, seed: seed, width: w, height: h))
    }

    static func line(_ name: String, _ style: VectorStyle, _ seed: Int32, _ points: [Float], _ type: LineType, _ start: LineHead, _ end: LineHead) -> (String, VectorElement) {
        (name, VectorElement(id: name, pageId: "p", z: 0, kind: .line, style: style, seed: seed, points: points, lineType: type, startHead: start, endHead: end))
    }

    static func style(_ fill: UInt32, _ fillStyle: VectorFillStyle, _ width: Float, _ stroke: VectorStrokeStyle, _ roughness: Int, _ round: Bool, _ opacity: Int) -> VectorStyle {
        VectorStyle(strokeColor: ink, fillColor: fill, fillStyle: fillStyle, strokeWidth: width, strokeStyle: stroke, roughness: roughness, roundEdges: round, opacity: opacity)
    }

    static let all: [(String, VectorElement)] = [
        box("testDiamond", .diamond, style(0xFFA5_D8FF, .crossHatch, 4, .dashed, 2, true, 60), 123_456, 120, 80),
        box("roughRect", .rectangle, style(0xFFFF_EC99, .solid, 2, .solid, 1, false, 100), 1, 100, 60),
        box("roughRoundRect", .rectangle, style(0, .solid, 2, .solid, 1, true, 100), 77, 100, 60),
        box("hachureEllipse", .ellipse, style(0x80B2_F2BB, .hachure, 2.5, .solid, 2, false, 100), 42, 150.5, 90.25),
        box("tinyDottedEllipse", .ellipse, style(0, .solid, 1, .dotted, 1, false, 100), -7, 12, 8),
        box("roundTriangle", .triangle, style(0xFFFF_C9C9, .crossHatch, 1.3, .solid, 1, true, 100), 2024, 200, 140),
        box("bigRect", .rectangle, style(0xFFD0_BFFF, .hachure, 3, .solid, 2, false, 100), .max, 1000, 600),
        box("minSeedDiamond", .diamond, style(0, .solid, 2, .solid, 2, false, 100), .min, 40, 30),
        box("zeroSeedRect", .rectangle, style(0, .solid, 2, .solid, 1, false, 100), 0, 18, 16),
        box("smallRect", .rectangle, style(0, .solid, 2, .solid, 2, false, 100), 5, 9, 6),
        box("ruledRoundRect", .rectangle, style(0xFFFF_FFFF, .solid, 2, .solid, 0, true, 100), 1, 300, 200),
        box("ruledEllipse", .ellipse, style(0, .solid, 2, .solid, 0, false, 100), 1, 80, 50),
        box("ruledRect", .rectangle, VectorStyle(strokeColor: 0xFF00_0000, roughness: 0), 1, 30, 20),
        line("curvedArrow", VectorStyle(strokeColor: ink, strokeWidth: 2, roughness: 2), 99, [0, 0, 50, -30, 120, 20, 160, -10], .curved, .triangle, .arrow),
        line("elbowDown", VectorStyle(strokeColor: ink, strokeWidth: 3, roughness: 1), 5, [0, 0, 30, 80], .elbow, .bar, .dot),
        line("elbowAcrossBent", VectorStyle(strokeColor: ink, strokeWidth: 1, strokeStyle: .dashed, roughness: 1), 11, [0, 0, 20, 999, 100, 60], .elbow, .none, .triangle),
        line("straightArrow80", VectorStyle(strokeColor: ink, strokeWidth: 2, roughness: 0), 7, [0, 0, 80, 0], .straight, .dot, .arrow),
        line("roughPolyline", VectorStyle(strokeColor: ink, strokeWidth: 0.7, roughness: 2), -123_456_789, [10.1, 20.2, 300.3, 40.4, 310.5, 700.7, 5, 6], .straight, .arrow, .bar),
        line("shortCurve", VectorStyle(strokeColor: ink, strokeWidth: 2, roughness: 1), 3, [0, 0, 10, 5, 20, 0], .curved, .none, .arrow),
    ]
}

/// The Sketcher against Android's own numbers, and Android's `VectorTest` sketcher cases.
@Suite("Sketcher")
struct SketcherTests {
    struct GoldenPath: Decodable {
        let verbs: [UInt8]
        let coords: [Double?]
    }

    struct GoldenCase: Decodable {
        let fill: GoldenPath?
        let hatches: GoldenPath?
        let hatchWidth: Double
        let outline: GoldenPath?
        let heads: GoldenPath?
        let solidHeads: GoldenPath?
        let route: [[Double]]?
        let hitOutline: [[[Double]]]
        let flatOutline: [[Double]]
    }

    struct Golden: Decodable {
        let random: [String: [Double]]
        let cases: [String: GoldenCase]
    }

    let golden: Golden = try! JSONDecoder().decode(Golden.self, from: KotlinGolden.data("sketcher.json"))

    private func points(_ list: [FloatPoint]) -> [[Double]] { list.map { [Double($0.x), Double($0.y)] } }

    private func same(_ mine: SketchPath?, _ theirs: GoldenPath?, _ label: String) {
        guard let mine, let theirs else {
            #expect(mine == nil && theirs == nil, "\(label)")
            return
        }
        #expect(mine.verbs == theirs.verbs, "\(label) verbs")
        #expect(mine.coords.count == theirs.coords.count, "\(label) count")
        let differing = zip(mine.coords, theirs.coords).filter { Double($0) != $1 }.count
        #expect(differing == 0, "\(label): \(differing) coordinates differ")
    }

    @Test("the hand's random numbers are Android's")
    func randomNumbers() {
        #expect(golden.random.count == 6)
        for (seed, values) in golden.random {
            #expect(Sketcher.randomNumbers(seed: Int32(seed)!, count: values.count).map(Double.init) == values, "\(seed)")
        }
        // The web client's vectors: 123456 * 48271 wraps in 32 bits; a seed of 0 starts as 1.
        #expect(Sketcher.randomNumbers(seed: 123_456, count: 4).map(Double.init) == [0.775036096572876, 0.7659790515899658, 0.5762379169464111, 0.5790503025054932])
        #expect(Sketcher.randomNumbers(seed: 0, count: 2).map(Double.init) == [48271 / 2_147_483_648.0, 0.08503244817256927])
        #expect(Sketcher.randomNumbers(seed: .max, count: 2).map(Double.init) == [2_147_435_392 / 2_147_483_648.0, 0.9149675369262695])
    }

    @Test("every shape is drawn exactly as Android draws it")
    func androidShapes() {
        #expect(golden.cases.count == SketcherCases.all.count)
        for (name, element) in SketcherCases.all {
            guard let g = golden.cases[name] else {
                Issue.record("no golden for \(name)")
                continue
            }
            let s = Sketcher.sketch(element)
            same(s.fill, g.fill, "\(name) fill")
            same(s.hatches, g.hatches, "\(name) hatches")
            same(s.outline, g.outline, "\(name) outline")
            same(s.heads, g.heads, "\(name) heads")
            same(s.solidHeads, g.solidHeads, "\(name) solidHeads")
            #expect(Double(s.hatchWidth) == g.hatchWidth, "\(name) hatchWidth")
            if element.kind == .line { #expect(points(Sketcher.route(element)) == g.route, "\(name) route") }
            #expect(Sketcher.hitOutline(element).map(points) == g.hitOutline, "\(name) hitOutline")
            #expect(points(Sketcher.flatten(s.outline)) == g.flatOutline, "\(name) flatOutline")
        }
    }

    /// The web client's table of what Android's Sketcher draws: commands,
    /// coordinates, the first point and the sum of every coordinate in double.
    @Test("the web client's Android table holds")
    func webTable() {
        let ink = SketcherCases.ink
        func box(_ kind: VectorKind, _ w: Float, _ h: Float, _ seed: Int32, _ style: VectorStyle) -> VectorElement {
            VectorElement(id: "x", pageId: "p", z: 0, kind: kind, style: style, seed: seed, width: w, height: h)
        }
        func rough(_ fill: UInt32, _ fillStyle: VectorFillStyle, _ width: Float, _ stroke: VectorStrokeStyle, _ roughness: Int, _ round: Bool, opacity: Int = 100) -> VectorStyle {
            VectorStyle(strokeColor: ink, fillColor: fill, fillStyle: fillStyle, strokeWidth: width, strokeStyle: stroke, roughness: roughness, roundEdges: round, opacity: opacity)
        }
        func line(_ points: [Float], _ seed: Int32, _ type: LineType, _ start: LineHead, _ end: LineHead, _ width: Float, _ roughness: Int) -> VectorElement {
            VectorElement(id: "x", pageId: "p", z: 0, kind: .line, style: VectorStyle(strokeColor: ink, strokeWidth: width, roughness: roughness), seed: seed, points: points, lineType: type, startHead: start, endHead: end)
        }
        let shapes: [String: VectorElement] = [
            "diamond": box(.diamond, 120, 80, 123_456, rough(0xFFA5_D8FF, .crossHatch, 4, .dashed, 2, true, opacity: 60)),
            "roughRect": box(.rectangle, 100, 60, 1, rough(0xFFFF_EC99, .solid, 2, .solid, 1, false)),
            "hachureEllipse": box(.ellipse, 150.5, 90.25, 42, rough(0x80B2_F2BB, .hachure, 2.5, .solid, 2, false)),
            "tinyDottedEllipse": box(.ellipse, 12, 8, -7, rough(0, .solid, 1, .dotted, 1, false)),
            "roundTriangle": box(.triangle, 200, 140, 2024, rough(0xFFFF_C9C9, .crossHatch, 1.3, .solid, 1, true)),
            "bigRect": box(.rectangle, 1000, 600, 2_147_483_647, rough(0xFFD0_BFFF, .hachure, 3, .solid, 2, false)),
            "minSeedDiamond": box(.diamond, 40, 30, -2_147_483_648, rough(0, .solid, 2, .solid, 2, false)),
            "zeroSeedRect": box(.rectangle, 18, 16, 0, rough(0, .solid, 2, .solid, 1, false)),
            "smallRect": box(.rectangle, 9, 6, 5, rough(0, .solid, 2, .solid, 2, false)),
            "ruledRoundRect": box(.rectangle, 300, 200, 1, rough(0xFFFF_FFFF, .solid, 2, .solid, 0, true)),
            "ruledEllipse": box(.ellipse, 80, 50, 1, rough(0, .solid, 2, .solid, 0, false)),
            "curvedArrow": line([0, 0, 50, -30, 120, 20, 160, -10], 99, .curved, .triangle, .arrow, 2, 2),
            "elbowDown": line([0, 0, 30, 80], 5, .elbow, .bar, .dot, 3, 1),
            "straightArrow": line([0, 0, 80, 0], 7, .straight, .dot, .arrow, 2, 0),
            "roughPolyline": line([10.1, 20.2, 300.3, 40.4, 310.5, 700.7, 5, 6], -123_456_789, .straight, .arrow, .bar, 0.7, 2),
        ]
        let android: [(String, String, Int, Int, [Double], Double)] = [
            ("diamond", "outline", 9, 50, [69.42064666748047, 6.6109185218811035], 2472.284187078476),
            ("diamond", "hatches", 20, 80, [91.75001525878906, 20.227481842041016], 3943.9480204582214),
            ("roughRect", "outline", 16, 64, [0.8572635650634766, 0.9638848304748535], 2480.9240761995316),
            ("roughRect", "fill", 5, 8, [0, 0], 320),
            ("hachureEllipse", "outline", 30, 172, [27.135421752929688, 13.233257293701172], 10152.565410137177),
            ("hachureEllipse", "hatches", 26, 104, [119.49807739257812, 13.806234359741211], 6038.320417881012),
            ("tinyDottedEllipse", "outline", 11, 62, [6.939372539520264, 0.09554839134216309], 309.35132978111506),
            ("roundTriangle", "outline", 14, 76, [109.26265716552734, 13.451687812805176], 7219.58460521698),
            ("roundTriangle", "hatches", 122, 488, [98.87271118164062, 8.022727966308594], 47849.402468681335),
            ("bigRect", "hatches", 192, 768, [993.7774658203125, -1.3732435703277588], 299707.6449753791),
            ("minSeedDiamond", "outline", 16, 64, [16, -4], 928.0000057220459),
            ("zeroSeedRect", "outline", 16, 64, [0.7715373039245605, 0.8674962520599365], 528.8703165054321),
            ("smallRect", "outline", 16, 64, [0.08589522540569305, 0.24582712352275848], 243.45217302197125),
            ("ruledRoundRect", "outline", 10, 34, [32, 0], 4032.0000076293945),
            ("ruledEllipse", "outline", 6, 26, [80, 25], 885.0000076293945),
            ("curvedArrow", "outline", 8, 40, [0.1763627529144287, 1.2167136669158936], 1589.6349084377289),
            ("curvedArrow", "heads", 20, 80, [145.2375946044922, -5.413868427276611], 2440.9481703042984),
            ("curvedArrow", "solidHeads", 4, 6, [0, 0], 4.142886638641357),
            ("elbowDown", "outline", 12, 48, [0.2863173484802246, 0.8194236755371094], 1287.2305699586868),
            ("elbowDown", "heads", 4, 16, [10.295265197753906, -1.060328722000122], 16.49247717857361),
            ("straightArrow", "solidHeads", 25, 48, [-2.0981465809200017e-7, -4.799999713897705], -7.200493428172194e-7),
            ("roughPolyline", "outline", 12, 48, [9.228511810302734, 21.893939971923828], 10722.386092662811),
            ("roughPolyline", "heads", 12, 48, [8.609223365783691, 3.909207582473755], 671.9601013660431),
        ]
        for (name, part, verbs, count, first, sum) in android {
            let s = Sketcher.sketch(shapes[name]!)
            let path: SketchPath? = switch part {
            case "outline": s.outline
            case "hatches": s.hatches
            case "fill": s.fill
            case "heads": s.heads
            default: s.solidHeads
            }
            guard let path else {
                Issue.record("\(name) has no \(part)")
                continue
            }
            #expect(path.verbCount == verbs, "\(name) \(part)")
            #expect(path.coordCount == count, "\(name) \(part)")
            #expect(path.coords.prefix(2).map(Double.init) == first, "\(name) \(part)")
            #expect(path.coords.reduce(0.0) { $0 + Double($1) } == sum, "\(name) \(part)")
        }
        // A ruled rectangle's corners: a quarter of its short side, at most 32 points.
        #expect(Sketcher.sketch(shapes["ruledRoundRect"]!).outline.coords.prefix(10).map(Double.init) == [32, 0, 268, 0, 289.3333435058594, 0, 300, 10.666666030883789, 300, 32])
    }

    @Test("a dashed or dotted outline is drawn in one pass, a solid one in two")
    func passes() {
        func moves(_ style: VectorStrokeStyle) -> Int {
            let shape = VectorElement(id: "x", pageId: "p", z: 0, kind: .rectangle, style: VectorStyle(strokeColor: SketcherCases.ink, strokeStyle: style, roughness: 1), seed: 3, width: 100, height: 60)
            return Sketcher.sketch(shape).outline.verbs.filter { $0 == SketchPath.move }.count
        }
        #expect(moves(.solid) == 8)
        #expect(moves(.dashed) == 4)
        #expect(moves(.dotted) == 4)
    }

    @Test("the sketch is the same every time")
    func sameEveryTime() {
        let box = VectorSamples.box
        let a = Sketcher.sketch(box).outline
        #expect(Sketcher.sketch(box).outline.coords == a.coords)
        // Another seed, another hand.
        var other = box
        other.seed = 99
        #expect(Sketcher.sketch(other).outline.coords != a.coords)
    }

    @Test("a ruled rectangle is exact")
    func ruledRectangle() {
        let ruled = VectorElement(id: Ids.next(), pageId: VectorSamples.page, z: 0, kind: .rectangle, style: VectorStyle(strokeColor: 0xFF00_0000, roughness: 0), seed: 1, width: 30, height: 20)
        #expect(Sketcher.flatten(Sketcher.sketch(ruled).outline) == [FloatPoint(0, 0), FloatPoint(30, 0), FloatPoint(30, 20), FloatPoint(0, 20)])
    }

    @Test("an arrowhead is the same size however long the arrow")
    func arrowheadSize() throws {
        func headSpan(_ element: VectorElement) throws -> Float {
            let head = Sketcher.flatten(try #require(Sketcher.sketch(element).heads))
            return head.map(\.x).max()! - head.map(\.x).min()!
        }
        let short = try headSpan(VectorSamples.arrow(80))
        let long = try headSpan(VectorSamples.arrow(800))
        #expect(abs(short - long) <= 0.01)
        #expect(abs(short - VectorElement.headLength(2) * Float(cos(25.0 * Double.pi / 180))) <= 1)
    }

    @Test("an elbow goes across then down then across")
    func elbow() {
        let elbow = VectorSamples.arrow(0, .elbow, [0, 0, 100, 60])
        #expect(Sketcher.route(elbow) == [FloatPoint(0, 0), FloatPoint(50, 0), FloatPoint(50, 60), FloatPoint(100, 60)])
        // Its middle point says where it turns.
        var moved = elbow
        moved.points = [0, 0, 20, 999, 100, 60]
        #expect(Sketcher.route(moved) == [FloatPoint(0, 0), FloatPoint(20, 0), FloatPoint(20, 60), FloatPoint(100, 60)])
        // Further down than across, it goes down first; as far down as across, across.
        let down = VectorSamples.arrow(0, .elbow, [0, 0, 30, 80])
        #expect(Sketcher.route(down) == [FloatPoint(0, 0), FloatPoint(0, 40), FloatPoint(30, 40), FloatPoint(30, 80)])
        #expect(Sketcher.route(VectorSamples.arrow(0, .elbow, [0, 0, -40, 40]))[1] == FloatPoint(-20, 0))
    }

    @Test("the eraser finds the outline and a filled inside")
    func eraserFindsShapes() {
        let ruled = VectorElement(
            id: Ids.next(), pageId: VectorSamples.page, z: 0, kind: .rectangle, style: VectorStyle(strokeColor: 0xFF00_0000, roughness: 0), seed: 1,
            width: 100, height: 60, transform: .translation(200, 100)
        )
        #expect(Sketcher.touches(ruled, 190, 130, 205, 130, 2))
        // Hollow, its middle is paper: the eraser passes.
        #expect(!Sketcher.touches(ruled, 240, 125, 260, 135, 2))
        var filled = ruled
        filled.style.fillColor = 0xFFFF_EC99
        #expect(Sketcher.touches(filled, 240, 125, 260, 135, 2))
        // A tap within the slop and half the outline's width.
        var hollow = ruled
        hollow.transform = .identity
        #expect(Sketcher.distanceTo(hollow, 50, -5) == 5)
        #expect(Sketcher.hit(hollow, 50, -1.9, 1))
        #expect(!Sketcher.hit(hollow, 50, -2.1, 1))
        #expect(!Sketcher.hit(hollow, 50, 30, 1))
    }

    @Test("pulling a straight arrow by its middle bends it into a curve")
    func bend() throws {
        let straight = VectorSamples.arrow(100)
        let bent = LineEdits.moveHandle(straight, handle: LineEdits.middle, 50, -40)
        #expect(bent.lineType == .curved)
        #expect(bent.points == [0, 0, 50, -40, 100, 0])
        // The curve runs through the point it was pulled to, and turns smoothly there: no corner.
        let path = try #require(Sketcher.hitOutline(bent).first)
        let i = path.indices.min { path[$0].y < path[$1].y }!
        let top = path[i]
        #expect(abs(top.y - -40) <= 0.5)
        let before = atan2(top.y - path[i - 1].y, top.x - path[i - 1].x)
        let after = atan2(path[i + 1].y - top.y, path[i + 1].x - top.x)
        // Between neighbouring samples a curve turns a little; the corner this used to make turned 77 degrees.
        #expect(abs(after - before) < 0.5)
        // Pulled again, the same middle point moves; the line stays curved.
        let again = LineEdits.moveHandle(bent, handle: LineEdits.middle, 60, 30)
        #expect(again.points == [0, 0, 60, 30, 100, 0])
        #expect(again.lineType == .curved)
    }

    @Test("an elbow keeps its right angles and the ends go where put")
    func elbowHandles() {
        let elbow = VectorSamples.arrow(0, .elbow, [0, 0, 100, 60])
        let moved = LineEdits.moveHandle(elbow, handle: LineEdits.middle, 30, 30)
        #expect(moved.lineType == .elbow)
        #expect(Sketcher.route(moved) == [FloatPoint(0, 0), FloatPoint(30, 0), FloatPoint(30, 60), FloatPoint(100, 60)])
        let stretched = LineEdits.moveHandle(moved, handle: LineEdits.end, 200, 90)
        #expect(Array(stretched.points.suffix(2)) == [200, 90])
        let started = LineEdits.moveHandle(moved, handle: LineEdits.start, -5, 7)
        #expect(Array(started.points.prefix(2)) == [-5, 7])
    }
}

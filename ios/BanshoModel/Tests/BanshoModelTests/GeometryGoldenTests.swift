import Foundation
import Testing
@testable import BanshoModel

/// The geometry against `KotlinGolden/geometry.json`, which Android's model
/// wrote (see `Golden2.kt.txt`): the same inputs here must give the same
/// numbers to the last bit.
@Suite("Geometry, number for number with Android")
struct GeometryGoldenTests {
    struct Digest: Decodable, Equatable {
        let n: Int
        let sx: Double
        let sy: Double
        let st: Int64
        let sp: Double?
        let so: Double?
        let stilt: Double?
        let first: [Double]
        let last: [Double]
        let tool: Int

        init(n: Int, sx: Double, sy: Double, st: Int64, sp: Double?, so: Double?, stilt: Double?, first: [Double], last: [Double], tool: Int) {
            self.n = n
            self.sx = sx
            self.sy = sy
            self.st = st
            self.sp = sp
            self.so = so
            self.stilt = stilt
            self.first = first
            self.last = last
            self.tool = tool
        }

        init(_ p: StrokePoints) {
            func sum(_ values: [Float]?) -> Double? { values.map { $0.reduce(0.0) { $0 + Double($1) } } }
            self.init(
                n: p.size,
                sx: sum(p.x)!,
                sy: sum(p.y)!,
                st: p.t.reduce(0) { $0 + Int64($1) },
                sp: sum(p.pressure),
                so: sum(p.orientation),
                stilt: sum(p.tilt),
                first: p.size > 0 ? [Double(p.x[0]), Double(p.y[0])] : [],
                last: p.size > 0 ? [Double(p.x[p.size - 1]), Double(p.y[p.size - 1]), Double(p.t[p.size - 1])] : [],
                tool: p.tool.id
            )
        }
    }

    struct Sweep: Decodable {
        let touches: Bool
        let cut: [Digest]?
    }

    struct EraserCase: Decodable {
        let stroke: Digest
        let sweeps: [Sweep]
    }

    struct ShapeCase: Decodable {
        let kind: Int
        let from: [Double]
        let points: Digest
    }

    struct InkLine: Decodable {
        let color: UInt32
        let size: Double
        let points: Digest
    }

    struct InkCase: Decodable {
        let hasLines: Bool
        let fill: Bool
        let fillStroke: UInt32
        let lines: [InkLine]
    }

    struct RulingCase: Decodable {
        let t: String
        let w: Double
        let h: Double
        let lines: [Double]
        let accents: [Double]
        let dots: [Double]
    }

    struct PictureCase: Decodable {
        let r: Double
        let p: [Double]
    }

    enum Hit: Decodable {
        case values(Bool, Bool, Double, Bool)

        init(from decoder: any Decoder) throws {
            var c = try decoder.unkeyedContainer()
            self = .values(try c.decode(Bool.self), try c.decode(Bool.self), try c.decode(Double.self), try c.decode(Bool.self))
        }
    }

    struct Golden: Decodable {
        let eraser: [EraserCase]
        let shapes: [ShapeCase]
        let shapeInk: [String: InkCase]
        let lasso: [Double]
        let ruling: [RulingCase]
        let picture: [PictureCase]
        let affine: [Double]
        let inverse: [Double]
        let bounds: [Double]
        let hits: [Hit]
    }

    let golden: Golden = try! JSONDecoder().decode(Golden.self, from: KotlinGolden.data("geometry.json"))
    let ink: UInt32 = 0xFF1E_1E1E

    @Test("the eraser cuts and touches as Android's does, sweep for sweep")
    func eraser() {
        var random = JavaRandom(7)
        #expect(golden.eraser.count == 12)
        for strokeIndex in 0..<12 {
            var x: Float = 300
            var y: Float = 400
            var heading = random.nextFloat() * 6
            var builder = StrokePoints.Builder(hasPressure: true, hasTilt: false, hasOrientation: true, tool: .stylus)
            for i in 0..<1500 {
                heading += (random.nextFloat() - 0.5) * 0.7
                x = (x + kcos(heading) * 1.6).kCoerceIn(10, 590)
                y = (y + ksin(heading) * 1.6).kCoerceIn(10, 830)
                builder.add(x, y, Int32(i * 4 + i % 3), pressure: Float(i % 50) / 50, orientation: Float(i % 70) / 10)
            }
            let transform = strokeIndex % 3 == 0
                ? Affine.identity
                : Affine.rotation(0.1 * Float(strokeIndex), pivotX: 300, pivotY: 400).then(.scale(1.1, 0.9))
            let stroke = StrokeElement(id: "s\(strokeIndex)", pageId: "p", z: 0, brush: BrushSpec(kind: .pen, colorArgb: 0, size: 1.4 + Float(strokeIndex)), points: builder.build(), transform: transform)
            let expected = golden.eraser[strokeIndex]
            #expect(Digest(stroke.points) == expected.stroke, "stroke \(strokeIndex)")
            for (step, want) in expected.sweeps.enumerated() {
                let x0 = random.nextFloat() * 600
                let y0 = random.nextFloat() * 840
                let sweep = Eraser.Sweep(x0, y0, x0 + random.nextFloat() * 20 - 10, y0 + random.nextFloat() * 20 - 10, 4 + random.nextFloat() * 12)
                #expect(Eraser.touches(stroke, sweep) == want.touches, "stroke \(strokeIndex) sweep \(step)")
                #expect(Eraser.cut(stroke, sweep)?.map(Digest.init) == want.cut, "stroke \(strokeIndex) sweep \(step)")
            }
        }
    }

    @Test("shapes are laid out as Android lays them")
    func shapes() {
        var i = 0
        for kind in ShapeKind.allCases {
            for from: [Float] in [[10, 20, 110.5, 20], [90, 70, 10, 30], [0, 0, 200, 100], [3.3, -7.7, 5.1, 61.9], [0, 0, 0.5, 0.2]] {
                let want = golden.shapes[i]
                i += 1
                #expect(want.kind == kind.id)
                #expect(from.map(Double.init) == want.from)
                #expect(Digest(Shapes.build(kind, from[0], from[1], from[2], from[3])) == want.points, "\(kind) \(from)")
            }
        }
        #expect(i == golden.shapes.count)
    }

    @Test("shapes become the same ink as on Android")
    func shapeInk() {
        let cases: [String: VectorElement] = [
            "solidFill": VectorElement(id: "a", pageId: "p", z: 0, kind: .rectangle, style: VectorStyle(strokeColor: ink, fillColor: 0xFFA5_D8FF, fillStyle: .solid, strokeWidth: 2, strokeStyle: .solid, roughness: 1, roundEdges: false, opacity: 100), seed: 11, width: 120, height: 80),
            "hachure": VectorElement(id: "b", pageId: "p", z: 0, kind: .ellipse, style: VectorStyle(strokeColor: ink, fillColor: 0xFFA5_D8FF, fillStyle: .hachure, strokeWidth: 2.5, strokeStyle: .dotted, roughness: 2, roundEdges: false, opacity: 70), seed: 12, width: 140, height: 90),
            "dashed": VectorElement(id: "c", pageId: "p", z: 0, kind: .diamond, style: VectorStyle(strokeColor: ink, fillColor: 0, fillStyle: .solid, strokeWidth: 1, strokeStyle: .dashed, roughness: 1, roundEdges: true, opacity: 35), seed: 13, width: 100, height: 60),
            "arrow": VectorElement(id: "d", pageId: "p", z: 0, kind: .line, style: VectorStyle(strokeColor: ink, strokeWidth: 2, roughness: 0), seed: 5, points: [0, 0, 160, 40], endHead: .arrow),
            "curve": VectorElement(id: "e", pageId: "p", z: 0, kind: .line, style: VectorStyle(strokeColor: ink, strokeWidth: 3, strokeStyle: .dotted, roughness: 1), seed: 6, points: [0, 0, 50, -30, 120, 20], lineType: .curved, startHead: .triangle, endHead: .dot),
            "crossTriangle": VectorElement(id: "f", pageId: "p", z: 0, kind: .triangle, style: VectorStyle(strokeColor: 0, fillColor: 0xFFFF_C9C9, fillStyle: .crossHatch, strokeWidth: 1.3, strokeStyle: .solid, roughness: 1, roundEdges: true, opacity: 100), seed: 2024, width: 200, height: 140),
        ]
        #expect(cases.count == golden.shapeInk.count)
        for (name, element) in cases {
            guard let want = golden.shapeInk[name] else {
                Issue.record("no golden for \(name)")
                continue
            }
            let result = ShapeInk.of(element)
            #expect(ShapeInk.hasLines(element) == want.hasLines, "\(name)")
            #expect((result.fill != nil) == want.fill, "\(name)")
            #expect((result.fill?.style.strokeColor ?? 0) == want.fillStroke, "\(name)")
            #expect(result.lines.count == want.lines.count, "\(name)")
            for (line, wanted) in zip(result.lines, want.lines) {
                #expect(line.brush.colorArgb == wanted.color, "\(name)")
                #expect(Double(line.brush.size) == wanted.size, "\(name)")
                #expect(Digest(line.points) == wanted.points, "\(name)")
            }
        }
    }

    @Test("the lasso covers what Android's covers")
    func lasso() {
        let lasso = Lasso(xs: [0, 40, 40, 60, 60, 100, 100, 0], ys: [0, 0, 60, 60, 0, 0, 100, 100])
        let drags: [[Float]] = [[10, 10, 90, 90], [-20, 30, 120, 30], [50, 0, 50, 100], [5, 95, 95, 95.5]]
        let mine = drags.map { d in
            Double(lasso.coverage(StrokeElement(
                id: "l", pageId: "p", z: 0, brush: BrushSpec(kind: .ballpoint, colorArgb: 0, size: 1),
                points: Shapes.build(.ellipse, d[0], d[1], d[2], d[3]), transform: .rotation(0.2, pivotX: 50, pivotY: 50)
            )))
        }
        #expect(mine == golden.lasso)
    }

    @Test("every paper is ruled as on Android")
    func ruling() {
        var i = 0
        for template in PaperTemplate.allCases {
            for size in [PageSize.a4, PageSize.a4.rotated(), .letter, PageSize(width: 400, height: 300), PageSize(width: 36, height: 36)] {
                let want = golden.ruling[i]
                i += 1
                let ruling = Ruling.of(template, size)
                #expect(want.t == template.id && want.w == Double(size.width) && want.h == Double(size.height))
                #expect(ruling.lines.map(Double.init) == want.lines, "\(template) \(size)")
                #expect(ruling.accentLines.map(Double.init) == want.accents, "\(template) \(size)")
                #expect([ruling.dotSpacing, ruling.dotOriginX, ruling.dotOriginY].map(Double.init) == want.dots, "\(template) \(size)")
            }
        }
        #expect(i == golden.ruling.count)
    }

    @Test("a turned picture is erased as on Android")
    func picture() throws {
        let picture = ImageElement(
            id: "i", pageId: "p", z: 2, blob: String(repeating: "a", count: 64), width: 200, height: 100,
            transform: Affine.rotation(0.4, pivotX: 10, pivotY: 10).then(.translation(50, 40))
        )
        let rub = try #require(PictureEraser.erase(picture, [
            Eraser.Sweep(60, 60, 90, 60, 5), Eraser.Sweep(90, 60, 120, 70, 5), Eraser.Sweep(500, 500, 510, 500, 5), Eraser.Sweep(70, 90, 70, 90, 7),
        ]))
        #expect(rub.erased.map { Double($0.radius) } == golden.picture.map(\.r))
        #expect(rub.erased.map { $0.points.map(Double.init) } == golden.picture.map(\.p))
    }

    @Test("transforms and boxes come out as on Android")
    func affine() throws {
        let a = Affine.rotation(Float(Double.pi / 5), pivotX: 30, pivotY: 40).then(.scale(1.7, 0.6, pivotX: 5, pivotY: 5)).then(.translation(-12, 8))
        #expect(a.values.map(Double.init) == golden.affine)
        #expect(try #require(a.inverse()).values.map(Double.init) == golden.inverse)
        let b = Bounds(-3, 2, 10.5, 7).transformed(a)
        #expect([b.left, b.top, b.right, b.bottom].map(Double.init) == golden.bounds)
    }

    @Test("a turned ellipse is hit, touched and measured as on Android")
    func hits() {
        let ellipse = VectorElement(
            id: "h", pageId: "p", z: 0, kind: .ellipse, style: VectorStyle(strokeColor: ink, fillColor: 0xFF00_0000, roughness: 1), seed: 4,
            width: 100, height: 60, transform: Affine.rotation(0.3).then(.translation(20, 30))
        )
        #expect(golden.hits.count == 40)
        for (i, hit) in golden.hits.enumerated() {
            guard case let .values(isHit, touches, distance, inside) = hit else { continue }
            let px = Float(i * 37 % 140)
            let py = Float(i * 53 % 110)
            #expect(Sketcher.hit(ellipse, px, py, 2) == isHit, "\(i)")
            #expect(Sketcher.touchesLines(ellipse, px, py, px + 9, py - 4, 3) == touches, "\(i)")
            #expect(Double(Sketcher.distanceTo(ellipse, px - 20, py - 30)) == distance, "\(i)")
            #expect(Sketcher.insideFilled(ellipse, px - 20, py - 30) == inside, "\(i)")
        }
    }
}

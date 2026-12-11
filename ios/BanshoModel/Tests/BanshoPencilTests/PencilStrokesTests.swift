import BanshoModel
import CoreGraphics
import Foundation
import PencilKit
import Testing
@testable import BanshoPencil

@Suite("PencilKit strokes")
struct PencilStrokesTests {
    private func pencilStroke(
        _ type: PKInk.InkType = .pen,
        color: PlatformColor = PencilStrokes.color(0xFF00_0000),
        times: [TimeInterval] = [0, 0.008, 0.016],
        transform: CGAffineTransform = .identity
    ) -> PKStroke {
        let points = times.enumerated().map { i, time in
            PKStrokePoint(
                location: CGPoint(x: 100 + 3.333 * CGFloat(i), y: 200 - 1.25 * CGFloat(i)),
                timeOffset: time,
                size: CGSize(width: 3, height: 3),
                opacity: 1,
                force: 1 + CGFloat(i),
                azimuth: 0.5 + 0.1 * CGFloat(i),
                altitude: 1.2
            )
        }
        let path = PKStrokePath(controlPoints: points, creationDate: Date())
        return PKStroke(ink: PKInk(type, color: color), path: path, transform: transform)
    }

    @Test("a stylus stroke keeps its place, time, pressure and pen angles")
    func stylusStroke() throws {
        let element = try PencilStrokes.element(from: pencilStroke(), tool: .stylus, size: 3, id: "s", z: 4)
        #expect(element.brush == BrushSpec(kind: .pen, colorArgb: 0xFF00_0000, size: 3))
        #expect(element.z == 4)
        let points = element.points
        #expect(points.tool == .stylus)
        #expect(points.x == [100, 103.33, 106.67])
        #expect(points.y == [200, 198.75, 197.5])
        #expect(points.t == [0, 8, 16])
        // Pressure is force over the firmest force the pencil measures, to 1/1023.
        #expect(abs(points.pressure![1] - Float(2 / PencilStrokes.fullForce)) < 0.001)
        // Tilt is 0 upright; PencilKit's altitude is pi/2 upright.
        #expect(abs(points.tilt![0] - Float(CGFloat.pi / 2 - 1.2)) < 0.001)
        // Orientation is PencilKit's azimuth turned half a circle.
        #expect(abs(points.orientation![0] - Float(0.5 + CGFloat.pi)) < 0.001)
    }

    @Test("a finger stroke keeps no pressure or pen angles")
    func fingerStroke() throws {
        let element = try PencilStrokes.element(from: pencilStroke(), tool: .touch, size: 3, id: "f", z: 0)
        #expect(element.points.tool == .touch)
        #expect(element.points.pressure == nil)
        #expect(element.points.tilt == nil)
        #expect(element.points.orientation == nil)
    }

    @Test("a stroke drawn again from what is stored is stored the same")
    func storedStrokesAreStable() throws {
        let moved = CGAffineTransform(translationX: 12, y: -30).rotated(by: 0.25)
        let first = try PencilStrokes.element(from: pencilStroke(transform: moved), tool: .stylus, size: 3, id: "s", z: 1)
        let drawn = PencilStrokes.stroke(from: first)
        let again = try PencilStrokes.element(from: drawn, tool: .stylus, size: 3, id: "s", z: 1)
        #expect(again.points == first.points)
        #expect(again.transform == first.transform)
        #expect(again.brush == first.brush)
    }

    @Test("the size is worked out from the drawn widths when the tool's width is not known")
    func drawnSize() throws {
        let element = BrushSpec(kind: .pen, colorArgb: 0xFF00_0000, size: 6)
        let original = try PencilStrokes.element(from: pencilStroke(), tool: .stylus, size: 6, id: "s", z: 0)
        let drawn = PencilStrokes.stroke(from: StrokeElement(id: "s", z: 0, brush: element, points: original.points))
        let read = try PencilStrokes.element(from: drawn, tool: .stylus, size: nil, id: "s", z: 0)
        #expect(abs(read.brush.size - 6) < 0.001)
    }

    @Test("each ink is saved as the nearest Bansho brush and drawn back with its ink")
    func inks() {
        #expect(PencilStrokes.brushKind(for: .marker) == .highlighter)
        #expect(PencilStrokes.brushKind(for: .monoline) == .ballpoint)
        #expect(PencilStrokes.brushKind(for: .pen) == .pen)
        #expect(PencilStrokes.brushKind(for: .pencil) == .pen)
        for kind in BrushKind.allCases {
            #expect(PencilStrokes.brushKind(for: PencilStrokes.inkType(for: kind)) == kind)
        }
    }

    @Test("a pen narrows when pressed lightly; the ballpoint and highlighter keep one width")
    func widths() {
        #expect(PencilStrokes.pointWidth(kind: .pen, size: 4, pressure: 1) == 4)
        #expect(PencilStrokes.pointWidth(kind: .pen, size: 4, pressure: 0.25) < 4)
        #expect(PencilStrokes.pointWidth(kind: .ballpoint, size: 4, pressure: 0.1) == 4)
        #expect(PencilStrokes.pointWidth(kind: .highlighter, size: 12, pressure: nil) == 12)
    }

    @Test("times that go back are held, as the stroke format needs")
    func times() throws {
        let element = try PencilStrokes.element(from: pencilStroke(times: [0, 0.02, 0.01]), tool: .stylus, size: 3, id: "t", z: 0)
        #expect(element.points.t == [0, 20, 20])
    }

    @Test("colours are stored as opaque sRGB")
    func colours() throws {
        let element = try PencilStrokes.element(
            from: pencilStroke(color: PencilStrokes.color(0xFF33_6699)),
            tool: .touch,
            size: 3,
            id: "c",
            z: 0
        )
        #expect(element.brush.colorArgb == 0xFF33_6699)
    }
}

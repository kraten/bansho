import BanshoModel
import CoreGraphics
import Foundation
import PencilKit
import Testing
@testable import BanshoPencil
#if canImport(AppKit)
import AppKit

/// Bansho strokes drawn by PencilKit itself, off screen, and measured: what
/// is saved has to be seen, as wide as it says, and a highlight has to leave
/// what is beneath it readable.
///
/// One at a time on the main thread: PencilKit waits for its own work while it
/// draws, and many tests drawing at once off the main thread never finish.
@MainActor
@Suite("What PencilKit draws", .serialized, .timeLimit(.minutes(1)))
struct PencilDrawingTests {
    private static let side = 200
    private static let scale = 4
    nonisolated private static let black: UInt32 = 0xFF20_2124
    private static let white: UInt32 = 0xFFF2_F4F2
    private static let yellow: UInt32 = 0xFFFF_DF3D

    /// A line through the middle of the picture, across it or down it.
    private func line(_ kind: BrushKind, size: Float, colour: UInt32 = black, down: Bool = false, z: Int64 = 0) -> StrokeElement {
        let along = (0...30).map { 20 + 160 * Float($0) / 30 }
        let still = [Float](repeating: 100, count: along.count)
        let points = StrokePoints(x: down ? still : along, y: down ? along : still, t: along.indices.map { Int32($0 * 8) }, tool: .mouse)
        return StrokeElement(id: "\(z)", z: z, brush: BrushSpec(kind: kind, colorArgb: colour, size: size), points: points)
    }

    /// Red, green, blue and alpha of every pixel, premultiplied, on nothing or on a paper.
    private func pixels(_ strokes: [StrokeElement], paper: CGColor? = nil) throws -> [UInt8] {
        let n = Self.side * Self.scale
        let area = CGRect(x: 0, y: 0, width: Self.side, height: Self.side)
        let image = PKDrawing(strokes: strokes.map { PencilStrokes.stroke(from: $0) }).image(from: area, scale: CGFloat(Self.scale))
        let picture = try #require(image.cgImage(forProposedRect: nil, context: nil, hints: nil))
        var bytes = [UInt8](repeating: 0, count: n * n * 4)
        let space = try #require(CGColorSpace(name: CGColorSpace.sRGB))
        try bytes.withUnsafeMutableBytes { buffer in
            let context = try #require(CGContext(
                data: buffer.baseAddress, width: n, height: n, bitsPerComponent: 8, bytesPerRow: n * 4,
                space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ))
            let whole = CGRect(x: 0, y: 0, width: n, height: n)
            if let paper {
                context.setFillColor(paper)
                context.fill(whole)
            }
            context.draw(picture, in: whole)
        }
        return bytes
    }

    private func middle(_ bytes: [UInt8]) -> [Int] {
        let n = Self.side * Self.scale
        let at = (n / 2 * n + n / 2) * 4
        return (0..<4).map { Int(bytes[at + $0]) }
    }

    /// How wide a line is drawn, in page points: its cover summed across it, over the cover at its middle.
    private func width(_ stroke: StrokeElement, down: Bool = false) throws -> Double {
        let bytes = try pixels([stroke])
        let n = Self.side * Self.scale
        let across = (0..<n).map { Double(bytes[(down ? n / 2 * n + $0 : $0 * n + n / 2) * 4 + 3]) }
        let most = across.max() ?? 0
        return most > 0 ? across.reduce(0, +) / most / Double(Self.scale) : 0
    }

    @Test("a thin pen or ballpoint line is drawn, as wide as it is saved", arguments: [BrushKind.pen, .ballpoint], [Float(1), 1.4, 2, 2.8, 4])
    func inkWidth(kind: BrushKind, size: Float) throws {
        let wanted = Double(PencilStrokes.pointWidth(kind: kind, size: size, pressure: nil))
        let drawn = try width(line(kind, size: size))
        #expect(abs(drawn - wanted) < 0.15, "drawn \(drawn) wide, saved as \(wanted)")
    }

    @Test("a highlight is about as wide as its brush, across the page and down it", arguments: [false, true])
    func highlightWidth(down: Bool) throws {
        let drawn = try width(line(.highlighter, size: 20, colour: Self.yellow, down: down), down: down)
        #expect(abs(drawn - 20) < 2, "drawn \(drawn) wide")
    }

    @Test("the page shows through a highlight as it does in a thumbnail")
    func highlightIsSeeThrough() throws {
        let alpha = Double(middle(try pixels([line(.highlighter, size: 20, colour: Self.yellow)]))[3]) / 255
        #expect(abs(alpha - PencilStrokes.highlightAlpha) < 0.05, "covers \(alpha) of what is beneath it")
    }

    @Test("writing under a highlight stays as dark on light paper, and as light on dark paper, as it was")
    func writingUnderHighlight() throws {
        let light = CGColor(srgbRed: 1, green: 1, blue: 1, alpha: 1)
        let dark = CGColor(srgbRed: 0.106, green: 0.141, blue: 0.129, alpha: 1)
        let highlight = line(.highlighter, size: 20, colour: Self.yellow, z: 1)
        let onLight = middle(try pixels([line(.pen, size: 4, colour: Self.black, down: true), highlight], paper: light))
        #expect(onLight[0] < 60 && onLight[1] < 60, "\(onLight)")
        let onDark = middle(try pixels([line(.pen, size: 4, colour: Self.white, down: true), highlight], paper: dark))
        #expect(onDark[0] > 200 && onDark[1] > 200, "\(onDark)")
    }

    @Test("a highlighter's colour is saved opaque however it is drawn")
    func highlightColour() throws {
        let brush = BrushSpec(kind: .highlighter, colorArgb: Self.yellow, size: 20)
        #expect(abs(PencilStrokes.ink(for: brush).color.alphaComponent - PencilStrokes.highlightAlpha) < 0.001)
        let drawn = PencilStrokes.stroke(from: line(.highlighter, size: 20, colour: Self.yellow))
        let saved = try PencilStrokes.element(from: drawn, tool: .mouse, size: nil, id: "h", z: 0)
        #expect(saved.brush == brush)
    }
}
#endif

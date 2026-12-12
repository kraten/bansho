// TEMPORARY: stand-ins for model types being ported in another branch. Deleted when it merges.
import BanshoModel

enum ShapeKind: Int, CaseIterable, Sendable { case line = 1, arrow, rectangle, ellipse, triangle, diamond }
enum LineType: Int, CaseIterable, Sendable { case straight, curved, elbow }
enum LineHead: Int, CaseIterable, Sendable { case none, arrow, triangle, dot, bar }
enum VectorFillStyle: Int, CaseIterable, Sendable { case solid, hachure, crossHatch }
enum VectorStrokeStyle: Int, CaseIterable, Sendable { case solid, dashed, dotted }
struct VectorStyle: Equatable, Sendable {
    var strokeColor: UInt32
    var fillColor: UInt32 = 0
    var fillStyle: VectorFillStyle = .solid
    var strokeWidth: Float = 2
    var strokeStyle: VectorStrokeStyle = .solid
    var roughness: Int = 1
    var roundEdges: Bool = false
    var opacity: Int = 100
    var hasFill: Bool { fillColor >> 24 != 0 }
    func sane() -> VectorStyle { self }
}

// TEMPORARY: stand-ins for the tray art and sticker shelf being ported in another branch.
import SwiftUI

struct PencilArt: View { let ink: Color; var body: some View { Rectangle().fill(ink).frame(width: 36, height: 60) } }
struct BallpointArt: View { let ink: Color; var body: some View { Rectangle().fill(ink).frame(width: 36, height: 60) } }
struct HighlighterArt: View { let ink: Color; var body: some View { Rectangle().fill(ink).frame(width: 36, height: 60) } }
struct EraserArt: View { var body: some View { Rectangle().fill(.gray).frame(width: 49, height: 60) } }
struct TextKeyArt: View { let ink: Color; var body: some View { Text("T").foregroundStyle(ink) } }
struct PictureArt: View { let lift: CGFloat; var body: some View { Color.green.opacity(0.3) } }
struct LinkArt: View { let lift: CGFloat; var body: some View { Color.blue.opacity(0.3) } }
struct TableArt: View { let lift: CGFloat; var body: some View { Color.gray.opacity(0.3) } }
struct ShapesArt: View {
    let square: CGFloat; let circle: CGFloat; let triangle: CGFloat; let front: Int; let fill: Color
    var body: some View { Circle().fill(fill) }
}
enum ShapesArtDefaults { static let yellow = Color(argb: 0xFFFC_D34D) }
enum ShapeStand { static func shapeAt(x: Float, y: Float, lifts: [Float], front: Int) -> Int { x < 0 ? 1 : 0 } }

final class StickerArtStub { let width: Float = 1; let height: Float = 1; func draw(in context: CGContext, rect: CGRect) {} }
@MainActor final class StickerShelf { static let shared = StickerShelf(); func art(_ key: String, tint: UInt32) -> StickerArtStub? { nil } }

// TEMPORARY: stand-ins for the cards the panels port will provide.
extension View {
    func toolSettingsCard(isPresented: Binding<Bool>, tool: Tool, tools: Binding<ToolState>, onClearPage: @escaping () -> Void) -> some View { self }
    func insertCard(isPresented: Binding<Bool>, onWeb: @escaping (String, Bool) -> Void) -> some View { self }
    func tableCard(isPresented: Binding<Bool>, onTable: @escaping (Int, Int) -> Void) -> some View { self }
    func stickerCard(isPresented: Binding<Bool>, group: StickerGroup, state: StickerPanelState, arrowType: LineType?, onSticker: @escaping (String, UInt32) -> Void, onLine: @escaping (LineType) -> Void) -> some View { self }
}
struct FontButton: View { let font: String; var quiet: Bool = false; var width: CGFloat = 150; let onFont: (String) -> Void; var body: some View { Text("Font").frame(width: width) } }
struct AnyColour: View { let current: UInt32; let offered: Bool; var dot: CGFloat = 22; let onPick: (UInt32) -> Void; var body: some View { Text("Any colour") } }

enum VectorKind: Int, CaseIterable, Sendable { case rectangle = 1, diamond, ellipse, triangle, line }
enum TextAlign: Int, CaseIterable, Sendable { case start, center, end }
struct TextLook: Equatable, Sendable { var bold = false; var italic = false; var underline = false; var strike = false; var align: TextAlign = .start }
struct TableElement: Equatable, Sendable { var id = "" }
enum Arrange: CaseIterable, Sendable { case toFront, forward, backward, toBack }

extension View {
    func pagesOverview(isPresented: Binding<Bool>, editor: EditorModel) -> some View { self }
    func pagePaperDialog(isPresented: Binding<Bool>, editor: EditorModel) -> some View { self }
    func paperCard(isPresented: Binding<Bool>, paper: Paper, onPaper: @escaping (Paper) -> Void) -> some View { self }
}
struct SelectionStyle: View { let look: SelectionLook; let onEdit: (StyleEdit) -> Void; var body: some View { Text("Style") } }
struct LinkCard: View { let current: String?; let pages: [PageInfo]; let onLink: (String?) -> Void; var body: some View { Text("Link") } }
struct TableCard: View { let table: TableElement; let onEdit: ((TableElement) -> TableElement) -> Void; var body: some View { Text("Table") } }
struct FontChoices: View { let current: String?; let onPick: (String) -> Void; var body: some View { Text("Fonts") } }

/// TEMPORARY port of Paper.kt's Ruling until the model's own lands.
struct Ruling {
    var lines: [Float]
    var accentLines: [Float]
    var dotSpacing: Float = 0
    var dotOriginX: Float = 0
    var dotOriginY: Float = 0
    var isBlank: Bool { lines.isEmpty && accentLines.isEmpty && dotSpacing == 0 }

    static let ruleSpacing: Float = 24
    static let gridSpacing: Float = 14.173
    static func of(_ template: PaperTemplate, size: PageSize) -> Ruling {
        func centred(_ extent: Float) -> Float { (extent - (extent / gridSpacing).rounded(.down) * gridSpacing) / 2 }
        func rules(_ x0: Float, _ x1: Float, _ top: Float, _ bottom: Float) -> [Float] {
            if bottom < top { return [] }
            let count = Int(((bottom - top) / ruleSpacing).rounded(.down)) + 1
            return (0..<count).flatMap { i -> [Float] in let y = top + Float(i) * ruleSpacing; return [x0, y, x1, y] }
        }
        switch template {
        case .blank: return Ruling(lines: [], accentLines: [])
        case .ruled: return Ruling(lines: rules(0, size.width, 72, size.height - 36), accentLines: [])
        case .dots: return Ruling(lines: [], accentLines: [], dotSpacing: gridSpacing, dotOriginX: centred(size.width), dotOriginY: centred(size.height))
        case .grid:
            let ox = centred(size.width), oy = centred(size.height)
            let columns = Int(((size.width - ox) / gridSpacing).rounded(.down)) + 1
            let rows = Int(((size.height - oy) / gridSpacing).rounded(.down)) + 1
            var out: [Float] = []
            for i in 0..<columns { let x = ox + Float(i) * gridSpacing; out += [x, 0, x, size.height] }
            for i in 0..<rows { let y = oy + Float(i) * gridSpacing; out += [0, y, size.width, y] }
            return Ruling(lines: out, accentLines: [])
        case .cornell:
            let head = min(72, size.height / 4)
            let cueX = size.width * 0.3
            let summaryY = max(size.height - 144, head + ruleSpacing * 2)
            let accents: [Float] = [0, head, size.width, head, cueX, head, cueX, summaryY, 0, summaryY, size.width, summaryY]
            return Ruling(lines: rules(0, size.width, head + ruleSpacing, summaryY - ruleSpacing / 2) + rules(0, size.width, summaryY + ruleSpacing, size.height - 36), accentLines: accents)
        }
    }
}

/// TEMPORARY order keys until the model's OrderKey lands.
enum OrderKeys {
    static let first = "m"
    static func after(_ key: String) -> String { key + "m" }
    static func before(_ key: String) -> String { String(key.dropLast()) + String(UnicodeScalar(max(Int(key.unicodeScalars.last!.value) - 1, 98))!) + "m" }
    static func between(_ a: String, _ b: String) -> String { a + "m" }
}

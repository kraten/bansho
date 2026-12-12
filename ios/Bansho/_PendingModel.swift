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

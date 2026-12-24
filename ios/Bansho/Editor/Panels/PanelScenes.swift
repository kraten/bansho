import BanshoModel
import SwiftUI

// The scenes that open the cards for checking them against Android's renders
// (see `Snapshot`), each named after the render it matches:
//
//     editor-panel                  the pen's settings card (editor-panel-pen)
//     editor-panel-eraser, -text, -shape, -arrow, -highlighter, -ballpoint
//     editor-panel-shape-styled     the shape card with a look chosen
//     editor-panel-any-colour       the pen's card, scrolled to the colour picker
//     editor-panel-piggies          the stickers card
//     editor-panel-paper-pack       the stickers card on the Paper pack
//     editor-panel-search           the stickers card searching for "pin"
//     editor-panel-arrows           the arrows card (-orange, -red: in that colour)
//     editor-insert, editor-table   the link card and the table card
//     editor-text-fonts             the text tool's strip with the fonts open
//     editor-palette                the pen's strip with the palette of its second colour open
//     editor-menu-paper             the paper card (editor-panel-paper)
//     editor-pages, editor-page-menu, editor-paper-dialog
//     editor-selection-style-shape, editor-selection-style-arrow,
//     editor-selection-link, editor-selection-table
//
// None of this does anything in ordinary use: `Snapshot.scene` is nil then.

enum PanelScenes {
    /// The tool in hand and the selection a scene opens with.
    @MainActor
    static func prepare(_ model: EditorModel) {
        guard let scene = Snapshot.scene else { return }
        let tools: [(String, Tool)] = [
            ("editor-panel-eraser", .eraser), ("editor-panel-text", .text), ("editor-panel-shape", .shape),
            ("editor-panel-arrow", .arrow), ("editor-panel-highlighter", .highlighter),
            ("editor-panel-ballpoint", .ballpoint), ("editor-text-fonts", .text),
        ]
        for (name, tool) in tools where scene.hasPrefix(name) && !scene.hasPrefix("editor-panel-arrows") {
            model.tools.tool = tool
        }
        // Every other strip and card of a tool is the pen's.
        if trayMenu == .tool, model.tools.tool == .hand, !scene.hasSuffix("-clicks") { model.tools.tool = .pen }
        if scene == "editor-panel-text" { model.tools.text.sizeIndex = 3 }
        if scene == "editor-panel-arrow" {
            // As Android's test leaves it: a curved line picked from the arrows card, in the colour arrows are drawn in.
            model.tools.arrowType = .curved
            model.tools.arrow.colorIndex = 4
        }
        if scene == "editor-panel-shape-styled" {
            model.tools.shapeKind = .diamond
            model.tools.shapeLook.fillColor = 0xFFA5_D8FF
            model.tools.shapeLook.fillStyle = .hachure
            model.tools.shapeLook.strokeStyle = .dashed
            model.tools.shapeLook.roughness = 2
            model.tools.shapeLook.roundEdges = false
            model.tools.shape.sizeIndex = 2
        }
        if scene == "editor-panel-any-colour" {
            model.tools.pen = model.tools.pen.withColor(at: model.tools.pen.colorIndex, 0xFF25_C0A4)
        }
        // Android's tests give these in pixels at twice the points: 900 to 1500 across, 620 to 760 down, and so on.
        let box = CGRect(x: 450, y: 310, width: 300, height: 70)
        switch scene {
        case "editor-selection-style-arrow":
            model.tools.tool = .lasso
            model.selection = SelectionInfo(box: box, count: 1, look: SelectionLook(
                style: VectorStyle(strokeColor: Defaults.inkBlack, roughness: 1),
                lines: true, boxes: false, roundable: false,
                kind: nil, lineType: .curved, startHead: LineHead.none, endHead: .arrow
            ))
        case "editor-selection-style-shape":
            model.tools.tool = .lasso
            model.selection = SelectionInfo(box: CGRect(x: 450, y: 310, width: 200, height: 140), count: 1, look: SelectionLook(
                style: VectorStyle(strokeColor: Defaults.inkBlack, fillColor: 0xFFB2_F2BB, roundEdges: true),
                lines: false, boxes: true, roundable: true,
                kind: .rectangle, lineType: nil, startHead: nil, endHead: nil
            ))
        case "editor-selection-link":
            model.tools.tool = .lasso
            model.selection = SelectionInfo(box: CGRect(x: 450, y: 260, width: 200, height: 90), count: 1)
        case "editor-selection-table":
            model.tools.tool = .lasso
            model.selection = SelectionInfo(
                box: CGRect(x: 450, y: 260, width: 200, height: 90),
                count: 1,
                table: TableElement.blank(id: "t", pageId: "p1", z: 1, rows: 3, columns: 3, fontSize: 18, color: Defaults.inkBlack, transform: .identity)
            )
        default:
            break
        }
    }

    /// What the tray has open as a scene starts.
    static var trayMenu: TrayMenu {
        guard let scene = Snapshot.scene else { return .none }
        if scene.hasPrefix("editor-panel-piggies") || scene.hasPrefix("editor-panel-paper-pack") || scene.hasPrefix("editor-panel-search") {
            return .stickers
        }
        if scene.hasPrefix("editor-panel-arrows") { return .arrows }
        if scene.hasPrefix("editor-insert") { return .insert }
        if scene.hasPrefix("editor-table") { return .table }
        if scene.hasPrefix("editor-menu") || scene.hasPrefix("editor-tool") || scene.hasPrefix("editor-panel")
            || scene.hasPrefix("editor-text-fonts") || scene.hasPrefix("editor-palette") {
            return .tool
        }
        return .none
    }

    /// What the sticker card remembers as a scene starts.
    @MainActor
    static func stickerPanel() -> StickerPanelState {
        let state = StickerPanelState()
        if Snapshot.scene("editor-panel-paper-pack") { state.pack = "paper" }
        if Snapshot.scene("editor-panel-arrows-orange") { state.arrowTint = Defaults.inkOrange }
        if Snapshot.scene("editor-panel-arrows-red") { state.arrowTint = Defaults.inkRed }
        return state
    }

    /// The selection bar's card a scene opens, once the bar has been laid out and
    /// knows where it stands, which is where the card is placed from.
    static func selectionCard() async -> SelectionCard? {
        let card: SelectionCard? = switch Snapshot.scene {
        case "editor-selection-style-arrow", "editor-selection-style-shape": .style
        case "editor-selection-link": .link
        case "editor-selection-table": .table
        default: nil
        }
        guard let card else { return nil }
        try? await Task.sleep(for: .milliseconds(400))
        return card
    }
}

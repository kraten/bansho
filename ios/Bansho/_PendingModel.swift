import BanshoModel
import SwiftUI
// TEMPORARY: stand-ins for model types being ported in another branch. Deleted when it merges.
import BanshoModel


// TEMPORARY: stand-ins for the cards the panels port will provide.
extension View {
    func toolSettingsCard(isPresented: Binding<Bool>, tool: Tool, tools: Binding<ToolState>, onClearPage: @escaping () -> Void) -> some View { self }
    func insertCard(isPresented: Binding<Bool>, onWeb: @escaping (String, Bool) -> Void) -> some View { self }
    func tableCard(isPresented: Binding<Bool>, onTable: @escaping (Int, Int) -> Void) -> some View { self }
    func stickerCard(isPresented: Binding<Bool>, group: StickerGroup, state: StickerPanelState, arrowType: LineType?, onSticker: @escaping (String, UInt32) -> Void, onLine: @escaping (LineType) -> Void) -> some View { self }
}
struct FontButton: View { let font: String; var quiet: Bool = false; var width: CGFloat = 150; let onFont: (String) -> Void; var body: some View { Text("Font").frame(width: width) } }
struct AnyColour: View { let current: UInt32; let offered: Bool; var dot: CGFloat = 22; let onPick: (UInt32) -> Void; var body: some View { Text("Any colour") } }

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



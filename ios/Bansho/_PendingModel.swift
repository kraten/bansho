import BanshoModel
import SwiftUI
// TEMPORARY: stand-ins for model types being ported in another branch. Deleted when it merges.
import BanshoModel


// TEMPORARY: stand-ins for the cards the panels port will provide.
enum Arrange: CaseIterable, Sendable { case toFront, forward, backward, toBack }

extension View {
    func pagesOverview(isPresented: Binding<Bool>, editor: EditorModel) -> some View { self }
    func pagePaperDialog(isPresented: Binding<Bool>, editor: EditorModel) -> some View { self }
}
struct LinkCard: View { let current: String?; let pages: [PageInfo]; let onLink: (String?) -> Void; var body: some View { Text("Link") } }
struct TableCard: View { let table: TableElement; let onEdit: ((TableElement) -> TableElement) -> Void; var body: some View { Text("Table") } }



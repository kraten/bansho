import BanshoModel
import SwiftUI

// Two of the selection bar's cards, as Android's SelectionCards.kt draws
// them: where a selection leads, and the rows and columns of a table.

/// Where the selection leads: a page of this notebook, or a web address. A
/// tap on its chain mark, or on it while the notebook is locked for reading,
/// then goes there.
struct LinkCard: View {
    let current: String?
    let pages: [PageInfo]
    let onLink: (String?) -> Void
    @State private var web: Int?
    @State private var address: String?

    var body: some View {
        let showingWeb = web ?? (Links.isWeb(current) ? 1 : 0)
        let linkedPage = Links.pageOf(current)
        VStack(alignment: .leading, spacing: 0) {
            Text(S.linkTitle)
                .font(BanshoType.name)
                .foregroundStyle(Tone.ink)
                .padding(.leading, 10)
                .padding(.top, 6)
                .padding(.bottom, 10)
            ChoiceRow(options: [S.linkPage, S.linkWeb], selected: showingWeb) { web = $0 }
                .padding(.horizontal, 6)
            Spacer().frame(height: 8)
            if showingWeb == 0 {
                CappedHeight(cap: 300) {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 0) {
                            ForEach(pages) { page in
                                BanshoMenuItem(S.linkPageNumber(page.number), icon: .page, checked: page.id == linkedPage) {
                                    onLink(Links.toPage(page.id))
                                }
                            }
                        }
                    }
                    .scrollBounceBehavior(.basedOnSize)
                }
            } else {
                let text = address ?? (Links.isWeb(current) ? current ?? "" : "")
                let url = Links.cleanWeb(text)
                VStack(alignment: .leading, spacing: 8) {
                    WebAddressField(text: Binding(get: { text }, set: { address = $0 })) {
                        if let url { onLink(url) }
                    }
                    WideButton(S.linkApply, enabled: url != nil && url != current) {
                        if let url { onLink(url) }
                    }
                }
                .padding(.horizontal, 6)
            }
            if current != nil {
                Spacer().frame(height: 4)
                BanshoMenuItem(S.linkRemove, icon: .unlink, danger: true) { onLink(nil) }
            }
        }
        .padding(.horizontal, 6)
        .frame(width: 300)
    }
}

/// The rows, columns and heading of a table selected alone. The card stays
/// open, so a table can grow a step at a time.
struct TableCard: View {
    let table: TableElement
    let onEdit: ((TableElement) -> TableElement) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            BanshoMenuItem(S.tableAddRow, icon: .rowAdd, enabled: table.rows < TableElement.maxRows, keepsOpen: true) {
                onEdit { $0.withRowAdded($0.rows - 1) }
            }
            BanshoMenuItem(S.tableAddColumn, icon: .columnAdd, enabled: table.columns < TableElement.maxColumns, keepsOpen: true) {
                onEdit { $0.withColumnAdded($0.columns - 1) }
            }
            BanshoMenuItem(S.tableRemoveRow, icon: .rowRemove, enabled: table.rows > 1, keepsOpen: true) {
                onEdit { $0.withRowRemoved($0.rows - 1) }
            }
            BanshoMenuItem(S.tableRemoveColumn, icon: .columnRemove, enabled: table.columns > 1, keepsOpen: true) {
                onEdit { $0.withColumnRemoved($0.columns - 1) }
            }
            BanshoMenuItem(S.tableHeader, icon: .heading, checked: table.header, keepsOpen: true) {
                onEdit { table in
                    var changed = table
                    changed.header.toggle()
                    return changed
                }
            }
        }
        .fixedSize()
    }
}

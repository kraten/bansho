import BanshoModel
import SwiftUI
import UIKit

// What the tray adds from the web and as tables, as Android's
// tray/InsertPanel.kt offers it: the link card, and the grid a table's size
// is chosen on.

/// The most rows and columns the table grid offers at a glance.
private let gridRows = 6
private let gridColumns = 8

extension View {
    /// Opens the link card over this tool while `isPresented` is true. A web
    /// address becomes a link, a preview card, or for YouTube a video:
    /// `onWeb` is given the address and whether to show its preview.
    func insertCard(isPresented: Binding<Bool>, onWeb: @escaping (String, Bool) -> Void) -> some View {
        banshoPopup(isPresented: isPresented, place: aboveToolPlacement()) {
            InsertPanel(onWeb: onWeb)
        }
    }

    /// Opens the table card over this tool while `isPresented` is true:
    /// `onTable` is given the rows and the columns chosen.
    func tableCard(isPresented: Binding<Bool>, onTable: @escaping (Int, Int) -> Void) -> some View {
        banshoPopup(isPresented: isPresented, place: aboveToolPlacement()) {
            TablePanel(onTable: onTable)
        }
    }
}

/// What can be added from the web: a web address, whether to show its
/// preview, and the button that adds it.
private struct InsertPanel: View {
    let onWeb: (String, Bool) -> Void
    @State private var address = Snapshot.scene("editor-insert") ? "en.wikipedia.org/wiki/Cell" : ""
    @State private var preview = true
    @Environment(\.dismissMenu) private var dismiss

    var body: some View {
        let url = Links.cleanWeb(address)
        let video = url != nil && Links.youTubeId(url!) != nil
        let add = { if let url { onWeb(url, preview || video) } }
        PickerCard(width: 372, height: nil) {
            CardHead(title: S.insertTitle, onClose: dismiss)
            Text(S.insertWeb).cardText(.label).foregroundStyle(Tone.body)
                .padding(.top, 6)
                .padding(.bottom, 8)
            HStack(spacing: 0) {
                WebAddressField(text: $address, onDone: add)
                TextAction(S.insertPaste, color: Tone.accent) {
                    if let pasted = UIPasteboard.general.string?.trimmingCharacters(in: .whitespacesAndNewlines), !pasted.isEmpty {
                        address = pasted
                    }
                }
            }
            Spacer().frame(height: 10)
            if video {
                Text(S.insertVideoNote).cardText(.note).foregroundStyle(Tone.quiet)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                HStack(spacing: 0) {
                    Text(S.insertPreview).cardText(.note).foregroundStyle(Tone.body)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    PanelSwitch(checked: preview, label: S.insertPreview) { preview = $0 }
                }
            }
            Spacer().frame(height: 10)
            WideButton(video ? S.insertAddVideo : S.insertAddLink, enabled: url != nil, action: add)
            Spacer().frame(height: 16)
        }
    }
}

/// A field for a web address, as the app's fields are drawn: a quiet fill at
/// least 48 high, a chain mark before the words, and a blue edge while it
/// has the cursor. Its keyboard is for addresses: nothing is capitalised or corrected.
struct WebAddressField: View {
    @Binding var text: String
    var onDone: () -> Void = {}
    @FocusState private var focused: Bool

    var body: some View {
        HStack(spacing: 10) {
            IconView(.link, size: 18, color: Tone.quiet)
            ZStack(alignment: .leading) {
                if text.isEmpty {
                    Text(S.insertWebHint).font(BanshoType.body).foregroundStyle(Tone.quiet).lineLimit(1)
                }
                TextField("", text: $text)
                    .font(BanshoType.body)
                    .foregroundStyle(Tone.ink)
                    .tint(Tone.accent)
                    .focused($focused)
                    .keyboardType(.URL)
                    .textContentType(.URL)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.done)
                    .onSubmit(onDone)
                    .onChange(of: text) { _, new in
                        if new.count > Links.maxLength { text = String(new.prefix(Links.maxLength)) }
                    }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 48)
        .background(Tone.field, in: RoundedRectangle(cornerRadius: Corners.control))
        .overlay {
            if focused { RoundedRectangle(cornerRadius: Corners.control).strokeBorder(Tone.accent, lineWidth: 2) }
        }
    }
}

/// The card of the tray's table: a table is chosen by its size on a small grid, and lands on the page.
private struct TablePanel: View {
    let onTable: (Int, Int) -> Void
    @Environment(\.dismissMenu) private var dismiss

    var body: some View {
        PickerCard(width: 372, height: nil) {
            CardHead(title: S.tableTitle, onClose: dismiss)
            Spacer().frame(height: 6)
            TableGrid(onTable: onTable)
            Spacer().frame(height: 16)
        }
    }
}

/// A grid of small squares: the one a pen points at, or a finger is on,
/// fills with all those above and left of it, and the size is named. Lifting
/// there adds a table of that many rows and columns.
private struct TableGrid: View {
    let onTable: (Int, Int) -> Void
    @State private var rows = 0
    @State private var columns = 0
    @State private var gridSize: CGSize = .zero

    private let cellHeight: CGFloat = 28
    private let gap: CGFloat = 5

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 0) {
                Text(S.insertTable).cardText(.label).foregroundStyle(Tone.body)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Text(rows > 0 ? S.insertTableSize(rows, columns) : S.insertTableHint)
                    .cardText(.note)
                    .foregroundStyle(Tone.quiet)
            }
            Spacer().frame(height: 10)
            // As wide as the card, each square a little wider than tall, as a table's cells are.
            VStack(spacing: gap) {
                ForEach(1...gridRows, id: \.self) { r in
                    HStack(spacing: gap) {
                        ForEach(1...gridColumns, id: \.self) { c in
                            let filled = r <= rows && c <= columns
                            Canvas { context, size in
                                let rect = CGRect(origin: .zero, size: size)
                                context.fill(Path(roundedRect: rect, cornerRadius: 5), with: .color(filled ? Tone.accentSoft : Tone.field))
                                if filled {
                                    context.stroke(
                                        Path(roundedRect: rect.insetBy(dx: 0.75, dy: 0.75), cornerRadius: 5),
                                        with: .color(Tone.accent), lineWidth: 1.5
                                    )
                                }
                            }
                            .frame(maxWidth: .infinity)
                            .frame(height: cellHeight)
                            .accessibilityElement()
                            .accessibilityLabel(S.insertTableSize(r, c))
                            .accessibilityAddTraits(.isButton)
                            .accessibilityAction { onTable(r, c) }
                        }
                    }
                }
            }
            .onGeometryChange(for: CGSize.self, of: { $0.size }) { gridSize = $0 }
            .contentShape(Rectangle())
            .onContinuousHover { phase in
                switch phase {
                case .active(let point):
                    if let cell = cellAt(point) { (rows, columns) = cell }
                case .ended: break
                }
            }
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { drag in
                        if let cell = cellAt(drag.location) { (rows, columns) = cell }
                    }
                    .onEnded { drag in
                        if let cell = cellAt(drag.location) { onTable(cell.0, cell.1) }
                    }
            )
        }
    }

    /// The square under a point of the grid, as its row and column from 1, or nil outside the grid.
    private func cellAt(_ point: CGPoint) -> (Int, Int)? {
        guard gridSize.width > 0, point.x >= 0, point.y >= 0, point.x <= gridSize.width, point.y <= gridSize.height else { return nil }
        let cellWidth = (gridSize.width + gap) / CGFloat(gridColumns)
        let cellTall = cellHeight + gap
        let column = min(Int(point.x / cellWidth), gridColumns - 1) + 1
        let row = min(Int(point.y / cellTall), gridRows - 1) + 1
        return (row, column)
    }
}

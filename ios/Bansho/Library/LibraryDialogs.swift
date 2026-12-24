import BanshoModel
import SwiftUI

// The library's dialogs, as Android's ui/library/LibraryDialogs.kt lays them
// out: a new notebook, names, moving into a folder, the questions asked
// before something cannot be undone, and sync (SyncDialogs.swift).

/// Which dialog the library has open.
enum LibraryDialog: Equatable {
    case newNotebook
    case newFolder
    case rename(NotebookSummary)
    case renameFolder(Folder)
    case move(NotebookSummary)
    case moveFolder(Folder)
    case deleteForever(NotebookSummary)
    case emptyTrash
    case deleteFolder(Folder)
    case licences
    /// Sync with Google Drive: what it does, or how it stands.
    case sync
    /// The question asked before disconnecting; its Cancel goes back to `sync`.
    case stopSync

    /// How wide the dialog may grow.
    var maxWidth: CGFloat { self == .newNotebook ? 520 : 440 }
}

/// Shows whichever dialog is open.
struct LibraryDialogHost: View {
    let dialog: LibraryDialog
    let store: LibraryStore
    let close: () -> Void
    let onOpen: (String) -> Void

    var body: some View {
        switch dialog {
        case .newNotebook:
            NewNotebookDialog(prefs: store.prefs, onCreate: { title, paper, landscape, letter, cover in
                close()
                let id = store.createNotebook(title: title, paper: paper, landscape: landscape, letterSize: letter, cover: cover)
                onOpen(id)
            }, onDismiss: close)
        case .newFolder:
            NameDialog(title: S.dialogNewFolderTitle, initial: "", placeholder: S.folderDefaultName, confirm: S.actionCreate, onConfirm: { name in
                close()
                store.createFolder(name: name)
            }, onDismiss: close)
        case .rename(let item):
            NameDialog(title: S.dialogRenameTitle, initial: item.notebook.title, placeholder: S.untitled, confirm: S.actionSave, onConfirm: { name in
                close()
                store.rename(item.id, to: name)
            }, onDismiss: close)
        case .renameFolder(let folder):
            NameDialog(title: S.dialogRenameFolderTitle, initial: folder.name, placeholder: S.folderDefaultName, confirm: S.actionSave, onConfirm: { name in
                close()
                store.renameFolder(folder.id, to: name)
            }, onDismiss: close)
        case .move(let item):
            MoveDialog(folders: store.folders, current: item.notebook.folderId, excluded: [], onMove: { folderId in
                close()
                store.move(item.id, to: folderId)
            }, onDismiss: close)
        case .moveFolder(let folder):
            MoveDialog(folders: store.folders, current: folder.parentId, excluded: folderAndInside(store.folders, folder.id), onMove: { parentId in
                close()
                store.moveFolder(folder.id, to: parentId)
            }, onDismiss: close)
        case .deleteForever(let item):
            ConfirmDialog(
                title: S.dialogDeleteForeverTitle,
                text: S.dialogDeleteForeverBody(item.notebook.title),
                confirm: S.notebookDeleteForever,
                onConfirm: {
                    close()
                    store.deleteForever(item.id)
                },
                onDismiss: close
            )
        case .emptyTrash:
            let count = store.shelf.trashCount
            ConfirmDialog(
                title: S.dialogEmptyTrashTitle,
                text: S.dialogEmptyTrashBody(count),
                confirm: S.libraryEmptyTrashAction,
                onConfirm: {
                    close()
                    store.emptyTrash()
                },
                onDismiss: close
            )
        case .deleteFolder(let folder):
            ConfirmDialog(
                title: S.dialogDeleteFolderTitle,
                text: S.dialogDeleteFolderBody,
                confirm: S.folderDelete,
                onConfirm: {
                    close()
                    store.deleteFolder(folder.id)
                },
                onDismiss: close
            )
        case .licences:
            LicencesDialog(onDismiss: close)
        case .sync:
            SyncDialogs(stopping: false, close: close)
        case .stopSync:
            SyncDialogs(stopping: true, close: close)
        }
    }
}

// MARK: - A new notebook

struct NewNotebookDialog: View {
    let onCreate: (String, Paper, Bool, Bool, Int) -> Void
    let onDismiss: () -> Void
    @State private var title = ""
    @State private var template: PaperTemplate
    @State private var tone: PaperTone
    @State private var landscape: Bool
    @State private var letter: Bool
    @State private var cover: Int

    init(prefs: LibraryPrefs, onCreate: @escaping (String, Paper, Bool, Bool, Int) -> Void, onDismiss: @escaping () -> Void) {
        self.onCreate = onCreate
        self.onDismiss = onDismiss
        _template = State(initialValue: prefs.paper.template)
        _tone = State(initialValue: prefs.paper.tone)
        _landscape = State(initialValue: prefs.landscape)
        _letter = State(initialValue: prefs.letterSize)
        _cover = State(initialValue: floorMod(prefs.cover, coverColors.count))
        #if DEBUG
        // The choices Android's picture of this dialog was taken with.
        if Snapshot.scene == "library-new-notebook-dialog" {
            _title = State(initialValue: "Optics")
            _template = State(initialValue: .grid)
            _tone = State(initialValue: .ivory)
            _landscape = State(initialValue: true)
            _cover = State(initialValue: 3)
        }
        #endif
    }

    private func create() {
        onCreate(title, Paper(template: template, tone: tone), landscape, letter, cover)
    }

    var body: some View {
        BanshoDialog(title: S.dialogNewNotebookTitle) {
            DialogScroll { choices }
        } actions: {
            TextAction(S.actionCancel, action: onDismiss)
            BanshoButton(S.actionCreate, weight: .primary, action: create)
        }
    }

    /// Each row lies across where there is room, as on a tablet. On a phone
    /// the sheets share the width, and what stood side by side stands in two rows.
    private var choices: some View {
        VStack(alignment: .leading, spacing: 18) {
            BanshoField(text: $title, placeholder: S.untitled, onDone: create)

            VStack(alignment: .leading, spacing: 8) {
                SectionLabel(S.dialogPaper)
                PaperChoices(template: $template, tone: tone)
            }

            ViewThatFits(in: .horizontal) {
                HStack(alignment: .top, spacing: 32) { colours }
                VStack(alignment: .leading, spacing: 18) { colours }
            }

            VStack(alignment: .leading, spacing: 8) {
                SectionLabel(S.dialogSize)
                ViewThatFits(in: .horizontal) {
                    WeightedRow(spacing: 12, weights: [1, 1.4]) { sizes }
                        // Narrower than this, its words would be cut short.
                        .frame(minWidth: 380)
                    VStack(spacing: 8) { sizes }
                }
            }
        }
    }

    @ViewBuilder
    private var colours: some View {
        VStack(alignment: .leading, spacing: 4) {
            SectionLabel(S.dialogPaperTone)
            HStack(spacing: 0) {
                ForEach(PaperTone.allCases, id: \.self) { option in
                    Swatch(color: Color(argb: option.argb), selected: option == tone, label: option.label, narrowest: 34) { tone = option }
                }
            }
        }
        VStack(alignment: .leading, spacing: 4) {
            SectionLabel(S.dialogCover)
            HStack(spacing: 0) {
                ForEach(coverColors.indices, id: \.self) { index in
                    Swatch(color: coverColors[index], selected: index == cover, label: S.coverColourLabel(index + 1), narrowest: 34) { cover = index }
                }
            }
        }
    }

    @ViewBuilder
    private var sizes: some View {
        ChoiceRow(options: [S.sizeA4, S.sizeLetter], selected: letter ? 1 : 0) { letter = $0 == 1 }
        ChoiceRow(options: [S.orientationPortrait, S.orientationLandscape], selected: landscape ? 1 : 0) { landscape = $0 == 1 }
    }
}

/// Lays its views side by side, sharing the width by weight, as Compose's `Modifier.weight` does.
struct WeightedRow: Layout {
    var spacing: CGFloat
    var weights: [CGFloat]

    private func widths(_ total: CGFloat, _ count: Int) -> [CGFloat] {
        let room = max(0, total - spacing * CGFloat(max(0, count - 1)))
        let sum = (0..<count).map { weights[safe: $0] ?? 1 }.reduce(0, +)
        return (0..<count).map { room * (weights[safe: $0] ?? 1) / max(sum, 0.0001) }
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? subviews.reduce(0) { $0 + $1.sizeThatFits(.unspecified).width } + spacing * CGFloat(max(0, subviews.count - 1))
        let each = widths(width, subviews.count)
        let height = zip(subviews, each).map { $0.sizeThatFits(ProposedViewSize(width: $1, height: nil)).height }.max() ?? 0
        return CGSize(width: width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        for (subview, width) in zip(subviews, widths(bounds.width, subviews.count)) {
            subview.place(at: CGPoint(x: x, y: bounds.minY), proposal: ProposedViewSize(width: width, height: bounds.height))
            x += width + spacing
        }
    }
}

/// The rulings a page can have, each a small sheet with its name, in one row:
/// at their full size where there is room, and sharing the width on a phone.
struct PaperChoices: View {
    @Binding var template: PaperTemplate
    let tone: PaperTone

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) { sheets(width: 54) }
            // Set out by the room about each sheet, so that the first and the last keep to the dialog's margins.
            HStack(spacing: 0) { sheets(width: nil) }.padding(.horizontal, -4)
        }
    }

    private func sheets(width: CGFloat?) -> some View {
        ForEach(PaperTemplate.allCases, id: \.self) { option in
            PaperChoice(template: option, tone: tone, selected: option == template, width: width) { template = option }
        }
    }
}

/// A small sheet showing a paper pattern, with its name under it.
private struct PaperChoice: View {
    let template: PaperTemplate
    let tone: PaperTone
    let selected: Bool
    /// How wide the sheet is, or nil to share the width of its row with the others.
    var width: CGFloat? = 54
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 6) {
                PaperSheet(template: template, tone: tone)
                    .padding(selected ? 4 : 0)
                    .aspectRatio(54 / 72, contentMode: .fit)
                    .frame(width: width)
                    .frame(maxWidth: 54)
                    .overlay {
                        // Unchosen, a hairline: white paper on a white dialog has no edge of its own.
                        Rectangle().strokeBorder(selected ? Tone.accent : Tone.line, lineWidth: selected ? 2 : 1)
                    }
                Text(template.label)
                    .font(BanshoType.note)
                    .foregroundStyle(selected ? Tone.ink : Tone.quiet)
                    .lineLimit(1)
                    // Never cut short: where the sheets share a narrow row, a long name may be a little wider than its sheet.
                    .fixedSize()
                    .frame(minWidth: 0, maxWidth: width == nil ? .infinity : nil)
            }
            .padding(4)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(template.label)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// The pattern of a paper on a small sheet: lines every 8, hairlines 1 wide.
private struct PaperSheet: View {
    let template: PaperTemplate
    let tone: PaperTone

    var body: some View {
        Canvas { context, size in
            context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(Color(argb: tone.argb)))
            let rule = Color(argb: tone.rulingArgb)
            let accent = Color(argb: tone.accentRulingArgb)
            let step: CGFloat = 8
            let hair: CGFloat = 1
            func line(_ a: CGPoint, _ b: CGPoint, _ color: Color, _ width: CGFloat) {
                var path = Path()
                path.move(to: a)
                path.addLine(to: b)
                context.stroke(path, with: .color(color), lineWidth: width)
            }
            switch template {
            case .blank:
                break
            case .ruled:
                var y = step * 1.6
                while y < size.height - step * 0.6 {
                    line(CGPoint(x: 0, y: y), CGPoint(x: size.width, y: y), rule, hair)
                    y += step
                }
            case .grid:
                for y in steps(size.height, step) { line(CGPoint(x: 0, y: y), CGPoint(x: size.width, y: y), rule, hair) }
                for x in steps(size.width, step) { line(CGPoint(x: x, y: 0), CGPoint(x: x, y: size.height), rule, hair) }
            case .dots:
                for y in steps(size.height, step) {
                    for x in steps(size.width, step) {
                        let r = hair * 0.9
                        context.fill(Path(ellipseIn: CGRect(x: x - r, y: y - r, width: r * 2, height: r * 2)), with: .color(accent))
                    }
                }
            case .cornell:
                // As the page itself has it: a title band, the cue column beside the notes, the summary.
                let head = step * 1.4
                let cue = size.width * 0.3
                let summary = size.height * 0.78
                var y = head + step
                while y < summary - step * 0.5 {
                    line(CGPoint(x: 0, y: y), CGPoint(x: size.width, y: y), rule, hair)
                    y += step
                }
                y = summary + step
                while y < size.height - step * 0.4 {
                    line(CGPoint(x: 0, y: y), CGPoint(x: size.width, y: y), rule, hair)
                    y += step
                }
                line(CGPoint(x: 0, y: head), CGPoint(x: size.width, y: head), accent, hair * 1.5)
                line(CGPoint(x: cue, y: head), CGPoint(x: cue, y: summary), accent, hair * 1.5)
                line(CGPoint(x: 0, y: summary), CGPoint(x: size.width, y: summary), accent, hair * 1.5)
            }
        }
    }

    /// Evenly spaced places across `extent`, centred, with at least half a step
    /// of margin at both ends so no mark is cut by the edge.
    private func steps(_ extent: CGFloat, _ step: CGFloat) -> [CGFloat] {
        let count = Int((extent - step) / step) + 1
        let first = (extent - CGFloat(count - 1) * step) / 2
        return (0..<max(0, count)).map { first + CGFloat($0) * step }
    }
}

// MARK: - Questions and places

/// A dialog that asks before something that cannot be undone.
struct ConfirmDialog: View {
    let title: String
    let text: String
    let confirm: String
    var danger = true
    let onConfirm: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        BanshoDialog(title: title) {
            Text(text).font(BanshoType.body).foregroundStyle(Tone.body).lineBox(21, size: 15)
        } actions: {
            TextAction(S.actionCancel, action: onDismiss)
            BanshoButton(confirm, weight: danger ? .danger : .primary, action: onConfirm)
        }
    }
}

/// Where something can be moved: the top of the library, then every folder as
/// a tree, each inside the one it lives in. Where it is now is ticked. A
/// folder cannot go into itself or into a folder inside it, so those are
/// shown, to keep the tree whole, but cannot be chosen.
struct MoveDialog: View {
    let folders: [Folder]
    /// The folder it is in now, or nil at the top of the library.
    let current: String?
    /// The folders it cannot be moved into.
    let excluded: Set<String>
    let onMove: (String?) -> Void
    let onDismiss: () -> Void

    var body: some View {
        let tree = folderTree(folders)
        let here = current.flatMap { id in folders.contains { $0.id == id } ? id : nil }
        BanshoDialog(title: S.dialogMoveTitle) {
            DialogScroll(most: 360) {
                VStack(spacing: 0) {
                    PlaceRow(name: S.folderTopLevel, depth: 0, chosen: here == nil, enabled: true) {
                        IconView(.home, size: 22, color: Tone.body)
                    } action: {
                        onMove(nil)
                    }
                    ForEach(tree, id: \.folder.id) { node in
                        PlaceRow(name: node.folder.name, depth: node.depth, chosen: node.folder.id == here, enabled: !excluded.contains(node.folder.id)) {
                            FolderMark(tint: node.folder.tint)
                        } action: {
                            onMove(node.folder.id)
                        }
                    }
                }
            }
        } actions: {
            TextAction(S.actionCancel, action: onDismiss)
        }
    }
}

/// Past this depth a folder is set in no further, so a deep tree still fits its dialog.
private let maxShownDepth = 5

/// One place in the move dialog, set in by how deep it lies.
private struct PlaceRow<Icon: View>: View {
    let name: String
    let depth: Int
    let chosen: Bool
    let enabled: Bool
    @ViewBuilder let icon: () -> Icon
    let action: () -> Void

    var body: some View {
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                AnyView(
                    HStack(spacing: 0) {
                        // A place that cannot be chosen is drawn faint, its folder as well as its name.
                        icon()
                            .frame(width: 22, height: 22)
                            .opacity(enabled || chosen ? 1 : 0.4)
                        Color.clear.frame(width: 12, height: 1)
                        Text(name)
                            .font(BanshoType.action)
                            .foregroundStyle(chosen ? Tone.accent : (enabled ? Tone.ink : Tone.quiet.opacity(0.6)))
                            .lineLimit(1)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        if chosen {
                            Color.clear.frame(width: 12, height: 1)
                            IconView(.check, size: 20, color: Tone.accent)
                        }
                    }
                    .padding(.leading, 4 + 22 * CGFloat(min(depth, maxShownDepth)))
                    .padding(.trailing, 4)
                    .frame(minHeight: 48)
                    .background(pressed && enabled && !chosen ? Tone.field : .clear, in: RoundedRectangle(cornerRadius: Corners.control))
                    .contentShape(Rectangle())
                )
            })
            .disabled(!enabled || chosen)
            .accessibilityLabel(name)
            .accessibilityAddTraits(chosen ? .isSelected : [])
    }
}

/// A small folder in a folder's own colours: its back board with the tab, and its front.
struct FolderMark: View {
    let tint: FolderTint

    var body: some View {
        Canvas { context, size in
            let w = size.width
            let h = size.height
            let round = w * 0.12
            context.fill(Path(roundedRect: CGRect(x: w * 0.08, y: h * 0.2, width: w * 0.84, height: h * 0.62), cornerRadius: round), with: .color(tint.back))
            context.fill(Path(roundedRect: CGRect(x: w * 0.08, y: h * 0.14, width: w * 0.36, height: h * 0.2), cornerRadius: round), with: .color(tint.back))
            context.fill(Path(roundedRect: CGRect(x: w * 0.08, y: h * 0.34, width: w * 0.84, height: h * 0.48), cornerRadius: round), with: .color(tint.front))
        }
    }
}

// MARK: - Licences

/// The licences: the app's own, and the notices of the work by others that it
/// includes, read from the copy the app carries.
struct LicencesDialog: View {
    let onDismiss: () -> Void
    @State private var paragraphs: [(heading: Bool, text: String)] = []

    var body: some View {
        BanshoDialog(title: S.libraryLicences) {
            DialogScroll(most: 480) {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(paragraphs.indices, id: \.self) { index in
                        let paragraph = paragraphs[index]
                        Text(paragraph.text)
                            .font(paragraph.heading ? .system(size: 15, weight: .semibold) : BanshoType.note)
                            .foregroundStyle(paragraph.heading ? Tone.ink : Tone.body)
                            .lineBox(paragraph.heading ? 20 : 17, size: paragraph.heading ? 15 : 13, weight: paragraph.heading ? .semibold : .regular)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.top, paragraph.heading ? 14 : 8)
                    }
                }
            }
        } actions: {
            TextAction(S.actionClose, color: Tone.ink, action: onDismiss)
        }
        .task {
            let lines = Bundle.main.url(forResource: "THIRD_PARTY_NOTICES", withExtension: "md")
                .flatMap { try? String(contentsOf: $0, encoding: .utf8) }?
                .components(separatedBy: .newlines) ?? []
            paragraphs = noticeParagraphs(lines)
        }
    }
}

/// The notices file is Markdown, wrapped by hand: its lines are joined back
/// into paragraphs, its headings set apart (the title, which the dialog
/// shows, left out), list items started on their own and quotes shown as
/// plain text.
func noticeParagraphs(_ lines: [String]) -> [(heading: Bool, text: String)] {
    var out: [(heading: Bool, text: String)] = []
    var current = ""
    func flush() {
        let trimmed = current.trimmingCharacters(in: .whitespaces)
        if !trimmed.isEmpty { out.append((false, trimmed)) }
        current = ""
    }
    for raw in lines {
        let line = String(raw.reversed().drop(while: \.isWhitespace).reversed())
        let bare = String(line.drop(while: { $0 == ">" || $0 == " " }))
        if line.hasPrefix("# ") {
            flush()
        } else if line.hasPrefix("#") {
            flush()
            out.append((true, String(line.drop(while: { $0 == "#" || $0 == " " }))))
        } else if bare.isEmpty {
            flush()
        } else if bare.hasPrefix("- ") {
            flush()
            current = "\u{2022} " + bare.dropFirst(2)
        } else {
            if !current.isEmpty { current += " " }
            current += bare
        }
    }
    flush()
    return out.map { ($0.heading, $0.text.replacingOccurrences(of: "`", with: "")) }
}

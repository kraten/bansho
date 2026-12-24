import BanshoModel
import SwiftUI

// The editor's chrome, as Android's ui/editor/EditorScreen.kt draws it: the
// writing surface from edge to edge, small white bars floating over its upper
// corners, and the tool tray floating at its foot.

/// How far down from the top of the canvas the floating bars reach on a wide screen. Pages start below this.
let editorBarReach: CGFloat = 68
/// Narrower than this, the bars do not fit on one line: the lasso, undo and redo go on a second.
let barsOnOneLine: CGFloat = 560
/// How far down the floating bars reach on a screen this wide: one line of them, or two.
func editorBarReach(width: CGFloat) -> CGFloat { width < barsOnOneLine ? editorBarReach + 56 : editorBarReach }
/// At this width and over there is room for the zoom note beside the tray.
private let zoomNoteBesideTray: CGFloat = 960

struct EditorScreen<Canvas: View>: View {
    @Bindable var editor: EditorModel
    @ViewBuilder var canvas: () -> Canvas
    @State private var pagesOpen = Snapshot.scene("editor-pages") || Snapshot.scene("editor-page-menu") || Snapshot.scene("editor-paper-dialog") || Snapshot.scene("notebook-pages")
    @State private var renaming = false
    @State private var paperDialog = false

    var body: some View {
        let ready = editor.status == .ready
        GeometryReader { window in
            let barReach = editorBarReach(width: window.size.width)
            ZStack(alignment: .top) {
                Tone.canvas.ignoresSafeArea()
                if editor.status == .missing {
                    MissingNotebook(onBack: editor.back)
                } else {
                    ZStack {
                        canvas()
                        VStack {
                            if editor.saveFailed {
                                Notice(text: S.editorSaveFailed, fill: Tone.danger)
                            } else if editor.fetchingPreview {
                                Notice(text: S.insertFetching, fill: Tone.ink)
                            }
                            Spacer()
                        }
                        .padding(.top, barReach)
                        if editor.zoomPercent != 100 && !editor.focused {
                            // Beside the tray where the screen is wide enough for both, otherwise above it.
                            let beside = editor.locked || window.size.width >= zoomNoteBesideTray
                            ZoomNote(percent: editor.zoomPercent, onReset: editor.fitWidth)
                                .padding(.bottom, beside ? 4 : TrayMetrics.reachWithMenu)
                                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
                        }
                        if !editor.locked, !editor.focused, let selection = editor.selection {
                            SelectionBar(
                                selection: selection,
                                canvas: window.size,
                                editor: editor,
                                topReserve: barReach,
                                bottomReserve: TrayMetrics.reachWithMenu
                            )
                        }
                        // Locked, the tray goes down out of sight and a note says why the pen no longer writes.
                        VStack {
                            Spacer()
                            if ready && editor.locked && !editor.focused {
                                LockedNote { editor.setLocked(false) }
                                    .padding(.bottom, 20)
                                    .transition(.move(edge: .bottom).combined(with: .offset(y: 60)))
                            }
                        }
                        .animation(.timingCurve(0.4, 0, 0.2, 1, duration: 0.26), value: editor.locked)
                        VStack {
                            Spacer()
                            if ready && !editor.locked && !editor.typing && !editor.focused {
                                ToolTray(
                                    tools: $editor.tools,
                                    onSticker: editor.placeSticker,
                                    onClearPage: { editor.clearPage(editor.currentPage) },
                                    onPicture: editor.addPicture,
                                    onWeb: editor.addWeb,
                                    onTable: editor.addTable
                                )
                                .transition(.move(edge: .bottom))
                            }
                        }
                        .animation(.timingCurve(0.4, 0, 0.2, 1, duration: 0.26), value: ready && !editor.locked && !editor.typing && !editor.focused)
                    }
                }
                // The bars rise out of sight while the page has the screen to itself, and come back down.
                VStack {
                    if !editor.focused {
                        EditorBars(
                            editor: editor,
                            width: window.size.width,
                            onPages: { pagesOpen = true },
                            onRename: { renaming = true },
                            onChangePaper: { paperDialog = true }
                        )
                        .transition(.move(edge: .top).combined(with: .offset(y: -40)))
                    }
                    Spacer()
                }
                .animation(.timingCurve(0.4, 0, 0.2, 1, duration: 0.24), value: editor.focused)
            }
        }
        .pagesOverview(isPresented: Binding(get: { pagesOpen && ready }, set: { pagesOpen = $0 }), editor: editor) { page in
            editor.pagePicture(page).map { AnyView(Image(decorative: $0, scale: 1).resizable()) }
        }
        .banshoDialog(isPresented: $renaming) {
            NameDialog(
                title: S.dialogRenameTitle,
                initial: editor.title,
                placeholder: S.untitled,
                confirm: S.actionSave,
                onConfirm: { name in
                    renaming = false
                    editor.rename(name)
                },
                onDismiss: { renaming = false }
            )
        }
        .pagePaperDialog(isPresented: $paperDialog, editor: editor)
        .banshoDialog(isPresented: Binding(get: { editor.pictureFailure != nil }, set: { if !$0 { editor.pictureFailure = nil } })) {
            NoticeDialog(title: S.pictureFailedTitle, text: editor.pictureFailure ?? "") { editor.pictureFailure = nil }
        }
        // Writing cannot be stopped half way, so there is nothing to put away.
        .banshoDialog(isPresented: Binding(get: { editor.exporting != nil }, set: { _ in }), dismissOnOutside: false) {
            ExportingDialog(editor: editor)
        }
        .banshoDialog(isPresented: Binding(get: { editor.exportNotice != nil }, set: { if !$0 { editor.exportNotice = nil } })) {
            NoticeDialog(title: S.exportTitle, text: editor.exportNotice ?? "") { editor.exportNotice = nil }
        }
    }
}

// MARK: - The bars

/// The small bars that float over the top of the page: the way back, the
/// pages and where one is among them, and on the far side the page's paper
/// and everything else. Settings for the page sit up here; what goes on the
/// page is in the tray at the foot.
private struct EditorBars: View {
    @Bindable var editor: EditorModel
    let width: CGFloat
    let onPages: () -> Void
    let onRename: () -> Void
    let onChangePaper: () -> Void

    var body: some View {
        let ready = editor.status == .ready
        // Selecting and taking back act on the notebook, not on one tool, so they sit up here.
        let editing = ready && !editor.locked
        let oneLine = width >= barsOnOneLine
        VStack(alignment: .trailing, spacing: 8) {
            HStack(spacing: 8) {
                FloatingBar { IconAction(.back, label: S.editorBackToLibrary, action: editor.back) }
                if ready {
                    FloatingBar {
                        IconAction(.grid, label: S.editorPages, action: onPages)
                        if !editor.locked {
                            IconAction(.addPage, label: S.editorAddPage) { editor.addPage(after: editor.currentPage) }
                        }
                        Text(S.editorPageIndicator(editor.currentPage + 1, editor.pages.count))
                            .font(BanshoType.note)
                            .foregroundStyle(Tone.quiet)
                            .lineLimit(1)
                            .padding(.leading, 4)
                            .padding(.trailing, 16)
                    }
                }
                Spacer(minLength: 0)
                if ready {
                    FloatingBar {
                        // Selecting and taking back first, then what is set for the page and the notebook.
                        if editing && oneLine {
                            EditActions(editor: editor)
                            BarRule()
                        }
                        if !editor.locked, let page = editor.pages[safe: editor.currentPage] {
                            PaperButton(paper: page.paper) { paper in editor.setPaper(editor.currentPage, paper) }
                        }
                        IconAction(
                            editor.locked ? .lock : .lockOpen,
                            label: editor.locked ? S.editorUnlock : S.editorLock,
                            active: editor.locked
                        ) { editor.setLocked(!editor.locked) }
                        MoreMenu(editor: editor, onRename: onRename, onChangePaper: onChangePaper)
                    }
                }
            }
            // On a narrow screen they take a line of their own, under the rest at the right.
            if editing && !oneLine {
                FloatingBar { EditActions(editor: editor) }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
    }
}

/// The lasso, undo and redo. The lasso is picked up like a pen, and shows it
/// is in hand: a tap with it picks up the thing under it, a loop drawn with
/// it picks up what it goes round. Touched again, it is put down and the tool
/// held before comes back. The page is moved by fingers, whatever tool is in hand.
private struct EditActions: View {
    @Bindable var editor: EditorModel
    @State private var before: Tool = .pen

    var body: some View {
        let holding = editor.tools.tool == .lasso
        IconAction(.lasso, label: S.toolLasso, active: holding) {
            if holding {
                editor.tools.tool = before
            } else {
                before = editor.tools.tool
                editor.tools.tool = .lasso
            }
        }
        IconAction(.undo, label: S.editorUndo, enabled: editor.canUndo, action: editor.undo)
        IconAction(.redo, label: S.editorRedo, enabled: editor.canRedo, action: editor.redo)
    }
}

/// A short rule with round ends between two groups of a bar: the edits, and the page and notebook.
struct BarRule: View {
    var body: some View {
        RoundedRectangle(cornerRadius: 1)
            .fill(Tone.line)
            .frame(width: 1.5, height: 22)
            .padding(.horizontal, 4)
    }
}

/// The page's paper: a sheet that lets down the card of colours and rulings for the page in view.
private struct PaperButton: View {
    let paper: Paper
    let onPaper: (Paper) -> Void
    @State private var open = Snapshot.scene("editor-menu-paper")

    var body: some View {
        IconAction(.paper, label: S.trayPaper, active: open) { open.toggle() }
            .paperCard(isPresented: $open, paper: paper, onPaper: onPaper)
    }
}

private struct MoreMenu: View {
    @Bindable var editor: EditorModel
    let onRename: () -> Void
    let onChangePaper: () -> Void
    @State private var open = Snapshot.scene("editor-more-menu")

    var body: some View {
        IconAction(.more, label: S.menuEditorMore) { open = true }
            .banshoMenu(isPresented: $open, edge: .trailing) {
                // What this is: the notebook's name and how long it runs.
                VStack(alignment: .leading, spacing: 0) {
                    Text(editor.title)
                        .font(BanshoType.name)
                        .foregroundStyle(Tone.ink)
                        .lineLimit(2)
                    Text(S.libraryPageCount(editor.pages.count))
                        .font(BanshoType.note)
                        .foregroundStyle(Tone.quiet)
                }
                .frame(maxWidth: 260, alignment: .leading)
                .padding(.horizontal, 16)
                .padding(.top, 8)
                .padding(.bottom, 10)
                Rectangle().fill(Tone.line).frame(height: 1)
                BanshoMenuItem(S.notebookRename, icon: .edit, action: onRename)
                BanshoMenuItem(S.menuExportPdf, icon: .share, action: editor.exportPdf)
                BanshoMenuItem(S.menuFitWidth, icon: .fitWidth, action: editor.fitWidth)
                BanshoMenuItem(S.menuPaper, icon: .paper, enabled: !editor.locked, action: onChangePaper)
                SectionLabel(S.menuViewTitle)
                    .padding(.horizontal, 16)
                    .padding(.top, 10)
                    .padding(.bottom, 2)
                BanshoMenuItem(S.menuViewVertical, icon: .viewVertical, checked: editor.pageFlow == .vertical) {
                    editor.setPageFlow(.vertical)
                }
                BanshoMenuItem(S.menuViewHorizontal, icon: .viewHorizontal, checked: editor.pageFlow == .horizontal) {
                    editor.setPageFlow(.horizontal)
                }
                SectionLabel(S.menuFingerTitle)
                    .padding(.horizontal, 16)
                    .padding(.top, 10)
                    .padding(.bottom, 2)
                BanshoMenuItem(S.menuFingerAuto, icon: .stylus, checked: editor.tools.fingerMode == .auto) {
                    editor.tools.fingerMode = .auto
                }
                BanshoMenuItem(S.menuFingerDraw, icon: .scribble, checked: editor.tools.fingerMode == .draw) {
                    editor.tools.fingerMode = .draw
                }
                BanshoMenuItem(S.menuFingerNavigate, icon: .pan, checked: editor.tools.fingerMode == .navigate) {
                    editor.tools.fingerMode = .navigate
                }
            }
    }
}

// MARK: - Over the canvas

/// The note at the foot of a locked notebook: why the pen no longer writes, and the way to let it.
private struct LockedNote: View {
    let onUnlock: () -> Void

    var body: some View {
        HStack(spacing: 0) {
            IconView(.lock, size: 18, color: Tone.body)
            Spacer().frame(width: 10)
            Text(S.editorLockedNote).font(BanshoType.action).foregroundStyle(Tone.ink).lineLimit(1)
            Spacer().frame(width: 6)
            TextAction(S.editorUnlockShort, color: Tone.accent, action: onUnlock)
        }
        .padding(.leading, 16)
        .padding(.trailing, 4)
        .frame(minHeight: 48)
        .background(Capsule().fill(Tone.surface).floatShadow())
        .overlay(Capsule().strokeBorder(Tone.line, lineWidth: 1))
    }
}

/// Shown while zoomed. Tapping it returns to the natural page width.
private struct ZoomNote: View {
    let percent: Int
    let onReset: () -> Void

    var body: some View {
        Text(S.editorZoom(percent))
            .font(BanshoType.note)
            .foregroundStyle(Tone.ink)
            .padding(.horizontal, 14)
            .frame(minHeight: 40)
            .background(Tone.surface, in: RoundedRectangle(cornerRadius: Corners.control))
            .contentShape(Rectangle())
            .onTapGesture(perform: onReset)
            .accessibilityLabel(S.zoomReset(percent))
            .accessibilityAddTraits(.isButton)
            .padding(12)
    }
}

/// A short line at the top of the canvas: saving failed, or a preview is being fetched.
private struct Notice: View {
    let text: String
    let fill: Color

    var body: some View {
        Text(text)
            .font(BanshoType.body)
            .foregroundStyle(Tone.canvas)
            .padding(.horizontal, 18)
            .padding(.vertical, 12)
            .frame(maxWidth: 520)
            .background(fill, in: RoundedRectangle(cornerRadius: Corners.control))
            .fixedSize(horizontal: false, vertical: true)
            .padding(12)
    }
}

private struct MissingNotebook: View {
    let onBack: () -> Void

    var body: some View {
        VStack(spacing: 20) {
            Text(S.editorMissing).font(BanshoType.title).foregroundStyle(Tone.ink)
            BanshoButton(S.editorBackToLibrary, weight: .primary, action: onBack)
        }
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

/// Says which page is being written while a notebook is written out as a PDF.
private struct ExportingDialog: View {
    let editor: EditorModel

    var body: some View {
        let now = editor.exporting ?? ExportProgress(done: 0, total: 0)
        WorkingDialog(
            title: S.exportTitle,
            text: S.exportWorking(max(now.done, 1), now.total),
            done: now.total == 0 ? 0 : Double(now.done) / Double(now.total)
        )
    }
}

/// A dialog that says one thing and closes.
struct NoticeDialog: View {
    let title: String
    let text: String
    let onClose: () -> Void

    var body: some View {
        BanshoDialog(title: title) {
            Text(text).font(BanshoType.body).foregroundStyle(Tone.body)
        } actions: {
            TextAction(S.actionClose, color: Tone.ink, action: onClose)
        }
    }
}

/// A dialog asking for a name: the notebook's, a folder's.
struct NameDialog: View {
    let title: String
    let initial: String
    let placeholder: String
    let confirm: String
    let onConfirm: (String) -> Void
    let onDismiss: () -> Void
    @State private var text: String = ""
    @State private var started = false

    var body: some View {
        BanshoDialog(title: title) {
            BanshoField(text: $text, placeholder: placeholder, onDone: { onConfirm(text.trimmingCharacters(in: .whitespaces)) })
                .onAppear {
                    if !started {
                        text = initial
                        started = true
                    }
                }
        } actions: {
            TextAction(S.actionCancel, action: onDismiss)
            BanshoButton(confirm, weight: .primary) { onConfirm(text.trimmingCharacters(in: .whitespaces)) }
        }
    }
}

extension Array {
    subscript(safe index: Int) -> Element? { indices.contains(index) ? self[index] : nil }
}

import BanshoModel
import SwiftUI

/// A notebook open in the editor: its chrome's state and its session over
/// the device's library, with the tools, the page flow and the lock read
/// from and kept in the settings, as Android's `EditorViewModel` does.
struct EditorHost: View {
    let notebookId: String
    let onBack: () -> Void
    @State private var editor: EditorModel
    @State private var session: EditorSession

    init(notebookId: String, library: DeviceLibrary, onBack: @escaping () -> Void) {
        self.notebookId = notebookId
        self.onBack = onBack
        let session = EditorSession(storage: FolderNotebookStorage(notebookId: notebookId, library: library))
        session.open()
        let editor = EditorModel()
        editor.tools = SettingsStore.loadTools()
        editor.pageFlow = SettingsStore.pageFlow
        editor.locked = SettingsStore.isLocked(notebookId)
        editor.title = session.title
        editor.status = switch session.status {
        case .ready: .ready
        case .missing: .missing
        case .loading: .loading
        }
        editor.onToolsSaved = { SettingsStore.saveTools($0) }
        editor.onLockSaved = { SettingsStore.setLocked(notebookId, $0) }
        editor.onPageFlowSaved = { SettingsStore.pageFlow = $0 }
        editor.onBack = onBack
        editor.onExport = { [weak editor, weak session] in
            guard let editor, let session else { return }
            let pages = session.pages
            let painter = ElementPainter(pictures: CanvasPictures(read: { [weak session] hash in session?.storage.file(hash) }))
            let result = PdfExporter.export(title: session.title, sizes: pages.map(\.size)) { context, index in
                let page = pages[index]
                painter.drawPage(page, elements: session.elements(page.id), in: context)
            }
            switch result {
            case let .done(url, _): editor.shareFile = url
            case .failed: editor.exportNotice = S.exportFailed
            }
        }
        _editor = State(initialValue: editor)
        _session = State(initialValue: session)
    }

    var body: some View {
        let sharing = Binding(get: { editor.shareFile.map(SharedFile.init) }, set: { editor.shareFile = $0?.url })
        EditorScreen(editor: editor) {
            GeometryReader { box in
                EditorCanvas(
                    editor: editor,
                    session: session,
                    topInset: editorBarReach(width: box.size.width),
                    bottomReserve: TrayMetrics.reachWithMenu
                )
                .ignoresSafeArea()
            }
        }
        .onAppear {
            #if DEBUG
            if Snapshot.scene == "notebook-export" {
                editor.exportPdf()
                print("exported \(editor.shareFile?.path ?? "nothing")")
            }
            #endif
        }
        .sheet(item: sharing) { file in
            ShareSheet(items: [file.url])
        }
    }
}

/// A file offered to other apps.
struct SharedFile: Identifiable {
    let url: URL
    var id: URL { url }
}

/// The system's share sheet, for a PDF written out.
struct ShareSheet: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

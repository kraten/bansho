import BanshoModel
import SwiftUI

/// A notebook open in the editor: its chrome's state and its session over
/// the device's library, with the tools, the page flow and the lock read
/// from and kept in the settings, as Android's `EditorViewModel` does.
struct EditorHost: View {
    let notebookId: String
    let onBack: () -> Void
    /// Another device changed this notebook: the host opens it afresh.
    let onRemoteChange: (Tool) -> Void
    @State private var editor: EditorModel
    @State private var session: EditorSession
    @State private var listening: UUID?
    @State private var reloading = false

    /// The page each notebook was last on in this run of the app, so opening it afresh returns there.
    private static var pageMemory: [String: Int] = [:]

    /// `holding` is the tool in hand: nothing, but for a notebook opened afresh under someone using it.
    init(notebookId: String, library: DeviceLibrary, holding: Tool = .hand, onBack: @escaping () -> Void, onRemoteChange: @escaping (Tool) -> Void = { _ in }) {
        self.notebookId = notebookId
        self.onBack = onBack
        self.onRemoteChange = onRemoteChange
        let session = EditorSession(storage: FolderNotebookStorage(notebookId: notebookId, library: library))
        session.open()
        let editor = EditorModel()
        editor.tools = SettingsStore.loadTools()
        editor.tools.tool = holding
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
            guard let editor, let session, editor.exporting == nil else { return }
            editor.exporting = ExportProgress(done: 0, total: session.pages.count)
            Task {
                let result = await Self.export(session) { done, total in editor.exporting = ExportProgress(done: done, total: total) }
                editor.exporting = nil
                switch result {
                case let .done(url, _): editor.shareFile = url
                case .failed: editor.exportNotice = S.exportFailed
                }
            }
        }
        _editor = State(initialValue: editor)
        _session = State(initialValue: session)
    }

    /// Writes the notebook's pages as they are now, with the PDF pages they stand on.
    static func export(_ session: EditorSession, progress: (Int, Int) -> Void = { _, _ in }) async -> PdfExporter.Result {
        let pages = session.pages
        let painter = ElementPainter(pictures: CanvasPictures(read: { [weak session] hash in session?.storage.file(hash) }))
        // Opened once each: what the pages of one PDF share, its letters above all, is then written once.
        var documents: [String: CGPDFDocument] = [:]
        func ground(_ pdf: PdfRef) -> PdfGround? {
            if documents[pdf.blobHash] == nil {
                documents[pdf.blobHash] = session.storage.fileURL(pdf.blobHash).flatMap { CGPDFDocument($0 as CFURL) }
            }
            return documents[pdf.blobHash]?.page(at: pdf.pageIndex + 1).map { .page($0) }
        }
        return await PdfExporter.export(title: session.title, sizes: pages.map(\.size), draw: { context, index in
            let page = pages[index]
            painter.drawPage(page, elements: session.elements(page.id), in: context, pdf: page.pdf.flatMap(ground))
        }, progress: progress)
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
        .onChange(of: editor.currentPage) { _, page in Self.pageMemory[notebookId] = page }
        .task {
            // Opened afresh after another device's changes: back to the page it was on.
            if let page = Self.pageMemory[notebookId], page > 0 {
                try? await Task.sleep(for: .milliseconds(80))
                editor.goToPage(page)
            }
        }
        .onAppear { listening = CloudSync.shared.listen { incoming in arrived(incoming) } }
        .onDisappear { listening.map(CloudSync.shared.stopListening) }
        .onAppear {
            #if DEBUG
            if Snapshot.scene == "notebook-export" {
                Task {
                    editor.exportPdf()
                    while editor.exporting != nil { try? await Task.sleep(for: .milliseconds(20)) }
                    print("exported \(editor.shareFile?.path ?? "nothing")")
                }
            }
            #endif
        }
        .sheet(item: sharing) { file in
            ShareSheet(items: [file.url])
        }
    }
}

extension EditorHost {
    /// What another device sent while the notebook is open: its settings are
    /// taken in at once, a picture or PDF shows where it was missing, and
    /// changes to this notebook open it afresh once the person has stopped
    /// writing for a moment, so nothing is lost under the pen.
    @MainActor
    private func arrived(_ incoming: Incoming) {
        if !incoming.settings.isEmpty {
            var tools = SettingsStore.loadTools()
            // The tool in hand stays this device's own.
            tools.tool = editor.tools.tool
            tools.stylusSeen = editor.tools.stylusSeen
            editor.tools = tools
            if editor.pageFlow != SettingsStore.pageFlow {
                editor.pageFlow = SettingsStore.pageFlow
                editor.canvas?.pageFlowChanged()
            }
            if editor.locked != SettingsStore.isLocked(notebookId) {
                editor.locked = SettingsStore.isLocked(notebookId)
                editor.canvas?.lockChanged()
            }
        }
        if let files = incoming.files[notebookId] { editor.canvas?.filesArrived(files) }
        guard incoming.notebooks.contains(notebookId), !reloading else { return }
        reloading = true
        Task { @MainActor in
            while editor.typing || Date().timeIntervalSince(CloudSync.shared.lastLocalChange) < 3 {
                try? await Task.sleep(for: .seconds(1))
            }
            onRemoteChange(editor.tools.tool)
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

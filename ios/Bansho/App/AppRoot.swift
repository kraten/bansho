import BanshoModel
import SwiftUI

/// The window's content: the screen in force, with the layer for menus,
/// cards and dialogs laid over it.
struct AppRoot: View {
    @State private var overlays = Overlays()
    @State private var editor: EditorModel? = Snapshot.scene("editor") ? DemoEditor.make() : nil
    @State private var session: EditorSession? = Snapshot.scene("editor") ? DemoEditor.session() : nil
    @State private var library = LibraryStore.forApp()
    /// The notebook open in the editor, or nil for the library.
    @State private var opened: String? = Snapshot.scene("notebook") ? DemoEditor.seededNotebook() : nil

    var body: some View {
        Group {
            if let opened {
                EditorHost(notebookId: opened, library: DeviceLibrary.shared) {
                    self.opened = nil
                    // What was written, and any new name, show on the shelf.
                    library.load()
                }
                .id(opened)
            } else if let editor, let session {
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
            } else {
                ArtGalleryGate {
                    LibraryScreen(store: library, onOpen: { opened = $0 }, firstPage: LibraryScenes.firstPage(library))
                }
                .iconGalleryIfAsked()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .overlay { OverlayHost() }
        .coordinateSpace(.named(rootSpace))
        .environment(overlays)
        .preferredColorScheme(Snapshot.forcedScheme ?? library.appearance.scheme)
    }
}

/// A notebook to show the editor with before the canvas and the library are in.
@MainActor
enum DemoEditor {
    static func make() -> EditorModel {
        let model = EditorModel()
        model.status = .ready
        model.title = "Organic Chemistry"
        model.pages = (1...5).map { PageInfo(id: "p\($0)", number: $0, paper: .default, size: .a4, version: 0) }
        model.currentPage = 1
        model.canUndo = true
        return model
    }

    /// A notebook in the device's library (BANSHO_HOME in a snapshot run), made if there is none.
    static func seededNotebook() -> String {
        let library = DeviceLibrary.shared
        if let first = library.liveNotebooks.first { return first.id }
        let now = HlcClock.systemMillis()
        let notebook = Notebook(id: Ids.next(), title: "Organic Chemistry", folderId: nil, cover: 0, paper: .default,
                                pageSize: .a4, favorite: false, createdAt: now, updatedAt: now, openedAt: now, trashedAt: nil)
        library.saveNotebook(notebook)
        library.savePage(Page(id: Ids.next(), notebookId: notebook.id, orderKey: OrderKey.first, size: .a4, paper: .default, pdf: nil))
        return notebook.id
    }

    static func session() -> EditorSession {
        let pages = (1...5).map { SessionPage(id: "p\($0)", orderKey: "m\($0)", size: .a4, paper: .default) }
        let session = EditorSession(storage: MemoryNotebook(title: "Organic Chemistry", pages: pages))
        session.open()
        return session
    }
}

/// A page of ruled paper, standing in for the canvas.
struct DemoPages: View {
    var body: some View {
        GeometryReader { box in
            let width = min(box.size.width * 0.433, 554)
            let scale = width / 595
            Canvas { context, size in
                let left = (size.width - width) / 2
                let page = CGRect(x: left, y: 15, width: width, height: 842 * scale)
                context.fill(Path(page), with: .color(.white))
                var y: CGFloat = 72
                while y <= 842 - 36 {
                    var line = Path()
                    line.move(to: CGPoint(x: page.minX, y: page.minY + y * scale))
                    line.addLine(to: CGPoint(x: page.maxX, y: page.minY + y * scale))
                    context.stroke(line, with: .color(Color(argb: 0xFFCB_D3CE)), lineWidth: 1)
                    y += 24
                }
            }
        }
    }
}

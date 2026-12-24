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
    /// How many times the open notebook was opened afresh after another device changed it.
    @State private var reopened = 0
    /// The tool that was in hand then, which stays there.
    @State private var holding: Tool = .hand
    @State private var listening: UUID?

    var body: some View {
        Group {
            if let opened {
                EditorHost(notebookId: opened, library: DeviceLibrary.shared, holding: holding, onBack: {
                    self.opened = nil
                    holding = .hand
                    // What was written, and any new name, show on the shelf.
                    library.load()
                }, onRemoteChange: { tool in
                    holding = tool
                    reopened += 1
                })
                .id("\(opened)#\(reopened)")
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
            } else if Snapshot.scene("canvas-") {
                #if DEBUG
                CanvasGallery(name: String((Snapshot.scene ?? "").dropFirst("canvas-".count)))
                #endif
            } else {
                ArtGalleryGate {
                    LibraryScreen(store: library, onOpen: { opened = $0 }, firstPage: LibraryScenes.firstPage(library) ?? { AnyView(FirstPageView(notebookId: $0)) })
                }
                .iconGalleryIfAsked()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .onAppear {
            // What another device sent shows on the shelf: new notebooks, names, first pages and choices.
            guard listening == nil else { return }
            listening = CloudSync.shared.listen { incoming in
                FirstPages.shared.refresh(incoming.notebooks)
                FirstPages.shared.filesArrived(incoming.files)
                guard incoming.hasRows else { return }
                library.load()
                library.reloadPrefs()
            }
        }
        .overlay { OverlayHost() }
        .coordinateSpace(.named(rootSpace))
        .environment(overlays)
        .environment(LibraryScenes.cloud ?? CloudSync.shared)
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
        PanelScenes.prepare(model)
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
        let page = Page(id: Ids.next(), notebookId: notebook.id, orderKey: OrderKey.first, size: .a4, paper: .default, pdf: nil)
        library.savePage(page)
        library.saveElements(handwriting(on: page.id), on: page.id, in: notebook.id)
        return notebook.id
    }

    /// Eight lines of wavy writing on the rules, like the page in Android's renders.
    static func handwriting(on pageId: String) -> [PageElement] {
        let lengths: [Float] = [250, 290, 330, 235, 190, 190, 210, 200]
        return lengths.enumerated().compactMap { line, length in
            let baseline = 72 + 24 * Float(line + 1) - 6
            var x: [Float] = [], y: [Float] = [], t: [Int32] = [], pressure: [Float] = []
            var step: Float = 0
            while step <= length {
                x.append(60 + step)
                y.append(baseline + 3 * sin(step / 9 + Float(line)) + 1.5 * sin(step / 3.7))
                t.append(Int32(step * 4))
                pressure.append(0.6 + 0.2 * sin(step / 17))
                step += 4
            }
            let points = StrokePoints(x: x, y: y, t: t, pressure: pressure, tilt: nil, orientation: nil, tool: .stylus)
            guard let decoded = try? StrokeCodec.decode(StrokeCodec.encode(points)) else { return nil }
            var stroke = StrokeElement(id: Ids.next(), z: Int64(line + 1), brush: BrushSpec(kind: .pen, colorArgb: Defaults.inkBlack, size: 1.4), points: decoded)
            stroke.pageId = pageId
            return .stroke(stroke)
        }
    }

    static func session() -> EditorSession {
        let pages = (1...5).map { SessionPage(id: "p\($0)", orderKey: "m\($0)", size: .a4, paper: .default) }
        let notebook = MemoryNotebook(title: "Organic Chemistry", pages: pages)
        #if DEBUG
        CanvasScenes.seed(notebook, scene: Snapshot.scene ?? "")
        #endif
        let session = EditorSession(storage: notebook)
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

import BanshoModel
import SwiftUI

/// The window's content: the screen in force, with the layer for menus,
/// cards and dialogs laid over it.
struct AppRoot: View {
    @State private var overlays = Overlays()
    @State private var editor: EditorModel? = Snapshot.scene("editor") ? DemoEditor.make() : nil
    @State private var session: EditorSession? = Snapshot.scene("editor") ? DemoEditor.session() : nil

    var body: some View {
        Group {
            if let editor, let session {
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
                ArtGalleryGate { LibraryView() }.iconGalleryIfAsked()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .overlay { OverlayHost() }
        .coordinateSpace(.named(rootSpace))
        .environment(overlays)
        .preferredColorScheme(Snapshot.forcedScheme)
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

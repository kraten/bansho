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
        _editor = State(initialValue: editor)
        _session = State(initialValue: session)
    }

    var body: some View {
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
    }
}

import SwiftUI

/// The window's content: the screen in force, with the layer for menus and
/// dialogs laid over it.
struct AppRoot: View {
    @State private var overlays = Overlays()

    var body: some View {
        LibraryView().iconGalleryIfAsked()
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .overlay { OverlayHost() }
            .coordinateSpace(.named(rootSpace))
            .environment(overlays)
            .preferredColorScheme(Snapshot.forcedScheme)
    }
}

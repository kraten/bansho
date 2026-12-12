import SwiftUI

/// The window's screen, or, in a debug build asked for a scene of drawn art,
/// a gallery of that art to set beside Android's renders (see Snapshot.swift):
///
/// - `tray-art`: the tray's drawings, in a tray as Android lays them out,
///   then large, then the paper patterns.
struct ArtGalleryGate<Content: View>: View {
    @ViewBuilder var content: () -> Content

    var body: some View {
        #if DEBUG
        if Snapshot.scene == "tray-art" {
            TrayArtGallery()
        } else {
            content()
        }
        #else
        content()
        #endif
    }
}

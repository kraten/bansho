import SwiftUI

/// The window's screen, or, in a debug build asked for a scene of drawn art,
/// a gallery of that art to set beside Android's renders (see Snapshot.swift):
///
/// - `tray-art`: the tray's drawings, in a tray as Android lays them out,
///   then large, then the paper patterns;
/// - `stickers`: every pack at a glance, the Core Graphics drawing beside the
///   SwiftUI one, and a check that every sticker reads and draws;
/// - `stickers-<pack>`: one pack's sheet, laid out as Android's test lays it
///   out (`StickerShelfTest`), and `stickers-cg-<pack>` the same sheet drawn
///   through Core Graphics.
struct ArtGalleryGate<Content: View>: View {
    @ViewBuilder var content: () -> Content

    var body: some View {
        #if DEBUG
        if Snapshot.scene == "tray-art" {
            TrayArtGallery()
        } else if let scene = Snapshot.scene, scene.hasPrefix("stickers") {
            StickerGallery(scene: scene)
        } else {
            content()
        }
        #else
        content()
        #endif
    }
}

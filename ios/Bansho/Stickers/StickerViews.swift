import SwiftUI

/// A sticker's drawing, fitted whole into the room it is given and centred
/// in it, as the tray's cards show stickers. Nothing is drawn without one.
struct StickerArtView: View {
    let art: StickerArt?

    var body: some View {
        Canvas { context, size in
            guard let art else { return }
            art.draw(in: context, rect: art.fitted(in: CGRect(origin: .zero, size: size)))
        }
    }
}

/// A sticker by its key, fitted as `StickerArtView` fits one. It shows the
/// drawing at once if it has been read already, and otherwise once it has.
struct StickerPicture: View {
    let key: String
    var tint: UInt32 = 0
    var source: any StickerSource = StickerShelf.shared

    @State private var loaded: (name: String, art: StickerArt?)?

    private var name: String { "\(key)#\(tint)" }

    var body: some View {
        StickerArtView(art: loaded.flatMap { $0.name == name ? $0.art : nil } ?? source.cached(key, tint: tint))
            .task(id: name) {
                let art = await source.load(key, tint: tint)
                loaded = (name, art)
            }
    }
}

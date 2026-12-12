import CoreGraphics
import Foundation
import os
import Synchronization

/// One sticker on the shelf. `key` is what a page stores to say which sticker it holds.
struct Sticker: Hashable, Sendable {
    let key: String
    let name: String
}

/// A named set of stickers.
struct StickerPack: Hashable, Sendable {
    let id: String
    let name: String
    /// Page points per unit of the art when a sticker is first placed, so that
    /// the packs, drawn at different sizes, arrive on a page at sizes that suit
    /// handwriting.
    let scale: CGFloat
    /// True for line art of a single colour, which can be drawn in any other: the arrows.
    let tintable: Bool
    let stickers: [Sticker]
    /// The sticker shown wherever one picture has to stand for the whole pack,
    /// or nil for a pack with nothing in it.
    let cover: Sticker?
}

/// The two stickers that stand for all the others wherever the app needs a
/// small picture of "stickers" or of "arrows": on the tray and in its panel.
enum StickerMarks {
    /// A pig drawn looking over an edge, which is how it stands in the tray: looking over the tray's own.
    static let face = "cheeky-piggies/love-blows"
    static let arrow = "arrows/arrow-28"
}

/// Where the editor gets stickers from. A protocol so tests and previews can stand in for the real shelf.
protocol StickerSource: Sendable {
    /// The packs, in the order they are shown.
    var packs: [StickerPack] { get }

    /// The drawing for a sticker if it has been read already, without waiting and without touching storage.
    func cached(_ key: String, tint: UInt32) -> StickerArt?

    /// The drawing for a sticker, or nil when there is no such sticker. Reads
    /// storage the first time, off the caller's thread.
    ///
    /// - Parameter tint: the colour to draw it in, as `0xAARRGGBB`, or 0 to
    ///   leave it as drawn. A pack that is not `tintable` is always left as drawn.
    func load(_ key: String, tint: UInt32) async -> StickerArt?
}

/// The stickers that come with the app, read from its bundle: `index.json`
/// lists the packs and `<pack>/<sticker>.svg` holds each drawing. The files
/// are Android's own (`android/app/src/main/assets/stickers`), bundled as a
/// folder. A drawing is read the first time it is asked for and kept from
/// then on.
final class StickerShelf: StickerSource {
    /// The shelf in the app's bundle.
    static let shared = StickerShelf(root: Bundle.main.resourceURL?.appending(path: "stickers") ?? URL(fileURLWithPath: "/nonexistent"))

    let packs: [StickerPack]
    private let root: URL
    private let packOfKey: [String: StickerPack]
    private let stickerOfKey: [String: Sticker]
    private let cache = Mutex(Cache())

    /// - Parameter root: the folder holding `index.json` and a folder for each pack.
    init(root: URL) {
        self.root = root
        let packs = StickerShelf.readIndex(root)
        self.packs = packs
        var packOfKey: [String: StickerPack] = [:]
        var stickerOfKey: [String: Sticker] = [:]
        for pack in packs {
            for sticker in pack.stickers {
                packOfKey[sticker.key] = pack
                stickerOfKey[sticker.key] = sticker
            }
        }
        self.packOfKey = packOfKey
        self.stickerOfKey = stickerOfKey
    }

    /// The pack a sticker belongs to, or nil for a key the shelf does not list.
    func pack(of key: String) -> StickerPack? { packOfKey[key] }

    /// The sticker a key names, `<pack>/<name>`, or nil for one the shelf does not list.
    func sticker(_ key: String) -> Sticker? { stickerOfKey[key] }

    /// True when the sticker is line art of one colour, which a tint can change.
    func isTintable(_ key: String) -> Bool { packOfKey[key]?.tintable == true }

    /// The drawing for `key`, or nil when the shelf has no such sticker or its
    /// file cannot be read. Reads storage the first time a sticker is asked
    /// for, so call it off the main thread where that matters.
    ///
    /// - Parameter tint: the colour to draw it in, or 0 to leave it as drawn.
    ///   Ignored for a pack that does not take a tint.
    func art(_ key: String, tint: UInt32 = 0) -> StickerArt? {
        // A key comes out of a stored note. Only one the index lists is ever turned into a file name.
        guard let pack = packOfKey[key] else { return nil }
        let colour = pack.tintable ? tint : 0
        if let kept = cache.withLock({ $0.art(key, tint: colour) }) { return kept }
        guard let art = read(key, tint: colour) else { return nil }
        return cache.withLock { $0.keep(art, key: key, tint: colour) }
    }

    func cached(_ key: String, tint: UInt32 = 0) -> StickerArt? {
        let colour = isTintable(key) ? tint : 0
        return cache.withLock { $0.art(key, tint: colour) }
    }

    func load(_ key: String, tint: UInt32 = 0) async -> StickerArt? {
        await Task.detached(priority: .userInitiated) { self.art(key, tint: tint) }.value
    }

    /// The size, in page points, a sticker has when it is first placed.
    func placedSize(_ key: String, art: StickerArt) -> CGSize {
        let scale = packOfKey[key]?.scale ?? StickerShelf.defaultScale
        return CGSize(width: art.width * scale, height: art.height * scale)
    }

    private func read(_ key: String, tint: UInt32) -> StickerArt? {
        do {
            let data = try Data(contentsOf: root.appending(path: "\(key).svg"))
            return try SvgArtReader.read(data, tint: tint)
        } catch {
            StickerShelf.log.warning("Sticker \(key, privacy: .public) cannot be read: \(String(describing: error), privacy: .public)")
            return nil
        }
    }

    // ---- The index ---------------------------------------------------------------------

    private struct Index: Decodable {
        struct Pack: Decodable {
            let id: String
            let name: String
            let scale: Double
            let tintable: Bool?
            let cover: String?
            let stickers: [Entry]
        }

        struct Entry: Decodable {
            let id: String
            let name: String
        }

        let packs: [Pack]
    }

    private static func readIndex(_ root: URL) -> [StickerPack] {
        do {
            let data = try Data(contentsOf: root.appending(path: "index.json"))
            let index = try JSONDecoder().decode(Index.self, from: data)
            return index.packs.map { pack in
                let stickers = pack.stickers
                    .map { Sticker(key: "\(pack.id)/\($0.id)", name: $0.name) }
                    .filter { isValidKey($0.key) }
                let cover = "\(pack.id)/\(pack.cover ?? "")"
                return StickerPack(
                    id: pack.id,
                    name: pack.name,
                    scale: CGFloat(min(max(pack.scale, minScale), maxScale)),
                    tintable: pack.tintable ?? false,
                    stickers: stickers,
                    // A pack that names no cover, or one it does not hold, is stood for by its first sticker.
                    cover: stickers.first { $0.key == cover } ?? stickers.first
                )
            }
        } catch {
            log.warning("The sticker shelf cannot be read: \(String(describing: error), privacy: .public)")
            return []
        }
    }

    /// True for a well-formed sticker name, as Android's `StickerElement.isValidKey`
    /// has it: two words of lower-case letters, digits and single hyphens, joined
    /// by one slash, at most 96 long. Nothing else is ever accepted from storage,
    /// because the name ends up as part of a file name.
    static func isValidKey(_ key: String) -> Bool {
        let bytes = Array(key.utf8)
        guard bytes.count <= maxKeyLength else { return false }
        let words = bytes.split(separator: UInt8(ascii: "/"), omittingEmptySubsequences: false)
        guard words.count == 2 else { return false }
        return words.allSatisfy { word in
            let groups = word.split(separator: UInt8(ascii: "-"), omittingEmptySubsequences: false)
            return groups.allSatisfy { group in
                !group.isEmpty && group.allSatisfy { (0x61...0x7A).contains($0) || (0x30...0x39).contains($0) }
            }
        }
    }

    private static let log = Logger(subsystem: "app.bansho", category: "stickers")
    private static let defaultScale: CGFloat = 0.3
    private static let minScale = 0.01
    private static let maxScale = 10.0
    private static let maxKeyLength = 96

    // ---- What has been read --------------------------------------------------------------

    /// Drawings as drawn are kept for good; drawings in a colour of the
    /// user's choosing are many, so the ones least lately used are let go once
    /// there are more than 256.
    private struct Cache {
        var plain: [String: StickerArt] = [:]
        var tinted: [String: (art: StickerArt, used: UInt64)] = [:]
        var clock: UInt64 = 0

        static let maxTinted = 256

        mutating func art(_ key: String, tint: UInt32) -> StickerArt? {
            if tint == 0 { return plain[key] }
            let name = "\(key)#\(tint)"
            guard let kept = tinted[name] else { return nil }
            clock += 1
            tinted[name] = (kept.art, clock)
            return kept.art
        }

        /// Keeps `art`, unless a drawing for the same sticker came in first; returns the one kept.
        mutating func keep(_ art: StickerArt, key: String, tint: UInt32) -> StickerArt {
            if tint == 0 {
                if let first = plain[key] { return first }
                plain[key] = art
                return art
            }
            clock += 1
            tinted["\(key)#\(tint)"] = (art, clock)
            if tinted.count > Cache.maxTinted, let oldest = tinted.min(by: { $0.value.used < $1.value.used })?.key {
                tinted.removeValue(forKey: oldest)
            }
            return art
        }
    }
}

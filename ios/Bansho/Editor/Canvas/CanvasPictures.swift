import BanshoModel
import CryptoKit
import ImageIO
import UIKit
import UniformTypeIdentifiers

/// The pictures on pages, read from the notebook's files and kept decoded
/// while there is room, as Android's `PictureShelf`. A picture is decoded at
/// most 2048 pixels along its longer side: sharp on any tablet screen and in
/// an exported PDF, never the hundred megabytes a camera photograph would
/// take in full; and it stands upright whatever way the camera stored it.
@MainActor
final class CanvasPictures {
    /// Longest side, in pixels, a picture is kept at.
    nonisolated static let maxSide = 2048
    /// Largest picture accepted: 40 MB, far beyond any photograph.
    nonisolated static let maxBytes = 40 * 1024 * 1024

    private let read: (String) -> Data?
    private let decoded = NSCache<NSString, CGImage>()
    private var missing: Set<String> = []

    init(read: @escaping (String) -> Data?) {
        self.read = read
        decoded.totalCostLimit = 96 * 1024 * 1024
    }

    /// The picture stored under `hash`, decoded, or nil when there is no such picture or it cannot be read.
    func image(_ hash: String) -> CGImage? {
        if let known = decoded.object(forKey: hash as NSString) { return known }
        // A hash comes out of a stored note. Only a well-formed one is ever turned into a file name.
        guard ImageElement.isValidHash(hash), !missing.contains(hash), let data = read(hash),
              let image = Self.decode(data)
        else {
            missing.insert(hash)
            return nil
        }
        decoded.setObject(image, forKey: hash as NSString, cost: image.bytesPerRow * image.height)
        return image
    }

    /// Keeps a picture just decoded elsewhere, so it is not read again.
    func keep(_ image: CGImage, as hash: String) {
        missing.remove(hash)
        decoded.setObject(image, forKey: hash as NSString, cost: image.bytesPerRow * image.height)
    }

    /// Whether a picture was asked for and could not be read.
    func isMissing(_ hash: String) -> Bool { missing.contains(hash) }

    /// Forgets that a picture could not be read: its file may have arrived since.
    func retry(_ hash: String) { missing.remove(hash) }

    /// Decodes a picture upright, at most `maxSide` along its longer side.
    nonisolated static func decode(_ data: Data, maxSide: Int = maxSide) -> CGImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: maxSide,
            kCGImageSourceShouldCacheImmediately: true,
        ]
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary)
    }

    /// A picture's own size in pixels as it stands upright, and the kind of
    /// file it is; nil when the bytes are not a picture. Only the header is read.
    nonisolated static func measure(_ data: Data) -> (width: Int, height: Int, ext: String)? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let type = CGImageSourceGetType(source) as String?,
              let utType = UTType(type), utType.conforms(to: .image),
              let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let width = properties[kCGImagePropertyPixelWidth] as? Int,
              let height = properties[kCGImagePropertyPixelHeight] as? Int,
              width > 0, height > 0
        else { return nil }
        // A camera often stores a photograph on its side and says so in a tag; it stands upright here.
        let orientation = properties[kCGImagePropertyOrientation] as? UInt32 ?? 1
        let turned = (5...8).contains(orientation)
        return (turned ? height : width, turned ? width : height, utType.preferredFilenameExtension ?? "jpg")
    }

    /// The SHA-256 of some bytes, in lower-case hex: the name a file is kept under.
    nonisolated static func hash(_ data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    /// Draws a picture filling `rect` in a context that is y down.
    nonisolated static func draw(_ image: CGImage, in rect: CGRect, context: CGContext) {
        context.saveGState()
        context.interpolationQuality = .high
        context.translateBy(x: rect.minX, y: rect.maxY)
        context.scaleBy(x: 1, y: -1)
        context.draw(image, in: CGRect(x: 0, y: 0, width: rect.width, height: rect.height))
        context.restoreGState()
    }
}

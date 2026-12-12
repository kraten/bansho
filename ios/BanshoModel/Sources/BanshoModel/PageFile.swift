import Foundation

/// One page and its strokes as a JSON file, while the iPhone and iPad app has
/// no library yet. Each element is written with the field names and values of
/// the linked-folder format's element record (`docs/spec/folder-format.md`):
/// `id`, `z`, `transform` (absent for none), `type`, `brush`, `color` as
/// `#AARRGGBB`, `size`, and `samples` in the stroke format, base64 encoded.
///
/// Reading follows the stroke format's rule: an element that cannot be read is
/// skipped, and never stops the rest of the page from loading.
public struct PageFile: Equatable, Sendable {
    public static let format = "bansho-page"
    public static let version = 1

    /// Page size in points (1/72 inch). A4 by default, as on Android.
    public var width: Float
    public var height: Float
    public var strokes: [StrokeElement]

    public init(width: Float = 595.28, height: Float = 841.89, strokes: [StrokeElement] = []) {
        self.width = width
        self.height = height
        self.strokes = strokes
    }

    public enum ReadError: Error, Equatable {
        case notAPage
        case newerVersion(Int)
    }

    public func encoded() throws -> Data {
        let file = File(
            format: Self.format,
            version: Self.version,
            width: width,
            height: height,
            elements: try strokes.map { stroke in
                Element(
                    id: stroke.id,
                    z: stroke.z,
                    transform: stroke.transform == .identity ? nil : stroke.transform.values,
                    type: "stroke",
                    brush: stroke.brush.kind.name,
                    color: String(format: "#%08X", stroke.brush.colorArgb),
                    size: stroke.brush.size,
                    samples: Data(try StrokeCodec.encode(stroke.points)).base64EncodedString()
                )
            }
        )
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        return try encoder.encode(file)
    }

    public static func decode(_ data: Data) throws -> PageFile {
        let file: Lenient
        do {
            file = try JSONDecoder().decode(Lenient.self, from: data)
        } catch {
            throw ReadError.notAPage
        }
        guard file.format == format else { throw ReadError.notAPage }
        guard file.version <= version else { throw ReadError.newerVersion(file.version) }
        let strokes = file.elements.compactMap { $0.value?.stroke }
        return PageFile(width: file.width, height: file.height, strokes: strokes)
    }

    private struct File: Codable {
        let format: String
        let version: Int
        let width: Float
        let height: Float
        let elements: [Element]
    }

    private struct Lenient: Decodable {
        let format: String
        let version: Int
        let width: Float
        let height: Float
        let elements: [Skippable<Element>]
    }

    private struct Element: Codable {
        let id: String
        let z: Int64
        let transform: [Float]?
        let type: String
        let brush: String
        let color: String
        let size: Float
        let samples: String

        var stroke: StrokeElement? {
            guard type == "stroke",
                  let kind = BrushKind(name: brush),
                  let argb = Self.colour(color),
                  size > 0, size.isFinite,
                  let bytes = Data(base64Encoded: samples),
                  let points = try? StrokeCodec.decode([UInt8](bytes))
            else { return nil }
            let affine = transform.map { Affine(values: $0) } ?? .identity
            guard let affine else { return nil }
            return StrokeElement(
                id: id,
                z: z,
                brush: BrushSpec(kind: kind, colorArgb: argb, size: size),
                points: points,
                transform: affine
            )
        }

        /// `#AARRGGBB`, or `#RRGGBB` read as opaque.
        static func colour(_ text: String) -> UInt32? {
            guard text.hasPrefix("#") else { return nil }
            let hex = text.dropFirst()
            guard hex.count == 6 || hex.count == 8, let value = UInt32(hex, radix: 16) else { return nil }
            return hex.count == 6 ? value | 0xFF00_0000 : value
        }
    }

    /// Decodes a value if it can, and stands in as nil if it cannot.
    private struct Skippable<Value: Decodable>: Decodable {
        let value: Value?

        init(from decoder: any Decoder) throws {
            value = try? Value(from: decoder)
        }
    }
}

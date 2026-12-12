import Foundation
import Testing
@testable import BanshoModel

func hexBytes(_ bytes: [UInt8]) -> String { bytes.map { String(format: "%02x", $0) }.joined() }

/// Android's `StickerCodecTest`, case for case.
@Suite("Sticker codec")
struct StickerCodecTests {
    @Test("encodes the documented golden vector")
    func golden() throws {
        // version, width 120.0, height 90.5, then the name. See docs/spec/sticker-format.md.
        #expect(try StickerCodec.encode("paper/star", width: 120, height: 90.5) == [
            0x01,
            0x42, 0xF0, 0x00, 0x00,
            0x42, 0xB5, 0x00, 0x00,
            0x70, 0x61, 0x70, 0x65, 0x72, 0x2F, 0x73, 0x74, 0x61, 0x72,
        ])
    }

    @Test("what is encoded is read back exactly")
    func roundTrip() throws {
        let decoded = try StickerCodec.decode(StickerCodec.encode("cheeky-piggies/thumbs-up", width: 118.25, height: 0.5))
        #expect(decoded.sticker == "cheeky-piggies/thumbs-up")
        #expect(decoded.width == 118.25)
        #expect(decoded.height == 0.5)
    }

    @Test("bytes that are not a sticker are refused")
    func refused() throws {
        let good = try StickerCodec.encode("paper/star", width: 120, height: 90)
        func refused(_ bytes: [UInt8]) {
            #expect(throws: ElementCodecError.self) { try StickerCodec.decode(bytes) }
        }
        refused([])
        // Cut off before the name.
        refused(Array(good.prefix(9)))
        // A version from the future.
        var future = good
        future[0] = 2
        refused(future)
        // A box with no width, and one that is not a number.
        var noWidth = try StickerCodec.encode("paper/star", width: 1, height: 1)
        noWidth[1] = 0
        noWidth[2] = 0
        refused(noWidth)
        var nan = good
        nan[1] = 0x7F
        nan[2] = 0xC0
        refused(nan)
        // A name that would climb out of the sticker folder.
        refused(Array(good.prefix(9)) + Array("../../x".utf8))
        // Far too long to be a name.
        refused(Array(good.prefix(9)) + [UInt8](repeating: UInt8(ascii: "a"), count: 200))
    }

    @Test("a name is two plain words joined by a slash and nothing else")
    func names() {
        for name in ["paper/star", "arrows/arrow-12", "cheeky-piggies/me-really", "a/b"] {
            #expect(StickerElement.isValidKey(name), "\(name)")
        }
        let bad = [
            "", "star", "paper/", "/star", "paper/star/x", "Paper/star", "paper/star.svg", "../star",
            "paper/../star", "paper//star", "paper/-star", "paper/star-", "paper/st--ar", "paper/sta r",
            String(repeating: "a", count: 60) + "/" + String(repeating: "b", count: 60),
        ]
        for name in bad { #expect(!StickerElement.isValidKey(name), "\(name)") }
        #expect(throws: ElementCodecError.self) { try StickerCodec.encode("../x", width: 1, height: 1) }
    }

    @Test("a sticker covers its box wherever it has been moved and sized")
    func bounds() {
        let placed = StickerElement(id: "s", pageId: "p", z: 1, sticker: "paper/star", width: 100, height: 50, transform: .translation(20, 30))
        #expect(placed.bounds == Bounds(20, 30, 120, 80))
        var doubled = placed
        doubled.transform = placed.transform.then(.scale(2, 2, pivotX: 20, pivotY: 30))
        #expect(doubled.bounds == Bounds(20, 30, 220, 130))
    }
}

/// Android's `StrokeCodecTest`, case for case.
@Suite("Stroke codec")
struct StrokeCodecTests {
    @Test("encodes the documented golden vector without channels")
    func goldenPlain() throws {
        let points = StrokePoints(x: [0, 1.5], y: [0, -0.25], t: [0, 8])
        // version, flags, count, then (x, y, dt) per sample. See docs/spec/stroke-format.md.
        #expect(try StrokeCodec.encode(points) == [0x01, 0x00, 0x02, 0x00, 0x00, 0x00, 0xAC, 0x02, 0x31, 0x08])
    }

    @Test("encodes the documented golden vector with pressure")
    func goldenPressure() throws {
        let points = StrokePoints(x: [2], y: [3], t: [0], pressure: [1])
        #expect(try StrokeCodec.encode(points) == [0x01, 0x01, 0x01, 0x90, 0x03, 0xD8, 0x04, 0x00, 0xFE, 0x0F])
    }

    @Test("the input tool is stored in the flag byte")
    func tool() throws {
        let points = StrokePoints(x: [2], y: [3], t: [0], pressure: [1], tool: .stylus)
        let encoded = try StrokeCodec.encode(points)
        // Same as the pressure vector, with the stylus bits (3 shl 4) set in the flags.
        #expect(encoded == [0x01, 0x31, 0x01, 0x90, 0x03, 0xD8, 0x04, 0x00, 0xFE, 0x0F])
        #expect(try StrokeCodec.decode(encoded).tool == .stylus)
        for tool in InputTool.allCases {
            let copy = StrokePoints(x: points.x, y: points.y, t: points.t, tool: tool)
            #expect(try StrokeCodec.decode(StrokeCodec.encode(copy)).tool == tool)
        }
    }

    @Test("round trip keeps every channel within one quantisation step")
    func roundTrip() throws {
        let n = 500
        let points = StrokePoints(
            x: (0..<n).map { 120 + Float($0) * 0.37 },
            y: (0..<n).map { 640 - Float($0) * 0.91 + Float($0 % 7) * 0.013 },
            t: (0..<n).map { Int32($0 * 4 + $0 / 9) },
            pressure: (0..<n).map { Float($0 % 100) / 100 },
            tilt: (0..<n).map { 0.2 + Float($0 % 50) * 0.01 },
            orientation: (0..<n).map { Float($0 % 628) / 100 }
        )
        let decoded = try StrokeCodec.decode(StrokeCodec.encode(points))
        #expect(decoded.size == n)
        #expect(decoded.t == points.t)
        for i in 0..<n {
            #expect(abs(decoded.x[i] - points.x[i]) <= 0.0051)
            #expect(abs(decoded.y[i] - points.y[i]) <= 0.0051)
            #expect(abs(decoded.pressure![i] - points.pressure![i]) <= 0.0006)
            #expect(abs(decoded.tilt![i] - points.tilt![i]) <= 0.0006)
            #expect(abs(decoded.orientation![i] - points.orientation![i]) <= 0.0006)
        }
    }

    @Test("decoding then encoding again is byte identical")
    func reencode() throws {
        let points = StrokePoints(
            x: [10.123, 11.987, 9.5, -3.25],
            y: [-4.4, 0, 2.75, 900.01],
            t: [0, 3, 3, 40],
            pressure: [0, 0.33, 0.9, 1]
        )
        let first = try StrokeCodec.encode(points)
        #expect(try StrokeCodec.encode(StrokeCodec.decode(first)) == first)
    }

    @Test("an empty stroke round trips")
    func empty() throws {
        let decoded = try StrokeCodec.decode(StrokeCodec.encode(StrokePoints(x: [], y: [], t: [])))
        #expect(decoded.size == 0)
        #expect(decoded.pressure == nil)
    }

    @Test("absent channels stay absent")
    func absent() throws {
        let decoded = try StrokeCodec.decode(StrokeCodec.encode(StrokePoints(x: [1], y: [2], t: [0], tilt: [0.5])))
        #expect(decoded.pressure == nil)
        #expect(decoded.tilt != nil)
        #expect(decoded.orientation == nil)
    }

    @Test("pressure outside zero to one is clamped on encode")
    func pressureClamped() throws {
        let points = StrokePoints(x: [0, 1], y: [0, 1], t: [0, 1], pressure: [-0.4, 1.7])
        let pressure = try StrokeCodec.decode(StrokeCodec.encode(points)).pressure!
        #expect(pressure[0] == 0)
        #expect(pressure[1] == 1)
    }

    @Test("encoding rejects time that runs backwards")
    func backwardsTime() {
        #expect(throws: StrokeCodecError.self) { try StrokeCodec.encode(StrokePoints(x: [0, 1], y: [0, 1], t: [5, 4])) }
    }

    @Test("decoding refuses what is not a stroke")
    func refuses() throws {
        // An unknown version, unknown flag bits, nothing at all.
        #expect(throws: StrokeCodecError.self) { try StrokeCodec.decode([0x02, 0x00, 0x00]) }
        #expect(throws: StrokeCodecError.self) { try StrokeCodec.decode([0x01, 0x08, 0x00]) }
        #expect(throws: StrokeCodecError.self) { try StrokeCodec.decode([]) }
        // Truncated samples, and trailing bytes.
        let whole = try StrokeCodec.encode(StrokePoints(x: [5, 6, 7], y: [1, 2, 3], t: [0, 4, 8]))
        #expect(throws: StrokeCodecError.self) { try StrokeCodec.decode(Array(whole.dropLast(2))) }
        let one = try StrokeCodec.encode(StrokePoints(x: [5], y: [1], t: [0]))
        #expect(throws: StrokeCodecError.self) { try StrokeCodec.decode(one + [0]) }
        // A forged sample count cannot trigger a huge allocation: 500 000 samples, none present.
        #expect(throws: StrokeCodecError.self) { try StrokeCodec.decode([0x01, 0x00, 0xA0, 0xC2, 0x1E]) }
        // A count above the limit, and an over-long varint.
        #expect(throws: StrokeCodecError.self) { try StrokeCodec.decode([0x01, 0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0x07]) }
        #expect(throws: StrokeCodecError.self) { try StrokeCodec.decode([0x01, 0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01]) }
    }

    @Test("a stroke's box and length are its samples'")
    func boundsAndLength() {
        let points = StrokePoints(x: [0, 3, 3], y: [0, 4, -2], t: [0, 1, 2])
        #expect(points.bounds == Bounds(0, -2, 3, 4))
        #expect(points.length == 11)
        let element = StrokeElement(
            id: "s", pageId: "p", z: 0, brush: BrushSpec(kind: .pen, colorArgb: 0xFF00_0000, size: 2),
            points: points, transform: .translation(10, 0)
        )
        #expect(element.bounds == Bounds(9, -3, 14, 5))
        #expect(StrokePoints(x: [], y: [], t: []).bounds.isEmpty)
    }
}

/// Android's `TextAndImageCodecTest`, case for case.
@Suite("Text and picture codecs")
struct TextAndImageCodecTests {
    @Test("typed words come back exactly, in any script")
    func anyScript() throws {
        let words = "Lecture 4: entropy → S = k ln W\nNotes 漢字 🙂"
        let bytes = try TextCodec.encode(words, width: 320, height: 61.5, fontSize: 16)
        // Words in the plain sans are written as they always were, so any reader of version 1 still reads them.
        #expect(bytes[0] == 1)
        let back = try TextCodec.decode(bytes)
        #expect(back.font == TextFonts.defaultId)
        #expect(back.text == words)
        #expect(back.width == 320)
        #expect(back.height == 61.5)
        #expect(back.fontSize == 16)
    }

    @Test("stored words that are cut short, too long, from the future or out of shape are refused")
    func refused() throws {
        let good = try TextCodec.encode("Hello", width: 100, height: 20, fontSize: 12)
        #expect(throws: ElementCodecError.self) { try TextCodec.decode(Array(good.prefix(8))) }
        let padded = good + [UInt8](repeating: 0, count: 13 + TextElement.maxTextBytes + 1 - good.count)
        #expect(throws: ElementCodecError.self) { try TextCodec.decode(padded) }
        var future = good
        future[0] = 3
        #expect(throws: ElementCodecError.self) { try TextCodec.decode(future) }
        var noWidth = good
        ByteCodec.putInt(&noWidth, 1, Int32(bitPattern: Float.nan.bitPattern))
        #expect(throws: ElementCodecError.self) { try TextCodec.decode(noWidth) }
        #expect(throws: ElementCodecError.self) {
            try TextCodec.encode(String(repeating: "x", count: TextElement.maxTextBytes + 1), width: 100, height: 20, fontSize: 12)
        }
    }

    @Test("words in a chosen font keep it, written as version 2")
    func chosenFont() throws {
        let bytes = try TextCodec.encode("Dear diary", width: 200, height: 30, fontSize: 18, font: "caveat")
        #expect(Int(bytes[0]) == TextCodec.version)
        let back = try TextCodec.decode(bytes)
        #expect(back.font == "caveat")
        #expect(back.text == "Dear diary")
        #expect(back.fontSize == 18)
        // A font id that is too long, cut short or not printable is refused.
        var long = bytes
        long[15] = 41
        #expect(throws: ElementCodecError.self) { try TextCodec.decode(long) }
        #expect(throws: ElementCodecError.self) { try TextCodec.decode(Array(bytes.prefix(18))) }
        var bell = bytes
        bell[16] = 0x07
        #expect(throws: ElementCodecError.self) { try TextCodec.decode(bell) }
        #expect(throws: ElementCodecError.self) {
            try TextCodec.encode("x", width: 10, height: 10, fontSize: 10, font: String(repeating: "a", count: 41))
        }
    }

    @Test("a box's look and a width that follows its words come back as they went")
    func look() throws {
        let look = TextLook(bold: true, italic: false, underline: true, strike: true, align: .center)
        let back = try TextCodec.decode(TextCodec.encode("Note", width: 60, height: 20, fontSize: 16, look: look, autoWidth: true))
        #expect(back.look == look)
        #expect(back.autoWidth)
        #expect(back.font == TextFonts.defaultId)
        // An alignment or a flag from a newer app is passed over: the words are still read.
        var later = try TextCodec.encode("Note", width: 60, height: 20, fontSize: 16, look: look)
        later[13] |= 0x80
        later[14] = 9
        let read = try TextCodec.decode(later)
        #expect(read.text == "Note")
        #expect(read.look.align == .start)
    }

    @Test("every font offered has its own id and name, and is found by its name")
    func fonts() {
        #expect(Set(TextFonts.all.map(\.id)).count == TextFonts.all.count)
        #expect(Set(TextFonts.all.map(\.name)).count == TextFonts.all.count)
        #expect(Set(TextFonts.all.map(\.group)) == Set(FontGroup.allCases))
        #expect(TextFonts.named("indie flower")?.id == "indie-flower")
        #expect(TextFonts.named("EBGaramond")?.id == "eb-garamond")
        #expect(TextFonts.known("a-font-from-later") == TextFonts.defaultId)
    }

    @Test("the test vectors in the format spec hold")
    func specVectors() throws {
        #expect(hexBytes(try TextCodec.encode("Hi", width: 100, height: 20, fontSize: 12)) == "0142c8000041a00000414000004869")
        #expect(hexBytes(try TextCodec.encode("Hi", width: 100, height: 20, fontSize: 12, font: "lora")) == "0242c8000041a00000414000000000046c6f72614869")
        #expect(
            hexBytes(try TextCodec.encode("Hi", width: 100, height: 20, fontSize: 12, look: TextLook(bold: true), autoWidth: true))
                == "0242c8000041a0000041400000030000" + "4869"
        )
        let hash = String(repeating: "ab", count: 32)
        #expect(hexBytes(try ImageCodec.encode(hash, width: 200, height: 150)) == "014348000043160000" + String(repeating: "6162", count: 32))
        // The same picture with a dot at (10, 20) erased, 5 to either side.
        #expect(
            hexBytes(try ImageCodec.encode(hash, width: 200, height: 150, erased: [Erasure(points: [10, 20], radius: 5)]))
                == "024348000043160000" + String(repeating: "6162", count: 32) + "00000001" + "40a00000" + "00000001" + "41200000" + "41a00000"
        )
    }

    @Test("a picture keeps its file's name and its box")
    func picture() throws {
        let hash = String(repeating: "0123456789abcdef", count: 4)
        let back = try ImageCodec.decode(ImageCodec.encode(hash, width: 240, height: 180.5))
        #expect(back.blob == hash)
        #expect(back.width == 240)
        #expect(back.height == 180.5)
    }

    @Test("a picture whose file name could reach outside the store is refused")
    func pictureEscape() throws {
        let hash = String(repeating: "0123456789abcdef", count: 4)
        var bytes = try ImageCodec.encode(hash, width: 10, height: 10)
        // "../" where the name begins.
        bytes[9] = UInt8(ascii: ".")
        bytes[10] = UInt8(ascii: ".")
        bytes[11] = UInt8(ascii: "/")
        #expect(throws: ElementCodecError.self) { try ImageCodec.decode(bytes) }
        #expect(throws: ElementCodecError.self) { try ImageCodec.decode(Array(bytes.prefix(40))) }
        #expect(throws: ElementCodecError.self) { try ImageCodec.encode("ABC", width: 10, height: 10) }
        #expect(!ImageElement.isValidHash(hash.uppercased()))
    }
}

import Foundation
import Testing
@testable import BanshoModel

@Suite("Page file")
struct PageFileTests {
    private func stroke(id: String, z: Int64, kind: BrushKind = .pen, transform: Affine = .identity) throws -> StrokeElement {
        let raw = StrokePoints(x: [10, 12.5, 20], y: [30, 31, 29.75], t: [0, 8, 16], pressure: [0.2, 0.5, 0.4], tool: .stylus)
        return StrokeElement(
            id: id,
            z: z,
            brush: BrushSpec(kind: kind, colorArgb: 0xFF1E_3A78, size: 2.5),
            points: try StrokeCodec.decode(StrokeCodec.encode(raw)),
            transform: transform
        )
    }

    @Test("a page reads back as it was written")
    func roundTrip() throws {
        let page = PageFile(strokes: [
            try stroke(id: "a", z: 0),
            try stroke(id: "b", z: 1, kind: .highlighter, transform: Affine(e: 40, f: -12.5)),
        ])
        #expect(try PageFile.decode(page.encoded()) == page)
    }

    @Test("elements use the linked folder's names and values")
    func folderNames() throws {
        let page = PageFile(strokes: [try stroke(id: "a", z: 3, kind: .ballpoint, transform: Affine(e: 5))])
        let json = try #require(JSONSerialization.jsonObject(with: page.encoded()) as? [String: Any])
        let element = try #require((json["elements"] as? [[String: Any]])?.first)
        #expect(element["type"] as? String == "stroke")
        #expect(element["brush"] as? String == "ballpoint")
        #expect(element["color"] as? String == "#FF1E3A78")
        #expect(element["z"] as? Int == 3)
        #expect((element["transform"] as? [Double])?.count == 6)
        #expect(element["samples"] is String)
    }

    @Test("a damaged stroke is skipped and the rest of the page still loads")
    func skipsDamagedStrokes() throws {
        let good = PageFile(strokes: [try stroke(id: "a", z: 0)])
        var json = try #require(JSONSerialization.jsonObject(with: good.encoded()) as? [String: Any])
        var elements = try #require(json["elements"] as? [[String: Any]])
        var broken = elements[0]
        broken["id"] = "broken"
        broken["samples"] = Data([0x02, 0x00, 0x00]).base64EncodedString()
        elements.append(broken)
        var unknown = elements[0]
        unknown["id"] = "unknown"
        unknown["brush"] = "crayon"
        elements.append(unknown)
        json["elements"] = elements
        let read = try PageFile.decode(JSONSerialization.data(withJSONObject: json))
        #expect(read.strokes.map(\.id) == ["a"])
    }

    @Test("a page from a newer app is refused rather than misread")
    func refusesNewerVersions() throws {
        var json = try #require(JSONSerialization.jsonObject(with: PageFile().encoded()) as? [String: Any])
        json["version"] = 2
        #expect(throws: PageFile.ReadError.newerVersion(2)) {
            try PageFile.decode(JSONSerialization.data(withJSONObject: json))
        }
    }

    @Test("colours are read as #AARRGGBB, and #RRGGBB as opaque")
    func colours() throws {
        var json = try #require(JSONSerialization.jsonObject(with: PageFile(strokes: [try stroke(id: "a", z: 0)]).encoded()) as? [String: Any])
        var elements = try #require(json["elements"] as? [[String: Any]])
        elements[0]["color"] = "#336699"
        json["elements"] = elements
        let read = try PageFile.decode(JSONSerialization.data(withJSONObject: json))
        #expect(read.strokes.first?.brush.colorArgb == 0xFF33_6699)
    }
}

@Suite("Ids")
struct IdsTests {
    @Test("ids are UUID version 7, laid out as on Android")
    func layout() {
        let entropy = (0..<16).map { UInt8($0) }
        #expect(Ids.format(millis: 0x0123_4567_89AB, entropy: entropy) == "01234567-89ab-7607-8809-0a0b0c0d0e0f")
    }

    @Test("new ids are unique and sort by time")
    func unique() {
        let early = Ids.next(now: Date(timeIntervalSince1970: 1_000))
        let late = Ids.next(now: Date(timeIntervalSince1970: 2_000))
        #expect(early != late)
        #expect(early < late)
        #expect(early.count == 36)
    }
}

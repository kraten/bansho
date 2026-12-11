import Foundation
import Testing
@testable import BanshoModel

/// The stroke vectors in `docs/spec/fixtures/strokes.json`, which the Android
/// app checks too. Android is the reference: when a case fails here, this
/// codec is wrong, not the file.
@Suite("Shared stroke vectors")
struct SharedStrokeVectorsTests {
    let vectors = try! SharedFixtures.strokes()

    @Test("every valid case reads back to its samples")
    func readsValidCases() throws {
        for vector in vectors.valid {
            let read = try StrokeCodec.decode(hex(vector.hex))
            #expect(read.count == vector.samples.count, "\(vector.name)")
            #expect(read.tool == tool(vector.tool), "\(vector.name)")
            for (i, sample) in vector.samples.enumerated() {
                let at = "\(vector.name), sample \(i)"
                #expect(try steps(read.x[i], StrokeCodec.positionSteps) == steps(sample.x, StrokeCodec.positionSteps), "\(at) x")
                #expect(try steps(read.y[i], StrokeCodec.positionSteps) == steps(sample.y, StrokeCodec.positionSteps), "\(at) y")
                #expect(read.t[i] == sample.t, "\(at) t")
                if let pressure = sample.pressure {
                    let clamped = min(max(pressure, 0), 1)
                    #expect(
                        try steps(read.pressure![i], StrokeCodec.pressureSteps) == steps(clamped, StrokeCodec.pressureSteps),
                        "\(at) pressure"
                    )
                }
                if let tilt = sample.tilt {
                    #expect(try steps(read.tilt![i], StrokeCodec.angleSteps) == steps(tilt, StrokeCodec.angleSteps), "\(at) tilt")
                }
                if let orientation = sample.orientation {
                    #expect(
                        try steps(read.orientation![i], StrokeCodec.angleSteps) == steps(orientation, StrokeCodec.angleSteps),
                        "\(at) orientation"
                    )
                }
            }
        }
    }

    @Test("every valid case writes its samples to exactly its bytes")
    func writesValidCases() throws {
        for vector in vectors.valid {
            let samples = vector.samples
            func channel(_ value: (SharedFixtures.Sample) -> Float?) -> [Float]? {
                let values = samples.compactMap(value)
                return !samples.isEmpty && values.count == samples.count ? values : nil
            }
            let points = StrokePoints(
                x: samples.map(\.x),
                y: samples.map(\.y),
                t: samples.map(\.t),
                pressure: channel(\.pressure),
                tilt: channel(\.tilt),
                orientation: channel(\.orientation),
                tool: tool(vector.tool)
            )
            #expect(hexOf(try StrokeCodec.encode(points)) == vector.hex, "\(vector.name)")
        }
    }

    @Test("every invalid case is refused")
    func refusesInvalidCases() {
        for vector in vectors.invalid {
            #expect(throws: StrokeCodecError.self, "\(vector.name)") {
                try StrokeCodec.decode(hex(vector.hex))
            }
        }
    }

    private func steps(_ value: Float, _ steps: Float) throws -> Int32 {
        try StrokeCodec.quantise(value, steps)
    }

    private func tool(_ name: String) -> InputTool {
        switch name {
        case "mouse": .mouse
        case "touch": .touch
        case "stylus": .stylus
        default: .unknown
        }
    }

    private func hex(_ text: String) -> [UInt8] {
        text.split(separator: " ").map { UInt8($0, radix: 16)! }
    }

    private func hexOf(_ bytes: [UInt8]) -> String {
        bytes.map { String(format: "%02X", $0) }.joined(separator: " ")
    }
}

/// The shared vectors in `docs/spec/fixtures`, found by walking up from this file.
enum SharedFixtures {
    struct Sample: Decodable {
        let x: Float
        let y: Float
        let t: Int32
        let pressure: Float?
        let tilt: Float?
        let orientation: Float?
    }

    struct Valid: Decodable {
        let name: String
        let tool: String
        let hex: String
        let samples: [Sample]
    }

    struct Invalid: Decodable {
        let name: String
        let hex: String
        let why: String
    }

    struct Strokes: Decodable {
        let format: String
        let version: Int
        let valid: [Valid]
        let invalid: [Invalid]
    }

    static func strokes() throws -> Strokes {
        try JSONDecoder().decode(Strokes.self, from: read("strokes.json"))
    }

    static func read(_ name: String) throws -> Data {
        var directory = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
        while directory.path != "/" {
            let file = directory.appendingPathComponent("docs/spec/fixtures/\(name)")
            if FileManager.default.fileExists(atPath: file.path) {
                return try Data(contentsOf: file)
            }
            directory.deleteLastPathComponent()
        }
        throw CocoaError(.fileNoSuchFile)
    }
}

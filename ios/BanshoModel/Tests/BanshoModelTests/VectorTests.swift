import Foundation
import Testing
@testable import BanshoModel

/// The shapes of Android's `VectorTest`.
enum VectorSamples {
    static let page = Ids.next()

    static let box = VectorElement(
        id: Ids.next(),
        pageId: page,
        z: 4,
        kind: .diamond,
        style: VectorStyle(
            strokeColor: 0xFF1E_1E1E,
            fillColor: 0xFFA5_D8FF,
            fillStyle: .crossHatch,
            strokeWidth: 4,
            strokeStyle: .dashed,
            roughness: 2,
            roundEdges: true,
            opacity: 60
        ),
        seed: 123_456,
        width: 120,
        height: 80,
        transform: Affine.rotation(0.3, pivotX: 10, pivotY: 10).then(.translation(40, 50))
    )

    static func arrow(_ length: Float, _ type: LineType = .straight, _ points: [Float]? = nil) -> VectorElement {
        VectorElement(
            id: Ids.next(),
            pageId: page,
            z: 5,
            kind: .line,
            style: VectorStyle(strokeColor: 0xFF1E_1E1E, strokeWidth: 2, roughness: 0),
            seed: 7,
            points: points ?? [0, 0, length, 0],
            lineType: type,
            startHead: .dot,
            endHead: .arrow
        )
    }
}

/// Android's `VectorTest`: the codec here; the folder format and the
/// sketcher where those are tested.
@Suite("Shapes and lines: the codec")
struct VectorCodecTests {
    let page = VectorSamples.page
    let box = VectorSamples.box

    @Test("the bytes hold everything")
    func bytesHoldEverything() throws {
        let back = try VectorCodec.decode(VectorCodec.encode(box), id: box.id, pageId: page, z: box.z, transform: box.transform)
        #expect(back == box)
        let line = VectorSamples.arrow(100, .curved, [0, 0, 50, -30, 100, 0])
        #expect(try VectorCodec.decode(VectorCodec.encode(line), id: line.id, pageId: page, z: line.z, transform: line.transform) == line)
    }

    @Test("bad bytes are refused")
    func badBytes() {
        let bytes = VectorCodec.encode(box)
        #expect(throws: ElementCodecError.self) {
            try VectorCodec.decode(Array(bytes.prefix(10)), id: box.id, pageId: page, z: 0, transform: .identity)
        }
        var future = bytes
        future[0] = 9
        #expect(throws: ElementCodecError.self) { try VectorCodec.decode(future, id: box.id, pageId: page, z: 0, transform: .identity) }
        // A line of one point is not a line.
        var one = Array(VectorCodec.encode(VectorSamples.arrow(10)).dropLast(8))
        one[35] = 1
        #expect(throws: ElementCodecError.self) { try VectorCodec.decode(one, id: box.id, pageId: page, z: 0, transform: .identity) }
    }

    @Test("a style out of range is brought within what can be stored")
    func sane() {
        let wild = VectorStyle(strokeColor: 0xFF00_0000, strokeWidth: 99, roughness: 7, opacity: 140).sane()
        #expect(wild.strokeWidth == 40)
        #expect(wild.roughness == 2)
        #expect(wild.opacity == 100)
        let nan = VectorStyle(strokeColor: 0xFF00_0000, strokeWidth: .nan, roughness: -1, opacity: -5).sane()
        #expect(nan.strokeWidth == 2)
        #expect(nan.roughness == 0)
        #expect(nan.opacity == 0)
    }

    @Test("a shape's extent is its box, or its points, padded for its width, its wobble and its heads")
    func extent() {
        // The web client's vectors, from Android's numbers.
        var diamond = box
        diamond.transform = .identity
        #expect(diamond.localBounds() == Bounds(0, 0, 120, 80))
        #expect(diamond.bounds == Bounds(-8, -8, 128, 88))
        let bent = VectorSamples.arrow(100, .curved, [0, 0, 50, -40, 100, 0])
        #expect(bent.localBounds() == Bounds(0, -40, 100, 0))
        #expect(bent.bounds == Bounds(-16, -56, 116, 16))
        #expect(VectorElement.headLength(2) == 15)
    }
}

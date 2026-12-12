import Foundation
import Testing
@testable import BanshoModel

/// The paper, transform and box cases of Android's `LayoutAndPaperTest`.
@Suite("Paper, transforms and boxes")
struct PaperAndAffineTests {
    let a4 = PageSize.a4

    @Test("ruled paper spaces its lines evenly inside the margins")
    func ruled() {
        let ruling = Ruling.of(.ruled, a4)
        let count = ruling.lines.count / 4
        #expect(count == 31)
        #expect(ruling.lines[1] == Ruling.ruledTopMargin)
        #expect(ruling.lines[5] - ruling.lines[1] == Ruling.ruleSpacing)
        #expect(ruling.lines[(count - 1) * 4 + 1] <= a4.height - Ruling.ruledBottomMargin)
        #expect(ruling.lines[0] == 0)
        #expect(ruling.lines[2] == a4.width)
    }

    @Test("grid and dots are centred so both margins match")
    func gridAndDots() {
        let grid = Ruling.of(.grid, a4)
        let dots = Ruling.of(.dots, a4)
        let firstX = grid.lines[0]
        let columns = (0..<(grid.lines.count / 4)).filter { grid.lines[$0 * 4] == grid.lines[$0 * 4 + 2] }.count
        let lastX = firstX + Float(columns - 1) * Ruling.gridSpacing
        #expect(abs((a4.width - lastX) - firstX) <= 0.01)
        #expect(dots.dotSpacing == Ruling.gridSpacing)
        #expect(abs(dots.dotOriginX - firstX) <= 0.001)
        #expect(dots.lines.isEmpty)
    }

    @Test("cornell paper has a title band, a cue column and a summary, and its strong lines meet")
    func cornell() {
        for size in [a4, a4.rotated(), PageSize.letter] {
            let ruling = Ruling.of(.cornell, size)
            let strong = ruling.accentLines
            #expect(strong.count == 12)
            let head = Ruling.cornellHeadHeight
            #expect(Array(strong[0..<4]) == [0, head, size.width, head])
            let summaryY = size.height - Ruling.cornellSummaryHeight
            #expect(Array(strong[8..<12]) == [0, summaryY, size.width, summaryY])
            let cueX = size.width * Ruling.cornellCueFraction
            #expect(Array(strong[4..<8]) == [cueX, head, cueX, summaryY])
            let rules = (0..<(ruling.lines.count / 4)).map { ruling.lines[$0 * 4 + 1] }
            #expect(rules.filter { $0 >= head && $0 <= summaryY }.count > 10)
            #expect(rules.filter { $0 > summaryY }.count >= 3)
            for y in rules {
                #expect(abs(y - head) >= Ruling.ruleSpacing / 2)
                #expect(abs(y - summaryY) >= Ruling.ruleSpacing / 2)
                #expect(y < size.height)
            }
        }
    }

    @Test("blank paper has no ruling")
    func blank() {
        #expect(Ruling.of(.blank, a4).isBlank)
        #expect(!Ruling.of(.ruled, a4).isBlank)
    }

    @Test("affine composition applies the first transform first")
    func composition() {
        let moveThenScale = Affine.translation(10, 0).then(.scale(2, 2))
        #expect(moveThenScale.mapX(1, 1) == 22)
        #expect(moveThenScale.mapY(1, 1) == 2)
    }

    @Test("affine inverse undoes the transform")
    func inverse() throws {
        let transform = Affine.rotation(Float(Double.pi / 5), pivotX: 30, pivotY: 40)
            .then(.scale(1.7, 0.6, pivotX: 5, pivotY: 5))
            .then(.translation(-12, 8))
        let inverse = try #require(transform.inverse())
        let x = transform.mapX(17, -3)
        let y = transform.mapY(17, -3)
        #expect(abs(inverse.mapX(x, y) - 17) <= 0.001)
        #expect(abs(inverse.mapY(x, y) - -3) <= 0.001)
    }

    @Test("scale and rotation hold their pivot still")
    func pivots() {
        let scale = Affine.scale(3, 3, pivotX: 20, pivotY: 30)
        let rotation = Affine.rotation(1.1, pivotX: 20, pivotY: 30)
        #expect(abs(scale.mapX(20, 30) - 20) <= 0.001)
        #expect(abs(scale.mapY(20, 30) - 30) <= 0.001)
        #expect(abs(rotation.mapX(20, 30) - 20) <= 0.001)
        #expect(abs(rotation.mapY(20, 30) - 30) <= 0.001)
        #expect(abs(scale.scaleFactor - 3) <= 0.001)
    }

    @Test("a collapsed transform has no inverse")
    func collapsed() {
        #expect(Affine.scale(0, 1).inverse() == nil)
    }

    @Test("a turn by nothing is not the identity, as on Android")
    func negativeZero() {
        // sin(0) negated is -0, and Kotlin's data class tells -0 from 0.
        #expect(!Affine.rotation(0).isIdentity)
        #expect(Affine(c: -0.0) != .identity)
        #expect(Affine(a: .nan) == Affine(a: .nan))
    }

    @Test("bounds transform takes the box around the moved corners")
    func boundsTransform() {
        let turned = Bounds(0, 0, 10, 4).transformed(.rotation(Float(Double.pi / 2)))
        #expect(abs(turned.left - -4) <= 0.001)
        #expect(abs(turned.right - 0) <= 0.001)
        #expect(abs(turned.top - 0) <= 0.001)
        #expect(abs(turned.bottom - 10) <= 0.001)
    }

    @Test("empty bounds is the identity for union and never intersects")
    func emptyBounds() {
        let box = Bounds(1, 2, 3, 4)
        #expect(Bounds.empty.union(box) == box)
        #expect(box.union(.empty) == box)
        #expect(!Bounds.empty.intersects(box))
        #expect(Bounds.empty.inflate(5).isEmpty)
    }
}

/// The parts of Kotlin and Java the port reproduces: how a float is written
/// and read, how text compares, how numbers in JSON are read.
@Suite("Kotlin's arithmetic and text")
struct KotlinCompatibilityTests {
    @Test("floats are written as Java 17 writes them")
    func floatText() {
        // Each pair is a float's bits and Java 17's Float.toString.
        let cases: [(UInt32, String)] = [
            (0x0000_0000, "0.0"), (0x8000_0000, "-0.0"), (0x3F80_0000, "1.0"), (0x4414_C000, "595.0"),
            (0x4452_78F6, "841.89"), (0x3DCC_CCCD, "0.1"), (0x3E99_999A, "0.3"), (0x3A83_126F, "0.001"),
            (0x3A83_126E, "9.999999E-4"), (0x4B18_9680, "1.0E7"), (0x4B18_967F, "9999999.0"),
            (0x5015_02F9, "1.0E10"), (0x3B03_126F, "0.002"), (0x0000_0001, "1.4E-45"),
            (0x7F7F_FFFF, "3.4028235E38"), (0x0080_0000, "1.17549435E-38"), (0x0000_1003, "5.744E-42"),
            (0x5EEA_1CDA, "8.434799E18"), (0x7F80_0000, "Infinity"), (0xFF80_0000, "-Infinity"), (0x7FC0_0000, "NaN"),
            (0x4CEB_79A3, "1.23456792E8"), (0x3727_C5AC, "1.0E-5"), (0x60AD_78EC, "1.0E20"),
        ]
        for (bits, java) in cases {
            #expect(JavaFloatText.string(Float(bitPattern: bits)) == java, "\(String(bits, radix: 16))")
        }
    }

    @Test("floats are read as Kotlin's toFloatOrNull reads them")
    func floatParse() {
        #expect(JavaFloatText.parse("1.5f") == 1.5)
        #expect(JavaFloatText.parse(" 1.5 ") == 1.5)
        #expect(JavaFloatText.parse("+5") == 5)
        #expect(JavaFloatText.parse(".5") == 0.5)
        #expect(JavaFloatText.parse("1.") == 1)
        #expect(JavaFloatText.parse("0X1P-2f") == 0.25)
        #expect(JavaFloatText.parse("0x1.8p1") == 3)
        #expect(JavaFloatText.parse("1e400") == .infinity)
        #expect(JavaFloatText.parse("NaN")?.isNaN == true)
        for bad in ["0x10", "1_000", "1e", "١", "Infinityf", "", "-", "e5"] {
            #expect(JavaFloatText.parse(bad) == nil, "\(bad)")
        }
    }

    @Test("text compares by UTF-16 units, as Kotlin's does")
    func textOrder() {
        #expect("é".kCompare("z") > 0)
        #expect("🙂".kCompare("\u{FFFF}") < 0)
        #expect("B".kCompare("a") == -31)
        #expect("a🙂b".kTake(2) == "a?")
        #expect(!"e\u{301}".kEquals("é"))
    }

    @Test("Kotlin's whole numbers are read as Kotlin reads them")
    func longs() {
        #expect(kToLongOrNull("+1") == 1)
        #expect(kToLongOrNull("-0") == 0)
        #expect(kToLongOrNull("０１") == 1)
        #expect(kToLongOrNull("١٢") == 12)
        #expect(kToLongOrNull("𝟎") == nil)
        #expect(kToLongOrNull("+") == nil)
        #expect(kToLongOrNull("9223372036854775807") == .max)
        #expect(kToLongOrNull("-9223372036854775808") == .min)
        #expect(kToLongOrNull("9223372036854775808") == nil)
        #expect(kToLongOrNull("1e3") == nil)
    }
}

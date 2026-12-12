import BanshoModel
import Foundation

/// The app's settings on this device, under Android's names and in its
/// encodings (`android/app/src/main/kotlin/app/bansho/settings/SettingsStore.kt`),
/// so they read the same once settings sync: the tools, how pages follow
/// each other, which notebooks are locked, and the appearance.
@MainActor
enum SettingsStore {
    private static var defaults: UserDefaults {
        #if DEBUG
        // A snapshot run starts from Android's defaults, whatever this Mac has saved.
        if Snapshot.scene != nil { return UserDefaults(suiteName: "bansho.snapshot") ?? .standard }
        #endif
        return .standard
    }

    private enum Key {
        static let tool = "tool"
        static let pen = "pen"
        static let ballpoint = "ballpoint"
        static let highlighter = "highlighter"
        static let shape = "shape"
        static let text = "text"
        static let textFont = "text_font"
        static let shapeKind = "shape_kind"
        static let arrow = "arrow"
        static let shapeLook = "shape_look"
        static let arrowLook = "arrow_look"
        static let arrowKind = "arrow_kind"
        static let eraserMode = "eraser_mode"
        static let eraserSize = "eraser_size"
        static let fingerMode = "finger_mode"
        static let stylusSeen = "stylus_seen"
        static let pageFlow = "page_flow"
        static let locked = "locked_notebooks"
    }

    // MARK: Tools

    static func loadTools() -> ToolState {
        let d = defaults
        var state = ToolState()
        state.tool = Tool.from(id: d.string(forKey: Key.tool))
        state.pen = decode(d.string(forKey: Key.pen), fallback: Defaults.pen)
        state.ballpoint = decode(d.string(forKey: Key.ballpoint), fallback: Defaults.ballpoint)
        state.highlighter = decode(d.string(forKey: Key.highlighter), fallback: Defaults.highlighter)
        // Shapes had six widths once; they now have three, as on a whiteboard.
        let shape = decode(d.string(forKey: Key.shape), fallback: Defaults.shape)
        state.shape = shape.sizes.count == Defaults.vectorWidths.count ? shape : InkPreset(colors: shape.colors, colorIndex: shape.colorIndex, sizes: Defaults.vectorWidths, sizeIndex: 1)
        let arrow = decode(d.string(forKey: Key.arrow), fallback: Defaults.arrow)
        state.arrow = arrow.sizes.count == Defaults.vectorWidths.count ? arrow : Defaults.arrow
        state.shapeLook = decodeLook(d.string(forKey: Key.shapeLook), fallback: Defaults.shapeLook)
        state.arrowLook = decodeLook(d.string(forKey: Key.arrowLook), fallback: Defaults.arrowLook)
        let kind = (d.string(forKey: Key.arrowKind) ?? "").split(separator: ",").map { Int($0) }
        if kind.count > 0, let id = kind[0] { state.arrowType = LineType.from(id: id) }
        if kind.count > 1, let id = kind[1] { state.arrowStart = LineHead.from(id: id) }
        if kind.count > 2, let id = kind[2] { state.arrowEnd = LineHead.from(id: id) }
        state.text = decode(d.string(forKey: Key.text), fallback: Defaults.text)
        state.textFont = TextFonts.known(d.string(forKey: Key.textFont) ?? "")
        if let id = d.object(forKey: Key.shapeKind) as? Int, let kind = ShapeKind.from(id: id) { state.shapeKind = kind }
        state.eraserMode = EraserMode.from(id: d.string(forKey: Key.eraserMode))
        if let size = d.object(forKey: Key.eraserSize) as? Int {
            state.eraserSizeIndex = min(max(size, 0), ToolState.eraserRadii.count - 1)
        }
        state.fingerMode = FingerMode.from(id: d.string(forKey: Key.fingerMode))
        state.stylusSeen = d.bool(forKey: Key.stylusSeen)
        return state
    }

    static func saveTools(_ state: ToolState) {
        let d = defaults
        d.set(state.tool.id, forKey: Key.tool)
        d.set(encode(state.pen), forKey: Key.pen)
        d.set(encode(state.ballpoint), forKey: Key.ballpoint)
        d.set(encode(state.highlighter), forKey: Key.highlighter)
        d.set(encode(state.shape), forKey: Key.shape)
        d.set(encode(state.text), forKey: Key.text)
        d.set(state.textFont, forKey: Key.textFont)
        d.set(state.shapeKind.id, forKey: Key.shapeKind)
        d.set(encode(state.arrow), forKey: Key.arrow)
        d.set(encodeLook(state.shapeLook), forKey: Key.shapeLook)
        d.set(encodeLook(state.arrowLook), forKey: Key.arrowLook)
        d.set("\(state.arrowType.id),\(state.arrowStart.id),\(state.arrowEnd.id)", forKey: Key.arrowKind)
        d.set(state.eraserMode.rawValue, forKey: Key.eraserMode)
        d.set(state.eraserSizeIndex, forKey: Key.eraserSize)
        d.set(state.fingerMode.rawValue, forKey: Key.fingerMode)
        d.set(state.stylusSeen, forKey: Key.stylusSeen)
    }

    // MARK: Notebooks

    static var pageFlow: PageFlow {
        get { PageFlow.from(id: defaults.string(forKey: Key.pageFlow)) }
        set { defaults.set(newValue.rawValue, forKey: Key.pageFlow) }
    }

    /// A notebook stays locked until it is unlocked, on this device.
    static func isLocked(_ notebookId: String) -> Bool {
        (defaults.stringArray(forKey: Key.locked) ?? []).contains(notebookId)
    }

    static func setLocked(_ notebookId: String, _ locked: Bool) {
        var ids = Set(defaults.stringArray(forKey: Key.locked) ?? [])
        if locked { ids.insert(notebookId) } else { ids.remove(notebookId) }
        defaults.set(ids.sorted(), forKey: Key.locked)
    }

    // MARK: Encodings, Android's own

    /// "colours|colour index|sizes|size index", colours as hex and sizes as decimals.
    static func encode(_ preset: InkPreset) -> String {
        [
            preset.colors.map { String($0, radix: 16) }.joined(separator: ","),
            String(preset.colorIndex),
            preset.sizes.map { kotlinFloat($0) }.joined(separator: ","),
            String(preset.sizeIndex),
        ].joined(separator: "|")
    }

    /// A stored preset, or the fallback if any part of it is not as expected.
    static func decode(_ text: String?, fallback: InkPreset) -> InkPreset {
        guard let text else { return fallback }
        let parts = text.split(separator: "|", omittingEmptySubsequences: false).map(String.init)
        guard parts.count == 4 else { return fallback }
        let colors = parts[0].split(separator: ",").compactMap { UInt32($0, radix: 16).map { $0 | 0xFF00_0000 } }
        let sizes = parts[2].split(separator: ",").compactMap { Float($0) }
        guard colors.count == fallback.colors.count, sizes.count == fallback.sizes.count,
              let colorIndex = Int(parts[1]), let sizeIndex = Int(parts[3]),
              sizes.allSatisfy({ $0.isFinite && $0 >= BrushSpec.minSize && $0 <= BrushSpec.maxSize }) else { return fallback }
        return InkPreset(
            colors: colors,
            colorIndex: min(max(colorIndex, 0), colors.count - 1),
            sizes: sizes,
            sizeIndex: min(max(sizeIndex, 0), sizes.count - 1)
        )
    }

    /// "fill|fill style|stroke style|roughness|round|opacity", the fill as hex. Colour and width live in the preset.
    static func encodeLook(_ look: VectorStyle) -> String {
        [String(look.fillColor, radix: 16), String(look.fillStyle.rawValue), String(look.strokeStyle.rawValue),
         String(look.roughness), look.roundEdges ? "1" : "0", String(look.opacity)].joined(separator: "|")
    }

    static func decodeLook(_ text: String?, fallback: VectorStyle) -> VectorStyle {
        guard let parts = text?.split(separator: "|", omittingEmptySubsequences: false).map(String.init), parts.count == 6,
              let fill = UInt32(parts[0], radix: 16), let fillStyle = Int(parts[1]), let strokeStyle = Int(parts[2]),
              let roughness = Int(parts[3]), let opacity = Int(parts[5]) else { return fallback }
        var look = fallback
        look.fillColor = fill
        look.fillStyle = VectorFillStyle.from(id: fillStyle)
        look.strokeStyle = VectorStrokeStyle.from(id: strokeStyle)
        look.roughness = roughness
        look.roundEdges = parts[4] == "1"
        look.opacity = opacity
        return look.sane()
    }

    /// A float as Kotlin's `toString` writes it: "1.0", not "1".
    private static func kotlinFloat(_ value: Float) -> String {
        let text = "\(value)"
        return text.contains(".") || text.contains("e") ? text : text + ".0"
    }
}

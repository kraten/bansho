import SwiftUI

/// Bansho's own icons, drawn on a 24 unit grid: Android's `BanshoIcons`
/// (android/app/src/main/kotlin/app/bansho/ui/icons/BanshoIcons.kt), one case
/// for each, named as there.
///
/// The house style is a pen line two units thick with round ends. Where an
/// icon shows an object, at most one part of it is filled in solid. The
/// drawings themselves are in `BanshoIconArt.swift`.
enum BanshoIcon: String, CaseIterable, Sendable {
    case back
    case chevronRight
    case chevronDown
    case undo
    case redo
    case lasso
    case font
    case bold
    case italic
    case underline
    case strike
    case alignStart
    case alignCenter
    case alignEnd
    case plus
    case close
    case check
    case more
    case search
    case pages
    case star
    case starFilled
    case share
    case `import`
    case trash
    case home
    case folder
    case notebook
    case grid
    case addPage
    case tune
    case minus
    case edit
    case fitWidth
    case copy
    case moveToFolder
    case folderAdd
    case link
    case unlink
    case page
    case outside
    case table
    case rowAdd
    case rowRemove
    case columnAdd
    case columnRemove
    case heading
    case colour
    case fill
    case cutout
    case toFront
    case forward
    case backward
    case toBack
    case folderLink
    case sync
    case restore
    case deleteForever
    case clock
    case sortName
    case calendar
    case arrowUp
    case arrowDown
    case paper
    case stylus
    case scribble
    case pan
    case themeSystem
    case themeLight
    case themeDark
    case licence
    case lock
    case lockOpen
    case viewVertical
    case viewHorizontal
}

/// One icon's drawing on the 24 unit grid: the lines, stroked two units wide
/// with round ends and joins, and the parts filled solid.
struct IconArt {
    var lines: Path
    var solids: Path

    init(lines: Path = Path(), solids: Path = Path()) {
        self.lines = lines
        self.solids = solids
    }

    static let empty = IconArt()
}

/// An icon drawn at a size, in one colour, as Android's `Icon` draws an
/// `ImageVector` tinted.
struct IconView: View {
    let icon: BanshoIcon
    var size: CGFloat = 24
    var color: Color = Tone.ink

    init(_ icon: BanshoIcon, size: CGFloat = 24, color: Color = Tone.ink) {
        self.icon = icon
        self.size = size
        self.color = color
    }

    var body: some View {
        Canvas { context, canvasSize in
            let art = icon.art
            let scale = canvasSize.width / 24
            context.scaleBy(x: scale, y: scale)
            // Android draws an icon's paths into one image and tints that, so a
            // see-through colour is as deep where a line crosses a solid part as
            // anywhere else. The same here: the parts go down opaque in one layer,
            // and the layer takes the colour's opacity.
            var ink = color.resolve(in: context.environment)
            let opacity = Double(ink.opacity)
            ink.opacity = 1
            let draw = { (layer: inout GraphicsContext) in
                layer.stroke(
                    art.lines,
                    with: .color(Color(ink)),
                    style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)
                )
                layer.fill(art.solids, with: .color(Color(ink)))
            }
            if opacity < 1 {
                context.opacity = opacity
                context.drawLayer { layer in draw(&layer) }
            } else {
                draw(&context)
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

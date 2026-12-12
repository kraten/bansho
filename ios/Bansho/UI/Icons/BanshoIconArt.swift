import SwiftUI

// The drawings of Bansho's icons, ported coordinate for coordinate from
// Android's `BanshoIcons` (android/app/src/main/kotlin/app/bansho/ui/icons/BanshoIcons.kt).
// Each is written with the same path commands in the same order, through a
// builder that turns them into a path the way Compose does when it draws an
// `ImageVector`, arcs included, so both platforms draw the same lines.

extension BanshoIcon {
    /// This icon's drawing on the 24 unit grid. Each one is built the first
    /// time it is asked for, then kept.
    var art: IconArt {
        switch self {
        case .back: IconDrawings.back
        case .chevronRight: IconDrawings.chevronRight
        case .chevronDown: IconDrawings.chevronDown
        case .undo: IconDrawings.undo
        case .redo: IconDrawings.redo
        case .lasso: IconDrawings.lasso
        case .font: IconDrawings.font
        case .bold: IconDrawings.bold
        case .italic: IconDrawings.italic
        case .underline: IconDrawings.underline
        case .strike: IconDrawings.strike
        case .alignStart: IconDrawings.alignStart
        case .alignCenter: IconDrawings.alignCenter
        case .alignEnd: IconDrawings.alignEnd
        case .plus: IconDrawings.plus
        case .close: IconDrawings.close
        case .check: IconDrawings.check
        case .more: IconDrawings.more
        case .search: IconDrawings.search
        case .pages: IconDrawings.pages
        case .star: IconDrawings.star
        case .starFilled: IconDrawings.starFilled
        case .share: IconDrawings.share
        case .import: IconDrawings.import
        case .trash: IconDrawings.trash
        case .home: IconDrawings.home
        case .folder: IconDrawings.folder
        case .notebook: IconDrawings.notebook
        case .grid: IconDrawings.grid
        case .addPage: IconDrawings.addPage
        case .tune: IconDrawings.tune
        case .minus: IconDrawings.minus
        case .edit: IconDrawings.edit
        case .fitWidth: IconDrawings.fitWidth
        case .copy: IconDrawings.copy
        case .moveToFolder: IconDrawings.moveToFolder
        case .folderAdd: IconDrawings.folderAdd
        case .link: IconDrawings.link
        case .unlink: IconDrawings.unlink
        case .page: IconDrawings.page
        case .outside: IconDrawings.outside
        case .table: IconDrawings.table
        case .rowAdd: IconDrawings.rowAdd
        case .rowRemove: IconDrawings.rowRemove
        case .columnAdd: IconDrawings.columnAdd
        case .columnRemove: IconDrawings.columnRemove
        case .heading: IconDrawings.heading
        case .colour: IconDrawings.colour
        case .fill: IconDrawings.fill
        case .cutout: IconDrawings.cutout
        case .toFront: IconDrawings.toFront
        case .forward: IconDrawings.forward
        case .backward: IconDrawings.backward
        case .toBack: IconDrawings.toBack
        case .folderLink: IconDrawings.folderLink
        case .sync: IconDrawings.sync
        case .restore: IconDrawings.restore
        case .deleteForever: IconDrawings.deleteForever
        case .clock: IconDrawings.clock
        case .sortName: IconDrawings.sortName
        case .calendar: IconDrawings.calendar
        case .arrowUp: IconDrawings.arrowUp
        case .arrowDown: IconDrawings.arrowDown
        case .paper: IconDrawings.paper
        case .stylus: IconDrawings.stylus
        case .scribble: IconDrawings.scribble
        case .pan: IconDrawings.pan
        case .themeSystem: IconDrawings.themeSystem
        case .themeLight: IconDrawings.themeLight
        case .themeDark: IconDrawings.themeDark
        case .licence: IconDrawings.licence
        case .lock: IconDrawings.lock
        case .lockOpen: IconDrawings.lockOpen
        case .viewVertical: IconDrawings.viewVertical
        case .viewHorizontal: IconDrawings.viewHorizontal
        }
    }
}

/// Every icon's drawing, one static each as Android's `BanshoIcons` has one
/// `val` each. A static is set the first time it is read, which is the cache.
private enum IconDrawings {
    static let back = icon { art in
        art.line { p in
            p.moveTo(14.5, 5)
            p.lineTo(7.5, 12)
            p.lineTo(14.5, 19)
        }
    }

    static let chevronRight = icon { art in
        art.line { p in
            p.moveTo(9.5, 5)
            p.lineTo(16.5, 12)
            p.lineTo(9.5, 19)
        }
    }

    static let chevronDown = icon { art in
        art.line { p in
            p.moveTo(6, 9.5)
            p.lineTo(12, 15.5)
            p.lineTo(18, 9.5)
        }
    }

    static let undo = icon { art in
        art.line { p in
            p.moveTo(9, 5)
            p.lineTo(4.5, 9.5)
            p.lineTo(9, 14)
        }
        art.line { p in
            p.moveTo(5, 9.5)
            p.horizontalLineTo(14)
            p.arcTo(5, 5, 0, false, true, 14, 19.5)
            p.horizontalLineTo(9.5)
        }
    }

    static let redo = icon { art in
        art.line { p in
            p.moveTo(15, 5)
            p.lineTo(19.5, 9.5)
            p.lineTo(15, 14)
        }
        art.line { p in
            p.moveTo(19, 9.5)
            p.horizontalLineTo(10)
            p.arcTo(5, 5, 0, false, false, 10, 19.5)
            p.horizontalLineTo(14.5)
        }
    }

    /// The lasso: a loop drawn in dashes, the way a selection is marked on the
    /// page, with the rope's end hanging from it and a knot at its tip.
    static let lasso = icon { art in
        art.line { p in
            // Nine dashes round a slightly tilted loop, leaving a gap where the rope leaves it.
            let dashes = 9
            for dash in 0..<dashes {
                let from = lassoGapAngle + (2.0 * Double.pi - lassoGap) * Double(dash) / Double(dashes)
                let to = from + (2.0 * Double.pi - lassoGap) / Double(dashes) * 0.58
                for step in 0...5 {
                    let angle = from + (to - from) * Double(step) / 5
                    // Worked in doubles and kept as floats, as Android does.
                    let x = CGFloat(Float(lassoX + lassoRX * cos(angle) * lassoCos - lassoRY * sin(angle) * lassoSin))
                    let y = CGFloat(Float(lassoY + lassoRX * cos(angle) * lassoSin + lassoRY * sin(angle) * lassoCos))
                    if step == 0 { p.moveTo(x, y) } else { p.lineTo(x, y) }
                }
            }
        }
        art.line { p in
            // The rope, from the gap in the loop down to the knot.
            p.moveTo(7.9, 14.1)
            p.curveTo(6.2, 15.6, 6.1, 18.1, 8.3, 19.1)
        }
        art.solid { p in p.dot(9.9, 19.4, 1.55) }
    }

    /// A font: a capital A, its crossbar low, as a type specimen shows it.
    static let font = icon { art in
        art.line { p in
            p.moveTo(5, 19.5)
            p.lineTo(12, 4.5)
            p.lineTo(19, 19.5)
            p.moveTo(7.7, 14)
            p.horizontalLineTo(16.3)
        }
    }

    /// Bold: a heavy capital B, its two bowls stacked.
    static let bold = icon { art in
        art.line { p in
            p.moveTo(7, 4.5)
            p.horizontalLineTo(13)
            p.arcTo(3.75, 3.75, 0, false, true, 13, 12)
            p.horizontalLineTo(7)
            p.close()
            p.moveTo(7, 12)
            p.horizontalLineTo(14)
            p.arcTo(3.75, 3.75, 0, false, true, 14, 19.5)
            p.horizontalLineTo(7)
            p.close()
        }
    }

    /// Italic: a slanted stem between a cap and a foot.
    static let italic = icon { art in
        art.line { p in
            p.moveTo(10, 4.5)
            p.horizontalLineTo(18)
            p.moveTo(6, 19.5)
            p.horizontalLineTo(14)
            p.moveTo(14.5, 4.5)
            p.lineTo(9.5, 19.5)
        }
    }

    /// Underline: a U standing on a rule.
    static let underline = icon { art in
        art.line { p in
            p.moveTo(7, 4)
            p.verticalLineTo(11)
            p.arcTo(5, 5, 0, false, false, 17, 11)
            p.verticalLineTo(4)
            p.moveTo(5.5, 20)
            p.horizontalLineTo(18.5)
        }
    }

    /// Strike through: an S with a rule across its middle.
    static let strike = icon { art in
        art.line { p in
            p.moveTo(16.8, 7.2)
            p.curveTo(16.2, 5.4, 14.4, 4.5, 12, 4.5)
            p.curveTo(9.2, 4.5, 7.4, 5.9, 7.4, 8)
            p.curveTo(7.4, 9.6, 8.6, 10.6, 10.6, 11.2)
            p.moveTo(13.6, 13.1)
            p.curveTo(15.6, 13.8, 16.8, 14.8, 16.8, 16.3)
            p.curveTo(16.8, 18.4, 14.8, 19.5, 12, 19.5)
            p.curveTo(9.6, 19.5, 7.6, 18.6, 7, 16.8)
            p.moveTo(4.5, 12.2)
            p.horizontalLineTo(19.5)
        }
    }

    /// Lines that start at the left.
    static let alignStart = icon { art in
        art.line { p in
            p.moveTo(4.5, 6)
            p.horizontalLineTo(19.5)
            p.moveTo(4.5, 10)
            p.horizontalLineTo(14.5)
            p.moveTo(4.5, 14)
            p.horizontalLineTo(19.5)
            p.moveTo(4.5, 18)
            p.horizontalLineTo(12.5)
        }
    }

    /// Lines centred.
    static let alignCenter = icon { art in
        art.line { p in
            p.moveTo(4.5, 6)
            p.horizontalLineTo(19.5)
            p.moveTo(7, 10)
            p.horizontalLineTo(17)
            p.moveTo(4.5, 14)
            p.horizontalLineTo(19.5)
            p.moveTo(8, 18)
            p.horizontalLineTo(16)
        }
    }

    /// Lines that end at the right.
    static let alignEnd = icon { art in
        art.line { p in
            p.moveTo(4.5, 6)
            p.horizontalLineTo(19.5)
            p.moveTo(9.5, 10)
            p.horizontalLineTo(19.5)
            p.moveTo(4.5, 14)
            p.horizontalLineTo(19.5)
            p.moveTo(11.5, 18)
            p.horizontalLineTo(19.5)
        }
    }

    static let plus = icon { art in
        art.line { p in
            p.moveTo(12, 5)
            p.verticalLineTo(19)
            p.moveTo(5, 12)
            p.horizontalLineTo(19)
        }
    }

    static let close = icon { art in
        art.line { p in
            p.moveTo(6, 6)
            p.lineTo(18, 18)
            p.moveTo(18, 6)
            p.lineTo(6, 18)
        }
    }

    static let check = icon { art in
        art.line { p in
            p.moveTo(5, 12.5)
            p.lineTo(10, 17.5)
            p.lineTo(19, 7)
        }
    }

    static let more = icon { art in
        art.solid { p in
            p.dot(5.5, 12, 1.9)
            p.dot(12, 12, 1.9)
            p.dot(18.5, 12, 1.9)
        }
    }

    static let search = icon { art in
        art.line { p in
            p.moveTo(16, 10.5)
            p.arcTo(5.5, 5.5, 0, true, true, 5, 10.5)
            p.arcTo(5.5, 5.5, 0, true, true, 16, 10.5)
            p.moveTo(14.6, 14.6)
            p.lineTo(19.5, 19.5)
        }
    }

    /// Two sheets: the front one solid, the one behind it in outline.
    static let pages = icon { art in
        art.solid { p in p.roundRect(4, 8.5, 14.5, 21, 1.5) }
        art.line { p in
            p.moveTo(9.5, 5.5)
            p.verticalLineTo(4.5)
            p.arcTo(1.5, 1.5, 0, false, true, 11, 3)
            p.horizontalLineTo(18.5)
            p.arcTo(1.5, 1.5, 0, false, true, 20, 4.5)
            p.verticalLineTo(14)
            p.arcTo(1.5, 1.5, 0, false, true, 18.5, 15.5)
            p.horizontalLineTo(17.5)
        }
    }

    static let star = icon { art in
        art.path(fill: false, strokeLineWidth: 1.8) { p in p.starOutline() }
    }

    static let starFilled = icon { art in
        art.path(fill: true, strokeLineWidth: 1.8) { p in p.starOutline() }
    }

    /// A tray with an arrow leaving it.
    static let share = icon { art in
        art.line { p in
            p.moveTo(12, 15)
            p.verticalLineTo(4)
            p.moveTo(8, 8)
            p.lineTo(12, 4)
            p.lineTo(16, 8)
            p.moveTo(5, 13.5)
            p.verticalLineTo(18)
            p.arcTo(1.5, 1.5, 0, false, false, 6.5, 19.5)
            p.horizontalLineTo(17.5)
            p.arcTo(1.5, 1.5, 0, false, false, 19, 18)
            p.verticalLineTo(13.5)
        }
    }

    /// A tray with an arrow arriving in it.
    static let `import` = icon { art in
        art.line { p in
            p.moveTo(12, 4)
            p.verticalLineTo(15)
            p.moveTo(8, 11)
            p.lineTo(12, 15)
            p.lineTo(16, 11)
            p.moveTo(5, 13.5)
            p.verticalLineTo(18)
            p.arcTo(1.5, 1.5, 0, false, false, 6.5, 19.5)
            p.horizontalLineTo(17.5)
            p.arcTo(1.5, 1.5, 0, false, false, 19, 18)
            p.verticalLineTo(13.5)
        }
    }

    /// A bin with a solid lid.
    static let trash = icon { art in
        art.solid { p in p.roundRect(4.5, 6, 19.5, 8.2, 1) }
        art.line { p in
            p.moveTo(9.5, 6)
            p.verticalLineTo(4.3)
            p.horizontalLineTo(14.5)
            p.verticalLineTo(6)
            p.moveTo(6.6, 11)
            p.lineTo(7.5, 19.5)
            p.horizontalLineTo(16.5)
            p.lineTo(17.4, 11)
        }
    }

    /// A house: the top of the library.
    static let home = icon { art in
        art.line { p in
            p.moveTo(4.5, 11)
            p.lineTo(12, 4.5)
            p.lineTo(19.5, 11)
            p.verticalLineTo(18)
            p.arcTo(1.5, 1.5, 0, false, true, 18, 19.5)
            p.horizontalLineTo(6)
            p.arcTo(1.5, 1.5, 0, false, true, 4.5, 18)
            p.close()
        }
        art.line { p in
            p.moveTo(10, 19.5)
            p.verticalLineTo(14.5)
            p.horizontalLineTo(14)
            p.verticalLineTo(19.5)
        }
    }

    /// A folder seen from the front, its tab at the upper left.
    static let folder = icon { art in art.folderOutline() }

    /// A bound notebook: its cover, and the spine marked down the left side.
    static let notebook = icon { art in
        art.line { p in p.roundRect(5, 3.5, 19, 20.5, 2) }
        art.line { p in
            p.moveTo(9, 3.5)
            p.verticalLineTo(20.5)
        }
        art.line { p in
            p.moveTo(12.5, 8.5)
            p.horizontalLineTo(15.5)
        }
    }

    /// Four sheets laid out in a square: every page at once.
    static let grid = icon { art in
        art.line { p in p.roundRect(4, 4, 10.5, 10.5, 1.5) }
        art.line { p in p.roundRect(13.5, 4, 20, 10.5, 1.5) }
        art.line { p in p.roundRect(4, 13.5, 10.5, 20, 1.5) }
        art.line { p in p.roundRect(13.5, 13.5, 20, 20, 1.5) }
    }

    /// A sheet with a plus on it: one more page.
    static let addPage = icon { art in
        art.line { p in p.roundRect(4.5, 3.5, 19.5, 20.5, 2) }
        art.line { p in
            p.moveTo(12, 8.5)
            p.verticalLineTo(15.5)
            p.moveTo(8.5, 12)
            p.horizontalLineTo(15.5)
        }
    }

    /// Two sliders: the finer settings of something.
    static let tune = icon { art in
        art.line { p in
            p.moveTo(4, 8)
            p.horizontalLineTo(11)
            p.moveTo(16, 8)
            p.horizontalLineTo(20)
            p.moveTo(4, 16)
            p.horizontalLineTo(8)
            p.moveTo(13, 16)
            p.horizontalLineTo(20)
        }
        art.line { p in p.dot(13.5, 8, 2.4) }
        art.line { p in p.dot(10.5, 16, 2.4) }
    }

    static let minus = icon { art in
        art.line { p in
            p.moveTo(5, 12)
            p.horizontalLineTo(19)
        }
    }

    /// A pencil: rename, edit.
    static let edit = icon { art in
        art.line { p in
            p.moveTo(4.5, 19.5)
            p.lineTo(5.4, 15.4)
            p.lineTo(15.8, 5)
            p.arcTo(1.6, 1.6, 0, false, true, 18.1, 5)
            p.lineTo(19, 5.9)
            p.arcTo(1.6, 1.6, 0, false, true, 19, 8.2)
            p.lineTo(8.6, 18.6)
            p.close()
        }
        art.line { p in
            p.moveTo(13.8, 7)
            p.lineTo(17, 10.2)
        }
    }

    /// Arrows out to the two sides: fit the page to the width.
    static let fitWidth = icon { art in
        art.line { p in
            p.moveTo(4, 12)
            p.horizontalLineTo(20)
            p.moveTo(7.5, 8.5)
            p.lineTo(4, 12)
            p.lineTo(7.5, 15.5)
            p.moveTo(16.5, 8.5)
            p.lineTo(20, 12)
            p.lineTo(16.5, 15.5)
        }
    }

    /// A second sheet laid over the first: make a copy.
    static let copy = icon { art in
        art.line { p in p.roundRect(4, 8, 15.5, 20.5, 2) }
        art.line { p in
            p.moveTo(8.5, 8)
            p.verticalLineTo(5.5)
            p.arcTo(2, 2, 0, false, true, 10.5, 3.5)
            p.horizontalLineTo(18)
            p.arcTo(2, 2, 0, false, true, 20, 5.5)
            p.verticalLineTo(13)
            p.arcTo(2, 2, 0, false, true, 18, 15)
            p.horizontalLineTo(15.5)
        }
    }

    /// A folder with an arrow going into it: put something in a folder.
    static let moveToFolder = icon { art in
        art.folderOutline()
        art.line { p in
            p.moveTo(8, 13.2)
            p.horizontalLineTo(15.5)
            p.moveTo(12.8, 10.5)
            p.lineTo(15.5, 13.2)
            p.lineTo(12.8, 15.9)
        }
    }

    /// A folder with a plus on its front: a new folder.
    static let folderAdd = icon { art in
        art.folderOutline()
        art.line { p in
            p.moveTo(12, 10.7)
            p.verticalLineTo(15.7)
            p.moveTo(9.5, 13.2)
            p.horizontalLineTo(14.5)
        }
    }

    /// Two links of a chain: where something leads.
    static let link = icon { art in
        art.line { p in
            p.moveTo(10.6, 13.4)
            p.arcTo(3.6, 3.6, 0, false, false, 15.7, 13.4)
            p.lineTo(18.6, 10.5)
            p.arcTo(3.6, 3.6, 0, false, false, 13.5, 5.4)
            p.lineTo(12.2, 6.7)
            p.moveTo(13.4, 10.6)
            p.arcTo(3.6, 3.6, 0, false, false, 8.3, 10.6)
            p.lineTo(5.4, 13.5)
            p.arcTo(3.6, 3.6, 0, false, false, 10.5, 18.6)
            p.lineTo(11.8, 17.3)
        }
    }

    /// A chain come apart: no longer leading anywhere.
    static let unlink = icon { art in
        art.line { p in
            p.moveTo(15.7, 13.4)
            p.lineTo(18.6, 10.5)
            p.arcTo(3.6, 3.6, 0, false, false, 13.5, 5.4)
            p.lineTo(12.2, 6.7)
            p.moveTo(8.3, 10.6)
            p.lineTo(5.4, 13.5)
            p.arcTo(3.6, 3.6, 0, false, false, 10.5, 18.6)
            p.lineTo(11.8, 17.3)
        }
        art.line { p in
            p.moveTo(8, 3.5)
            p.verticalLineTo(5.5)
            p.moveTo(3.5, 8)
            p.horizontalLineTo(5.5)
            p.moveTo(16, 20.5)
            p.verticalLineTo(18.5)
            p.moveTo(20.5, 16)
            p.horizontalLineTo(18.5)
        }
    }

    /// One sheet with two lines on it: a page.
    static let page = icon { art in
        art.line { p in p.roundRect(5.5, 3.5, 18.5, 20.5, 2) }
        art.line { p in
            p.moveTo(9, 9)
            p.horizontalLineTo(15)
            p.moveTo(9, 13)
            p.horizontalLineTo(13)
        }
    }

    /// A box with an arrow leaving it at the corner: open somewhere else.
    static let outside = icon { art in
        art.line { p in
            p.moveTo(10.5, 5.5)
            p.horizontalLineTo(6.5)
            p.arcTo(2, 2, 0, false, false, 4.5, 7.5)
            p.verticalLineTo(17.5)
            p.arcTo(2, 2, 0, false, false, 6.5, 19.5)
            p.horizontalLineTo(16.5)
            p.arcTo(2, 2, 0, false, false, 18.5, 17.5)
            p.verticalLineTo(13.5)
        }
        art.line { p in
            p.moveTo(14, 4.5)
            p.horizontalLineTo(19.5)
            p.verticalLineTo(10)
            p.moveTo(19.5, 4.5)
            p.lineTo(11.5, 12.5)
        }
    }

    /// A table: a frame of rows and columns.
    static let table = icon { art in
        art.line { p in p.roundRect(3.5, 4.5, 20.5, 19.5, 2) }
        art.line { p in
            p.moveTo(3.5, 9.5)
            p.horizontalLineTo(20.5)
            p.moveTo(3.5, 14.5)
            p.horizontalLineTo(20.5)
            p.moveTo(10, 9.5)
            p.verticalLineTo(19.5)
        }
    }

    /// A table with a row more coming beneath it.
    static let rowAdd = icon { art in
        art.line { p in p.roundRect(3.5, 3.5, 20.5, 13.5, 2) }
        art.line { p in
            p.moveTo(3.5, 8.5)
            p.horizontalLineTo(20.5)
            p.moveTo(12, 3.5)
            p.verticalLineTo(13.5)
            p.moveTo(12, 16.5)
            p.verticalLineTo(21.5)
            p.moveTo(9.5, 19)
            p.horizontalLineTo(14.5)
        }
    }

    /// A table with its last row going.
    static let rowRemove = icon { art in
        art.line { p in p.roundRect(3.5, 3.5, 20.5, 13.5, 2) }
        art.line { p in
            p.moveTo(3.5, 8.5)
            p.horizontalLineTo(20.5)
            p.moveTo(12, 3.5)
            p.verticalLineTo(13.5)
            p.moveTo(9.5, 19)
            p.horizontalLineTo(14.5)
        }
    }

    /// A table with a column more coming beside it.
    static let columnAdd = icon { art in
        art.line { p in p.roundRect(2.5, 3.5, 13.5, 20.5, 2) }
        art.line { p in
            p.moveTo(8, 3.5)
            p.verticalLineTo(20.5)
            p.moveTo(2.5, 12)
            p.horizontalLineTo(13.5)
            p.moveTo(19, 9.5)
            p.verticalLineTo(14.5)
            p.moveTo(16.5, 12)
            p.horizontalLineTo(21.5)
        }
    }

    /// A table with its last column going.
    static let columnRemove = icon { art in
        art.line { p in p.roundRect(2.5, 3.5, 13.5, 20.5, 2) }
        art.line { p in
            p.moveTo(8, 3.5)
            p.verticalLineTo(20.5)
            p.moveTo(2.5, 12)
            p.horizontalLineTo(13.5)
            p.moveTo(16.5, 12)
            p.horizontalLineTo(21.5)
        }
    }

    /// A table whose top row is filled in: a row of headings.
    static let heading = icon { art in
        art.solid { p in
            p.moveTo(3.5, 10)
            p.verticalLineTo(6.5)
            p.arcTo(2, 2, 0, false, true, 5.5, 4.5)
            p.horizontalLineTo(18.5)
            p.arcTo(2, 2, 0, false, true, 20.5, 6.5)
            p.verticalLineTo(10)
            p.close()
        }
        art.line { p in p.roundRect(3.5, 4.5, 20.5, 19.5, 2) }
        art.line { p in
            p.moveTo(3.5, 14.75)
            p.horizontalLineTo(20.5)
            p.moveTo(12, 10)
            p.verticalLineTo(19.5)
        }
    }

    /// A drop of ink: the colour of what is chosen.
    static let colour = icon { art in
        art.line { p in
            p.moveTo(12, 3.5)
            p.curveTo(12, 3.5, 5.5, 10.2, 5.5, 14.5)
            p.arcTo(6.5, 6.5, 0, false, false, 18.5, 14.5)
            p.curveTo(18.5, 10.2, 12, 3.5, 12, 3.5)
            p.close()
        }
    }

    /// A shape's fill: a box whose lower part is filled, as a glass is, the outline left open above.
    static let fill = icon { art in
        art.line { p in
            p.moveTo(5.5, 4)
            p.lineTo(18.5, 4)
            p.arcTo(1.5, 1.5, 0, false, true, 20, 5.5)
            p.lineTo(20, 18.5)
            p.arcTo(1.5, 1.5, 0, false, true, 18.5, 20)
            p.lineTo(5.5, 20)
            p.arcTo(1.5, 1.5, 0, false, true, 4, 18.5)
            p.lineTo(4, 5.5)
            p.arcTo(1.5, 1.5, 0, false, true, 5.5, 4)
            p.close()
        }
        art.solid { p in p.roundRect(6.5, 11, 17.5, 17.5, 1) }
    }

    /// A picture's background taken away: the figure kept, solid, standing in front of a frame
    /// that is only dots now, the way the background is only a trace once it is gone.
    static let cutout = icon { art in
        art.solid { p in
            // The frame, a dot every four units round a square with corners of 3.5, none where
            // the figure stands on its lower edge.
            let corner = CGFloat(Float(4.03))
            let far = CGFloat(Float(24) - Float(4.03))
            p.dot(corner, corner, 1)
            p.dot(8, 3, 1)
            p.dot(12, 3, 1)
            p.dot(16, 3, 1)
            p.dot(far, corner, 1)
            p.dot(21, 8, 1)
            p.dot(21, 12, 1)
            p.dot(21, 16, 1)
            p.dot(far, far, 1)
            p.dot(corner, far, 1)
            p.dot(3, 16, 1)
            p.dot(3, 12, 1)
            p.dot(3, 8, 1)
            // The figure: a head, and shoulders whose base lies along the dots' outer edge, so
            // the icon spans 2 to 22 each way and sits centred.
            p.dot(12, 9.8, 3.2)
            p.moveTo(6.3, 21)
            p.curveTo(6.3, 17.2, 8.9, 14.8, 12, 14.8)
            p.curveTo(15.1, 14.8, 17.7, 17.2, 17.7, 21)
            p.arcTo(1, 1, 0, false, true, 16.7, 22)
            p.horizontalLineTo(7.3)
            p.arcTo(1, 1, 0, false, true, 6.3, 21)
            p.close()
        }
    }

    // ---- Arranging: a solid square is what is selected, outlined ones the rest. Where they
    // overlap, what is behind stops short of what is in front, so the stack reads at a glance.

    /// The selection in front of two others.
    static let toFront = icon { art in
        art.line { p in
            p.moveTo(11, 5.5)
            p.lineTo(11, 3)
            p.lineTo(3, 3)
            p.lineTo(3, 11)
            p.lineTo(5.5, 11)
            p.moveTo(13, 18.5)
            p.lineTo(13, 21)
            p.lineTo(21, 21)
            p.lineTo(21, 13)
            p.lineTo(18.5, 13)
        }
        art.solid { p in p.roundRect(7, 7, 17, 17, 1.5) }
    }

    /// The selection one step in front of another.
    static let forward = icon { art in
        art.line { p in
            p.moveTo(7.5, 9)
            p.lineTo(4, 9)
            p.lineTo(4, 20)
            p.lineTo(15, 20)
            p.lineTo(15, 16.5)
        }
        art.solid { p in p.roundRect(9, 4, 20, 15, 1.5) }
    }

    /// The selection one step behind another.
    static let backward = icon { art in
        art.line { p in p.roundRect(4, 9, 15, 20, 1.5) }
        art.solid { p in
            p.moveTo(9, 5.5)
            p.arcTo(1.5, 1.5, 0, false, true, 10.5, 4)
            p.lineTo(18.5, 4)
            p.arcTo(1.5, 1.5, 0, false, true, 20, 5.5)
            p.lineTo(20, 13.5)
            p.arcTo(1.5, 1.5, 0, false, true, 18.5, 15)
            p.lineTo(16.5, 15)
            p.lineTo(16.5, 7.5)
            p.lineTo(9, 7.5)
            p.close()
        }
    }

    /// The selection behind two others.
    static let toBack = icon { art in
        art.line { p in
            p.roundRect(3, 3, 11, 11, 1.2)
            p.roundRect(13, 13, 21, 21, 1.2)
        }
        art.solid { p in
            p.moveTo(12.5, 7)
            p.lineTo(17, 7)
            p.lineTo(17, 11.5)
            p.lineTo(12.5, 11.5)
            p.close()
            p.moveTo(7, 12.5)
            p.lineTo(11.5, 12.5)
            p.lineTo(11.5, 17)
            p.lineTo(7, 17)
            p.close()
        }
    }

    /// A folder with things going out of it and coming back: the folder the library is copied to.
    static let folderLink = icon { art in
        art.folderOutline()
        art.line { p in
            p.moveTo(8.6, 11.6)
            p.horizontalLineTo(15.2)
            p.moveTo(13.6, 10.1)
            p.lineTo(15.2, 11.6)
            p.lineTo(13.6, 13.1)
        }
        art.line { p in
            p.moveTo(15.4, 15.3)
            p.horizontalLineTo(8.8)
            p.moveTo(10.4, 13.8)
            p.lineTo(8.8, 15.3)
            p.lineTo(10.4, 16.8)
        }
    }

    /// A ring closed with a tick: notebooks kept in step, the same mark sync shows at the top of the library.
    static let sync = icon { art in
        art.line { p in
            p.moveTo(4, 12)
            p.arcTo(8, 8, 0, false, true, 20, 12)
            p.arcTo(8, 8, 0, false, true, 4, 12)
            p.close()
        }
        art.line { p in
            p.moveTo(8.6, 12.2)
            p.lineTo(10.9, 14.5)
            p.lineTo(15.4, 9.9)
        }
    }

    /// An arrow climbing out of an open bin: take something back out of the trash.
    static let restore = icon { art in
        art.line { p in
            p.moveTo(6.4, 13)
            p.lineTo(7.3, 19.5)
            p.horizontalLineTo(16.7)
            p.lineTo(17.6, 13)
        }
        art.line { p in
            p.moveTo(12, 16.5)
            p.verticalLineTo(4.5)
            p.moveTo(8.5, 8)
            p.lineTo(12, 4.5)
            p.lineTo(15.5, 8)
        }
    }

    /// A bin with a cross on it: gone for good.
    static let deleteForever = icon { art in
        art.solid { p in p.roundRect(4.5, 6, 19.5, 8.2, 1) }
        art.line { p in
            p.moveTo(9.5, 6)
            p.verticalLineTo(4.3)
            p.horizontalLineTo(14.5)
            p.verticalLineTo(6)
            p.moveTo(6.6, 11)
            p.lineTo(7.5, 19.5)
            p.horizontalLineTo(16.5)
            p.lineTo(17.4, 11)
        }
        art.line { p in
            p.moveTo(10.2, 12.6)
            p.lineTo(13.8, 16.2)
            p.moveTo(13.8, 12.6)
            p.lineTo(10.2, 16.2)
        }
    }

    /// A clock: most recent first.
    static let clock = icon { art in
        art.line { p in p.dot(12, 12, 8) }
        art.line { p in
            p.moveTo(12, 7.5)
            p.verticalLineTo(12)
            p.lineTo(15, 14)
        }
    }

    /// A capital A beside an arrow going down: in the order of the alphabet.
    static let sortName = icon { art in
        art.line { p in
            p.moveTo(3.8, 18.5)
            p.lineTo(7.5, 7)
            p.lineTo(11.2, 18.5)
            p.moveTo(5.1, 14.6)
            p.horizontalLineTo(9.9)
        }
        art.line { p in
            p.moveTo(17, 5)
            p.verticalLineTo(19)
            p.moveTo(14, 16)
            p.lineTo(17, 19)
            p.lineTo(20, 16)
        }
    }

    /// A page of a calendar with one day marked: by the day something was made.
    static let calendar = icon { art in
        art.line { p in p.roundRect(4, 5.5, 20, 20, 2) }
        art.line { p in
            p.moveTo(8.5, 3.5)
            p.verticalLineTo(7)
            p.moveTo(15.5, 3.5)
            p.verticalLineTo(7)
            p.moveTo(4, 10)
            p.horizontalLineTo(20)
        }
        art.solid { p in p.roundRect(13, 13.5, 16.5, 17, 0.8) }
    }

    static let arrowUp = icon { art in
        art.line { p in
            p.moveTo(12, 19)
            p.verticalLineTo(5)
            p.moveTo(6, 11)
            p.lineTo(12, 5)
            p.lineTo(18, 11)
        }
    }

    static let arrowDown = icon { art in
        art.line { p in
            p.moveTo(12, 5)
            p.verticalLineTo(19)
            p.moveTo(6, 13)
            p.lineTo(12, 19)
            p.lineTo(18, 13)
        }
    }

    /// A ruled sheet: the paper of a page.
    static let paper = icon { art in
        art.line { p in p.roundRect(5, 3.5, 19, 20.5, 2) }
        art.line { p in
            p.moveTo(8.5, 9)
            p.horizontalLineTo(15.5)
            p.moveTo(8.5, 12.5)
            p.horizontalLineTo(15.5)
            p.moveTo(8.5, 16)
            p.horizontalLineTo(13)
        }
    }

    /// A stylus, its button on the barrel: the pen writes and a finger moves the page.
    static let stylus = icon { art in
        art.line { p in
            p.moveTo(4.5, 19.5)
            p.lineTo(5.6, 15.6)
            p.lineTo(15.4, 5.8)
            p.arcTo(2.05, 2.05, 0, false, true, 18.2, 5.8)
            p.arcTo(2.05, 2.05, 0, false, true, 18.2, 8.6)
            p.lineTo(8.4, 18.4)
            p.close()
        }
        art.line { p in
            p.moveTo(10.6, 11.6)
            p.lineTo(12.4, 13.4)
        }
    }

    /// A line written freehand: a finger writes too.
    static let scribble = icon { art in
        art.line { p in
            p.moveTo(3.8, 15.5)
            p.curveTo(5.4, 9.6, 8.6, 9.4, 9.6, 13.2)
            p.curveTo(10.6, 17.2, 13.6, 17.4, 14.7, 12.8)
            p.curveTo(15.5, 9.6, 17.8, 9, 20.2, 10.8)
        }
    }

    /// Arrows out to all four sides: a finger moves the page and nothing else.
    static let pan = icon { art in
        art.line { p in
            p.moveTo(12, 3.8)
            p.verticalLineTo(20.2)
            p.moveTo(3.8, 12)
            p.horizontalLineTo(20.2)
            p.moveTo(9.6, 6.2)
            p.lineTo(12, 3.8)
            p.lineTo(14.4, 6.2)
            p.moveTo(9.6, 17.8)
            p.lineTo(12, 20.2)
            p.lineTo(14.4, 17.8)
            p.moveTo(6.2, 9.6)
            p.lineTo(3.8, 12)
            p.lineTo(6.2, 14.4)
            p.moveTo(17.8, 9.6)
            p.lineTo(20.2, 12)
            p.lineTo(17.8, 14.4)
        }
    }

    /// A circle half dark: the app is light or dark as the system is.
    static let themeSystem = icon { art in
        art.line { p in p.dot(12, 12, 8) }
        art.solid { p in
            p.moveTo(12, 4)
            p.arcTo(8, 8, 0, false, true, 12, 20)
            p.close()
        }
    }

    /// An open circle: the light palette.
    static let themeLight = icon { art in
        art.line { p in p.dot(12, 12, 8) }
    }

    /// A filled circle: the dark palette.
    static let themeDark = icon { art in
        art.solid { p in p.dot(12, 12, 9) }
    }

    /// A page with a seal on it: the licences the app and the work in it are shared under.
    static let licence = icon { art in
        art.line { p in p.roundRect(5, 3.5, 19, 20.5, 2) }
        art.line { p in
            p.moveTo(8.5, 8)
            p.horizontalLineTo(15.5)
            p.moveTo(8.5, 11.5)
            p.horizontalLineTo(13)
        }
        art.solid { p in p.dot(14.6, 16.2, 2.3) }
    }

    /// A padlock, shut: nothing on the page can change.
    static let lock = icon { art in
        art.line { p in p.roundRect(5, 10.5, 19, 20.5, 2) }
        art.line { p in
            p.moveTo(8, 10.5)
            p.verticalLineTo(7.5)
            p.arcTo(4, 4, 0, false, true, 16, 7.5)
            p.verticalLineTo(10.5)
        }
        art.solid { p in p.dot(12, 15.5, 1.4) }
    }

    /// A padlock, open: the page can be written on.
    static let lockOpen = icon { art in
        art.line { p in p.roundRect(5, 10.5, 19, 20.5, 2) }
        art.line { p in
            p.moveTo(8, 10.5)
            p.verticalLineTo(7.5)
            p.arcTo(4, 4, 0, false, true, 15.6, 5.8)
        }
        art.solid { p in p.dot(12, 15.5, 1.4) }
    }

    /// Two pages, one under the other: the notebook scrolls down.
    static let viewVertical = icon { art in
        art.line { p in p.roundRect(7, 3, 17, 10.5, 1.5) }
        art.line { p in p.roundRect(7, 13.5, 17, 21, 1.5) }
    }

    /// Two pages, side by side: a swipe across turns the page.
    static let viewHorizontal = icon { art in
        art.line { p in p.roundRect(3, 7, 10.5, 17, 1.5) }
        art.line { p in p.roundRect(13.5, 7, 21, 17, 1.5) }
    }
}

// The lasso's loop. Android keeps these as constants because its icons are
// built before any plain value below them in the object is set; here they
// are simply the same numbers.
private let lassoX = 13.3
private let lassoY = 9.2
private let lassoRX = 7.4
private let lassoRY = 5.1
// The loop's tilt, a little anticlockwise: cos and sin of -0.18 radians.
private let lassoCos = 0.98384
private let lassoSin = -0.17903
private let lassoGap = 0.55
private let lassoGapAngle = 2.35 + lassoGap / 2

// MARK: - Building

/// One icon, built as Android's `icon(name) { ... }` builds an `ImageVector`.
private func icon(_ build: (IconBuilder) -> Void) -> IconArt {
    let builder = IconBuilder()
    build(builder)
    return IconArt(lines: builder.lines, solids: builder.solids)
}

/// Collects an icon's paths, as Compose's `ImageVector.Builder` does.
///
/// Every `line` block is stroked in the house line, two units wide with round
/// ends and joins, and every `solid` block is filled. Android draws each block
/// as its own path in one colour, so where blocks of a kind overlap the result
/// is their union: the lines all go into one path, stroked once, as separate
/// subpaths, and the solid parts are joined into one area.
private final class IconBuilder {
    var lines = Path()
    var solids = Path()

    /// Android's `line { }`.
    func line(_ build: (PathBuilder) -> Void) {
        lines.addPath(PathBuilder.make(build))
    }

    /// Android's `solid { }`: filled, with the non-zero rule as a vector's paths are.
    func solid(_ build: (PathBuilder) -> Void) {
        addSolid(PathBuilder.make(build))
    }

    /// Android's own `path(fill, stroke, strokeLineWidth, ...)` with round ends and
    /// joins, for the star, whose line is 1.8 wide rather than the house 2.
    ///
    /// The stroke goes in as the area it covers, which fills to exactly what the
    /// stroke draws. Compose fills a path that has both a fill and a stroke first
    /// and strokes it over that in the same colour, so together they cover the
    /// union of the two.
    func path(fill: Bool, strokeLineWidth: CGFloat, _ build: (PathBuilder) -> Void) {
        let shape = PathBuilder.make(build)
        let stroke = shape.strokedPath(StrokeStyle(lineWidth: strokeLineWidth, lineCap: .round, lineJoin: .round))
        addSolid(fill ? shape.union(stroke) : stroke)
    }

    /// Android's `folderOutline()`: the folder the folder icons share.
    func folderOutline() {
        line { p in
            p.moveTo(3.5, 7)
            p.arcTo(1.5, 1.5, 0, false, true, 5, 5.5)
            p.horizontalLineTo(9.2)
            p.lineTo(11.4, 8)
            p.horizontalLineTo(19)
            p.arcTo(1.5, 1.5, 0, false, true, 20.5, 9.5)
            p.verticalLineTo(17)
            p.arcTo(1.5, 1.5, 0, false, true, 19, 18.5)
            p.horizontalLineTo(5)
            p.arcTo(1.5, 1.5, 0, false, true, 3.5, 17)
            p.close()
        }
    }

    private func addSolid(_ shape: Path) {
        // One filled path per block on Android; two blocks are their union, which
        // simply adding the subpaths would not give where their windings cancel.
        solids = solids.isEmpty ? shape : solids.union(shape)
    }
}

/// Compose's `PathBuilder`, with its commands turned into a path the way
/// Compose's `List<PathNode>.toPath()` does: the same current point, the same
/// start of the subpath for `close`, the same last control point for the
/// reflective curves, and arcs turned into cubic curves by the very method
/// Android uses (AOSP's `PathParser.drawArc` and `arcToBezier`).
private final class PathBuilder {
    private(set) var path = Path()

    private var currentX: CGFloat = 0
    private var currentY: CGFloat = 0
    private var ctrlX: CGFloat = 0
    private var ctrlY: CGFloat = 0
    private var segmentX: CGFloat = 0
    private var segmentY: CGFloat = 0

    /// What the command before this one was, as far as reflection cares.
    private enum Kind { case curve, quad, other }
    private var previous: Kind?

    static func make(_ build: (PathBuilder) -> Void) -> Path {
        let builder = PathBuilder()
        build(builder)
        return builder.path
    }

    /// Records a command's kind and returns the one before it. Compose starts with
    /// the list's first command as "the one before", so the first command is
    /// compared with itself.
    private func next(_ kind: Kind) -> Kind {
        let before = previous ?? kind
        previous = kind
        return before
    }

    private func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x, y: y) }

    // MARK: Commands, named as Compose names them

    func close() {
        _ = next(.other)
        currentX = segmentX
        currentY = segmentY
        ctrlX = segmentX
        ctrlY = segmentY
        path.closeSubpath()
    }

    func moveTo(_ x: CGFloat, _ y: CGFloat) {
        _ = next(.other)
        currentX = x
        currentY = y
        path.move(to: point(x, y))
        segmentX = currentX
        segmentY = currentY
    }

    func moveToRelative(_ dx: CGFloat, _ dy: CGFloat) {
        moveTo(currentX + dx, currentY + dy)
    }

    func lineTo(_ x: CGFloat, _ y: CGFloat) {
        _ = next(.other)
        path.addLine(to: point(x, y))
        currentX = x
        currentY = y
    }

    func lineToRelative(_ dx: CGFloat, _ dy: CGFloat) {
        lineTo(currentX + dx, currentY + dy)
    }

    func horizontalLineTo(_ x: CGFloat) {
        lineTo(x, currentY)
    }

    func horizontalLineToRelative(_ dx: CGFloat) {
        lineTo(currentX + dx, currentY)
    }

    func verticalLineTo(_ y: CGFloat) {
        lineTo(currentX, y)
    }

    func verticalLineToRelative(_ dy: CGFloat) {
        lineTo(currentX, currentY + dy)
    }

    func curveTo(_ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat, _ x3: CGFloat, _ y3: CGFloat) {
        _ = next(.curve)
        path.addCurve(to: point(x3, y3), control1: point(x1, y1), control2: point(x2, y2))
        ctrlX = x2
        ctrlY = y2
        currentX = x3
        currentY = y3
    }

    func curveToRelative(_ dx1: CGFloat, _ dy1: CGFloat, _ dx2: CGFloat, _ dy2: CGFloat, _ dx3: CGFloat, _ dy3: CGFloat) {
        curveTo(currentX + dx1, currentY + dy1, currentX + dx2, currentY + dy2, currentX + dx3, currentY + dy3)
    }

    func reflectiveCurveTo(_ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat) {
        let before = next(.curve)
        // The first control point mirrors the last curve's second one through the
        // current point, or sits on the current point if the command before was no curve.
        let reflectiveX = before == .curve ? 2 * currentX - ctrlX : currentX
        let reflectiveY = before == .curve ? 2 * currentY - ctrlY : currentY
        path.addCurve(to: point(x2, y2), control1: point(reflectiveX, reflectiveY), control2: point(x1, y1))
        ctrlX = x1
        ctrlY = y1
        currentX = x2
        currentY = y2
    }

    func reflectiveCurveToRelative(_ dx1: CGFloat, _ dy1: CGFloat, _ dx2: CGFloat, _ dy2: CGFloat) {
        reflectiveCurveTo(currentX + dx1, currentY + dy1, currentX + dx2, currentY + dy2)
    }

    func quadTo(_ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat) {
        _ = next(.quad)
        path.addQuadCurve(to: point(x2, y2), control: point(x1, y1))
        ctrlX = x1
        ctrlY = y1
        currentX = x2
        currentY = y2
    }

    func quadToRelative(_ dx1: CGFloat, _ dy1: CGFloat, _ dx2: CGFloat, _ dy2: CGFloat) {
        quadTo(currentX + dx1, currentY + dy1, currentX + dx2, currentY + dy2)
    }

    func reflectiveQuadTo(_ x1: CGFloat, _ y1: CGFloat) {
        let before = next(.quad)
        let reflectiveX = before == .quad ? 2 * currentX - ctrlX : currentX
        let reflectiveY = before == .quad ? 2 * currentY - ctrlY : currentY
        path.addQuadCurve(to: point(x1, y1), control: point(reflectiveX, reflectiveY))
        ctrlX = reflectiveX
        ctrlY = reflectiveY
        currentX = x1
        currentY = y1
    }

    func reflectiveQuadToRelative(_ dx1: CGFloat, _ dy1: CGFloat) {
        reflectiveQuadTo(currentX + dx1, currentY + dy1)
    }

    /// An SVG elliptical arc from the current point to (x1, y1): radii, the
    /// ellipse's rotation in degrees, whether to take the larger of the two arcs,
    /// and whether to go the positive way round (clockwise on a screen, where y
    /// runs down).
    func arcTo(
        _ horizontalEllipseRadius: CGFloat, _ verticalEllipseRadius: CGFloat, _ theta: CGFloat,
        _ isMoreThanHalf: Bool, _ isPositiveArc: Bool, _ x1: CGFloat, _ y1: CGFloat
    ) {
        _ = next(.other)
        drawArc(
            Double(currentX), Double(currentY), Double(x1), Double(y1),
            Double(horizontalEllipseRadius), Double(verticalEllipseRadius), Double(theta),
            isMoreThanHalf, isPositiveArc
        )
        currentX = x1
        currentY = y1
        ctrlX = currentX
        ctrlY = currentY
    }

    func arcToRelative(
        _ a: CGFloat, _ b: CGFloat, _ theta: CGFloat,
        _ isMoreThanHalf: Bool, _ isPositiveArc: Bool, _ dx1: CGFloat, _ dy1: CGFloat
    ) {
        arcTo(a, b, theta, isMoreThanHalf, isPositiveArc, currentX + dx1, currentY + dy1)
    }

    // MARK: Arcs, as Android draws them

    /// From the endpoints to the centre of the ellipse, then on to curves.
    /// The ellipse is turned and squeezed into a unit circle, where the two
    /// circles through both points are found and the flags pick one.
    private func drawArc(
        _ x0: Double, _ y0: Double, _ x1: Double, _ y1: Double,
        _ a: Double, _ b: Double, _ theta: Double,
        _ isMoreThanHalf: Bool, _ isPositiveArc: Bool
    ) {
        let thetaD = theta / 180 * Double.pi
        let cosTheta = cos(thetaD)
        let sinTheta = sin(thetaD)
        // The endpoints in unit space: turned back by the rotation, then scaled by the radii.
        let x0p = (x0 * cosTheta + y0 * sinTheta) / a
        let y0p = (-x0 * sinTheta + y0 * cosTheta) / b
        let x1p = (x1 * cosTheta + y1 * sinTheta) / a
        let y1p = (-x1 * sinTheta + y1 * cosTheta) / b

        let dx = x0p - x1p
        let dy = y0p - y1p
        let xm = (x0p + x1p) / 2
        let ym = (y0p + y1p) / 2
        let dsq = dx * dx + dy * dy
        // The same point twice: nothing to draw.
        guard dsq != 0 else { return }
        let disc = 1.0 / dsq - 1.0 / 4.0
        if disc < 0 {
            // The points are further apart than the ellipse is wide: grow it until it reaches.
            let adjust = Double(Float(dsq.squareRoot() / 1.99999))
            drawArc(x0, y0, x1, y1, a * adjust, b * adjust, theta, isMoreThanHalf, isPositiveArc)
            return
        }
        let s = disc.squareRoot()
        let sdx = s * dx
        let sdy = s * dy
        var cx: Double
        var cy: Double
        if isMoreThanHalf == isPositiveArc {
            cx = xm - sdy
            cy = ym + sdx
        } else {
            cx = xm + sdy
            cy = ym - sdx
        }

        let eta0 = atan2(y0p - cy, x0p - cx)
        let eta1 = atan2(y1p - cy, x1p - cx)
        var sweep = eta1 - eta0
        if isPositiveArc != (sweep >= 0) {
            if sweep > 0 {
                sweep -= 2 * Double.pi
            } else {
                sweep += 2 * Double.pi
            }
        }

        // The centre back out of unit space.
        cx *= a
        cy *= b
        let tcx = cx
        cx = cx * cosTheta - cy * sinTheta
        cy = tcx * sinTheta + cy * cosTheta

        arcToBezier(cx, cy, a, b, x0, y0, thetaD, eta0, sweep)
    }

    /// The arc as cubic curves of at most 45 degrees each
    /// (http://spaceroots.org/documents/ellipse/node22.html).
    private func arcToBezier(
        _ cx: Double, _ cy: Double, _ a: Double, _ b: Double,
        _ startX: Double, _ startY: Double, _ theta: Double, _ start: Double, _ sweep: Double
    ) {
        let numSegments = Int((abs(sweep * 4 / Double.pi)).rounded(.up))

        var eta1 = start
        let cosTheta = cos(theta)
        let sinTheta = sin(theta)
        let cosEta1 = cos(eta1)
        let sinEta1 = sin(eta1)
        var e1x = startX
        var e1y = startY
        var ep1x = (-a * cosTheta * sinEta1) - (b * sinTheta * cosEta1)
        var ep1y = (-a * sinTheta * sinEta1) + (b * cosTheta * cosEta1)

        let anglePerSegment = sweep / Double(numSegments)
        for _ in 0..<numSegments {
            let eta2 = eta1 + anglePerSegment
            let sinEta2 = sin(eta2)
            let cosEta2 = cos(eta2)
            let e2x = cx + (a * cosTheta * cosEta2) - (b * sinTheta * sinEta2)
            let e2y = cy + (a * sinTheta * cosEta2) + (b * cosTheta * sinEta2)
            let ep2x = -a * cosTheta * sinEta2 - b * sinTheta * cosEta2
            let ep2y = -a * sinTheta * sinEta2 + b * cosTheta * cosEta2
            let tanDiff2 = tan((eta2 - eta1) / 2)
            let alpha = sin(eta2 - eta1) * ((4 + 3 * tanDiff2 * tanDiff2).squareRoot() - 1) / 3
            let q1x = e1x + alpha * ep1x
            let q1y = e1y + alpha * ep1y
            let q2x = e2x - alpha * ep2x
            let q2y = e2y - alpha * ep2y

            path.addCurve(
                to: CGPoint(x: e2x, y: e2y),
                control1: CGPoint(x: q1x, y: q1y),
                control2: CGPoint(x: q2x, y: q2y)
            )
            eta1 = eta2
            e1x = e2x
            e1y = e2y
            ep1x = ep2x
            ep1y = ep2y
        }
    }

    // MARK: Android's shared shapes

    /// A circle round (cx, cy): two half turns and closed. Android's `dot`.
    func dot(_ cx: CGFloat, _ cy: CGFloat, _ r: CGFloat) {
        moveTo(cx - r, cy)
        arcToRelative(r, r, 0, true, true, 2 * r, 0)
        arcToRelative(r, r, 0, true, true, -2 * r, 0)
        close()
    }

    /// A rectangle with round corners, from its top left corner clockwise. Android's `roundRect`.
    func roundRect(_ left: CGFloat, _ top: CGFloat, _ right: CGFloat, _ bottom: CGFloat, _ r: CGFloat) {
        moveTo(left + r, top)
        horizontalLineTo(right - r)
        arcTo(r, r, 0, false, true, right, top + r)
        verticalLineTo(bottom - r)
        arcTo(r, r, 0, false, true, right - r, bottom)
        horizontalLineTo(left + r)
        arcTo(r, r, 0, false, true, left, bottom - r)
        verticalLineTo(top + r)
        arcTo(r, r, 0, false, true, left + r, top)
        close()
    }

    /// Five points around (12, 12.5): outer radius 8.5, inner radius 3.7.
    func starOutline() {
        moveTo(12, 4)
        lineTo(14.17, 9.51)
        lineTo(20.08, 9.87)
        lineTo(15.52, 13.64)
        lineTo(17, 19.38)
        lineTo(12, 16.2)
        lineTo(7, 19.38)
        lineTo(8.48, 13.64)
        lineTo(3.92, 9.87)
        lineTo(9.83, 9.51)
        close()
    }
}

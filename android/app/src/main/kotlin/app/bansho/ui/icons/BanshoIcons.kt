package app.bansho.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Bansho's own icons, drawn on a 24 unit grid.
 *
 * The house style is a pen line two units thick with round ends. Where an icon
 * shows an object, at most one part of it is filled in solid.
 */
object BanshoIcons {
    val Back = icon("Back") {
        line {
            moveTo(14.5f, 5f)
            lineTo(7.5f, 12f)
            lineTo(14.5f, 19f)
        }
    }

    val ChevronRight = icon("ChevronRight") {
        line {
            moveTo(9.5f, 5f)
            lineTo(16.5f, 12f)
            lineTo(9.5f, 19f)
        }
    }

    val ChevronDown = icon("ChevronDown") {
        line {
            moveTo(6f, 9.5f)
            lineTo(12f, 15.5f)
            lineTo(18f, 9.5f)
        }
    }

    val Undo = icon("Undo") {
        line {
            moveTo(9f, 5f)
            lineTo(4.5f, 9.5f)
            lineTo(9f, 14f)
        }
        line {
            moveTo(5f, 9.5f)
            horizontalLineTo(14f)
            arcTo(5f, 5f, 0f, false, true, 14f, 19.5f)
            horizontalLineTo(9.5f)
        }
    }

    val Redo = icon("Redo") {
        line {
            moveTo(15f, 5f)
            lineTo(19.5f, 9.5f)
            lineTo(15f, 14f)
        }
        line {
            moveTo(19f, 9.5f)
            horizontalLineTo(10f)
            arcTo(5f, 5f, 0f, false, false, 10f, 19.5f)
            horizontalLineTo(14.5f)
        }
    }

    val Plus = icon("Plus") {
        line {
            moveTo(12f, 5f)
            verticalLineTo(19f)
            moveTo(5f, 12f)
            horizontalLineTo(19f)
        }
    }

    val Close = icon("Close") {
        line {
            moveTo(6f, 6f)
            lineTo(18f, 18f)
            moveTo(18f, 6f)
            lineTo(6f, 18f)
        }
    }

    val Check = icon("Check") {
        line {
            moveTo(5f, 12.5f)
            lineTo(10f, 17.5f)
            lineTo(19f, 7f)
        }
    }

    val More = icon("More") {
        solid {
            dot(5.5f, 12f, 1.9f)
            dot(12f, 12f, 1.9f)
            dot(18.5f, 12f, 1.9f)
        }
    }

    val Search = icon("Search") {
        line {
            moveTo(16f, 10.5f)
            arcTo(5.5f, 5.5f, 0f, true, true, 5f, 10.5f)
            arcTo(5.5f, 5.5f, 0f, true, true, 16f, 10.5f)
            moveTo(14.6f, 14.6f)
            lineTo(19.5f, 19.5f)
        }
    }

    /** Two sheets: the front one solid, the one behind it in outline. */
    val Pages = icon("Pages") {
        solid { roundRect(4f, 8.5f, 14.5f, 21f, 1.5f) }
        line {
            moveTo(9.5f, 5.5f)
            verticalLineTo(4.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 11f, 3f)
            horizontalLineTo(18.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 20f, 4.5f)
            verticalLineTo(14f)
            arcTo(1.5f, 1.5f, 0f, false, true, 18.5f, 15.5f)
            horizontalLineTo(17.5f)
        }
    }

    val Star = icon("Star") {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) { starOutline() }
    }

    val StarFilled = icon("StarFilled") {
        path(
            fill = SolidColor(Color.Black),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) { starOutline() }
    }

    /** A tray with an arrow leaving it. */
    val Share = icon("Share") {
        line {
            moveTo(12f, 15f)
            verticalLineTo(4f)
            moveTo(8f, 8f)
            lineTo(12f, 4f)
            lineTo(16f, 8f)
            moveTo(5f, 13.5f)
            verticalLineTo(18f)
            arcTo(1.5f, 1.5f, 0f, false, false, 6.5f, 19.5f)
            horizontalLineTo(17.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 19f, 18f)
            verticalLineTo(13.5f)
        }
    }

    /** A tray with an arrow arriving in it. */
    val Import = icon("Import") {
        line {
            moveTo(12f, 4f)
            verticalLineTo(15f)
            moveTo(8f, 11f)
            lineTo(12f, 15f)
            lineTo(16f, 11f)
            moveTo(5f, 13.5f)
            verticalLineTo(18f)
            arcTo(1.5f, 1.5f, 0f, false, false, 6.5f, 19.5f)
            horizontalLineTo(17.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 19f, 18f)
            verticalLineTo(13.5f)
        }
    }

    /** A bin with a solid lid. */
    val Trash = icon("Trash") {
        solid { roundRect(4.5f, 6f, 19.5f, 8.2f, 1f) }
        line {
            moveTo(9.5f, 6f)
            verticalLineTo(4.3f)
            horizontalLineTo(14.5f)
            verticalLineTo(6f)
            moveTo(6.6f, 11f)
            lineTo(7.5f, 19.5f)
            horizontalLineTo(16.5f)
            lineTo(17.4f, 11f)
        }
    }

    /** A house: the top of the library. */
    val Home = icon("Home") {
        line {
            moveTo(4.5f, 11f)
            lineTo(12f, 4.5f)
            lineTo(19.5f, 11f)
            verticalLineTo(18f)
            arcTo(1.5f, 1.5f, 0f, false, true, 18f, 19.5f)
            horizontalLineTo(6f)
            arcTo(1.5f, 1.5f, 0f, false, true, 4.5f, 18f)
            close()
        }
        line {
            moveTo(10f, 19.5f)
            verticalLineTo(14.5f)
            horizontalLineTo(14f)
            verticalLineTo(19.5f)
        }
    }

    /** A folder seen from the front, its tab at the upper left. */
    val Folder = icon("Folder") { folderOutline() }

    /** A bound notebook: its cover, and the spine marked down the left side. */
    val Notebook = icon("Notebook") {
        line { roundRect(5f, 3.5f, 19f, 20.5f, 2f) }
        line {
            moveTo(9f, 3.5f)
            verticalLineTo(20.5f)
        }
        line {
            moveTo(12.5f, 8.5f)
            horizontalLineTo(15.5f)
        }
    }

    /** Four sheets laid out in a square: every page at once. */
    val Grid = icon("Grid") {
        line { roundRect(4f, 4f, 10.5f, 10.5f, 1.5f) }
        line { roundRect(13.5f, 4f, 20f, 10.5f, 1.5f) }
        line { roundRect(4f, 13.5f, 10.5f, 20f, 1.5f) }
        line { roundRect(13.5f, 13.5f, 20f, 20f, 1.5f) }
    }

    /** A sheet with a plus on it: one more page. */
    val AddPage = icon("AddPage") {
        line { roundRect(4.5f, 3.5f, 19.5f, 20.5f, 2f) }
        line {
            moveTo(12f, 8.5f)
            verticalLineTo(15.5f)
            moveTo(8.5f, 12f)
            horizontalLineTo(15.5f)
        }
    }

    /** Two sliders: the finer settings of something. */
    val Tune = icon("Tune") {
        line {
            moveTo(4f, 8f)
            horizontalLineTo(11f)
            moveTo(16f, 8f)
            horizontalLineTo(20f)
            moveTo(4f, 16f)
            horizontalLineTo(8f)
            moveTo(13f, 16f)
            horizontalLineTo(20f)
        }
        line { dot(13.5f, 8f, 2.4f) }
        line { dot(10.5f, 16f, 2.4f) }
    }

    val Minus = icon("Minus") {
        line {
            moveTo(5f, 12f)
            horizontalLineTo(19f)
        }
    }

    /** A pencil: rename, edit. */
    val Edit = icon("Edit") {
        line {
            moveTo(4.5f, 19.5f)
            lineTo(5.4f, 15.4f)
            lineTo(15.8f, 5f)
            arcTo(1.6f, 1.6f, 0f, false, true, 18.1f, 5f)
            lineTo(19f, 5.9f)
            arcTo(1.6f, 1.6f, 0f, false, true, 19f, 8.2f)
            lineTo(8.6f, 18.6f)
            close()
        }
        line {
            moveTo(13.8f, 7f)
            lineTo(17f, 10.2f)
        }
    }

    /** Arrows out to the two sides: fit the page to the width. */
    val FitWidth = icon("FitWidth") {
        line {
            moveTo(4f, 12f)
            horizontalLineTo(20f)
            moveTo(7.5f, 8.5f)
            lineTo(4f, 12f)
            lineTo(7.5f, 15.5f)
            moveTo(16.5f, 8.5f)
            lineTo(20f, 12f)
            lineTo(16.5f, 15.5f)
        }
    }

    /** A second sheet laid over the first: make a copy. */
    val Copy = icon("Copy") {
        line { roundRect(4f, 8f, 15.5f, 20.5f, 2f) }
        line {
            moveTo(8.5f, 8f)
            verticalLineTo(5.5f)
            arcTo(2f, 2f, 0f, false, true, 10.5f, 3.5f)
            horizontalLineTo(18f)
            arcTo(2f, 2f, 0f, false, true, 20f, 5.5f)
            verticalLineTo(13f)
            arcTo(2f, 2f, 0f, false, true, 18f, 15f)
            horizontalLineTo(15.5f)
        }
    }

    /** A folder with an arrow going into it: put something in a folder. */
    val MoveToFolder = icon("MoveToFolder") {
        folderOutline()
        line {
            moveTo(8f, 13.2f)
            horizontalLineTo(15.5f)
            moveTo(12.8f, 10.5f)
            lineTo(15.5f, 13.2f)
            lineTo(12.8f, 15.9f)
        }
    }

    /** A folder with a plus on its front: a new folder. */
    val FolderAdd = icon("FolderAdd") {
        folderOutline()
        line {
            moveTo(12f, 10.7f)
            verticalLineTo(15.7f)
            moveTo(9.5f, 13.2f)
            horizontalLineTo(14.5f)
        }
    }

    /** An arrow climbing out of an open bin: take something back out of the trash. */
    val Restore = icon("Restore") {
        line {
            moveTo(6.4f, 13f)
            lineTo(7.3f, 19.5f)
            horizontalLineTo(16.7f)
            lineTo(17.6f, 13f)
        }
        line {
            moveTo(12f, 16.5f)
            verticalLineTo(4.5f)
            moveTo(8.5f, 8f)
            lineTo(12f, 4.5f)
            lineTo(15.5f, 8f)
        }
    }

    /** A bin with a cross on it: gone for good. */
    val DeleteForever = icon("DeleteForever") {
        solid { roundRect(4.5f, 6f, 19.5f, 8.2f, 1f) }
        line {
            moveTo(9.5f, 6f)
            verticalLineTo(4.3f)
            horizontalLineTo(14.5f)
            verticalLineTo(6f)
            moveTo(6.6f, 11f)
            lineTo(7.5f, 19.5f)
            horizontalLineTo(16.5f)
            lineTo(17.4f, 11f)
        }
        line {
            moveTo(10.2f, 12.6f)
            lineTo(13.8f, 16.2f)
            moveTo(13.8f, 12.6f)
            lineTo(10.2f, 16.2f)
        }
    }

    /** A clock: most recent first. */
    val Clock = icon("Clock") {
        line { dot(12f, 12f, 8f) }
        line {
            moveTo(12f, 7.5f)
            verticalLineTo(12f)
            lineTo(15f, 14f)
        }
    }

    /** A capital A beside an arrow going down: in the order of the alphabet. */
    val SortName = icon("SortName") {
        line {
            moveTo(3.8f, 18.5f)
            lineTo(7.5f, 7f)
            lineTo(11.2f, 18.5f)
            moveTo(5.1f, 14.6f)
            horizontalLineTo(9.9f)
        }
        line {
            moveTo(17f, 5f)
            verticalLineTo(19f)
            moveTo(14f, 16f)
            lineTo(17f, 19f)
            lineTo(20f, 16f)
        }
    }

    /** A page of a calendar with one day marked: by the day something was made. */
    val Calendar = icon("Calendar") {
        line { roundRect(4f, 5.5f, 20f, 20f, 2f) }
        line {
            moveTo(8.5f, 3.5f)
            verticalLineTo(7f)
            moveTo(15.5f, 3.5f)
            verticalLineTo(7f)
            moveTo(4f, 10f)
            horizontalLineTo(20f)
        }
        solid { roundRect(13f, 13.5f, 16.5f, 17f, 0.8f) }
    }

    val ArrowUp = icon("ArrowUp") {
        line {
            moveTo(12f, 19f)
            verticalLineTo(5f)
            moveTo(6f, 11f)
            lineTo(12f, 5f)
            lineTo(18f, 11f)
        }
    }

    val ArrowDown = icon("ArrowDown") {
        line {
            moveTo(12f, 5f)
            verticalLineTo(19f)
            moveTo(6f, 13f)
            lineTo(12f, 19f)
            lineTo(18f, 13f)
        }
    }

    /** A ruled sheet: the paper of a page. */
    val Paper = icon("Paper") {
        line { roundRect(5f, 3.5f, 19f, 20.5f, 2f) }
        line {
            moveTo(8.5f, 9f)
            horizontalLineTo(15.5f)
            moveTo(8.5f, 12.5f)
            horizontalLineTo(15.5f)
            moveTo(8.5f, 16f)
            horizontalLineTo(13f)
        }
    }

    /** A stylus, its button on the barrel: the pen writes and a finger moves the page. */
    val Stylus = icon("Stylus") {
        line {
            moveTo(4.5f, 19.5f)
            lineTo(5.6f, 15.6f)
            lineTo(15.4f, 5.8f)
            arcTo(2.05f, 2.05f, 0f, false, true, 18.2f, 5.8f)
            arcTo(2.05f, 2.05f, 0f, false, true, 18.2f, 8.6f)
            lineTo(8.4f, 18.4f)
            close()
        }
        line {
            moveTo(10.6f, 11.6f)
            lineTo(12.4f, 13.4f)
        }
    }

    /** A line written freehand: a finger writes too. */
    val Scribble = icon("Scribble") {
        line {
            moveTo(3.8f, 15.5f)
            curveTo(5.4f, 9.6f, 8.6f, 9.4f, 9.6f, 13.2f)
            curveTo(10.6f, 17.2f, 13.6f, 17.4f, 14.7f, 12.8f)
            curveTo(15.5f, 9.6f, 17.8f, 9f, 20.2f, 10.8f)
        }
    }

    /** Arrows out to all four sides: a finger moves the page and nothing else. */
    val Pan = icon("Pan") {
        line {
            moveTo(12f, 3.8f)
            verticalLineTo(20.2f)
            moveTo(3.8f, 12f)
            horizontalLineTo(20.2f)
            moveTo(9.6f, 6.2f)
            lineTo(12f, 3.8f)
            lineTo(14.4f, 6.2f)
            moveTo(9.6f, 17.8f)
            lineTo(12f, 20.2f)
            lineTo(14.4f, 17.8f)
            moveTo(6.2f, 9.6f)
            lineTo(3.8f, 12f)
            lineTo(6.2f, 14.4f)
            moveTo(17.8f, 9.6f)
            lineTo(20.2f, 12f)
            lineTo(17.8f, 14.4f)
        }
    }

    /** A page with a seal on it: the licences the app and the work in it are shared under. */
    val Licence = icon("Licence") {
        line { roundRect(5f, 3.5f, 19f, 20.5f, 2f) }
        line {
            moveTo(8.5f, 8f)
            horizontalLineTo(15.5f)
            moveTo(8.5f, 11.5f)
            horizontalLineTo(13f)
        }
        solid { dot(14.6f, 16.2f, 2.3f) }
    }

    /** A padlock, shut: nothing on the page can change. */
    val Lock = icon("Lock") {
        line { roundRect(5f, 10.5f, 19f, 20.5f, 2f) }
        line {
            moveTo(8f, 10.5f)
            verticalLineTo(7.5f)
            arcTo(4f, 4f, 0f, false, true, 16f, 7.5f)
            verticalLineTo(10.5f)
        }
        solid { dot(12f, 15.5f, 1.4f) }
    }

    /** A padlock, open: the page can be written on. */
    val LockOpen = icon("LockOpen") {
        line { roundRect(5f, 10.5f, 19f, 20.5f, 2f) }
        line {
            moveTo(8f, 10.5f)
            verticalLineTo(7.5f)
            arcTo(4f, 4f, 0f, false, true, 15.6f, 5.8f)
        }
        solid { dot(12f, 15.5f, 1.4f) }
    }

    /** Two pages, one under the other: the notebook scrolls down. */
    val ViewVertical = icon("ViewVertical") {
        line { roundRect(7f, 3f, 17f, 10.5f, 1.5f) }
        line { roundRect(7f, 13.5f, 17f, 21f, 1.5f) }
    }

    /** Two pages, side by side: a swipe across turns the page. */
    val ViewHorizontal = icon("ViewHorizontal") {
        line { roundRect(3f, 7f, 10.5f, 17f, 1.5f) }
        line { roundRect(13.5f, 7f, 21f, 17f, 1.5f) }
    }

    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private fun ImageVector.Builder.line(block: PathBuilder.() -> Unit) {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    private fun ImageVector.Builder.folderOutline() {
        line {
            moveTo(3.5f, 7f)
            arcTo(1.5f, 1.5f, 0f, false, true, 5f, 5.5f)
            horizontalLineTo(9.2f)
            lineTo(11.4f, 8f)
            horizontalLineTo(19f)
            arcTo(1.5f, 1.5f, 0f, false, true, 20.5f, 9.5f)
            verticalLineTo(17f)
            arcTo(1.5f, 1.5f, 0f, false, true, 19f, 18.5f)
            horizontalLineTo(5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 3.5f, 17f)
            close()
        }
    }

    private fun ImageVector.Builder.solid(block: PathBuilder.() -> Unit) {
        path(fill = SolidColor(Color.Black), pathBuilder = block)
    }

    private fun PathBuilder.dot(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcToRelative(r, r, 0f, true, true, 2 * r, 0f)
        arcToRelative(r, r, 0f, true, true, -2 * r, 0f)
        close()
    }

    private fun PathBuilder.roundRect(left: Float, top: Float, right: Float, bottom: Float, r: Float) {
        moveTo(left + r, top)
        horizontalLineTo(right - r)
        arcTo(r, r, 0f, false, true, right, top + r)
        verticalLineTo(bottom - r)
        arcTo(r, r, 0f, false, true, right - r, bottom)
        horizontalLineTo(left + r)
        arcTo(r, r, 0f, false, true, left, bottom - r)
        verticalLineTo(top + r)
        arcTo(r, r, 0f, false, true, left + r, top)
        close()
    }

    /** Five points around (12, 12.5): outer radius 8.5, inner radius 3.7. */
    private fun PathBuilder.starOutline() {
        moveTo(12f, 4f)
        lineTo(14.17f, 9.51f)
        lineTo(20.08f, 9.87f)
        lineTo(15.52f, 13.64f)
        lineTo(17f, 19.38f)
        lineTo(12f, 16.2f)
        lineTo(7f, 19.38f)
        lineTo(8.48f, 13.64f)
        lineTo(3.92f, 9.87f)
        lineTo(9.83f, 9.51f)
        close()
    }
}

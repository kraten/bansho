package app.bansho.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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

    /**
     * The lasso: a loop drawn in dashes, the way a selection is marked on the
     * page, with the rope's end hanging from it and a knot at its tip.
     */
    val Lasso = icon("Lasso") {
        line {
            // Nine dashes round a slightly tilted loop, leaving a gap where the rope leaves it.
            val dashes = 9
            for (dash in 0 until dashes) {
                val from = LASSO_GAP_ANGLE + (2.0 * PI - LASSO_GAP) * dash / dashes
                val to = from + (2.0 * PI - LASSO_GAP) / dashes * 0.58
                for (step in 0..5) {
                    val angle = from + (to - from) * step / 5
                    val x = (LASSO_X + LASSO_RX * cos(angle) * LASSO_COS - LASSO_RY * sin(angle) * LASSO_SIN).toFloat()
                    val y = (LASSO_Y + LASSO_RX * cos(angle) * LASSO_SIN + LASSO_RY * sin(angle) * LASSO_COS).toFloat()
                    if (step == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
        }
        line {
            // The rope, from the gap in the loop down to the knot.
            moveTo(7.9f, 14.1f)
            curveTo(6.2f, 15.6f, 6.1f, 18.1f, 8.3f, 19.1f)
        }
        solid { dot(9.9f, 19.4f, 1.55f) }
    }

    private const val LASSO_X = 13.3
    private const val LASSO_Y = 9.2
    private const val LASSO_RX = 7.4
    private const val LASSO_RY = 5.1
    // The loop's tilt, a little anticlockwise: cos and sin of -0.18 radians. Constants, because the icon
    // is built before any plain value below it in this object is set.
    private const val LASSO_COS = 0.98384
    private const val LASSO_SIN = -0.17903
    private const val LASSO_GAP = 0.55
    private const val LASSO_GAP_ANGLE = 2.35 + LASSO_GAP / 2

    /** A font: a capital A, its crossbar low, as a type specimen shows it. */
    val Font = icon("Font") {
        line {
            moveTo(5f, 19.5f)
            lineTo(12f, 4.5f)
            lineTo(19f, 19.5f)
            moveTo(7.7f, 14f)
            horizontalLineTo(16.3f)
        }
    }

    /** Bold: a heavy capital B, its two bowls stacked. */
    val Bold = icon("Bold") {
        line {
            moveTo(7f, 4.5f)
            horizontalLineTo(13f)
            arcTo(3.75f, 3.75f, 0f, false, true, 13f, 12f)
            horizontalLineTo(7f)
            close()
            moveTo(7f, 12f)
            horizontalLineTo(14f)
            arcTo(3.75f, 3.75f, 0f, false, true, 14f, 19.5f)
            horizontalLineTo(7f)
            close()
        }
    }

    /** Italic: a slanted stem between a cap and a foot. */
    val Italic = icon("Italic") {
        line {
            moveTo(10f, 4.5f)
            horizontalLineTo(18f)
            moveTo(6f, 19.5f)
            horizontalLineTo(14f)
            moveTo(14.5f, 4.5f)
            lineTo(9.5f, 19.5f)
        }
    }

    /** Underline: a U standing on a rule. */
    val Underline = icon("Underline") {
        line {
            moveTo(7f, 4f)
            verticalLineTo(11f)
            arcTo(5f, 5f, 0f, false, false, 17f, 11f)
            verticalLineTo(4f)
            moveTo(5.5f, 20f)
            horizontalLineTo(18.5f)
        }
    }

    /** Strike through: an S with a rule across its middle. */
    val Strike = icon("Strike") {
        line {
            moveTo(16.8f, 7.2f)
            curveTo(16.2f, 5.4f, 14.4f, 4.5f, 12f, 4.5f)
            curveTo(9.2f, 4.5f, 7.4f, 5.9f, 7.4f, 8f)
            curveTo(7.4f, 9.6f, 8.6f, 10.6f, 10.6f, 11.2f)
            moveTo(13.6f, 13.1f)
            curveTo(15.6f, 13.8f, 16.8f, 14.8f, 16.8f, 16.3f)
            curveTo(16.8f, 18.4f, 14.8f, 19.5f, 12f, 19.5f)
            curveTo(9.6f, 19.5f, 7.6f, 18.6f, 7f, 16.8f)
            moveTo(4.5f, 12.2f)
            horizontalLineTo(19.5f)
        }
    }

    /** Lines that start at the left. */
    val AlignStart = icon("AlignStart") {
        line {
            moveTo(4.5f, 6f)
            horizontalLineTo(19.5f)
            moveTo(4.5f, 10f)
            horizontalLineTo(14.5f)
            moveTo(4.5f, 14f)
            horizontalLineTo(19.5f)
            moveTo(4.5f, 18f)
            horizontalLineTo(12.5f)
        }
    }

    /** Lines centred. */
    val AlignCenter = icon("AlignCenter") {
        line {
            moveTo(4.5f, 6f)
            horizontalLineTo(19.5f)
            moveTo(7f, 10f)
            horizontalLineTo(17f)
            moveTo(4.5f, 14f)
            horizontalLineTo(19.5f)
            moveTo(8f, 18f)
            horizontalLineTo(16f)
        }
    }

    /** Lines that end at the right. */
    val AlignEnd = icon("AlignEnd") {
        line {
            moveTo(4.5f, 6f)
            horizontalLineTo(19.5f)
            moveTo(9.5f, 10f)
            horizontalLineTo(19.5f)
            moveTo(4.5f, 14f)
            horizontalLineTo(19.5f)
            moveTo(11.5f, 18f)
            horizontalLineTo(19.5f)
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

    /** Two links of a chain: where something leads. */
    val Link = icon("Link") {
        line {
            moveTo(10.6f, 13.4f)
            arcTo(3.6f, 3.6f, 0f, false, false, 15.7f, 13.4f)
            lineTo(18.6f, 10.5f)
            arcTo(3.6f, 3.6f, 0f, false, false, 13.5f, 5.4f)
            lineTo(12.2f, 6.7f)
            moveTo(13.4f, 10.6f)
            arcTo(3.6f, 3.6f, 0f, false, false, 8.3f, 10.6f)
            lineTo(5.4f, 13.5f)
            arcTo(3.6f, 3.6f, 0f, false, false, 10.5f, 18.6f)
            lineTo(11.8f, 17.3f)
        }
    }

    /** A chain come apart: no longer leading anywhere. */
    val Unlink = icon("Unlink") {
        line {
            moveTo(15.7f, 13.4f)
            lineTo(18.6f, 10.5f)
            arcTo(3.6f, 3.6f, 0f, false, false, 13.5f, 5.4f)
            lineTo(12.2f, 6.7f)
            moveTo(8.3f, 10.6f)
            lineTo(5.4f, 13.5f)
            arcTo(3.6f, 3.6f, 0f, false, false, 10.5f, 18.6f)
            lineTo(11.8f, 17.3f)
        }
        line {
            moveTo(8f, 3.5f)
            verticalLineTo(5.5f)
            moveTo(3.5f, 8f)
            horizontalLineTo(5.5f)
            moveTo(16f, 20.5f)
            verticalLineTo(18.5f)
            moveTo(20.5f, 16f)
            horizontalLineTo(18.5f)
        }
    }

    /** One sheet with two lines on it: a page. */
    val Page = icon("Page") {
        line { roundRect(5.5f, 3.5f, 18.5f, 20.5f, 2f) }
        line {
            moveTo(9f, 9f)
            horizontalLineTo(15f)
            moveTo(9f, 13f)
            horizontalLineTo(13f)
        }
    }

    /** A box with an arrow leaving it at the corner: open somewhere else. */
    val Outside = icon("Outside") {
        line {
            moveTo(10.5f, 5.5f)
            horizontalLineTo(6.5f)
            arcTo(2f, 2f, 0f, false, false, 4.5f, 7.5f)
            verticalLineTo(17.5f)
            arcTo(2f, 2f, 0f, false, false, 6.5f, 19.5f)
            horizontalLineTo(16.5f)
            arcTo(2f, 2f, 0f, false, false, 18.5f, 17.5f)
            verticalLineTo(13.5f)
        }
        line {
            moveTo(14f, 4.5f)
            horizontalLineTo(19.5f)
            verticalLineTo(10f)
            moveTo(19.5f, 4.5f)
            lineTo(11.5f, 12.5f)
        }
    }

    /** A table: a frame of rows and columns. */
    val Table = icon("Table") {
        line { roundRect(3.5f, 4.5f, 20.5f, 19.5f, 2f) }
        line {
            moveTo(3.5f, 9.5f)
            horizontalLineTo(20.5f)
            moveTo(3.5f, 14.5f)
            horizontalLineTo(20.5f)
            moveTo(10f, 9.5f)
            verticalLineTo(19.5f)
        }
    }

    /** A table with a row more coming beneath it. */
    val RowAdd = icon("RowAdd") {
        line { roundRect(3.5f, 3.5f, 20.5f, 13.5f, 2f) }
        line {
            moveTo(3.5f, 8.5f)
            horizontalLineTo(20.5f)
            moveTo(12f, 3.5f)
            verticalLineTo(13.5f)
            moveTo(12f, 16.5f)
            verticalLineTo(21.5f)
            moveTo(9.5f, 19f)
            horizontalLineTo(14.5f)
        }
    }

    /** A table with its last row going. */
    val RowRemove = icon("RowRemove") {
        line { roundRect(3.5f, 3.5f, 20.5f, 13.5f, 2f) }
        line {
            moveTo(3.5f, 8.5f)
            horizontalLineTo(20.5f)
            moveTo(12f, 3.5f)
            verticalLineTo(13.5f)
            moveTo(9.5f, 19f)
            horizontalLineTo(14.5f)
        }
    }

    /** A table with a column more coming beside it. */
    val ColumnAdd = icon("ColumnAdd") {
        line { roundRect(2.5f, 3.5f, 13.5f, 20.5f, 2f) }
        line {
            moveTo(8f, 3.5f)
            verticalLineTo(20.5f)
            moveTo(2.5f, 12f)
            horizontalLineTo(13.5f)
            moveTo(19f, 9.5f)
            verticalLineTo(14.5f)
            moveTo(16.5f, 12f)
            horizontalLineTo(21.5f)
        }
    }

    /** A table with its last column going. */
    val ColumnRemove = icon("ColumnRemove") {
        line { roundRect(2.5f, 3.5f, 13.5f, 20.5f, 2f) }
        line {
            moveTo(8f, 3.5f)
            verticalLineTo(20.5f)
            moveTo(2.5f, 12f)
            horizontalLineTo(13.5f)
            moveTo(16.5f, 12f)
            horizontalLineTo(21.5f)
        }
    }

    /** A table whose top row is filled in: a row of headings. */
    val Heading = icon("Heading") {
        solid {
            moveTo(3.5f, 10f)
            verticalLineTo(6.5f)
            arcTo(2f, 2f, 0f, false, true, 5.5f, 4.5f)
            horizontalLineTo(18.5f)
            arcTo(2f, 2f, 0f, false, true, 20.5f, 6.5f)
            verticalLineTo(10f)
            close()
        }
        line { roundRect(3.5f, 4.5f, 20.5f, 19.5f, 2f) }
        line {
            moveTo(3.5f, 14.75f)
            horizontalLineTo(20.5f)
            moveTo(12f, 10f)
            verticalLineTo(19.5f)
        }
    }

    /** A drop of ink: the colour of what is chosen. */
    val Colour = icon("Colour") {
        line {
            moveTo(12f, 3.5f)
            curveTo(12f, 3.5f, 5.5f, 10.2f, 5.5f, 14.5f)
            arcTo(6.5f, 6.5f, 0f, false, false, 18.5f, 14.5f)
            curveTo(18.5f, 10.2f, 12f, 3.5f, 12f, 3.5f)
            close()
        }
    }

    /** A shape's fill: a box whose lower part is filled, as a glass is, the outline left open above. */
    val Fill = icon("Fill") {
        line {
            moveTo(5.5f, 4f)
            lineTo(18.5f, 4f)
            arcTo(1.5f, 1.5f, 0f, false, true, 20f, 5.5f)
            lineTo(20f, 18.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 18.5f, 20f)
            lineTo(5.5f, 20f)
            arcTo(1.5f, 1.5f, 0f, false, true, 4f, 18.5f)
            lineTo(4f, 5.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 5.5f, 4f)
            close()
        }
        solid { roundRect(6.5f, 11f, 17.5f, 17.5f, 1f) }
    }

    /**
     * A picture's background taken away: the figure kept, solid, standing in front of a frame
     * that is only dots now, the way the background is only a trace once it is gone.
     */
    val Cutout = icon("Cutout") {
        solid {
            // The frame, a dot every four units round a square with corners of 3.5, none where
            // the figure stands on its lower edge.
            val corner = 4.03f
            val far = 24f - corner
            dot(corner, corner, 1f)
            dot(8f, 3f, 1f)
            dot(12f, 3f, 1f)
            dot(16f, 3f, 1f)
            dot(far, corner, 1f)
            dot(21f, 8f, 1f)
            dot(21f, 12f, 1f)
            dot(21f, 16f, 1f)
            dot(far, far, 1f)
            dot(corner, far, 1f)
            dot(3f, 16f, 1f)
            dot(3f, 12f, 1f)
            dot(3f, 8f, 1f)
            // The figure: a head, and shoulders whose base lies along the dots' outer edge, so
            // the icon spans 2 to 22 each way and sits centred.
            dot(12f, 9.8f, 3.2f)
            moveTo(6.3f, 21f)
            curveTo(6.3f, 17.2f, 8.9f, 14.8f, 12f, 14.8f)
            curveTo(15.1f, 14.8f, 17.7f, 17.2f, 17.7f, 21f)
            arcTo(1f, 1f, 0f, false, true, 16.7f, 22f)
            horizontalLineTo(7.3f)
            arcTo(1f, 1f, 0f, false, true, 6.3f, 21f)
            close()
        }
    }

    // ---- Arranging: a solid square is what is selected, outlined ones the rest. Where they
    // overlap, what is behind stops short of what is in front, so the stack reads at a glance.

    /** The selection in front of two others. */
    val ToFront = icon("ToFront") {
        line {
            moveTo(11f, 5.5f)
            lineTo(11f, 3f)
            lineTo(3f, 3f)
            lineTo(3f, 11f)
            lineTo(5.5f, 11f)
            moveTo(13f, 18.5f)
            lineTo(13f, 21f)
            lineTo(21f, 21f)
            lineTo(21f, 13f)
            lineTo(18.5f, 13f)
        }
        solid { roundRect(7f, 7f, 17f, 17f, 1.5f) }
    }

    /** The selection one step in front of another. */
    val Forward = icon("Forward") {
        line {
            moveTo(7.5f, 9f)
            lineTo(4f, 9f)
            lineTo(4f, 20f)
            lineTo(15f, 20f)
            lineTo(15f, 16.5f)
        }
        solid { roundRect(9f, 4f, 20f, 15f, 1.5f) }
    }

    /** The selection one step behind another. */
    val Backward = icon("Backward") {
        line { roundRect(4f, 9f, 15f, 20f, 1.5f) }
        solid {
            moveTo(9f, 5.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 10.5f, 4f)
            lineTo(18.5f, 4f)
            arcTo(1.5f, 1.5f, 0f, false, true, 20f, 5.5f)
            lineTo(20f, 13.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 18.5f, 15f)
            lineTo(16.5f, 15f)
            lineTo(16.5f, 7.5f)
            lineTo(9f, 7.5f)
            close()
        }
    }

    /** The selection behind two others. */
    val ToBack = icon("ToBack") {
        line {
            roundRect(3f, 3f, 11f, 11f, 1.2f)
            roundRect(13f, 13f, 21f, 21f, 1.2f)
        }
        solid {
            moveTo(12.5f, 7f)
            lineTo(17f, 7f)
            lineTo(17f, 11.5f)
            lineTo(12.5f, 11.5f)
            close()
            moveTo(7f, 12.5f)
            lineTo(11.5f, 12.5f)
            lineTo(11.5f, 17f)
            lineTo(7f, 17f)
            close()
        }
    }

    /** A folder with things going out of it and coming back: the folder the library is copied to. */
    val FolderLink = icon("FolderLink") {
        folderOutline()
        line {
            moveTo(8.6f, 11.6f)
            horizontalLineTo(15.2f)
            moveTo(13.6f, 10.1f)
            lineTo(15.2f, 11.6f)
            lineTo(13.6f, 13.1f)
        }
        line {
            moveTo(15.4f, 15.3f)
            horizontalLineTo(8.8f)
            moveTo(10.4f, 13.8f)
            lineTo(8.8f, 15.3f)
            lineTo(10.4f, 16.8f)
        }
    }

    /** A cloud with one arrow going up into it and one coming down: notebooks kept in step through the cloud. */
    val Sync = icon("Sync") {
        line {
            moveTo(7f, 19f)
            arcTo(3.6f, 3.6f, 0f, false, true, 6.6f, 11.9f)
            arcTo(5.5f, 5.5f, 0f, false, true, 17.2f, 10.6f)
            arcTo(4.2f, 4.2f, 0f, false, true, 17f, 19f)
            close()
        }
        line {
            moveTo(9f, 16.6f)
            verticalLineTo(11.8f)
            moveTo(7.5f, 13.3f)
            lineTo(9f, 11.8f)
            lineTo(10.5f, 13.3f)
        }
        line {
            moveTo(15f, 11.8f)
            verticalLineTo(16.6f)
            moveTo(13.5f, 15.1f)
            lineTo(15f, 16.6f)
            lineTo(16.5f, 15.1f)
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

    /** A circle half dark: the app is light or dark as the system is. */
    val ThemeSystem = icon("ThemeSystem") {
        line { dot(12f, 12f, 8f) }
        solid {
            moveTo(12f, 4f)
            arcTo(8f, 8f, 0f, false, true, 12f, 20f)
            close()
        }
    }

    /** An open circle: the light palette. */
    val ThemeLight = icon("ThemeLight") {
        line { dot(12f, 12f, 8f) }
    }

    /** A filled circle: the dark palette. */
    val ThemeDark = icon("ThemeDark") {
        solid { dot(12f, 12f, 9f) }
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

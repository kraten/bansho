package app.bansho.model

import kotlin.math.floor

/**
 * Page dimensions in points (1/72 inch), the same unit PDF uses. A stroke
 * written on an A4 page is therefore the same physical size on every device
 * and prints at true scale.
 */
data class PageSize(val width: Float, val height: Float) {
    init {
        require(width > 0f && height > 0f && width.isFinite() && height.isFinite()) {
            "page size must be positive"
        }
    }

    val isLandscape: Boolean get() = width > height

    fun rotated(): PageSize = PageSize(height, width)

    companion object {
        val A4 = PageSize(595f, 842f)
        val LETTER = PageSize(612f, 792f)

        /** Hard limits for imported pages, to keep bitmaps and layout sane. */
        const val MIN_SIDE = 36f
        const val MAX_SIDE = 14_400f
    }
}

/** The printed pattern on a page. [id] is what gets stored. */
enum class PaperTemplate(val id: String) {
    BLANK("blank"),
    RULED("ruled"),
    GRID("grid"),
    DOTS("dots"),
    CORNELL("cornell"),
    ;

    companion object {
        fun fromId(id: String): PaperTemplate = entries.firstOrNull { it.id == id } ?: BLANK
    }
}

/**
 * The colour of the sheet. Ruling and default ink colours are derived from
 * whether the tone is [dark].
 */
enum class PaperTone(val id: String, val argb: Int, val dark: Boolean) {
    WHITE("white", 0xFFFFFFFF.toInt(), false),
    IVORY("ivory", 0xFFFBF5E4.toInt(), false),
    MIST("mist", 0xFFE9EFEA.toInt(), false),
    NIGHT("night", 0xFF1B2421.toInt(), true),
    ;

    /** Colour of ruled lines, grid lines and dots on this tone. */
    val rulingArgb: Int
        get() = when (this) {
            WHITE -> 0xFFCBD3CE.toInt()
            IVORY -> 0xFFD9CFB4.toInt()
            MIST -> 0xFFBCC8C0.toInt()
            NIGHT -> 0xFF3A4843.toInt()
        }

    /** Colour of the stronger structural lines, such as the Cornell dividers. */
    val accentRulingArgb: Int
        get() = when (this) {
            WHITE -> 0xFF8FA39A.toInt()
            IVORY -> 0xFFB09F78.toInt()
            MIST -> 0xFF86988E.toInt()
            NIGHT -> 0xFF5E736B.toInt()
        }

    companion object {
        fun fromId(id: String): PaperTone = entries.firstOrNull { it.id == id } ?: WHITE
    }
}

data class Paper(val template: PaperTemplate, val tone: PaperTone) {
    companion object {
        val DEFAULT = Paper(PaperTemplate.RULED, PaperTone.WHITE)
    }
}

/**
 * The lines and dots of a paper template for one page size, as plain geometry
 * so every platform draws the same sheet.
 *
 * @property lines ordinary rules, packed as x0, y0, x1, y1 per line.
 * @property accentLines stronger structural lines, packed the same way.
 * @property dotSpacing distance between dots, or 0 when the template has none.
 * @property dotOriginX x of the first dot column.
 * @property dotOriginY y of the first dot row.
 */
class Ruling(
    val lines: FloatArray,
    val accentLines: FloatArray,
    val dotSpacing: Float = 0f,
    val dotOriginX: Float = 0f,
    val dotOriginY: Float = 0f,
) {
    val isBlank: Boolean get() = lines.isEmpty() && accentLines.isEmpty() && dotSpacing == 0f

    companion object {
        /** Distance between ruled lines: comfortable for tablet handwriting. */
        const val RULE_SPACING = 24f

        /** 5 mm, the standard square and dot pitch. */
        const val GRID_SPACING = 14.173f

        const val RULED_TOP_MARGIN = 72f
        const val RULED_BOTTOM_MARGIN = 36f

        /** Cornell notes: cue column takes this share of the width. */
        const val CORNELL_CUE_FRACTION = 0.3f

        /** Cornell notes: the band across the top for the title and date, one inch. */
        const val CORNELL_HEAD_HEIGHT = 72f

        /** Cornell notes: the summary across the foot, two inches. */
        const val CORNELL_SUMMARY_HEIGHT = 144f

        private val NONE = FloatArray(0)

        fun of(template: PaperTemplate, size: PageSize): Ruling = when (template) {
            PaperTemplate.BLANK -> Ruling(NONE, NONE)
            PaperTemplate.RULED -> Ruling(
                horizontalRules(0f, size.width, RULED_TOP_MARGIN, size.height - RULED_BOTTOM_MARGIN),
                NONE,
            )
            PaperTemplate.GRID -> grid(size)
            PaperTemplate.DOTS -> Ruling(
                NONE,
                NONE,
                dotSpacing = GRID_SPACING,
                dotOriginX = centredOrigin(size.width),
                dotOriginY = centredOrigin(size.height),
            )
            PaperTemplate.CORNELL -> cornell(size)
        }

        /**
         * Offset of the first line so that the leftover space is split evenly
         * between both edges and the pattern looks centred on the sheet.
         */
        private fun centredOrigin(extent: Float): Float {
            val cells = floor(extent / GRID_SPACING)
            return (extent - cells * GRID_SPACING) / 2f
        }

        private fun horizontalRules(x0: Float, x1: Float, top: Float, bottom: Float): FloatArray {
            if (bottom < top) return NONE
            val count = floor((bottom - top) / RULE_SPACING).toInt() + 1
            val out = FloatArray(count * 4)
            for (i in 0 until count) {
                val y = top + i * RULE_SPACING
                out[i * 4] = x0
                out[i * 4 + 1] = y
                out[i * 4 + 2] = x1
                out[i * 4 + 3] = y
            }
            return out
        }

        private fun grid(size: PageSize): Ruling {
            val originX = centredOrigin(size.width)
            val originY = centredOrigin(size.height)
            val columns = floor((size.width - originX) / GRID_SPACING).toInt() + 1
            val rows = floor((size.height - originY) / GRID_SPACING).toInt() + 1
            val out = FloatArray((columns + rows) * 4)
            var k = 0
            for (i in 0 until columns) {
                val x = originX + i * GRID_SPACING
                out[k++] = x
                out[k++] = 0f
                out[k++] = x
                out[k++] = size.height
            }
            for (i in 0 until rows) {
                val y = originY + i * GRID_SPACING
                out[k++] = 0f
                out[k++] = y
                out[k++] = size.width
                out[k++] = y
            }
            return Ruling(out, NONE)
        }

        /**
         * Cornell notes, as the method lays them out: a band across the top
         * for the title and date, closed by a strong line; under it the cue
         * column on the left and the notes on the right, parted by a strong
         * line; and the summary across the foot, behind a strong line of its
         * own. The two columns and the summary are ruled for writing. The
         * three strong lines meet: the column line runs exactly from the
         * head line to the summary line, never beyond either.
         */
        private fun cornell(size: PageSize): Ruling {
            val head = CORNELL_HEAD_HEIGHT.coerceAtMost(size.height / 4f)
            val cueX = size.width * CORNELL_CUE_FRACTION
            val summaryY = (size.height - CORNELL_SUMMARY_HEIGHT).coerceAtLeast(head + RULE_SPACING * 2f)
            val accents = floatArrayOf(
                0f, head, size.width, head,
                cueX, head, cueX, summaryY,
                0f, summaryY, size.width, summaryY,
            )
            // A rule never sits on a strong line: the first is a whole line below
            // it, and the last stops at least half a line above the next.
            val notes = horizontalRules(0f, size.width, head + RULE_SPACING, summaryY - RULE_SPACING / 2f)
            val summary = horizontalRules(
                0f,
                size.width,
                summaryY + RULE_SPACING,
                size.height - RULED_BOTTOM_MARGIN,
            )
            return Ruling(notes + summary, accents)
        }
    }
}

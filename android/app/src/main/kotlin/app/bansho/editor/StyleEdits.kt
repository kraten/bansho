package app.bansho.editor

import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.TextAlign
import app.bansho.model.TextElement
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle

/** One change to the look of shapes and lines already drawn. */
internal sealed interface StyleEdit {
    data class Stroke(val argb: Int) : StyleEdit
    data class Background(val argb: Int) : StyleEdit
    data class Fill(val fill: app.bansho.model.FillStyle) : StyleEdit
    data class Width(val width: Float) : StyleEdit
    data class Line(val style: app.bansho.model.StrokeStyle) : StyleEdit
    data class Sloppiness(val roughness: Int) : StyleEdit
    data class Edges(val round: Boolean) : StyleEdit
    data class Opacity(val opacity: Int) : StyleEdit
    data class StartHead(val head: LineHead) : StyleEdit
    data class EndHead(val head: LineHead) : StyleEdit

    /** Another kind of shape in the same box. */
    data class Kind(val kind: VectorKind) : StyleEdit

    /** Another kind of line between the same ends. */
    data class Type(val type: LineType) : StyleEdit
}

/**
 * The shape or line with one change made. A change that does not apply to it
 * (a background to a line, a head to a shape) leaves it as it is.
 */
internal fun VectorElement.restyled(edit: StyleEdit): VectorElement {
    fun look(change: (VectorStyle) -> VectorStyle) = copy(style = change(style).sane())
    val line = kind == VectorKind.LINE
    return when (edit) {
        is StyleEdit.Stroke -> look { it.copy(strokeColor = edit.argb) }
        is StyleEdit.Background -> if (line) this else look { it.copy(fillColor = edit.argb) }
        is StyleEdit.Fill -> if (line) this else look { it.copy(fillStyle = edit.fill) }
        is StyleEdit.Width -> look { it.copy(strokeWidth = edit.width) }
        is StyleEdit.Line -> look { it.copy(strokeStyle = edit.style) }
        is StyleEdit.Sloppiness -> look { it.copy(roughness = edit.roughness) }
        is StyleEdit.Edges -> if (line || kind == VectorKind.ELLIPSE) this else look { it.copy(roundEdges = edit.round) }
        is StyleEdit.Opacity -> look { it.copy(opacity = edit.opacity) }
        is StyleEdit.StartHead -> if (line) copy(startHead = edit.head) else this
        is StyleEdit.EndHead -> if (line) copy(endHead = edit.head) else this
        is StyleEdit.Kind -> if (line || !edit.kind.isBox) this else copy(kind = edit.kind)
        is StyleEdit.Type -> if (!line || edit.type == lineType) this else retyped(edit.type)
    }
}

/**
 * The line as another kind, between the same two ends: straight drops its
 * bends; curved bows gently, as a new curved line does, unless it already
 * runs through a middle point; elbowed turns its own right angles.
 */
private fun VectorElement.retyped(type: LineType): VectorElement {
    val n = pointCount
    val x0 = points[0]
    val y0 = points[1]
    val x1 = points[2 * n - 2]
    val y1 = points[2 * n - 1]
    return when (type) {
        LineType.STRAIGHT, LineType.ELBOW -> copy(lineType = type, points = floatArrayOf(x0, y0, x1, y1))
        LineType.CURVED -> if (n >= 3) {
            copy(lineType = type)
        } else {
            val (mx, my) = VectorDrafts.bowedMiddle(x0, y0, x1, y1)
            copy(lineType = type, points = floatArrayOf(x0, y0, mx, my, x1, y1))
        }
    }
}

/** One change to how boxes of words already typed are set. */
internal sealed interface WordsEdit {
    data class Font(val id: String) : WordsEdit
    data class Size(val points: Float) : WordsEdit
    data class Bold(val on: Boolean) : WordsEdit
    data class Italic(val on: Boolean) : WordsEdit
    data class Underline(val on: Boolean) : WordsEdit
    data class Strike(val on: Boolean) : WordsEdit
    data class Align(val align: TextAlign) : WordsEdit
}

/** The box of words with one change made; its size is fitted to the words again by whoever draws it. */
internal fun TextElement.edited(edit: WordsEdit): TextElement = when (edit) {
    is WordsEdit.Font -> copy(font = edit.id)
    is WordsEdit.Size -> copy(fontSize = edit.points.coerceIn(TextElement.MIN_FONT_SIZE, TextElement.MAX_FONT_SIZE))
    is WordsEdit.Bold -> copy(look = look.copy(bold = edit.on))
    is WordsEdit.Italic -> copy(look = look.copy(italic = edit.on))
    is WordsEdit.Underline -> copy(look = look.copy(underline = edit.on))
    is WordsEdit.Strike -> copy(look = look.copy(strike = edit.on))
    is WordsEdit.Align -> copy(look = look.copy(align = edit.align))
}

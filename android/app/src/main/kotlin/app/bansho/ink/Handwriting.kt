package app.bansho.ink

/** One stroke of writing to be read as words: its samples, in page points and milliseconds. */
class Scribble(val x: FloatArray, val y: FloatArray, val t: LongArray)

/** Reads handwriting as words. */
interface HandwritingReader {
    /**
     * Reads [strokes] as text. [before] is what comes before the cursor, for
     * context; [width] and [height] the area written in, in page points.
     * [onRead] is called on the main thread with the best reading, or null
     * when nothing could be read.
     */
    fun read(strokes: List<Scribble>, before: String, width: Float, height: Float, onRead: (String?) -> Unit)
}

/**
 * A reading as it goes in after the words already there: a space first when
 * two words would otherwise run together, nothing when it follows a space or
 * opens with a mark such as a full stop.
 */
internal fun spacedReading(before: String, reading: String): String {
    val text = reading.trim()
    if (text.isEmpty()) return ""
    val last = before.lastOrNull() ?: return text
    return if (!last.isWhitespace() && text.first().isLetterOrDigit()) " $text" else text
}

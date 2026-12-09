package app.bansho.model

/**
 * Bounded undo and redo history.
 *
 * The stack only keeps order. What an edit means, and how it is reversed, is up
 * to the caller. Recording a new edit discards everything that had been undone,
 * the way every editor behaves.
 */
class UndoStack<T>(private val capacity: Int = DEFAULT_CAPACITY) {
    private val undo = ArrayDeque<T>()
    private val redo = ArrayDeque<T>()

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    val canUndo: Boolean get() = undo.isNotEmpty()
    val canRedo: Boolean get() = redo.isNotEmpty()

    /** Adds an edit that has just been applied. */
    fun record(edit: T) {
        redo.clear()
        undo.addLast(edit)
        while (undo.size > capacity) undo.removeFirst()
    }

    /** The edit to reverse next, moved onto the redo side. Null when empty. */
    fun takeUndo(): T? {
        val edit = undo.removeLastOrNull() ?: return null
        redo.addLast(edit)
        return edit
    }

    /** The edit to apply again, moved back onto the undo side. Null when empty. */
    fun takeRedo(): T? {
        val edit = redo.removeLastOrNull() ?: return null
        undo.addLast(edit)
        return edit
    }

    fun clear() {
        undo.clear()
        redo.clear()
    }

    companion object {
        const val DEFAULT_CAPACITY = 200
    }
}

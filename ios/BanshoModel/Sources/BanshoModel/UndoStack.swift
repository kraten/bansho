/// Bounded undo and redo history. The same as Android's `UndoStack`.
///
/// The stack only keeps order. What an edit means, and how it is reversed, is
/// up to the caller. Recording a new edit discards everything that had been
/// undone, the way every editor behaves.
public struct UndoStack<Edit> {
    private var undo: [Edit] = []
    private var redo: [Edit] = []
    public let capacity: Int

    public static var defaultCapacity: Int { 200 }

    public init(capacity: Int = 200) {
        precondition(capacity > 0, "capacity must be positive")
        self.capacity = capacity
    }

    public var canUndo: Bool { !undo.isEmpty }
    public var canRedo: Bool { !redo.isEmpty }

    /// Adds an edit that has just been applied.
    public mutating func record(_ edit: Edit) {
        redo.removeAll()
        undo.append(edit)
        if undo.count > capacity { undo.removeFirst(undo.count - capacity) }
    }

    /// The edit to reverse next, moved onto the redo side. Nil when empty.
    public mutating func takeUndo() -> Edit? {
        guard let edit = undo.popLast() else { return nil }
        redo.append(edit)
        return edit
    }

    /// The edit to apply again, moved back onto the undo side. Nil when empty.
    public mutating func takeRedo() -> Edit? {
        guard let edit = redo.popLast() else { return nil }
        undo.append(edit)
        return edit
    }

    public mutating func clear() {
        undo.removeAll()
        redo.removeAll()
    }
}

extension UndoStack: Sendable where Edit: Sendable {}

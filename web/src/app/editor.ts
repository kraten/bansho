import type { PageFile, StrokeElement } from "../model/pageFile";

const UNDO_LIMIT = 200;

/**
 * The open page and its history. Every change replaces the page with a new
 * one, so undo is a stack of pages: strokes are never changed in place, and
 * a page costs only its list of references to keep.
 */
export class Editor {
  private current: PageFile;
  private readonly undoStack: PageFile[] = [];
  private readonly redoStack: PageFile[] = [];
  private readonly listeners = new Set<(page: PageFile) => void>();

  constructor(page: PageFile) {
    this.current = page;
  }

  get page(): PageFile {
    return this.current;
  }

  get canUndo(): boolean {
    return this.undoStack.length > 0;
  }

  get canRedo(): boolean {
    return this.redoStack.length > 0;
  }

  onChange(listener: (page: PageFile) => void): void {
    this.listeners.add(listener);
  }

  /** Puts a new stroke on top of everything. */
  addStroke(stroke: Omit<StrokeElement, "z">): void {
    const z = this.current.strokes.reduce((top, s) => Math.max(top, s.z + 1), 0);
    this.commit({ ...this.current, strokes: [...this.current.strokes, { ...stroke, z }] }, this.current);
  }

  /**
   * Takes strokes away while the eraser moves, without a step in the history
   * for each: {@link endErasing} records the whole sweep as one.
   */
  eraseLive(ids: ReadonlySet<string>): void {
    if (ids.size === 0) return;
    const strokes = this.current.strokes.filter((s) => !ids.has(s.id));
    if (strokes.length === this.current.strokes.length) return;
    this.current = { ...this.current, strokes };
    this.notify();
  }

  /** Records an eraser sweep that began on `before`, if it took anything away. */
  endErasing(before: PageFile): void {
    if (before.strokes.length === this.current.strokes.length) return;
    this.push(before);
    this.notify();
  }

  replace(page: PageFile): void {
    this.commit(page, this.current);
  }

  undo(): void {
    const previous = this.undoStack.pop();
    if (!previous) return;
    this.redoStack.push(this.current);
    this.current = previous;
    this.notify();
  }

  redo(): void {
    const next = this.redoStack.pop();
    if (!next) return;
    this.undoStack.push(this.current);
    this.current = next;
    this.notify();
  }

  private commit(page: PageFile, before: PageFile): void {
    this.push(before);
    this.current = page;
    this.notify();
  }

  private push(before: PageFile): void {
    this.undoStack.push(before);
    if (this.undoStack.length > UNDO_LIMIT) this.undoStack.shift();
    this.redoStack.length = 0;
  }

  private notify(): void {
    for (const listener of this.listeners) listener(this.current);
  }
}

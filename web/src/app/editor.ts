import type { PageElement, PageFile } from "../model/pageFile";

const UNDO_LIMIT = 200;

/** An element as it is about to be added: it is given its place on top when it lands. */
export type NewElement = PageElement extends infer E ? (E extends PageElement ? Omit<E, "z"> : never) : never;

/**
 * The open page and its history. Every change replaces the page with a new
 * one, so undo is a stack of pages: elements are never changed in place, and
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

  /** The z that puts an element above everything on the page. */
  nextZ(page: PageFile = this.current): number {
    return page.elements.reduce((top, e) => Math.max(top, e.z + 1), 0);
  }

  /** Puts new elements on top of everything, in the order given, as one step. */
  add(...elements: NewElement[]): void {
    if (elements.length === 0) return;
    let z = this.nextZ();
    const placed = elements.map((element) => ({ ...element, z: z++ }) as PageElement);
    this.commit({ ...this.current, elements: [...this.current.elements, ...placed] }, this.current);
  }

  /** Swaps elements for new versions of themselves, by id, as one step. */
  update(elements: readonly PageElement[]): void {
    const page = withChanges(this.current, new Set(), elements);
    if (page !== this.current) this.commit(page, this.current);
  }

  /** Takes elements away, as one step. */
  remove(ids: ReadonlySet<string>): void {
    const page = withChanges(this.current, ids, []);
    if (page !== this.current) this.commit(page, this.current);
  }

  /**
   * Changes the page while a gesture is under way (an eraser sweep, a
   * selection being moved), without a step in the history for each move:
   * {@link endLive} records the whole gesture as one. Elements in `changed`
   * replace those with the same id, or are added where none has it.
   */
  live(removed: ReadonlySet<string>, changed: readonly PageElement[]): void {
    const page = withChanges(this.current, removed, changed);
    if (page === this.current) return;
    this.current = page;
    this.notify();
  }

  /** Records a gesture that began on `before`, if it changed anything. */
  endLive(before: PageFile): void {
    if (before === this.current) return;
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

/** The page with some elements taken away and others put in, by id; the same page when nothing changes. */
function withChanges(page: PageFile, removed: ReadonlySet<string>, changed: readonly PageElement[]): PageFile {
  if (removed.size === 0 && changed.length === 0) return page;
  const byId = new Map(changed.map((e) => [e.id, e] as const));
  let touched = false;
  const elements: PageElement[] = [];
  for (const element of page.elements) {
    if (removed.has(element.id)) {
      touched = true;
      continue;
    }
    const next = byId.get(element.id);
    if (next) {
      byId.delete(element.id);
      if (next !== element) touched = true;
      elements.push(next);
    } else {
      elements.push(element);
    }
  }
  for (const added of byId.values()) {
    touched = true;
    elements.push(added);
  }
  return touched ? { ...page, elements } : page;
}

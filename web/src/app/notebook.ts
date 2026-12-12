/*
 * The open notebook (Android's `EditorSession`): its pages, what is on them
 * in memory, one undo history for all of them, and saving. A change is made
 * in memory at once, so the screen never waits for storage, recorded for
 * undo, and queued for the store. Writes reach the store one after another,
 * in order; what is on a page is written once the pen pauses, and at once
 * when the notebook is left or the tab is put away.
 */

import { Editor } from "./editor";
import { nextId } from "../model/ids";
import { keyAfter, keyBefore, keyBetween, FIRST_KEY } from "../model/orderKey";
import type { PageElement, PageFile } from "../model/pageFile";
import type { LibraryStore, NotebookRecord, PageRecord, Paper } from "../store/types";

export type NotebookStatus = "loading" | "ready" | "missing";

/** A page of the open notebook: its record as the store keeps it, and what is on it. */
export interface PageEntry {
  readonly id: string;
  record: Omit<PageRecord, "stamp">;
  readonly editor: Editor;
  /** Rises whenever the page would look different, so pictures of it know to refresh. */
  version: number;
}

/** One step of the history, as Android's `Edit`: what changed, so it can be applied either way. */
type Edit =
  | { readonly kind: "ink"; readonly pageId: string; readonly before: PageFile; readonly after: PageFile }
  | { readonly kind: "insert"; readonly index: number; readonly record: Omit<PageRecord, "stamp">; readonly content: PageFile }
  | { readonly kind: "remove"; readonly index: number; readonly record: Omit<PageRecord, "stamp">; readonly content: PageFile }
  | { readonly kind: "move"; readonly pageId: string; readonly from: number; readonly to: number; readonly fromOrder: string; readonly toOrder: string }
  | { readonly kind: "paper"; readonly pageId: string; readonly before: Paper; readonly after: Paper };

const UNDO_LIMIT = 200;
/** How long what is on a page waits for the pen to pause before it is written. */
const SAVE_DELAY_MS = 400;

export interface NotebookListener {
  /** Pages were added, removed, reordered or re-papered. */
  pages?(): void;
  /** What is on one page changed. */
  ink?(entry: PageEntry): void;
  /** Undo, redo, the title, or whether saving failed changed. */
  state?(): void;
}

function inverted(edit: Edit): Edit {
  switch (edit.kind) {
    case "ink":
      return { ...edit, before: edit.after, after: edit.before };
    case "insert":
      return { ...edit, kind: "remove" };
    case "remove":
      return { ...edit, kind: "insert" };
    case "move":
      return { ...edit, from: edit.to, to: edit.from, fromOrder: edit.toOrder, toOrder: edit.fromOrder };
    case "paper":
      return { ...edit, before: edit.after, after: edit.before };
  }
}

/** A page file with every element given a fresh id, for a copy of a page. */
function freshCopy(page: PageFile): PageFile {
  return { ...page, elements: page.elements.map((element) => ({ ...element, id: nextId() }) as PageElement) };
}

export class NotebookSession {
  status: NotebookStatus = "loading";
  notebook: NotebookRecord | null = null;
  readonly pages: PageEntry[] = [];
  saveFailed = false;
  private readonly undoStack: Edit[] = [];
  private readonly redoStack: Edit[] = [];
  private readonly listeners = new Set<NotebookListener>();
  private queue: Promise<void> = Promise.resolve();
  private readonly dirty = new Map<string, ReturnType<typeof setTimeout>>();
  /** While history is being applied, page changes are not recorded again. */
  private applying = false;
  private closed = false;

  constructor(
    readonly notebookId: string,
    readonly store: LibraryStore,
  ) {}

  get canUndo(): boolean {
    return this.undoStack.length > 0;
  }

  get canRedo(): boolean {
    return this.redoStack.length > 0;
  }

  get title(): string {
    return this.notebook?.title ?? "";
  }

  listen(listener: NotebookListener): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  /** Reads the notebook and every page on it. A notebook that is not there, or is in the trash, is missing. */
  async open(): Promise<void> {
    try {
      const notebook = await this.store.notebook(this.notebookId);
      if (!notebook || notebook.trashed !== null) {
        this.status = "missing";
        this.tell("state");
        return;
      }
      this.notebook = notebook;
      let records = await this.store.pages(this.notebookId);
      if (records.length === 0) {
        // A notebook always has a page to write on.
        records = [await this.store.addPage(this.notebookId, null)];
      }
      const files = await Promise.all(records.map((record) => this.store.loadPage(record.id)));
      if (this.closed) return;
      records.forEach((record, index) => {
        const { stamp: _stamp, ...kept } = record;
        this.pages.push(this.entry(kept, files[index]!));
      });
      this.status = "ready";
      void this.store.touchNotebook(this.notebookId).catch(() => undefined);
    } catch {
      this.status = "missing";
    }
    this.tell("pages");
    this.tell("state");
  }

  indexOf(pageId: string): number {
    return this.pages.findIndex((page) => page.id === pageId);
  }

  // ---- Pages ------------------------------------------------------------------------------

  /** Adds a blank page after the one at `afterIndex`, in its paper and size. Returns where it went. */
  addPage(afterIndex: number, paper?: Paper): number {
    const reference = this.pages[Math.max(afterIndex, 0)]?.record;
    const book = this.notebook;
    if (!book) return -1;
    const at = Math.min(afterIndex + 1, this.pages.length);
    const record: Omit<PageRecord, "stamp"> = {
      id: nextId(),
      notebook: this.notebookId,
      order: this.keyBetween(at - 1, at),
      width: reference?.width ?? book.width,
      height: reference?.height ?? book.height,
      paper: paper?.template ?? (reference && !reference.pdf ? reference.paper : book.paper),
      tone: paper?.tone ?? (reference && !reference.pdf ? reference.tone : book.tone),
      pdf: null,
    };
    this.commit({ kind: "insert", index: at, record, content: { width: record.width, height: record.height, elements: [], unread: [] } });
    return at;
  }

  /** A copy of the page and what is on it, right after it. */
  duplicatePage(index: number): number {
    const source = this.pages[index];
    if (!source) return -1;
    const record = { ...source.record, id: nextId(), order: this.keyBetween(index, index + 1) };
    this.commit({ kind: "insert", index: index + 1, record, content: freshCopy(source.editor.page) });
    return index + 1;
  }

  /** Deletes a page; the last page left cannot be deleted. */
  deletePage(index: number): boolean {
    const entry = this.pages[index];
    if (!entry || this.pages.length <= 1) return false;
    this.commit({ kind: "remove", index, record: { ...entry.record }, content: entry.editor.page });
    return true;
  }

  movePage(from: number, to: number): void {
    const entry = this.pages[from];
    if (!entry || from === to || to < 0 || to >= this.pages.length) return;
    const remaining = this.pages.filter((_, i) => i !== from);
    const order = this.newKey(remaining[to - 1]?.record.order ?? null, remaining[to]?.record.order ?? null);
    this.commit({ kind: "move", pageId: entry.id, from, to, fromOrder: entry.record.order, toOrder: order });
  }

  setPaper(index: number, paper: Paper): void {
    const entry = this.pages[index];
    if (!entry || (entry.record.paper === paper.template && entry.record.tone === paper.tone)) return;
    this.commit({ kind: "paper", pageId: entry.id, before: { template: entry.record.paper, tone: entry.record.tone }, after: paper });
  }

  /** Takes everything off a page, as one step that can be undone. */
  clearPage(index: number): void {
    const entry = this.pages[index];
    if (!entry || entry.editor.page.elements.length === 0) return;
    entry.editor.replace({ ...entry.editor.page, elements: [] });
  }

  async rename(title: string): Promise<void> {
    const book = this.notebook;
    if (!book) return;
    const cleaned = title.replace(/[\u0000-\u001f\u007f-\u009f]/g, "").trim().slice(0, 120).trim() || "Untitled";
    this.notebook = { ...book, title: cleaned };
    this.tell("state");
    this.enqueue(() => this.store.updateNotebook(book.id, { title: cleaned }));
  }

  // ---- History ----------------------------------------------------------------------------

  undo(): void {
    const edit = this.undoStack.pop();
    if (!edit) return;
    this.apply(inverted(edit));
    this.redoStack.push(edit);
    this.tell("state");
  }

  redo(): void {
    const edit = this.redoStack.pop();
    if (!edit) return;
    this.apply(edit);
    this.undoStack.push(edit);
    this.tell("state");
  }

  private commit(edit: Edit): void {
    this.apply(edit);
    this.record(edit);
  }

  private record(edit: Edit): void {
    this.undoStack.push(edit);
    if (this.undoStack.length > UNDO_LIMIT) this.undoStack.shift();
    this.redoStack.length = 0;
    this.tell("state");
  }

  private apply(edit: Edit): void {
    this.applying = true;
    try {
      switch (edit.kind) {
        case "ink": {
          const entry = this.pages[this.indexOf(edit.pageId)];
          entry?.editor.restore(edit.after);
          break;
        }
        case "insert": {
          const entry = this.entry({ ...edit.record }, edit.content);
          this.pages.splice(Math.min(edit.index, this.pages.length), 0, entry);
          this.enqueue(() => this.store.putPage(edit.record, edit.content));
          this.tell("pages");
          break;
        }
        case "remove": {
          const index = this.indexOf(edit.record.id);
          if (index < 0) break;
          const [gone] = this.pages.splice(index, 1);
          if (gone) this.cancelSave(gone.id);
          this.enqueue(() => this.store.deletePage(edit.record.id));
          this.tell("pages");
          break;
        }
        case "move": {
          const index = this.indexOf(edit.pageId);
          if (index < 0) break;
          const [entry] = this.pages.splice(index, 1);
          if (!entry) break;
          entry.record = { ...entry.record, order: edit.toOrder };
          this.pages.splice(Math.min(edit.to, this.pages.length), 0, entry);
          const record = { ...entry.record };
          this.enqueue(() => this.store.putPage(record));
          this.tell("pages");
          break;
        }
        case "paper": {
          const entry = this.pages[this.indexOf(edit.pageId)];
          if (!entry) break;
          entry.record = { ...entry.record, paper: edit.after.template, tone: edit.after.tone };
          entry.version++;
          this.enqueue(() => this.store.updatePage(edit.pageId, { paper: edit.after.template, tone: edit.after.tone }));
          this.tell("pages");
          break;
        }
      }
    } finally {
      this.applying = false;
    }
  }

  // ---- Saving -----------------------------------------------------------------------------

  /** A page of this notebook, its changes recorded in the notebook's history and saved once the pen pauses. */
  private entry(record: Omit<PageRecord, "stamp">, content: PageFile): PageEntry {
    const id = record.id;
    const editor = new Editor(content, (before, after) => {
      if (!this.applying) this.record({ kind: "ink", pageId: id, before, after });
    });
    const entry: PageEntry = { id, record, editor, version: 0 };
    editor.onChange(() => {
      entry.version++;
      this.scheduleSave(id);
      this.tell("ink", entry);
    });
    return entry;
  }

  private scheduleSave(pageId: string): void {
    this.cancelSave(pageId);
    this.dirty.set(
      pageId,
      setTimeout(() => this.saveNow(pageId), SAVE_DELAY_MS),
    );
  }

  private cancelSave(pageId: string): void {
    const timer = this.dirty.get(pageId);
    if (timer !== undefined) clearTimeout(timer);
    this.dirty.delete(pageId);
  }

  private saveNow(pageId: string): void {
    this.cancelSave(pageId);
    const entry = this.pages[this.indexOf(pageId)];
    if (!entry) return;
    const page = entry.editor.page;
    this.enqueue(() => this.store.savePage(pageId, page));
  }

  /** Writes everything waiting, now: when the notebook is left or the tab is put away. */
  flush(): Promise<void> {
    for (const pageId of [...this.dirty.keys()]) this.saveNow(pageId);
    return this.queue;
  }

  /** Lets the notebook go, once what it was writing is written. */
  async close(): Promise<void> {
    this.closed = true;
    await this.flush();
    this.listeners.clear();
  }

  private enqueue(write: () => Promise<void>): void {
    this.queue = this.queue.then(write).catch(() => {
      if (!this.saveFailed) {
        this.saveFailed = true;
        this.tell("state");
      }
    });
  }

  private keyBetween(lowerIndex: number, upperIndex: number): string {
    return this.newKey(this.pages[lowerIndex]?.record.order ?? null, this.pages[upperIndex]?.record.order ?? null);
  }

  private newKey(lower: string | null, upper: string | null): string {
    if (lower === null && upper === null) return FIRST_KEY;
    if (upper === null) return keyAfter(lower);
    if (lower === null) return keyBefore(upper);
    // Two devices can mint the same key; then there is no room between them.
    if (lower >= upper) return keyAfter(lower);
    return keyBetween(lower, upper);
  }

  private tell(kind: "pages" | "state"): void;
  private tell(kind: "ink", entry: PageEntry): void;
  private tell(kind: "pages" | "state" | "ink", entry?: PageEntry): void {
    for (const listener of [...this.listeners]) {
      if (kind === "pages") listener.pages?.();
      else if (kind === "state") listener.state?.();
      else if (entry) listener.ink?.(entry);
    }
  }
}

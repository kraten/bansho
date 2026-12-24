/*
 * The library as the web keeps it: folders, notebooks and pages, with the
 * fields and names of the linked-folder format's records
 * (`docs/spec/folder-format.md`), so that syncing with Google Drive is a
 * matter of moving these records, not of translating them. Every record
 * carries the hybrid-clock stamp of its last change, as a decimal string.
 *
 * This file is the contract between the store and the screens: the screens
 * import these types and the `LibraryStore` interface, never the store's
 * insides. `LibrarySync` is the contract between the store and sync.
 */

import type { PageFile } from "../model/pageFile";
import type { Changes, ElementRec, FolderRec, NotebookRec, PageRec, SettingRec } from "../sync/records";

export type PaperTemplate = "blank" | "ruled" | "grid" | "dots" | "cornell";
export const PAPER_TEMPLATES: readonly PaperTemplate[] = ["blank", "ruled", "grid", "dots", "cornell"];

export type PaperTone = "white" | "ivory" | "mist" | "night";
export const PAPER_TONES: readonly PaperTone[] = ["white", "ivory", "mist", "night"];

export interface Paper {
  readonly template: PaperTemplate;
  readonly tone: PaperTone;
}

/** Android's `Paper.DEFAULT`: ruled, on white. */
export const DEFAULT_PAPER: Paper = { template: "ruled", tone: "white" };

/** Android's `PageSize.A4` and `PageSize.LETTER`, in points. */
export const A4 = { width: 595, height: 842 } as const;
export const LETTER = { width: 612, height: 792 } as const;

export interface FolderRecord {
  readonly id: string;
  readonly name: string;
  /** The folder it sits in, or null for the top of the library. */
  readonly parent: string | null;
  /** An index into the folder colours, or -1 for the one the id picks. */
  readonly colour: number;
  /** Unix milliseconds. */
  readonly created: number;
  readonly stamp: string;
}

export interface NotebookRecord {
  readonly id: string;
  readonly title: string;
  readonly folder: string | null;
  /** An index into the cover colours (Android's `CoverColors`). */
  readonly cover: number;
  readonly paper: PaperTemplate;
  readonly tone: PaperTone;
  /** The size of a new page, in points. */
  readonly width: number;
  readonly height: number;
  readonly favorite: boolean;
  readonly created: number;
  /** When ink or pages last changed. */
  readonly changed: number;
  /** When it was last opened, for the library's "recent" order. Kept on this device only. */
  readonly opened: number;
  /** When it went to the trash, or null. */
  readonly trashed: number | null;
  readonly stamp: string;
}

export interface PageRecord {
  readonly id: string;
  readonly notebook: string;
  /** An order key (Android's `OrderKey`): pages sort by it as plain text, ties by id. */
  readonly order: string;
  readonly width: number;
  readonly height: number;
  readonly paper: PaperTemplate;
  readonly tone: PaperTone;
  /** A PDF page drawn under the page, or null. */
  readonly pdf: { readonly file: string; readonly page: number } | null;
  readonly stamp: string;
}

/** Everything the library screen shows, in one read. */
export interface LibrarySnapshot {
  readonly folders: readonly FolderRecord[];
  readonly notebooks: readonly NotebookRecord[];
  /** How many pages each notebook has, by notebook id. */
  readonly pageCounts: ReadonlyMap<string, number>;
}

export interface NewNotebook {
  readonly title: string;
  readonly folder: string | null;
  readonly cover: number;
  readonly paper: Paper;
  readonly width: number;
  readonly height: number;
}

/**
 * The library on this device. Every method that changes something stamps
 * the records it writes and tells the listeners. All of it lives in the
 * browser's IndexedDB; only sync, once the person turns it on, takes it
 * anywhere else.
 */
export interface LibraryStore {
  snapshot(): Promise<LibrarySnapshot>;
  onChange(listener: () => void): () => void;

  createNotebook(notebook: NewNotebook): Promise<NotebookRecord>;
  updateNotebook(id: string, change: Partial<Pick<NotebookRecord, "title" | "folder" | "cover" | "paper" | "tone" | "favorite">>): Promise<void>;
  /** Marks it opened now, for the recent order. */
  touchNotebook(id: string): Promise<void>;
  trashNotebook(id: string): Promise<void>;
  restoreNotebook(id: string): Promise<void>;
  /** Deletes it, its pages and their elements for good. */
  deleteNotebook(id: string): Promise<void>;
  duplicateNotebook(id: string): Promise<NotebookRecord>;

  createFolder(name: string, parent: string | null, colour: number): Promise<FolderRecord>;
  updateFolder(id: string, change: Partial<Pick<FolderRecord, "name" | "parent" | "colour">>): Promise<void>;
  /** Deletes the folder; what was in it moves up to its parent. */
  deleteFolder(id: string): Promise<void>;

  notebook(id: string): Promise<NotebookRecord | null>;
  /** The notebook's pages in order. */
  pages(notebook: string): Promise<PageRecord[]>;
  /** Adds a page after `after` (or at the end when null), in the notebook's paper and size unless given. */
  addPage(notebook: string, after: string | null, paper?: Paper): Promise<PageRecord>;
  updatePage(id: string, change: Partial<Pick<PageRecord, "paper" | "tone" | "width" | "height">>): Promise<void>;
  /** Moves a page to sit between two others (either null for an end). */
  movePage(id: string, after: string | null, before: string | null): Promise<void>;
  duplicatePage(id: string): Promise<PageRecord>;
  deletePage(id: string): Promise<void>;
  /**
   * Writes a page's record as given, id and order key included, and what is
   * on it when given: a page the editor made, moved, re-papered, or brought
   * back by undo.
   */
  putPage(page: Omit<PageRecord, "stamp">, content?: PageFile): Promise<void>;

  /** What is on a page, in the page file's shape. */
  loadPage(id: string): Promise<PageFile>;
  /**
   * Keeps what is on a page; the notebook's `changed` moves on. Given `base`,
   * the page as it was when the editor last read or saved it, only what
   * changed since `base` is written, element by element, over what is kept:
   * an element another device changed in the meantime is never written over
   * with the copy the editor held.
   */
  savePage(id: string, page: PageFile, base?: PageFile): Promise<void>;

  /** Files pages use (pictures, PDFs), by the SHA-256 of their bytes in lower case hex. */
  putBlob(bytes: Uint8Array, type: string): Promise<string>;
  blob(hash: string): Promise<Blob | null>;
}

/** What an open notebook asks of the library: its own row, its pages and their files. */
export type NotebookStore = Pick<
  LibraryStore,
  "notebook" | "touchNotebook" | "updateNotebook" | "pages" | "addPage" | "putPage" | "updatePage" | "deletePage" | "loadPage" | "savePage" | "putBlob"
>;

/** What arrived from other devices: which notebooks, pages and settings changed. */
export interface Incoming {
  /** Notebooks whose own row, pages or ink changed. */
  readonly notebooks: ReadonlySet<string>;
  /** Pages whose ink changed. */
  readonly pages: ReadonlySet<string>;
  /** Notebooks whose list of pages changed: a page added, removed, moved or re-papered. */
  readonly pageLists: ReadonlySet<string>;
  /** Settings that changed, by their name in the sync store. */
  readonly settings: ReadonlySet<string>;
}

export function incomingIsEmpty(incoming: Incoming): boolean {
  return incoming.notebooks.size === 0 && incoming.pages.size === 0 && incoming.pageLists.size === 0 && incoming.settings.size === 0;
}

/** A row leaving this device: a record, or an element this app cannot read, which is only marked sent. */
export type OutRecord =
  | { readonly kind: "setting"; readonly record: SettingRec }
  | { readonly kind: "folder"; readonly record: FolderRec }
  | { readonly kind: "notebook"; readonly record: NotebookRec }
  | { readonly kind: "page"; readonly record: PageRec }
  | { readonly kind: "element"; readonly record: ElementRec }
  | { readonly kind: "unreadable"; readonly id: string; readonly stamp: bigint };

/** A row that was sent, at the version that was sent. */
export interface SentRow {
  readonly kind: "setting" | "folder" | "notebook" | "page" | "element";
  readonly id: string;
  readonly stamp: bigint;
}

/**
 * What sync needs of the library (Android's `SyncDao`): the rows changed here
 * and not sent, a way to mark them sent without losing a change made in
 * between, every row for a snapshot, applying rows from other devices with
 * the newest stamp winning, the files pages use, and the settings that sync.
 *
 * A row changed on this device carries no `by` until it is sent; a row
 * brought in keeps the device that made it.
 */
export interface LibrarySync extends Pick<LibraryStore, "putBlob" | "blob"> {
  /** How many rows wait to be sent. */
  unsentCount(): Promise<number>;
  /** Every row changed here and not sent: settings, folders, notebooks, pages, then elements. */
  unsent(): AsyncIterable<OutRecord>;
  /** Marks rows sent, each only if it has not changed again since it was read; a row with no `by` takes `device`. */
  markSent(rows: readonly SentRow[], device: string): Promise<void>;
  /** Every row this device holds, deletions included, for a snapshot. */
  everything(): AsyncIterable<OutRecord>;
  /**
   * Writes every record that wins over the row held, all at once. A row
   * changed here counts as made by `self`; a record that does not say who
   * made it counts as made by `fallback`.
   */
  apply(changes: Changes, self: string, fallback: string): Promise<Incoming>;
  /** Every stored file something live uses: a page's PDF, a picture, a card's preview. */
  liveFiles(): Promise<Set<string>>;
  /** The hashes of every stored file this device has. */
  blobHashes(): Promise<Set<string>>;
  /** A fresh stamp from the library's clock. */
  nextStamp(): Promise<bigint>;
  /** Marks every row unsent: a store this device has not written to before must hear of all of it. */
  resendAll(): Promise<void>;
  /** From now on deletions are kept, sent or not, since another device may hold the rows they delete. */
  markShared(): Promise<void>;
  /** Records settings the person changed here, null meaning back to the default. */
  recordSettings(changes: ReadonlyMap<string, string | null>): Promise<void>;
  /** Records settings chosen before sync, stamped below any change made anywhere; names already recorded are left alone. */
  seedSettings(values: ReadonlyMap<string, string>): Promise<void>;
  /** The recorded values of `keys`, null for one gone back to its default or never recorded. */
  settingValues(keys: Iterable<string>): Promise<Map<string, string | null>>;
  /** Tells `listener` what arrived from other devices, here or in another tab. */
  onIncoming(listener: (incoming: Incoming) => void): () => void;
}

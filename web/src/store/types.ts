/*
 * The library as the web keeps it: folders, notebooks and pages, with the
 * fields and names of the linked-folder format's records
 * (`docs/spec/folder-format.md`), so that syncing with Google Drive later is a
 * matter of moving these records, not of translating them. Every record
 * carries the hybrid-clock stamp of its last change, as a decimal string.
 *
 * This file is the contract between the store and the screens: the screens
 * import these types and the `LibraryStore` interface, never the store's
 * insides.
 */

import type { PageFile } from "../model/pageFile";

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
 * browser's IndexedDB; nothing goes online.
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
  /** Keeps what is on a page; the notebook's `changed` moves on. */
  savePage(id: string, page: PageFile): Promise<void>;

  /** Files pages use (pictures, PDFs), by the SHA-256 of their bytes in lower case hex. */
  putBlob(bytes: Uint8Array, type: string): Promise<string>;
  blob(hash: string): Promise<Blob | null>;
}

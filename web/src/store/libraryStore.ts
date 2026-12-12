/*
 * The library kept in this browser's IndexedDB: folders, notebooks, pages,
 * what is on each page (as page file text) and the files pages use. It works
 * as Android's `LibraryRepository` does, record for record, and nothing in it
 * goes online.
 *
 * Every record a change writes carries a fresh stamp from the hybrid clock,
 * whose latest stamp is kept with the records so it never runs backwards
 * between visits. As on Android, two fields only this device cares about are
 * written without a new stamp: when a notebook was last opened, and when its
 * pages last changed (the pages themselves carry the stamp of that change).
 */

import { HlcClock, parseStamp, stampText } from "../model/hlc";
import { nextId } from "../model/ids";
import { FIRST_KEY, keyAfter, keyBetween } from "../model/orderKey";
import { decodePage, encodePage, type PageFile } from "../model/pageFile";
import {
  A4,
  PAPER_TEMPLATES,
  PAPER_TONES,
  type FolderRecord,
  type LibrarySnapshot,
  type LibraryStore,
  type NewNotebook,
  type NotebookRecord,
  type PageRecord,
  type Paper,
  type PaperTemplate,
  type PaperTone,
} from "./types";

const FOLDERS = "folders";
const NOTEBOOKS = "notebooks";
const PAGES = "pages";
const CONTENTS = "contents";
const BLOBS = "blobs";
const META = "meta";
const ALL = [FOLDERS, NOTEBOOKS, PAGES, CONTENTS, BLOBS, META];

const DB_NAME = "bansho";
const DB_VERSION = 1;
const CLOCK_KEY = "clock";
/** Tabs of the same library tell each other when it changes. */
const CHANNEL = "bansho.library";

/** As on Android: names are trimmed, rid of control characters and kept to 120 characters. */
export const MAX_TITLE_LENGTH = 120;
/** Hard limits on a page's sides, in points (Android's `PageSize.MIN_SIDE` and `MAX_SIDE`). */
const MIN_SIDE = 36;
const MAX_SIDE = 14_400;

/** What is on a page, as it is kept: the page file's text and the stamp of its last change. */
interface ContentRow {
  readonly id: string;
  readonly text: string;
  readonly stamp: string;
}

interface BlobRow {
  readonly hash: string;
  readonly type: string;
  readonly bytes: ArrayBuffer;
}

export interface LibraryStoreOptions {
  /** The database's name; tests give each store its own. */
  readonly name?: string;
  /** Where the databases are: the browser's own unless given. */
  readonly indexedDB?: IDBFactory;
  /** The wall clock, in Unix milliseconds. */
  readonly now?: () => number;
  /** Whether to hear and tell the other tabs of this library; on unless turned off. */
  readonly broadcast?: boolean;
}

/** Opens the library kept in this browser, making it on first use. */
export async function createLibraryStore(options: LibraryStoreOptions = {}): Promise<LibraryStore> {
  const factory = options.indexedDB ?? globalThis.indexedDB;
  if (!factory) throw new Error("This browser has no IndexedDB, so Bansho has nowhere to keep notebooks.");
  const db = await openDatabase(factory, options.name ?? DB_NAME);
  const now = options.now ?? Date.now;
  const kept = await readMeta(db, CLOCK_KEY);
  const clock = new HlcClock(parseStamp(typeof kept === "string" ? kept : null), now);
  const channel = options.broadcast !== false && typeof BroadcastChannel === "function" ? new BroadcastChannel(CHANNEL) : null;
  return new IdbLibraryStore(db, clock, now, channel);
}

/** Trims, strips control characters and caps the length of a name, as Android's `cleanTitle`. */
export function cleanTitle(raw: string, fallback = "Untitled"): string {
  // eslint-disable-next-line no-control-regex
  const cleaned = raw.replace(/[\u0000-\u001f\u007f-\u009f]/g, "").trim().slice(0, MAX_TITLE_LENGTH).trim();
  return cleaned === "" ? fallback : cleaned;
}

function openDatabase(factory: IDBFactory, name: string): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const open = factory.open(name, DB_VERSION);
    open.onupgradeneeded = () => {
      const db = open.result;
      if (!db.objectStoreNames.contains(FOLDERS)) db.createObjectStore(FOLDERS, { keyPath: "id" });
      if (!db.objectStoreNames.contains(NOTEBOOKS)) db.createObjectStore(NOTEBOOKS, { keyPath: "id" });
      if (!db.objectStoreNames.contains(PAGES)) {
        db.createObjectStore(PAGES, { keyPath: "id" }).createIndex("notebook", "notebook", { unique: false });
      }
      if (!db.objectStoreNames.contains(CONTENTS)) db.createObjectStore(CONTENTS, { keyPath: "id" });
      if (!db.objectStoreNames.contains(BLOBS)) db.createObjectStore(BLOBS, { keyPath: "hash" });
      if (!db.objectStoreNames.contains(META)) db.createObjectStore(META);
    };
    open.onsuccess = () => resolve(open.result);
    open.onerror = () => reject(open.error ?? new Error("The library could not be opened."));
    open.onblocked = () => reject(new Error("The library is open in an older copy of Bansho in another tab."));
  });
}

function request<T>(r: IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    r.onsuccess = () => resolve(r.result);
    r.onerror = () => reject(r.error ?? new Error("IndexedDB request failed"));
  });
}

async function readMeta(db: IDBDatabase, key: string): Promise<unknown> {
  const t = db.transaction(META, "readonly");
  return request(t.objectStore(META).get(key));
}

class IdbLibraryStore implements LibraryStore {
  private readonly listeners = new Set<() => void>();

  constructor(
    private readonly db: IDBDatabase,
    private readonly clock: HlcClock,
    private readonly now: () => number,
    private readonly channel: BroadcastChannel | null,
  ) {
    this.channel?.addEventListener("message", (event: MessageEvent) => {
      const data = event.data as { stamp?: unknown } | null;
      if (data && typeof data.stamp === "string") this.clock.observe(parseStamp(data.stamp));
      this.tell();
    });
    // Another tab opening a newer library asks this one to step aside.
    this.db.onversionchange = () => this.db.close();
  }

  // ---- Reading -------------------------------------------------------------------------

  async snapshot(): Promise<LibrarySnapshot> {
    return this.read([FOLDERS, NOTEBOOKS, PAGES], async (t) => {
      const folders = (await request(t.objectStore(FOLDERS).getAll())) as FolderRecord[];
      const notebooks = (await request(t.objectStore(NOTEBOOKS).getAll())) as NotebookRecord[];
      const pageCounts = new Map<string, number>();
      await new Promise<void>((resolve, reject) => {
        const cursor = t.objectStore(PAGES).index("notebook").openKeyCursor();
        cursor.onsuccess = () => {
          const at = cursor.result;
          if (!at) return resolve();
          const id = String(at.key);
          pageCounts.set(id, (pageCounts.get(id) ?? 0) + 1);
          at.continue();
        };
        cursor.onerror = () => reject(cursor.error);
      });
      return { folders, notebooks, pageCounts };
    });
  }

  onChange(listener: () => void): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  async notebook(id: string): Promise<NotebookRecord | null> {
    return this.read([NOTEBOOKS], async (t) => ((await request(t.objectStore(NOTEBOOKS).get(id))) as NotebookRecord) ?? null);
  }

  async pages(notebook: string): Promise<PageRecord[]> {
    return this.read([PAGES], (t) => pagesOf(t, notebook));
  }

  async loadPage(id: string): Promise<PageFile> {
    const [page, content] = await this.read([PAGES, CONTENTS], async (t) => [
      (await request(t.objectStore(PAGES).get(id))) as PageRecord | undefined,
      (await request(t.objectStore(CONTENTS).get(id))) as ContentRow | undefined,
    ] as const);
    if (content) return decodePage(content.text);
    return { width: page?.width ?? A4.width, height: page?.height ?? A4.height, elements: [], unread: [] };
  }

  async blob(hash: string): Promise<Blob | null> {
    const row = await this.read([BLOBS], async (t) => (await request(t.objectStore(BLOBS).get(hash.toLowerCase()))) as BlobRow | undefined);
    return row ? new Blob([row.bytes], { type: row.type }) : null;
  }

  // ---- Notebooks -----------------------------------------------------------------------

  async createNotebook(notebook: NewNotebook): Promise<NotebookRecord> {
    const now = this.now();
    const size = saneSize(notebook.width, notebook.height);
    const paper = sanePaper(notebook.paper);
    return this.write(async (t) => {
      const folder = notebook.folder !== null && (await exists(t, FOLDERS, notebook.folder)) ? notebook.folder : null;
      const record: NotebookRecord = {
        id: nextId(now),
        title: cleanTitle(notebook.title),
        folder,
        cover: Math.max(0, Math.floor(notebook.cover) || 0),
        paper: paper.template,
        tone: paper.tone,
        width: size.width,
        height: size.height,
        favorite: false,
        created: now,
        changed: now,
        opened: now,
        trashed: null,
        stamp: this.stamp(),
      };
      const first: PageRecord = {
        id: nextId(now),
        notebook: record.id,
        order: FIRST_KEY,
        width: size.width,
        height: size.height,
        paper: paper.template,
        tone: paper.tone,
        pdf: null,
        stamp: this.stamp(),
      };
      t.objectStore(NOTEBOOKS).put(record);
      t.objectStore(PAGES).put(first);
      return record;
    });
  }

  async updateNotebook(
    id: string,
    change: Partial<Pick<NotebookRecord, "title" | "folder" | "cover" | "paper" | "tone" | "favorite">>,
  ): Promise<void> {
    await this.write(async (t) => {
      const row = await getNotebook(t, id);
      if (!row) return;
      const next = { ...row };
      if (change.title !== undefined) next.title = cleanTitle(change.title);
      if (change.folder !== undefined) {
        next.folder = change.folder !== null && (await exists(t, FOLDERS, change.folder)) ? change.folder : null;
      }
      if (change.cover !== undefined) next.cover = Math.max(0, Math.floor(change.cover) || 0);
      if (change.paper !== undefined && PAPER_TEMPLATES.includes(change.paper)) next.paper = change.paper;
      if (change.tone !== undefined && PAPER_TONES.includes(change.tone)) next.tone = change.tone;
      if (change.favorite !== undefined) next.favorite = change.favorite;
      next.stamp = this.stamp();
      t.objectStore(NOTEBOOKS).put(next);
    });
  }

  async touchNotebook(id: string): Promise<void> {
    await this.write(async (t) => {
      const row = await getNotebook(t, id);
      // Kept on this device only, so it takes no stamp, as Android's `markOpened`.
      if (row) t.objectStore(NOTEBOOKS).put({ ...row, opened: this.now() });
    });
  }

  async trashNotebook(id: string): Promise<void> {
    await this.write(async (t) => {
      const row = await getNotebook(t, id);
      if (row) t.objectStore(NOTEBOOKS).put({ ...row, trashed: this.now(), stamp: this.stamp() });
    });
  }

  async restoreNotebook(id: string): Promise<void> {
    await this.write(async (t) => {
      const row = await getNotebook(t, id);
      if (!row) return;
      // If the folder it lived in has since been deleted, it returns to the top of the library.
      const folder = row.folder !== null && (await exists(t, FOLDERS, row.folder)) ? row.folder : null;
      t.objectStore(NOTEBOOKS).put({ ...row, trashed: null, folder, stamp: this.stamp() });
    });
  }

  async deleteNotebook(id: string): Promise<void> {
    await this.write(async (t) => {
      for (const page of await pagesOf(t, id)) {
        t.objectStore(PAGES).delete(page.id);
        t.objectStore(CONTENTS).delete(page.id);
      }
      t.objectStore(NOTEBOOKS).delete(id);
      await purgeBlobs(t);
    });
  }

  async duplicateNotebook(id: string): Promise<NotebookRecord> {
    const now = this.now();
    return this.write(async (t) => {
      const source = await getNotebook(t, id);
      if (!source) throw new Error("That notebook is not in the library.");
      const copy: NotebookRecord = {
        ...source,
        id: nextId(now),
        title: cleanTitle(`${source.title} copy`),
        favorite: false,
        created: now,
        changed: now,
        opened: now,
        trashed: null,
        stamp: this.stamp(),
      };
      t.objectStore(NOTEBOOKS).put(copy);
      for (const page of await pagesOf(t, id)) {
        const pageId = nextId(now);
        t.objectStore(PAGES).put({ ...page, id: pageId, notebook: copy.id, stamp: this.stamp() });
        const content = (await request(t.objectStore(CONTENTS).get(page.id))) as ContentRow | undefined;
        if (content) t.objectStore(CONTENTS).put({ id: pageId, text: freshIds(content.text, now), stamp: this.stamp() });
      }
      return copy;
    });
  }

  // ---- Folders -------------------------------------------------------------------------

  async createFolder(name: string, parent: string | null, colour: number): Promise<FolderRecord> {
    const now = this.now();
    return this.write(async (t) => {
      const record: FolderRecord = {
        id: nextId(now),
        name: cleanTitle(name, "Folder"),
        parent: parent !== null && (await exists(t, FOLDERS, parent)) ? parent : null,
        colour: Math.max(-1, Math.floor(colour) || 0),
        created: now,
        stamp: this.stamp(),
      };
      t.objectStore(FOLDERS).put(record);
      return record;
    });
  }

  async updateFolder(id: string, change: Partial<Pick<FolderRecord, "name" | "parent" | "colour">>): Promise<void> {
    await this.write(async (t) => {
      const row = (await request(t.objectStore(FOLDERS).get(id))) as FolderRecord | undefined;
      if (!row) return;
      const next = { ...row };
      if (change.name !== undefined) next.name = cleanTitle(change.name, "Folder");
      if (change.colour !== undefined) next.colour = Math.max(-1, Math.floor(change.colour) || 0);
      if (change.parent !== undefined && change.parent !== row.parent) {
        // A folder never goes into itself, into a folder inside it, or into one that is not there.
        const all = new Map(((await request(t.objectStore(FOLDERS).getAll())) as FolderRecord[]).map((f) => [f.id, f]));
        if (change.parent === null || canHold(all, change.parent, id)) next.parent = change.parent;
      }
      next.stamp = this.stamp();
      t.objectStore(FOLDERS).put(next);
    });
  }

  async deleteFolder(id: string): Promise<void> {
    await this.write(async (t) => {
      const folder = (await request(t.objectStore(FOLDERS).get(id))) as FolderRecord | undefined;
      if (!folder) return;
      // Nothing inside is deleted: its notebooks and folders move up to its parent.
      for (const notebook of (await request(t.objectStore(NOTEBOOKS).getAll())) as NotebookRecord[]) {
        if (notebook.folder === id) t.objectStore(NOTEBOOKS).put({ ...notebook, folder: folder.parent, stamp: this.stamp() });
      }
      for (const child of (await request(t.objectStore(FOLDERS).getAll())) as FolderRecord[]) {
        if (child.parent === id) t.objectStore(FOLDERS).put({ ...child, parent: folder.parent, stamp: this.stamp() });
      }
      t.objectStore(FOLDERS).delete(id);
    });
  }

  // ---- Pages ---------------------------------------------------------------------------

  async addPage(notebook: string, after: string | null, paper?: Paper): Promise<PageRecord> {
    return this.write(async (t) => {
      const book = await getNotebook(t, notebook);
      if (!book) throw new Error("That notebook is not in the library.");
      const pages = await pagesOf(t, notebook);
      // After the page asked for, or at the end when none is (or it has gone).
      const at = after === null ? -1 : pages.findIndex((p) => p.id === after);
      const lower = at >= 0 ? pages[at] : pages[pages.length - 1];
      const upper = at >= 0 ? pages[at + 1] : undefined;
      const chosen = paper ? sanePaper(paper) : { template: book.paper, tone: book.tone };
      const record: PageRecord = {
        id: nextId(this.now()),
        notebook,
        order: orderBetween(lower?.order ?? null, upper?.order ?? null),
        width: book.width,
        height: book.height,
        paper: chosen.template,
        tone: chosen.tone,
        pdf: null,
        stamp: this.stamp(),
      };
      t.objectStore(PAGES).put(record);
      this.markChanged(t, book);
      return record;
    });
  }

  async updatePage(id: string, change: Partial<Pick<PageRecord, "paper" | "tone" | "width" | "height">>): Promise<void> {
    await this.write(async (t) => {
      const page = (await request(t.objectStore(PAGES).get(id))) as PageRecord | undefined;
      if (!page) return;
      const next = { ...page };
      if (change.paper !== undefined && PAPER_TEMPLATES.includes(change.paper)) next.paper = change.paper;
      if (change.tone !== undefined && PAPER_TONES.includes(change.tone)) next.tone = change.tone;
      if (change.width !== undefined || change.height !== undefined) {
        const size = saneSize(change.width ?? page.width, change.height ?? page.height);
        next.width = size.width;
        next.height = size.height;
        // The page file says how big the page is too; it must agree with its record.
        const content = (await request(t.objectStore(CONTENTS).get(id))) as ContentRow | undefined;
        if (content) {
          try {
            const file = decodePage(content.text);
            const text = encodePage({ ...file, width: size.width, height: size.height });
            t.objectStore(CONTENTS).put({ id, text, stamp: this.stamp() });
          } catch {
            // A page this app cannot read is left exactly as it is.
          }
        }
      }
      next.stamp = this.stamp();
      t.objectStore(PAGES).put(next);
      const book = await getNotebook(t, page.notebook);
      if (book) this.markChanged(t, book);
    });
  }

  async movePage(id: string, after: string | null, before: string | null): Promise<void> {
    await this.write(async (t) => {
      const page = (await request(t.objectStore(PAGES).get(id))) as PageRecord | undefined;
      if (!page) return;
      const pages = (await pagesOf(t, page.notebook)).filter((p) => p.id !== id);
      const lower = after === null ? null : (pages.find((p) => p.id === after)?.order ?? null);
      const upper = before === null ? null : (pages.find((p) => p.id === before)?.order ?? null);
      t.objectStore(PAGES).put({ ...page, order: orderBetween(lower, upper), stamp: this.stamp() });
      const book = await getNotebook(t, page.notebook);
      if (book) this.markChanged(t, book);
    });
  }

  async duplicatePage(id: string): Promise<PageRecord> {
    const now = this.now();
    return this.write(async (t) => {
      const page = (await request(t.objectStore(PAGES).get(id))) as PageRecord | undefined;
      if (!page) throw new Error("That page is not in the library.");
      const pages = await pagesOf(t, page.notebook);
      const next = pages[pages.findIndex((p) => p.id === id) + 1];
      const copy: PageRecord = {
        ...page,
        id: nextId(now),
        order: orderBetween(page.order, next?.order ?? null),
        stamp: this.stamp(),
      };
      t.objectStore(PAGES).put(copy);
      const content = (await request(t.objectStore(CONTENTS).get(id))) as ContentRow | undefined;
      if (content) t.objectStore(CONTENTS).put({ id: copy.id, text: freshIds(content.text, now), stamp: this.stamp() });
      const book = await getNotebook(t, page.notebook);
      if (book) this.markChanged(t, book);
      return copy;
    });
  }

  async deletePage(id: string): Promise<void> {
    await this.write(async (t) => {
      const page = (await request(t.objectStore(PAGES).get(id))) as PageRecord | undefined;
      if (!page) return;
      t.objectStore(PAGES).delete(id);
      t.objectStore(CONTENTS).delete(id);
      const book = await getNotebook(t, page.notebook);
      if (book) this.markChanged(t, book);
      // Its pictures stay a while: undo can bring the page back. They go with the next notebook deleted.
    });
  }

  async putPage(page: Omit<PageRecord, "stamp">, content?: PageFile): Promise<void> {
    await this.write(async (t) => {
      const book = await getNotebook(t, page.notebook);
      if (!book) throw new Error("That notebook is not in the library.");
      const size = saneSize(page.width, page.height);
      const paper = sanePaper({ template: page.paper, tone: page.tone });
      const record: PageRecord = { ...page, ...size, paper: paper.template, tone: paper.tone, stamp: this.stamp() };
      t.objectStore(PAGES).put(record);
      if (content) t.objectStore(CONTENTS).put({ id: page.id, text: encodePage({ ...content, ...size }), stamp: this.stamp() });
      this.markChanged(t, book);
    });
  }

  async savePage(id: string, page: PageFile): Promise<void> {
    const text = encodePage(page);
    await this.write(async (t) => {
      const record = (await request(t.objectStore(PAGES).get(id))) as PageRecord | undefined;
      if (!record) throw new Error("That page is not in the library.");
      t.objectStore(CONTENTS).put({ id, text, stamp: this.stamp() });
      if (record.width !== page.width || record.height !== page.height) {
        const size = saneSize(page.width, page.height);
        t.objectStore(PAGES).put({ ...record, width: size.width, height: size.height, stamp: this.stamp() });
      }
      const book = await getNotebook(t, record.notebook);
      if (book) this.markChanged(t, book);
    });
  }

  // ---- Files ---------------------------------------------------------------------------

  async putBlob(bytes: Uint8Array, type: string): Promise<string> {
    // Hashed before the transaction opens: a transaction cannot wait on anything but itself.
    const copy = bytes.slice().buffer as ArrayBuffer;
    const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", copy));
    const hash = Array.from(digest, (b) => b.toString(16).padStart(2, "0")).join("");
    await this.write(async (t) => {
      if (!(await exists(t, BLOBS, hash))) t.objectStore(BLOBS).put({ hash, type, bytes: copy } satisfies BlobRow);
    });
    return hash;
  }

  // ---- Inside ----------------------------------------------------------------------------

  private stamp(): string {
    return stampText(this.clock.tick());
  }

  /** When its pages last changed moves on; like Android's `markContentChanged`, it takes no stamp. */
  private markChanged(t: IDBTransaction, book: NotebookRecord): void {
    t.objectStore(NOTEBOOKS).put({ ...book, changed: Math.max(book.changed, this.now()) });
  }

  private async read<R>(stores: string[], work: (t: IDBTransaction) => Promise<R>): Promise<R> {
    const t = this.db.transaction(stores, "readonly");
    return work(t);
  }

  /** Runs a change in one transaction, keeps the clock with it, then tells everyone listening. */
  private async write<R>(work: (t: IDBTransaction) => Promise<R>): Promise<R> {
    const t = this.db.transaction(ALL, "readwrite");
    const done = new Promise<void>((resolve, reject) => {
      t.oncomplete = () => resolve();
      t.onerror = () => reject(t.error ?? new Error("The library could not be changed."));
      t.onabort = () => reject(t.error ?? new Error("The change to the library was abandoned."));
    });
    let result: R;
    try {
      result = await work(t);
      t.objectStore(META).put(stampText(this.clock.latest), CLOCK_KEY);
    } catch (failure) {
      try {
        t.abort();
      } catch {
        // Already finished or abandoned.
      }
      await done.catch(() => undefined);
      throw failure;
    }
    await done;
    this.tell();
    this.channel?.postMessage({ stamp: stampText(this.clock.latest) });
    return result;
  }

  private tell(): void {
    for (const listener of [...this.listeners]) listener();
  }
}

async function getNotebook(t: IDBTransaction, id: string): Promise<NotebookRecord | undefined> {
  return (await request(t.objectStore(NOTEBOOKS).get(id))) as NotebookRecord | undefined;
}

async function exists(t: IDBTransaction, store: string, key: string): Promise<boolean> {
  return (await request(t.objectStore(store).count(key))) > 0;
}

/** A notebook's pages in order: by order key as plain text, ties by id. */
async function pagesOf(t: IDBTransaction, notebook: string): Promise<PageRecord[]> {
  const pages = (await request(t.objectStore(PAGES).index("notebook").getAll(notebook))) as PageRecord[];
  return pages.sort(comparePages);
}

export function comparePages(a: PageRecord, b: PageRecord): number {
  if (a.order !== b.order) return a.order < b.order ? -1 : 1;
  return a.id < b.id ? -1 : a.id > b.id ? 1 : 0;
}

/**
 * A key between two neighbours. Two devices may have minted the same key, and
 * nothing sorts strictly between equal keys: then the page takes the lower
 * one, and its id settles the tie.
 */
function orderBetween(lower: string | null, upper: string | null): string {
  if (lower !== null && upper === null) return keyAfter(lower);
  if (lower !== null && upper !== null && !(lower < upper)) return lower;
  return keyBetween(lower, upper);
}

/** Whether `parent` can take the folder `id`: it is there, and it is not the folder or inside it. */
function canHold(all: ReadonlyMap<string, FolderRecord>, parent: string, id: string): boolean {
  if (!all.has(parent)) return false;
  const seen = new Set<string>();
  for (let cursor: string | null = parent; cursor !== null && !seen.has(cursor); cursor = all.get(cursor)?.parent ?? null) {
    if (cursor === id) return false;
    seen.add(cursor);
  }
  return true;
}

/** A copy of a page gets new ids for everything on it, as Android's duplicate does. */
function freshIds(text: string, now: number): string {
  try {
    const page = decodePage(text);
    return encodePage({ ...page, elements: page.elements.map((element) => ({ ...element, id: nextId(now) })) });
  } catch {
    return text;
  }
}

/** Removes files no page uses any more: not as its PDF, and not named anywhere on a page. */
async function purgeBlobs(t: IDBTransaction): Promise<void> {
  const hashes = (await request(t.objectStore(BLOBS).getAllKeys())) as string[];
  if (hashes.length === 0) return;
  const used = new Set<string>();
  for (const page of (await request(t.objectStore(PAGES).getAll())) as PageRecord[]) {
    if (page.pdf) used.add(page.pdf.file.toLowerCase());
  }
  for (const content of (await request(t.objectStore(CONTENTS).getAll())) as ContentRow[]) {
    for (const match of content.text.toLowerCase().matchAll(/[0-9a-f]{64}/g)) used.add(match[0]);
  }
  for (const hash of hashes) if (!used.has(hash)) t.objectStore(BLOBS).delete(hash);
}

function saneSize(width: number, height: number): { width: number; height: number } {
  const ok = (side: number) => Number.isFinite(side) && side > 0;
  if (!ok(width) || !ok(height)) return { width: A4.width, height: A4.height };
  const clamp = (side: number) => Math.min(MAX_SIDE, Math.max(MIN_SIDE, side));
  return { width: clamp(width), height: clamp(height) };
}

function sanePaper(paper: Paper): { template: PaperTemplate; tone: PaperTone } {
  return {
    template: PAPER_TEMPLATES.includes(paper.template) ? paper.template : "ruled",
    tone: PAPER_TONES.includes(paper.tone) ? paper.tone : "white",
  };
}

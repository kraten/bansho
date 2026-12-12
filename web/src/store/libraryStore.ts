/*
 * The library kept in this browser's IndexedDB: folders, notebooks, pages,
 * what is on each page (as page file text) and the files pages use. It works
 * as Android's `LibraryRepository` does, record for record.
 *
 * Every record a change writes carries a fresh stamp from the hybrid clock,
 * whose latest stamp is kept with the records so it never runs backwards
 * between visits. As on Android, two fields only this device cares about are
 * written without a new stamp: when a notebook was last opened, and when its
 * pages last changed (the pages themselves carry the stamp of that change).
 *
 * For sync (`LibrarySync`), every row also carries Android's bookkeeping: a
 * `dirty` mark while it has changes not sent, and `by`, the device that made
 * the version, once it is known. What is on a page is kept as one page file,
 * but each element on it has a row of its own in `elements` with its own
 * stamp, so pages merge element by element as Android's do. Once the library
 * has ever synced, a deletion is kept as a row of its own (`tombs` for
 * folders, notebooks and pages, a deleted row in `elements` for an element),
 * so an older copy arriving later cannot bring the row back.
 */

import { HlcClock, parseStamp, stampText } from "../model/hlc";
import { nextId } from "../model/ids";
import { FIRST_KEY, keyAfter, keyBetween } from "../model/orderKey";
import {
  decodePage,
  elementRecord,
  encodePage,
  readElementRecord,
  type PageElement,
  type PageFile,
} from "../model/pageFile";
import { wins, type Changes, type ElementRec, type FolderRec, type NotebookRec, type PageRec } from "../sync/records";
import {
  A4,
  PAPER_TEMPLATES,
  PAPER_TONES,
  type FolderRecord,
  type Incoming,
  type LibrarySnapshot,
  type LibraryStore,
  type LibrarySync,
  type NewNotebook,
  type NotebookRecord,
  type OutRecord,
  type PageRecord,
  type Paper,
  type PaperTemplate,
  type PaperTone,
  type SentRow,
} from "./types";

const FOLDERS = "folders";
const NOTEBOOKS = "notebooks";
const PAGES = "pages";
const CONTENTS = "contents";
const BLOBS = "blobs";
const META = "meta";
const ELEMENTS = "elements";
const TOMBS = "tombs";
const SETTINGS = "settings";
const ALL = [FOLDERS, NOTEBOOKS, PAGES, CONTENTS, BLOBS, META, ELEMENTS, TOMBS, SETTINGS];

const DB_NAME = "bansho";
/** 1: the library. 2: what sync needs, element rows, deletions and settings. */
const DB_VERSION = 2;
const CLOCK_KEY = "clock";
/** True once the library has ever synced: from then on deletions are kept. */
const SHARED_KEY = "shared";
/** Tabs of the same library tell each other when it changes. */
const CHANNEL = "bansho.library";
const DIRTY = "dirty";

/** As on Android: names are trimmed, rid of control characters and kept to 120 characters. */
export const MAX_TITLE_LENGTH = 120;
/** Hard limits on a page's sides, in points (Android's `PageSize.MIN_SIDE` and `MAX_SIDE`). */
const MIN_SIDE = 36;
const MAX_SIDE = 14_400;
/** The smallest stamp there is: anything stamped by a clock beats it (Android's `SyncedSettings.SEED_STAMP`). */
const SEED_STAMP = "1";

/** Android's bookkeeping on every row that syncs. */
interface Marks {
  /** The device that made this version; absent for a change made here and not yet sent. */
  by?: string;
  /** Present while the row has changes not sent. */
  dirty?: 1;
}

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

/** One element's sync row: its own stamp, and whether it was deleted. What it is lives in the page file. */
interface ElementRow extends Marks {
  readonly id: string;
  readonly page: string;
  readonly stamp: string;
  readonly deleted?: true;
}

type TombKind = "folder" | "notebook" | "page";
type LiveRecord = FolderRecord | NotebookRecord | PageRecord;

/** A deleted folder, notebook or page, with what it last was. */
interface TombRow extends Marks {
  readonly id: string;
  readonly kind: TombKind;
  readonly record: LiveRecord;
  readonly stamp: string;
}

interface SettingRow extends Marks {
  readonly key: string;
  readonly value: string | null;
  readonly stamp: string;
}

/** What the tabs of one library tell each other. */
interface ChannelMessage {
  readonly stamp?: string;
  readonly incoming?: { notebooks: string[]; pages: string[]; pageLists: string[]; settings: string[] };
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
export async function createLibraryStore(options: LibraryStoreOptions = {}): Promise<LibraryStore & LibrarySync> {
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
    open.onupgradeneeded = (event) => {
      const db = open.result;
      const t = open.transaction!;
      if (!db.objectStoreNames.contains(FOLDERS)) db.createObjectStore(FOLDERS, { keyPath: "id" });
      if (!db.objectStoreNames.contains(NOTEBOOKS)) db.createObjectStore(NOTEBOOKS, { keyPath: "id" });
      if (!db.objectStoreNames.contains(PAGES)) {
        db.createObjectStore(PAGES, { keyPath: "id" }).createIndex("notebook", "notebook", { unique: false });
      }
      if (!db.objectStoreNames.contains(CONTENTS)) db.createObjectStore(CONTENTS, { keyPath: "id" });
      if (!db.objectStoreNames.contains(BLOBS)) db.createObjectStore(BLOBS, { keyPath: "hash" });
      if (!db.objectStoreNames.contains(META)) db.createObjectStore(META);
      if (event.oldVersion < 2) upgradeForSync(db, t);
    };
    open.onsuccess = () => resolve(open.result);
    open.onerror = () => reject(open.error ?? new Error("The library could not be opened."));
    open.onblocked = () => reject(new Error("The library is open in an older copy of Bansho in another tab."));
  });
}

/**
 * Version 2: what sync needs. Every row there is is marked unsent, and every
 * element on a page gets a row of its own, stamped with its page's last change.
 */
function upgradeForSync(db: IDBDatabase, t: IDBTransaction): void {
  for (const name of [FOLDERS, NOTEBOOKS, PAGES]) {
    const store = t.objectStore(name);
    if (!store.indexNames.contains(DIRTY)) store.createIndex(DIRTY, DIRTY, { unique: false });
    store.openCursor().onsuccess = function () {
      const at = this.result;
      if (!at) return;
      at.update({ ...(at.value as object), dirty: 1 });
      at.continue();
    };
  }
  const elements = db.createObjectStore(ELEMENTS, { keyPath: "id" });
  elements.createIndex("page", "page", { unique: false });
  elements.createIndex(DIRTY, DIRTY, { unique: false });
  db.createObjectStore(TOMBS, { keyPath: "id" }).createIndex(DIRTY, DIRTY, { unique: false });
  db.createObjectStore(SETTINGS, { keyPath: "key" }).createIndex(DIRTY, DIRTY, { unique: false });
  t.objectStore(CONTENTS).openCursor().onsuccess = function () {
    const at = this.result;
    if (!at) return;
    const content = at.value as ContentRow;
    for (const id of elementIds(content.text)) elements.put({ id, page: content.id, stamp: content.stamp, dirty: 1 } satisfies ElementRow);
    at.continue();
  };
}

/** The ids of the elements a page file holds, or none when it cannot be read. */
function elementIds(text: string): string[] {
  try {
    return decodePage(text).elements.map((element) => element.id);
  } catch {
    return [];
  }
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

/** A row as this device changed it: marked unsent, and no longer said to be made by another device. */
function local<T extends object>(record: T): T & { dirty: 1 } {
  const { by: _by, dirty: _dirty, ...rest } = record as T & Marks;
  return { ...(rest as T), dirty: 1 };
}

/** A row without its sync bookkeeping, as the screens are given it. */
function bare<T extends object>(record: T): T {
  const { by: _by, dirty: _dirty, ...rest } = record as T & Marks;
  return rest as T;
}

class IdbLibraryStore implements LibraryStore, LibrarySync {
  private readonly listeners = new Set<() => void>();
  private readonly arrivals = new Set<(incoming: Incoming) => void>();

  constructor(
    private readonly db: IDBDatabase,
    private readonly clock: HlcClock,
    private readonly now: () => number,
    private readonly channel: BroadcastChannel | null,
  ) {
    this.channel?.addEventListener("message", (event: MessageEvent) => {
      const data = event.data as ChannelMessage | null;
      if (data && typeof data.stamp === "string") this.clock.observe(parseStamp(data.stamp));
      this.tell();
      if (data?.incoming) {
        const sets: Incoming = {
          notebooks: new Set(data.incoming.notebooks),
          pages: new Set(data.incoming.pages),
          pageLists: new Set(data.incoming.pageLists),
          settings: new Set(data.incoming.settings),
        };
        for (const listener of [...this.arrivals]) listener(sets);
      }
    });
    // Another tab opening a newer library asks this one to step aside.
    this.db.onversionchange = () => this.db.close();
  }

  // ---- Reading -------------------------------------------------------------------------

  async snapshot(): Promise<LibrarySnapshot> {
    return this.read([FOLDERS, NOTEBOOKS, PAGES], async (t) => {
      const folders = ((await request(t.objectStore(FOLDERS).getAll())) as FolderRecord[]).map(bare);
      const notebooks = ((await request(t.objectStore(NOTEBOOKS).getAll())) as NotebookRecord[]).map(bare);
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

  onIncoming(listener: (incoming: Incoming) => void): () => void {
    this.arrivals.add(listener);
    return () => this.arrivals.delete(listener);
  }

  async notebook(id: string): Promise<NotebookRecord | null> {
    return this.read([NOTEBOOKS], async (t) => {
      const row = (await request(t.objectStore(NOTEBOOKS).get(id))) as NotebookRecord | undefined;
      return row ? bare(row) : null;
    });
  }

  async pages(notebook: string): Promise<PageRecord[]> {
    return this.read([PAGES], async (t) => (await pagesOf(t, notebook)).map(bare));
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
      t.objectStore(NOTEBOOKS).put(local(record));
      t.objectStore(PAGES).put(local(first));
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
      t.objectStore(NOTEBOOKS).put(local(next));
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
      if (row) t.objectStore(NOTEBOOKS).put(local({ ...row, trashed: this.now(), stamp: this.stamp() }));
    });
  }

  async restoreNotebook(id: string): Promise<void> {
    await this.write(async (t) => {
      const row = await getNotebook(t, id);
      if (!row) return;
      // If the folder it lived in has since been deleted, it returns to the top of the library.
      const folder = row.folder !== null && (await exists(t, FOLDERS, row.folder)) ? row.folder : null;
      t.objectStore(NOTEBOOKS).put(local({ ...row, trashed: null, folder, stamp: this.stamp() }));
    });
  }

  async deleteNotebook(id: string): Promise<void> {
    await this.write(async (t) => {
      const shared = await isShared(t);
      const book = await getNotebook(t, id);
      const live = await pagesOf(t, id);
      // Pages deleted earlier keep their ink while the library syncs: it goes now, with the notebook.
      const gone = shared ? ((await request(t.objectStore(TOMBS).getAll())) as TombRow[]).filter((tomb) => tomb.kind === "page" && (tomb.record as PageRecord).notebook === id) : [];
      for (const page of [...live, ...gone.map((tomb) => tomb.record as PageRecord)]) {
        t.objectStore(CONTENTS).delete(page.id);
        for (const row of (await request(t.objectStore(ELEMENTS).index("page").getAll(page.id))) as ElementRow[]) {
          if (shared) {
            if (!row.deleted) t.objectStore(ELEMENTS).put({ id: row.id, page: row.page, stamp: this.stamp(), deleted: true, dirty: 1 } satisfies ElementRow);
          } else {
            t.objectStore(ELEMENTS).delete(row.id);
          }
        }
      }
      for (const page of live) {
        t.objectStore(PAGES).delete(page.id);
        if (shared) this.bury(t, "page", bare(page));
      }
      if (book) {
        t.objectStore(NOTEBOOKS).delete(id);
        if (shared) this.bury(t, "notebook", bare(book));
      }
      await purgeBlobs(t);
    });
  }

  async duplicateNotebook(id: string): Promise<NotebookRecord> {
    const now = this.now();
    return this.write(async (t) => {
      const source = await getNotebook(t, id);
      if (!source) throw new Error("That notebook is not in the library.");
      const copy: NotebookRecord = {
        ...bare(source),
        id: nextId(now),
        title: cleanTitle(`${source.title} copy`),
        favorite: false,
        created: now,
        changed: now,
        opened: now,
        trashed: null,
        stamp: this.stamp(),
      };
      t.objectStore(NOTEBOOKS).put(local(copy));
      for (const page of await pagesOf(t, id)) {
        const pageId = nextId(now);
        t.objectStore(PAGES).put(local({ ...page, id: pageId, notebook: copy.id, stamp: this.stamp() }));
        const content = (await request(t.objectStore(CONTENTS).get(page.id))) as ContentRow | undefined;
        if (content) this.putFreshContent(t, pageId, freshIds(content.text, now));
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
      t.objectStore(FOLDERS).put(local(record));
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
      t.objectStore(FOLDERS).put(local(next));
    });
  }

  async deleteFolder(id: string): Promise<void> {
    await this.write(async (t) => {
      const folder = (await request(t.objectStore(FOLDERS).get(id))) as FolderRecord | undefined;
      if (!folder) return;
      // Nothing inside is deleted: its notebooks and folders move up to its parent.
      for (const notebook of (await request(t.objectStore(NOTEBOOKS).getAll())) as NotebookRecord[]) {
        if (notebook.folder === id) t.objectStore(NOTEBOOKS).put(local({ ...notebook, folder: folder.parent, stamp: this.stamp() }));
      }
      for (const child of (await request(t.objectStore(FOLDERS).getAll())) as FolderRecord[]) {
        if (child.parent === id) t.objectStore(FOLDERS).put(local({ ...child, parent: folder.parent, stamp: this.stamp() }));
      }
      t.objectStore(FOLDERS).delete(id);
      if (await isShared(t)) this.bury(t, "folder", bare(folder));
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
      t.objectStore(PAGES).put(local(record));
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
        await this.resizeContent(t, id, size);
      }
      next.stamp = this.stamp();
      t.objectStore(PAGES).put(local(next));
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
      t.objectStore(PAGES).put(local({ ...page, order: orderBetween(lower, upper), stamp: this.stamp() }));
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
        ...bare(page),
        id: nextId(now),
        order: orderBetween(page.order, next?.order ?? null),
        stamp: this.stamp(),
      };
      t.objectStore(PAGES).put(local(copy));
      const content = (await request(t.objectStore(CONTENTS).get(id))) as ContentRow | undefined;
      if (content) this.putFreshContent(t, copy.id, freshIds(content.text, now));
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
      if (await isShared(t)) {
        // As on Android, its ink stays with the deleted page, for undo and for any device that still shows it.
        this.bury(t, "page", bare(page));
      } else {
        t.objectStore(CONTENTS).delete(id);
        for (const key of (await request(t.objectStore(ELEMENTS).index("page").getAllKeys(id))) as string[]) t.objectStore(ELEMENTS).delete(key);
      }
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
      const record: PageRecord = { ...bare(page), ...size, paper: paper.template, tone: paper.tone, stamp: this.stamp() };
      t.objectStore(PAGES).put(local(record));
      t.objectStore(TOMBS).delete(page.id);
      // A page brought back keeps whatever arrived on it while it was gone: nothing is taken off.
      if (content) await this.saveContent(t, page.id, { ...content, ...size }, null, true);
      this.markChanged(t, book);
    });
  }

  async savePage(id: string, page: PageFile, base?: PageFile): Promise<void> {
    await this.write(async (t) => {
      const record = (await request(t.objectStore(PAGES).get(id))) as PageRecord | undefined;
      // A page deleted on another device while it was open still keeps what was written on it.
      const tomb = record ? undefined : ((await request(t.objectStore(TOMBS).get(id))) as TombRow | undefined);
      if (!record && tomb?.kind !== "page") throw new Error("That page is not in the library.");
      await this.saveContent(t, id, page, base ?? null);
      if (record && (record.width !== page.width || record.height !== page.height)) {
        const size = saneSize(page.width, page.height);
        t.objectStore(PAGES).put(local({ ...record, width: size.width, height: size.height, stamp: this.stamp() }));
      }
      const notebook = record?.notebook ?? (tomb?.record as PageRecord | undefined)?.notebook;
      const book = notebook ? await getNotebook(t, notebook) : undefined;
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

  // ---- Sync ----------------------------------------------------------------------------

  async unsentCount(): Promise<number> {
    return this.read([FOLDERS, NOTEBOOKS, PAGES, ELEMENTS, TOMBS, SETTINGS], async (t) => {
      let count = 0;
      for (const name of [FOLDERS, NOTEBOOKS, PAGES, ELEMENTS, TOMBS, SETTINGS]) count += await request(t.objectStore(name).index(DIRTY).count());
      return count;
    });
  }

  async *unsent(): AsyncIterable<OutRecord> {
    yield* this.rows(true);
  }

  async *everything(): AsyncIterable<OutRecord> {
    yield* this.rows(false);
  }

  async markSent(rows: readonly SentRow[], device: string): Promise<void> {
    if (rows.length === 0) return;
    await this.write(
      async (t) => {
        for (const sent of rows) {
          const stamp = sent.stamp.toString();
          const stores =
            sent.kind === "setting" ? [SETTINGS] : sent.kind === "element" ? [ELEMENTS] : sent.kind === "folder" ? [FOLDERS, TOMBS] : sent.kind === "notebook" ? [NOTEBOOKS, TOMBS] : [PAGES, TOMBS];
          for (const name of stores) {
            const row = (await request(t.objectStore(name).get(sent.id))) as (Marks & { stamp: string }) | undefined;
            // A row changed again since it was read keeps its mark and goes with the next set.
            if (!row || row.stamp !== stamp) continue;
            const { dirty: _dirty, ...rest } = row;
            t.objectStore(name).put({ ...rest, by: row.by || device });
          }
        }
      },
      { quiet: true },
    );
  }

  async apply(changes: Changes, self: string, fallback: string): Promise<Incoming> {
    const notebooks = new Set<string>();
    const pages = new Set<string>();
    const pageLists = new Set<string>();
    const settings = new Set<string>();
    const empty =
      changes.folders.length + changes.notebooks.length + changes.pages.length + changes.elements.length + changes.settings.length === 0;
    if (empty) return { notebooks, pages, pageLists, settings };
    let latest = 0n;
    const changedAt = new Map<string, number>();
    const noteChange = (notebook: string, stamp: bigint) =>
      changedAt.set(notebook, Math.max(changedAt.get(notebook) ?? 0, HlcClock.millisOf(stamp)));
    const by = (origin: string) => (origin === "" ? fallback : origin);
    const beats = (stamp: bigint, origin: string, current: { stamp: string; by?: string }) =>
      wins(stamp, by(origin), parseStamp(current.stamp), current.by || self);

    const incoming: Incoming = { notebooks, pages, pageLists, settings };
    await this.write(
      async (t) => {
        for (const r of changes.settings) {
          const existing = (await request(t.objectStore(SETTINGS).get(r.key))) as SettingRow | undefined;
          if (existing && !beats(r.stamp, r.by, existing)) continue;
          t.objectStore(SETTINGS).put({ key: r.key, value: r.value, stamp: r.stamp.toString(), by: by(r.by) } satisfies SettingRow);
          settings.add(r.key);
          if (r.stamp > latest) latest = r.stamp;
        }
        for (const r of changes.folders) {
          const current = await this.current(t, FOLDERS, r.id);
          if (current && !beats(r.stamp, r.by, current)) continue;
          const record: FolderRecord = { id: r.id, name: r.name, parent: r.parent, colour: r.colour, created: r.created, stamp: r.stamp.toString() };
          this.settle(t, FOLDERS, "folder", record, r.deleted, by(r.by));
          if (r.stamp > latest) latest = r.stamp;
        }
        for (const r of changes.notebooks) {
          const current = await this.current(t, NOTEBOOKS, r.id);
          if (current && !beats(r.stamp, r.by, current)) continue;
          const held = current && "record" in current ? (current.record as NotebookRecord) : (current as NotebookRecord | undefined);
          const record: NotebookRecord = {
            id: r.id,
            title: r.title,
            folder: r.folder,
            cover: r.cover,
            paper: r.paper,
            tone: r.tone,
            width: r.width,
            height: r.height,
            favorite: r.favorite,
            created: r.created,
            // What only this device knows, when it was last opened, is kept.
            changed: Math.max(held?.changed ?? 0, r.changed),
            opened: held?.opened ?? 0,
            trashed: r.trashed,
            stamp: r.stamp.toString(),
          };
          this.settle(t, NOTEBOOKS, "notebook", record, r.deleted, by(r.by));
          notebooks.add(r.id);
          if (r.stamp > latest) latest = r.stamp;
        }
        for (const r of changes.pages) {
          const current = await this.current(t, PAGES, r.id);
          if (current && !beats(r.stamp, r.by, current)) continue;
          const record: PageRecord = {
            id: r.id,
            notebook: r.notebook,
            order: r.order,
            width: r.width,
            height: r.height,
            paper: r.paper,
            tone: r.tone,
            pdf: r.pdf ? { file: r.pdf.file, page: r.pdf.page } : null,
            stamp: r.stamp.toString(),
          };
          this.settle(t, PAGES, "page", record, r.deleted, by(r.by));
          if (!r.deleted) await this.resizeContent(t, r.id, { width: r.width, height: r.height }, false);
          notebooks.add(r.notebook);
          pageLists.add(r.notebook);
          noteChange(r.notebook, r.stamp);
          if (r.stamp > latest) latest = r.stamp;
        }
        if (changes.elements.length > 0) {
          const newest = await this.applyElements(t, changes.elements, by, beats);
          for (const [page, stamp] of newest) {
            pages.add(page);
            if (stamp > latest) latest = stamp;
            const notebook = await notebookOfPage(t, page);
            if (notebook) {
              notebooks.add(notebook);
              noteChange(notebook, stamp);
            }
          }
        }
        // A notebook another device wrote in moves up the recent list, never down; it takes no stamp.
        for (const [id, time] of changedAt) {
          const book = await getNotebook(t, id);
          if (book && time > book.changed) t.objectStore(NOTEBOOKS).put({ ...book, changed: time });
        }
        if (latest > 0n) this.clock.observe(latest);
      },
      { incoming },
    );
    return incoming;
  }

  async liveFiles(): Promise<Set<string>> {
    return this.read([PAGES, CONTENTS], async (t) => {
      const used = new Set<string>();
      for (const page of (await request(t.objectStore(PAGES).getAll())) as PageRecord[]) {
        if (page.pdf) used.add(page.pdf.file);
      }
      for (const content of (await request(t.objectStore(CONTENTS).getAll())) as ContentRow[]) {
        try {
          for (const element of decodePage(content.text).elements) {
            if (element.type === "image") used.add(element.file);
            else if (element.type === "web" && element.image !== null) used.add(element.image);
          }
        } catch {
          // A page this app cannot read names no file it can use.
        }
      }
      return used;
    });
  }

  async blobHashes(): Promise<Set<string>> {
    return this.read([BLOBS], async (t) => new Set((await request(t.objectStore(BLOBS).getAllKeys())) as string[]));
  }

  async nextStamp(): Promise<bigint> {
    const stamp = this.clock.tick();
    await this.write(async () => undefined, { quiet: true });
    return stamp;
  }

  async resendAll(): Promise<void> {
    await this.write(
      async (t) => {
        for (const name of [FOLDERS, NOTEBOOKS, PAGES, ELEMENTS, TOMBS, SETTINGS]) {
          for (const row of (await request(t.objectStore(name).getAll())) as Marks[]) t.objectStore(name).put({ ...row, dirty: 1 });
        }
        // Every element on a page has a row: one missing is made now, stamped with its page's last change.
        const known = new Set((await request(t.objectStore(ELEMENTS).getAllKeys())) as string[]);
        for (const content of (await request(t.objectStore(CONTENTS).getAll())) as ContentRow[]) {
          for (const id of elementIds(content.text)) {
            if (!known.has(id)) t.objectStore(ELEMENTS).put({ id, page: content.id, stamp: content.stamp, dirty: 1 } satisfies ElementRow);
          }
        }
      },
      { quiet: true },
    );
  }

  async markShared(): Promise<void> {
    await this.write(async (t) => void t.objectStore(META).put(true, SHARED_KEY), { quiet: true });
  }

  async recordSettings(changes: ReadonlyMap<string, string | null>): Promise<void> {
    if (changes.size === 0) return;
    await this.write(
      async (t) => {
        for (const [key, value] of changes) {
          const existing = (await request(t.objectStore(SETTINGS).get(key))) as SettingRow | undefined;
          if (!existing && value === null) continue;
          if (existing && existing.value === value) continue;
          t.objectStore(SETTINGS).put({ key, value, stamp: this.stamp(), dirty: 1 } satisfies SettingRow);
        }
      },
      { quiet: true },
    );
  }

  async seedSettings(values: ReadonlyMap<string, string>): Promise<void> {
    if (values.size === 0) return;
    await this.write(
      async (t) => {
        for (const [key, value] of values) {
          if (!(await exists(t, SETTINGS, key))) t.objectStore(SETTINGS).put({ key, value, stamp: SEED_STAMP, dirty: 1 } satisfies SettingRow);
        }
      },
      { quiet: true },
    );
  }

  async settingValues(keys: Iterable<string>): Promise<Map<string, string | null>> {
    return this.read([SETTINGS], async (t) => {
      const out = new Map<string, string | null>();
      for (const key of keys) {
        const row = (await request(t.objectStore(SETTINGS).get(key))) as SettingRow | undefined;
        out.set(key, row?.value ?? null);
      }
      return out;
    });
  }

  // ---- Inside ----------------------------------------------------------------------------

  private stamp(): string {
    return stampText(this.clock.tick());
  }

  /** When its pages last changed moves on; like Android's `markContentChanged`, it takes no stamp. */
  private markChanged(t: IDBTransaction, book: NotebookRecord): void {
    t.objectStore(NOTEBOOKS).put({ ...book, changed: Math.max(book.changed, this.now()) });
  }

  /** Keeps a deletion: what the row last was, stamped now, to be sent. */
  private bury(t: IDBTransaction, kind: TombKind, record: LiveRecord): void {
    const stamp = this.stamp();
    t.objectStore(TOMBS).put({ id: record.id, kind, record: { ...record, stamp }, stamp, dirty: 1 } satisfies TombRow);
  }

  /** The row held for an id: the live one, or its deletion. */
  private async current(t: IDBTransaction, live: string, id: string): Promise<(LiveRecord & Marks) | TombRow | undefined> {
    const row = (await request(t.objectStore(live).get(id))) as (LiveRecord & Marks) | undefined;
    if (row) return row;
    return (await request(t.objectStore(TOMBS).get(id))) as TombRow | undefined;
  }

  /** Puts a record that came from another device in its place: live, or as a deletion. It is clean: the store has it. */
  private settle(t: IDBTransaction, live: string, kind: TombKind, record: LiveRecord, deleted: boolean, by: string): void {
    if (deleted) {
      t.objectStore(live).delete(record.id);
      t.objectStore(TOMBS).put({ id: record.id, kind, record, stamp: record.stamp, by } satisfies TombRow);
    } else {
      t.objectStore(TOMBS).delete(record.id);
      t.objectStore(live).put({ ...record, by });
    }
  }

  /**
   * Puts elements from other devices on their pages, each only where it is
   * newer than the row held. A deletion of an element this device never had
   * is kept all the same. Returns, for each page that changed, its newest stamp.
   */
  private async applyElements(
    t: IDBTransaction,
    records: readonly ElementRec[],
    by: (origin: string) => string,
    beats: (stamp: bigint, origin: string, current: { stamp: string; by?: string }) => boolean,
  ): Promise<Map<string, bigint>> {
    const byPage = new Map<string, ElementRec[]>();
    for (const r of records) {
      const list = byPage.get(r.page);
      if (list) list.push(r);
      else byPage.set(r.page, [r]);
    }
    const newest = new Map<string, bigint>();
    /** Elements that moved to another page leave the one they were on. */
    const leaving = new Map<string, Set<string>>();
    for (const [pageId, list] of byPage) {
      const content = (await request(t.objectStore(CONTENTS).get(pageId))) as ContentRow | undefined;
      let file: PageFile;
      try {
        file = content ? decodePage(content.text) : await this.blankPage(t, pageId);
      } catch {
        // A page this app cannot read is left as it is.
        continue;
      }
      const elements = new Map<string, PageElement>(file.elements.map((element) => [element.id, element]));
      let top = 0n;
      for (const r of list) {
        const current = (await request(t.objectStore(ELEMENTS).get(r.id))) as ElementRow | undefined;
        if (current && !beats(r.stamp, r.by, current)) continue;
        let element: PageElement | null = null;
        if (r.fields !== null) {
          element = readElementRecord({ ...r.fields, id: r.id });
          // A record this app cannot read is passed over, as Android skips it.
          if (!element) continue;
        }
        if (current && current.page !== pageId) {
          const set = leaving.get(current.page) ?? new Set<string>();
          set.add(r.id);
          leaving.set(current.page, set);
        }
        if (element) elements.set(r.id, element);
        else elements.delete(r.id);
        const row: ElementRow = r.fields === null ? { id: r.id, page: pageId, stamp: r.stamp.toString(), by: by(r.by), deleted: true } : { id: r.id, page: pageId, stamp: r.stamp.toString(), by: by(r.by) };
        t.objectStore(ELEMENTS).put(row);
        if (r.stamp > top) top = r.stamp;
      }
      if (top === 0n) continue;
      newest.set(pageId, top);
      const stamp = content && parseStamp(content.stamp) > top ? content.stamp : top.toString();
      const next: PageFile = { ...file, elements: byDepth([...elements.values()]) };
      t.objectStore(CONTENTS).put({ id: pageId, text: encodePage(next), stamp } satisfies ContentRow);
    }
    for (const [pageId, ids] of leaving) {
      if (byPage.has(pageId)) continue;
      const content = (await request(t.objectStore(CONTENTS).get(pageId))) as ContentRow | undefined;
      if (!content) continue;
      try {
        const file = decodePage(content.text);
        t.objectStore(CONTENTS).put({ ...content, text: encodePage({ ...file, elements: file.elements.filter((e) => !ids.has(e.id)) }) });
        newest.set(pageId, newest.get(pageId) ?? parseStamp(content.stamp));
      } catch {
        // Left as it is.
      }
    }
    return newest;
  }

  /** An empty page the size its record says, or A4 when the record has not arrived yet. */
  private async blankPage(t: IDBTransaction, pageId: string): Promise<PageFile> {
    const page = ((await request(t.objectStore(PAGES).get(pageId))) as PageRecord | undefined) ??
      (((await request(t.objectStore(TOMBS).get(pageId))) as TombRow | undefined)?.record as PageRecord | undefined);
    return { width: page?.width ?? A4.width, height: page?.height ?? A4.height, elements: [], unread: [] };
  }

  /** The page file says how big the page is too; it must agree with its record. */
  private async resizeContent(t: IDBTransaction, id: string, size: { width: number; height: number }, stampIt = true): Promise<void> {
    const content = (await request(t.objectStore(CONTENTS).get(id))) as ContentRow | undefined;
    if (!content) return;
    try {
      const file = decodePage(content.text);
      if (file.width === size.width && file.height === size.height) return;
      const text = encodePage({ ...file, width: size.width, height: size.height });
      t.objectStore(CONTENTS).put({ id, text, stamp: stampIt ? this.stamp() : content.stamp });
    } catch {
      // A page this app cannot read is left exactly as it is.
    }
  }

  /**
   * Writes what is on a page. With `base`, only what changed since `base` is
   * laid over what is kept, so an element another device added or changed in
   * between stays as it arrived; with `onlyAdd`, elements are put in and none
   * taken off; with neither, the page replaces what is kept. Every element
   * added, changed or removed gets a fresh stamp in its own row.
   */
  private async saveContent(t: IDBTransaction, id: string, page: PageFile, base: PageFile | null, onlyAdd = false): Promise<void> {
    const content = (await request(t.objectStore(CONTENTS).get(id))) as ContentRow | undefined;
    let stored: PageFile | null = null;
    if (content) {
      try {
        stored = decodePage(content.text);
      } catch {
        stored = null;
      }
    }
    let next: PageFile;
    let changed: PageElement[];
    let removed: string[];
    if (stored && (base || onlyAdd)) {
      ({ changed, removed } = difference(base ?? stored, page));
      if (onlyAdd) removed = [];
      const kept = new Map(stored.elements.map((element) => [element.id, element]));
      for (const gone of removed) kept.delete(gone);
      for (const element of changed) kept.set(element.id, element);
      next = { ...page, elements: [...kept.values()] };
    } else {
      ({ changed, removed } = difference(stored, page));
      next = page;
    }
    const shared = await isShared(t);
    for (const element of changed) t.objectStore(ELEMENTS).put({ id: element.id, page: id, stamp: this.stamp(), dirty: 1 } satisfies ElementRow);
    for (const gone of removed) {
      const row = (await request(t.objectStore(ELEMENTS).get(gone))) as ElementRow | undefined;
      if (row?.deleted) continue;
      if (shared) t.objectStore(ELEMENTS).put({ id: gone, page: id, stamp: this.stamp(), deleted: true, dirty: 1 } satisfies ElementRow);
      else t.objectStore(ELEMENTS).delete(gone);
    }
    t.objectStore(CONTENTS).put({ id, text: encodePage(next), stamp: this.stamp() } satisfies ContentRow);
  }

  /** Writes page file text made here with every element on it new: a copy of a page. */
  private putFreshContent(t: IDBTransaction, id: string, text: string): void {
    for (const elementId of elementIds(text)) t.objectStore(ELEMENTS).put({ id: elementId, page: id, stamp: this.stamp(), dirty: 1 } satisfies ElementRow);
    t.objectStore(CONTENTS).put({ id, text, stamp: this.stamp() } satisfies ContentRow);
  }

  /** Every row, or every row not sent, as records, in the order a set of changes holds them. */
  private async *rows(onlyUnsent: boolean): AsyncGenerator<OutRecord> {
    const all = async <T>(name: string): Promise<T[]> =>
      this.read([name], async (t) => {
        const store = t.objectStore(name);
        return (await request(onlyUnsent ? store.index(DIRTY).getAll() : store.getAll())) as T[];
      });
    for (const row of await all<SettingRow>(SETTINGS)) {
      yield { kind: "setting", record: { key: row.key, value: row.value, stamp: parseStamp(row.stamp), by: row.by ?? "" } };
    }
    const tombs = await all<TombRow>(TOMBS);
    const buried = (kind: TombKind) => tombs.filter((tomb) => tomb.kind === kind);
    for (const row of await all<FolderRecord & Marks>(FOLDERS)) yield { kind: "folder", record: folderRec(row, false, row.by) };
    for (const tomb of buried("folder")) yield { kind: "folder", record: folderRec(tomb.record as FolderRecord, true, tomb.by) };
    for (const row of await all<NotebookRecord & Marks>(NOTEBOOKS)) yield { kind: "notebook", record: notebookRec(row, false, row.by) };
    for (const tomb of buried("notebook")) yield { kind: "notebook", record: notebookRec(tomb.record as NotebookRecord, true, tomb.by) };
    for (const row of await all<PageRecord & Marks>(PAGES)) yield { kind: "page", record: pageRec(row, false, row.by) };
    for (const tomb of buried("page")) yield { kind: "page", record: pageRec(tomb.record as PageRecord, true, tomb.by) };

    // Elements, a page at a time: each page file is read once.
    const elements = await all<ElementRow>(ELEMENTS);
    const byPage = new Map<string, ElementRow[]>();
    for (const row of elements) {
      const list = byPage.get(row.page);
      if (list) list.push(row);
      else byPage.set(row.page, [row]);
    }
    for (const [pageId, list] of byPage) {
      let onPage = new Map<string, PageElement>();
      if (list.some((row) => !row.deleted)) {
        const content = await this.read([CONTENTS], async (t) => (await request(t.objectStore(CONTENTS).get(pageId))) as ContentRow | undefined);
        try {
          if (content) onPage = new Map(decodePage(content.text).elements.map((element) => [element.id, element]));
        } catch {
          // Its elements cannot be read, so they are never sent.
        }
      }
      for (const row of list) {
        const stamp = parseStamp(row.stamp);
        if (row.deleted) {
          yield { kind: "element", record: { id: row.id, page: row.page, stamp, by: row.by ?? "", fields: null } };
          continue;
        }
        const element = onPage.get(row.id);
        if (!element) {
          // A row this version cannot read is never sent; it must not stay pending for ever.
          yield { kind: "unreadable", id: row.id, stamp };
          continue;
        }
        yield { kind: "element", record: { id: row.id, page: row.page, stamp, by: row.by ?? "", fields: elementRecord(element) } };
      }
    }
  }

  private async read<R>(stores: string[], work: (t: IDBTransaction) => Promise<R>): Promise<R> {
    const t = this.db.transaction(stores, "readonly");
    return work(t);
  }

  /**
   * Runs a change in one transaction, keeps the clock with it, then tells
   * everyone listening: unless `quiet`, when nothing the screens show changed.
   */
  private async write<R>(work: (t: IDBTransaction) => Promise<R>, options: { quiet?: boolean; incoming?: Incoming } = {}): Promise<R> {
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
    if (options.quiet) return result;
    this.tell();
    const incoming = options.incoming;
    const message: ChannelMessage = { stamp: stampText(this.clock.latest) };
    if (incoming) {
      for (const listener of [...this.arrivals]) listener(incoming);
      this.channel?.postMessage({
        ...message,
        incoming: { notebooks: [...incoming.notebooks], pages: [...incoming.pages], pageLists: [...incoming.pageLists], settings: [...incoming.settings] },
      } satisfies ChannelMessage);
    } else {
      this.channel?.postMessage(message);
    }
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

async function isShared(t: IDBTransaction): Promise<boolean> {
  return (await request(t.objectStore(META).get(SHARED_KEY))) === true;
}

/** The notebook a page belongs to, live or deleted. */
async function notebookOfPage(t: IDBTransaction, pageId: string): Promise<string | null> {
  const page = (await request(t.objectStore(PAGES).get(pageId))) as PageRecord | undefined;
  if (page) return page.notebook;
  const tomb = (await request(t.objectStore(TOMBS).get(pageId))) as TombRow | undefined;
  return tomb?.kind === "page" ? (tomb.record as PageRecord).notebook : null;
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
 * What changed from `before` to `after`, element by element: the ones added
 * or changed, and the ids of the ones removed. An element held unchanged is
 * the same object, so most are told apart without being written out.
 */
function difference(before: PageFile | null, after: PageFile): { changed: PageElement[]; removed: string[] } {
  const old = new Map((before?.elements ?? []).map((element) => [element.id, element]));
  const changed: PageElement[] = [];
  const present = new Set<string>();
  for (const element of after.elements) {
    present.add(element.id);
    const was = old.get(element.id);
    if (was === element) continue;
    if (was && JSON.stringify(elementRecord(was)) === JSON.stringify(elementRecord(element))) continue;
    changed.push(element);
  }
  const removed = [...old.keys()].filter((id) => !present.has(id));
  return { changed, removed };
}

/** Elements in stacking order, those of equal depth kept in the order they came. */
function byDepth(elements: PageElement[]): PageElement[] {
  return elements.map((element, index) => ({ element, index })).sort((a, b) => a.element.z - b.element.z || a.index - b.index).map((it) => it.element);
}

function folderRec(row: FolderRecord, deleted: boolean, by: string | undefined): FolderRec {
  return { id: row.id, name: row.name, parent: row.parent, colour: row.colour, created: row.created, stamp: parseStamp(row.stamp), deleted, by: by ?? "" };
}

function notebookRec(row: NotebookRecord, deleted: boolean, by: string | undefined): NotebookRec {
  return {
    id: row.id,
    title: row.title,
    folder: row.folder,
    cover: row.cover,
    paper: row.paper,
    tone: row.tone,
    width: row.width,
    height: row.height,
    favorite: row.favorite,
    created: row.created,
    changed: row.changed,
    trashed: row.trashed,
    stamp: parseStamp(row.stamp),
    deleted,
    by: by ?? "",
  };
}

function pageRec(row: PageRecord, deleted: boolean, by: string | undefined): PageRec {
  return {
    id: row.id,
    notebook: row.notebook,
    order: row.order,
    width: row.width,
    height: row.height,
    paper: row.paper,
    tone: row.tone,
    pdf: row.pdf,
    stamp: parseStamp(row.stamp),
    deleted,
    by: by ?? "",
  };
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

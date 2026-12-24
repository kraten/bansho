/*
 * The one notebook of the homepage, kept in memory: what the app's editor
 * asks of the library (`NotebookStore`), and nothing on this device. It is
 * gone with the page, as the homepage says.
 */

import { A4, type Incoming, type NotebookRecord, type NotebookStore, type PageRecord } from "../store/types";
import { FIRST_KEY } from "../model/orderKey";
import type { PageElement, PageFile } from "../model/pageFile";
import { PLANT_PAGE } from "./pages";

export const NOTEBOOK_ID = "homepage";
/** The page it opens on, the only one it has until the visitor adds another. */
export const PAGE_ID = "plant";

/** Brings what is kept in line with what the editor saves: only what it changed since `base`, so nothing written in between is lost. */
export function merged(kept: PageFile, page: PageFile, base: PageFile = kept): PageFile {
  const before = new Map(base.elements.map((element) => [element.id, element]));
  const after = new Map(page.elements.map((element) => [element.id, element]));
  const elements: PageElement[] = [];
  const seen = new Set<string>();
  for (const element of kept.elements) {
    seen.add(element.id);
    const saved = after.get(element.id);
    // Taken away in the editor, unless it never had it.
    if (!saved && before.has(element.id)) continue;
    elements.push(saved && saved !== before.get(element.id) ? saved : element);
  }
  for (const element of page.elements) if (!seen.has(element.id)) elements.push(element);
  return { ...kept, width: page.width, height: page.height, elements };
}

export class HomeNotebook implements NotebookStore {
  private record: NotebookRecord;
  private readonly records = new Map<string, PageRecord>();
  private readonly files = new Map<string, PageFile>();
  private readonly blobs = new Map<string, Blob>();
  private readonly listeners = new Set<(incoming: Incoming) => void>();

  constructor() {
    const now = Date.now();
    this.record = {
      id: NOTEBOOK_ID,
      title: "My notebook",
      folder: null,
      cover: 0,
      paper: PLANT_PAGE.paper.template,
      tone: PLANT_PAGE.paper.tone,
      ...A4,
      favorite: false,
      created: now,
      changed: now,
      opened: now,
      trashed: null,
      stamp: "0",
    };
    const { paper, drawn } = PLANT_PAGE;
    this.records.set(PAGE_ID, { id: PAGE_ID, notebook: NOTEBOOK_ID, order: FIRST_KEY, ...A4, paper: paper.template, tone: paper.tone, pdf: null, stamp: "0" });
    this.files.set(PAGE_ID, { ...A4, elements: drawn(), unread: [] });
  }

  /** What is written on a page from outside the editor, told to it as ink from another device is. */
  readonly arrivals = (listener: (incoming: Incoming) => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  /** Lays `elements` on a page, over any of the same name. */
  write(pageId: string, elements: readonly PageElement[]): void {
    const file = this.files.get(pageId);
    if (!file) return;
    const names = new Set(elements.map((element) => element.id));
    this.files.set(pageId, { ...file, elements: [...file.elements.filter((element) => !names.has(element.id)), ...elements] });
    const incoming: Incoming = { notebooks: new Set([NOTEBOOK_ID]), pages: new Set([pageId]), pageLists: new Set(), settings: new Set() };
    for (const listener of this.listeners) listener(incoming);
  }

  /** A picture's file: the painting, or one the visitor has put in. */
  async blob(hash: string): Promise<Blob | null> {
    const own = this.blobs.get(hash);
    if (own) return own;
    const { painting } = PLANT_PAGE;
    if (hash !== painting.file) return null;
    // Read as a picture, not fetched: the page's rules let it load its own pictures and ask nothing of the network.
    const picture = new Image();
    picture.src = painting.url;
    await picture.decode();
    const canvas = document.createElement("canvas");
    canvas.width = picture.naturalWidth;
    canvas.height = picture.naturalHeight;
    canvas.getContext("2d")?.drawImage(picture, 0, 0);
    return new Promise((resolve) => canvas.toBlob(resolve));
  }

  async notebook(): Promise<NotebookRecord> {
    return this.record;
  }

  async touchNotebook(): Promise<void> {}

  async updateNotebook(_id: string, change: Partial<NotebookRecord>): Promise<void> {
    this.record = { ...this.record, ...change };
  }

  async pages(): Promise<PageRecord[]> {
    return [...this.records.values()].sort((a, b) => (a.order < b.order ? -1 : a.order > b.order ? 1 : 0));
  }

  async addPage(): Promise<PageRecord> {
    // The editor asks for one only when it finds a notebook with no pages, which this never is.
    throw new Error("The homepage's notebook always has its pages.");
  }

  async putPage(page: Omit<PageRecord, "stamp">, content?: PageFile): Promise<void> {
    this.records.set(page.id, { ...page, stamp: "0" });
    if (content || !this.files.has(page.id)) this.files.set(page.id, content ?? { width: page.width, height: page.height, elements: [], unread: [] });
  }

  async updatePage(id: string, change: Partial<PageRecord>): Promise<void> {
    const page = this.records.get(id);
    if (page) this.records.set(id, { ...page, ...change });
  }

  async deletePage(id: string): Promise<void> {
    this.records.delete(id);
  }

  async loadPage(id: string): Promise<PageFile> {
    return this.files.get(id) ?? { ...A4, elements: [], unread: [] };
  }

  async savePage(id: string, page: PageFile, base?: PageFile): Promise<void> {
    const kept = this.files.get(id);
    this.files.set(id, kept ? merged(kept, page, base) : page);
  }

  async putBlob(bytes: Uint8Array, type: string): Promise<string> {
    const copy = bytes.slice().buffer as ArrayBuffer;
    const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", copy));
    const hash = Array.from(digest, (byte) => byte.toString(16).padStart(2, "0")).join("");
    this.blobs.set(hash, new Blob([copy], { type }));
    return hash;
  }
}

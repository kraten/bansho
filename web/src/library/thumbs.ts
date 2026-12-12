/*
 * The picture on a notebook's card: its first page drawn small, as
 * Android's `CoverStore` makes it, the page's width across the card and its
 * top showing, on its own paper. A page is read once per change and kept a
 * while, so scrolling and resizing only draw it again.
 */

import { drawElement } from "../ink/draw";
import { drawPaper } from "../ink/paper";
import type { PageFile } from "../model/pageFile";
import type { LibraryStore, NotebookRecord, PageRecord } from "../store/types";
import { fitCanvas } from "./tiles";

interface FirstPage {
  readonly record: PageRecord;
  readonly file: PageFile;
}

/** How many first pages are kept read. */
const KEPT = 120;

export class Thumbnails {
  private readonly pages = new Map<string, Promise<FirstPage | null>>();

  constructor(private readonly store: LibraryStore) {}

  /** Draws a notebook's first page into `canvas`, at the size the canvas is shown. */
  async paint(canvas: HTMLCanvasElement, notebook: NotebookRecord): Promise<void> {
    const first = await this.firstPage(notebook);
    const size = fitCanvas(canvas);
    const ctx = canvas.getContext("2d");
    if (!size || !ctx) return;
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    if (!first) return;
    const { record, file } = first;
    const pageWidth = file.width || record.width;
    const pageHeight = file.height || record.height;
    const wide = canvas.width;
    const high = canvas.height;
    // Cropped as Android's cover is: filling the picture, kept to the top, centred across.
    const scale = Math.max(wide / pageWidth, high / pageHeight);
    ctx.setTransform(scale, 0, 0, scale, (wide - pageWidth * scale) / 2, 0);
    drawPaper(ctx, { width: pageWidth, height: pageHeight, paper: record.paper, tone: record.tone });
    const elements = [...file.elements].sort((a, b) => a.z - b.z);
    for (const element of elements) {
      ctx.save();
      try {
        drawElement(ctx, element, { pageWidth, dark: record.tone === "night" });
      } catch {
        // One thing this version cannot draw leaves the rest of the picture whole.
      }
      ctx.restore();
    }
  }

  /** Forgets what was read, for a notebook that changed or went. */
  forget(notebookId: string): void {
    for (const key of [...this.pages.keys()]) if (key.startsWith(`${notebookId}@`)) this.pages.delete(key);
  }

  private firstPage(notebook: NotebookRecord): Promise<FirstPage | null> {
    const key = `${notebook.id}@${notebook.changed}`;
    let found = this.pages.get(key);
    if (!found) {
      this.forget(notebook.id);
      found = this.read(notebook.id);
      this.pages.set(key, found);
      while (this.pages.size > KEPT) this.pages.delete(this.pages.keys().next().value!);
    } else {
      // Kept as the most recently used.
      this.pages.delete(key);
      this.pages.set(key, found);
    }
    return found;
  }

  private async read(notebookId: string): Promise<FirstPage | null> {
    try {
      const [record] = await this.store.pages(notebookId);
      if (!record) return null;
      return { record, file: await this.store.loadPage(record.id) };
    } catch {
      return null;
    }
  }
}

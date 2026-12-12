/*
 * Sharing a notebook as a PDF, made here in the browser with nothing sent
 * anywhere: each page drawn as it shows, paper and all, at 150 dots to the
 * inch, and laid on a PDF page of the page's own size. The file is plain
 * PDF 1.4 with one JPEG picture to a page.
 */

import { drawElement } from "../ink/draw";
import { drawPaper, isDarkTone } from "../ink/paper";
import { onPictureArrived, pictureImage, pictureState } from "../ink/pictures";
import { ensureFont } from "../ink/text";
import { stickerImage } from "../stickers/shelf";
import type { PageEntry } from "./notebook";

/** Dots to the point: 150 dots to the inch. */
const DOTS_PER_POINT = 150 / 72;
/** The longest a page's picture is, in dots, however large the page. */
const MAX_DOTS = 4096;
/** How long the pictures on the pages are waited for before a page is drawn without the ones still on their way. */
const PICTURE_WAIT_MS = 4000;

class Bytes {
  private readonly parts: Uint8Array[] = [];
  length = 0;

  text(value: string): void {
    this.add(new TextEncoder().encode(value));
  }

  add(bytes: Uint8Array): void {
    this.parts.push(bytes);
    this.length += bytes.length;
  }

  join(): Uint8Array {
    const out = new Uint8Array(this.length);
    let at = 0;
    for (const part of this.parts) {
      out.set(part, at);
      at += part.length;
    }
    return out;
  }
}

/** Waits until every picture on the pages has arrived or cannot be had, or a few seconds have passed. */
async function picturesReady(pages: readonly PageEntry[]): Promise<void> {
  const hashes = new Set<string>();
  for (const page of pages) {
    for (const element of page.editor.page.elements) {
      if (element.type === "image") hashes.add(element.file);
      if (element.type === "sticker") stickerImage(element.sticker);
      if (element.type === "text") ensureFont(element.font);
    }
  }
  for (const hash of hashes) pictureImage(hash);
  const waiting = (): boolean => [...hashes].some((hash) => pictureState(hash) === "loading");
  if (!waiting()) return;
  await new Promise<void>((resolve) => {
    const stop = onPictureArrived(() => {
      if (!waiting()) finish();
    });
    const timer = setTimeout(finish, PICTURE_WAIT_MS);
    function finish(): void {
      clearTimeout(timer);
      stop();
      resolve();
    }
  });
}

/** One page drawn as a JPEG, at its size in dots. */
async function pagePicture(page: PageEntry): Promise<{ jpeg: Uint8Array; width: number; height: number }> {
  const { width, height } = page.record;
  const scale = Math.min(DOTS_PER_POINT, MAX_DOTS / Math.max(width, height));
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(width * scale));
  canvas.height = Math.max(1, Math.round(height * scale));
  const ctx = canvas.getContext("2d")!;
  ctx.setTransform(canvas.width / width, 0, 0, canvas.height / height, 0, 0);
  drawPaper(ctx, { width, height, paper: page.record.paper, tone: page.record.tone });
  const room = { pageWidth: width, dark: isDarkTone(page.record.tone) };
  for (const element of [...page.editor.page.elements].sort((a, b) => a.z - b.z)) {
    ctx.save();
    try {
      drawElement(ctx, element, room);
    } catch {
      // One thing this version cannot draw leaves the rest of the page whole.
    }
    ctx.restore();
  }
  const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, "image/jpeg", 0.9));
  if (!blob) throw new Error("The page could not be drawn.");
  return { jpeg: new Uint8Array(await blob.arrayBuffer()), width: canvas.width, height: canvas.height };
}

/** The pages as a PDF. `progress` hears how many pages are done. */
export async function exportPdf(pages: readonly PageEntry[], progress: (done: number) => void): Promise<Uint8Array> {
  await picturesReady(pages);
  const out = new Bytes();
  const offsets: number[] = [];
  const object = (id: number, body: () => void): void => {
    offsets[id] = out.length;
    out.text(`${id} 0 obj\n`);
    body();
    out.text("\nendobj\n");
  };
  out.text("%PDF-1.4\n%âãÏÓ\n");
  const count = pages.length;
  // Objects: 1 the catalog, 2 the page tree, then three for each page: the page, what it draws, its picture.
  const pageId = (index: number): number => 3 + index * 3;
  object(1, () => out.text("<< /Type /Catalog /Pages 2 0 R >>"));
  object(2, () => out.text(`<< /Type /Pages /Kids [${pages.map((_, i) => `${pageId(i)} 0 R`).join(" ")}] /Count ${count} >>`));
  for (let index = 0; index < count; index++) {
    const page = pages[index]!;
    const picture = await pagePicture(page);
    const { width, height } = page.record;
    const id = pageId(index);
    object(id, () =>
      out.text(
        `<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${num(width)} ${num(height)}] /Resources << /XObject << /Im0 ${id + 2} 0 R >> >> /Contents ${id + 1} 0 R >>`,
      ),
    );
    const draw = `q ${num(width)} 0 0 ${num(height)} 0 0 cm /Im0 Do Q`;
    object(id + 1, () => out.text(`<< /Length ${draw.length} >>\nstream\n${draw}\nendstream`));
    object(id + 2, () => {
      out.text(
        `<< /Type /XObject /Subtype /Image /Width ${picture.width} /Height ${picture.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${picture.jpeg.length} >>\nstream\n`,
      );
      out.add(picture.jpeg);
      out.text("\nendstream");
    });
    progress(index + 1);
    // Let the progress show between pages.
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
  const xref = out.length;
  const total = 3 + count * 3;
  out.text(`xref\n0 ${total}\n0000000000 65535 f \n`);
  for (let id = 1; id < total; id++) out.text(`${String(offsets[id] ?? 0).padStart(10, "0")} 00000 n \n`);
  out.text(`trailer\n<< /Size ${total} /Root 1 0 R >>\nstartxref\n${xref}\n%%EOF\n`);
  return out.join();
}

function num(value: number): string {
  return String(Math.round(value * 100) / 100);
}

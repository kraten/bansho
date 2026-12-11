import { BRUSH_KINDS, brushSpec, type BrushKind, type BrushSpec } from "./brush";
import { decodeStroke, encodeStroke } from "./strokeCodec";
import type { StrokePoints } from "./strokePoints";

/**
 * A 2D affine transform from an element's own space to the page, as the six
 * numbers the linked-folder format writes, `[a, b, c, d, e, f]`:
 * `x' = a x + c y + e`, `y' = b x + d y + f`.
 */
export type Affine = readonly [number, number, number, number, number, number];

export const IDENTITY: Affine = [1, 0, 0, 1, 0, 0];

export function isIdentity(affine: Affine): boolean {
  return affine.every((value, i) => value === IDENTITY[i]);
}

/** A stroke on a page: its samples, the brush that draws them, where it sits in the stacking order and how its own space maps to the page. */
export interface StrokeElement {
  readonly id: string;
  /** Stacking order: larger draws on top. */
  readonly z: number;
  readonly brush: BrushSpec;
  readonly points: StrokePoints;
  readonly transform: Affine;
}

/** One page and its strokes. Width and height are in points (1/72 inch). */
export interface PageFile {
  readonly width: number;
  readonly height: number;
  readonly strokes: readonly StrokeElement[];
}

export const PAGE_FORMAT = "bansho-page";
export const PAGE_VERSION = 1;

/** A4 in points, as the iPhone and iPad app starts its page. */
export const A4_WIDTH = 595.28;
export const A4_HEIGHT = 841.89;

export function emptyPage(): PageFile {
  return { width: A4_WIDTH, height: A4_HEIGHT, strokes: [] };
}

export class PageReadError extends Error {
  override name = "PageReadError";

  constructor(
    readonly reason: "not-a-page" | "newer-version",
    message: string,
  ) {
    super(message);
  }
}

/**
 * The page as the iPhone and iPad app writes it (`ios/BanshoModel`'s
 * `PageFile`): a JSON object with `format`, `version`, `width`, `height` and
 * `elements`. Each element is written with the field names and values of the
 * linked-folder format's element record (`docs/spec/folder-format.md`): `id`,
 * `z`, `transform` (absent for none), `type`, `brush`, `color` as
 * `#AARRGGBB`, `size`, and `samples` in the stroke format, base64 encoded.
 * Keys are sorted and indented, as there.
 */
export function encodePage(page: PageFile): string {
  const file = {
    elements: page.strokes.map((stroke) => {
      const element: Record<string, unknown> = {
        brush: stroke.brush.kind,
        color: colorText(stroke.brush.colorArgb),
        id: stroke.id,
        samples: toBase64(encodeStroke(stroke.points)),
        size: stroke.brush.size,
      };
      if (!isIdentity(stroke.transform)) element.transform = [...stroke.transform];
      element.type = "stroke";
      element.z = stroke.z;
      return element;
    }),
    format: PAGE_FORMAT,
    height: page.height,
    version: PAGE_VERSION,
    width: page.width,
  };
  return JSON.stringify(file, null, 2);
}

/**
 * Reads a page file. As the stroke format asks, an element that cannot be
 * read is skipped and never stops the rest of the page from loading.
 * @throws PageReadError when the text is not a page, or is a page from a newer app.
 */
export function decodePage(text: string): PageFile {
  let file: unknown;
  try {
    file = JSON.parse(text);
  } catch {
    throw new PageReadError("not-a-page", "the file is not JSON");
  }
  if (!isRecord(file) || file.format !== PAGE_FORMAT) {
    throw new PageReadError("not-a-page", "the file is not a Bansho page");
  }
  const { version, width, height, elements } = file;
  if (!Number.isInteger(version) || !isNumber(width) || !isNumber(height) || !Array.isArray(elements)) {
    throw new PageReadError("not-a-page", "the page is missing its version, size or elements");
  }
  if ((version as number) > PAGE_VERSION) {
    throw new PageReadError("newer-version", `the page is version ${String(version)}, written by a newer app`);
  }
  const strokes: StrokeElement[] = [];
  for (const element of elements) {
    const stroke = readStroke(element);
    if (stroke) strokes.push(stroke);
  }
  return { width, height, strokes };
}

function readStroke(element: unknown): StrokeElement | null {
  if (!isRecord(element)) return null;
  const { id, z, transform, type, brush, color, size, samples } = element;
  if (type !== "stroke" || typeof id !== "string" || !Number.isSafeInteger(z)) return null;
  if (typeof brush !== "string" || !BRUSH_KINDS.includes(brush as BrushKind)) return null;
  if (!isNumber(size) || !(size > 0) || !Number.isFinite(size)) return null;
  if (typeof color !== "string" || typeof samples !== "string") return null;
  const argb = parseColor(color);
  if (argb === null) return null;
  let affine: Affine = IDENTITY;
  if (transform !== undefined && transform !== null) {
    if (!Array.isArray(transform) || transform.length !== 6 || !transform.every((v) => isNumber(v) && Number.isFinite(v))) {
      return null;
    }
    affine = transform as unknown as Affine;
  }
  const bytes = fromBase64(samples);
  if (!bytes) return null;
  let points: StrokePoints;
  try {
    points = decodeStroke(bytes);
  } catch {
    return null;
  }
  return { id, z: z as number, brush: brushSpec(brush as BrushKind, argb, size), points, transform: affine };
}

/** `#AARRGGBB` in upper case. */
export function colorText(argb: number): string {
  return `#${(argb >>> 0).toString(16).toUpperCase().padStart(8, "0")}`;
}

/** `#AARRGGBB`, or `#RRGGBB` read as opaque; null for anything else. */
export function parseColor(text: string): number | null {
  const match = /^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$/.exec(text);
  if (!match) return null;
  const hex = match[1]!;
  const value = parseInt(hex, 16);
  return hex.length === 6 ? (value | 0xff000000) >>> 0 : value >>> 0;
}

export function toBase64(bytes: Uint8Array): string {
  let binary = "";
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunk));
  }
  return btoa(binary);
}

/** Strict base64, padded and without spaces, as the iPhone and iPad app reads it; null for anything else. */
export function fromBase64(text: string): Uint8Array | null {
  if (text.length % 4 !== 0 || !/^[A-Za-z0-9+/]*={0,2}$/.test(text)) return null;
  try {
    const binary = atob(text);
    return Uint8Array.from(binary, (c) => c.charCodeAt(0));
  } catch {
    return null;
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isNumber(value: unknown): value is number {
  return typeof value === "number";
}

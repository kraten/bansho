import { BRUSH_KINDS, brushSpec, type BrushKind, type BrushSpec } from "./brush";
import { decodeStroke, encodeStroke } from "./strokeCodec";
import type { StrokePoints } from "./strokePoints";
import {
  FILL_STYLES,
  LINE_HEADS,
  LINE_TYPES,
  MAX_POINTS,
  MAX_SIDE as SHAPE_MAX_SIDE,
  MIN_SIDE as SHAPE_MIN_SIDE,
  STROKE_STYLES,
  VECTOR_KINDS,
  saneStyle,
  type VectorShape,
} from "./vector";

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

/** What every element on a page has: its id, its place in the stacking order and how its own space maps to the page. */
interface ElementBase {
  readonly id: string;
  /** Stacking order: larger draws on top. */
  readonly z: number;
  readonly transform: Affine;
  /**
   * Fields of the element's record that this app does not use, such as a
   * link, written back as they came so that nothing is lost on the way through.
   */
  readonly extra?: Readonly<Record<string, unknown>>;
}

/** A stroke on a page: its samples and the brush that draws them. */
export interface StrokeElement extends ElementBase {
  readonly type: "stroke";
  readonly brush: BrushSpec;
  readonly points: StrokePoints;
}

/** A shape or a line drawn with a style, as `docs/spec/shape-format.md` describes. */
export interface ShapeElement extends ElementBase {
  readonly type: "shape";
  readonly shape: VectorShape;
}

export type TextAlign = "start" | "center" | "end";

/** Typed words in a box, as `docs/spec/text-and-image-format.md` describes. Sizes are page points. */
export interface TextElement extends ElementBase {
  readonly type: "text";
  readonly text: string;
  /** The box the words wrap in. */
  readonly width: number;
  /** How tall the words stood when last laid out. */
  readonly height: number;
  readonly fontSize: number;
  /** ARGB of the letters. */
  readonly color: number;
  /** A font's id, or empty for the plain sans. Kept as it came, even when this app does not carry it. */
  readonly font: string;
  /** The box is as wide as its longest line. */
  readonly autoWidth: boolean;
  readonly bold: boolean;
  readonly italic: boolean;
  readonly underline: boolean;
  readonly strike: boolean;
  readonly align: TextAlign;
}

/**
 * A picture from the sticker shelf, as `docs/spec/sticker-format.md`
 * describes: which picture it is, not the picture, which comes with the app.
 */
export interface StickerElement extends ElementBase {
  readonly type: "sticker";
  /** Which picture: `<pack>/<name>`, as the shelf lists it. */
  readonly sticker: string;
  /** The box the drawing is fitted to, in page points, before the transform. */
  readonly width: number;
  readonly height: number;
  /** ARGB to draw it in, or 0 for as drawn. Only a tintable pack (the arrows) takes it; any other keeps it unused. */
  readonly tint: number;
}

/** Where the eraser has cleared a picture: a path in the picture's own box, cleared `2 × radius` wide with round ends. */
export interface Erasure {
  /** x, y of each point, one after the other. One point clears a dot. */
  readonly points: readonly number[];
  readonly radius: number;
}

/**
 * A picture brought in from outside, as `docs/spec/text-and-image-format.md`
 * describes: a file in the blob store, named by the SHA-256 of its bytes,
 * drawn to fill its box, cleared where the eraser has been.
 */
export interface ImageElement extends ElementBase {
  readonly type: "image";
  /** The picture's hash: exactly 64 lower case hex digits. */
  readonly file: string;
  readonly width: number;
  readonly height: number;
  /** Oldest first. The file itself is never changed. */
  readonly erased: readonly Erasure[];
}

export type WebKind = "link" | "card" | "video";
export const WEB_KINDS: readonly WebKind[] = ["link", "card", "video"];

/**
 * A web address on a page, as `docs/spec/web-and-table-format.md` describes:
 * a line of linked words, a preview card or a video. What the preview shows
 * was fetched once, when it was added, and is kept with the note.
 */
export interface WebElement extends ElementBase {
  readonly type: "web";
  readonly kind: WebKind;
  readonly url: string;
  readonly title: string;
  readonly description: string;
  readonly site: string;
  /** The preview's picture in the blob store, or null for none. */
  readonly image: string | null;
  readonly width: number;
  readonly height: number;
}

/**
 * A table of typed words, as `docs/spec/web-and-table-format.md` describes:
 * rows and columns of cells, each holding words that wrap within its column.
 */
export interface TableElement extends ElementBase {
  readonly type: "table";
  readonly rows: number;
  readonly columns: number;
  /** Each column's width, left to right. */
  readonly columnWidths: readonly number[];
  /** Each row's height as last laid out, top to bottom. */
  readonly rowHeights: readonly number[];
  /** The words of each cell, row by row: `cells[row][column]`. */
  readonly cells: readonly (readonly string[])[];
  readonly fontSize: number;
  /** The first row is a heading row, set bold on a light ground. */
  readonly header: boolean;
  /** ARGB of the words and the rules. */
  readonly color: number;
}

/**
 * An element of a kind this app does not know, from a newer app. Its whole
 * record is kept and written back, so a page that passes through the web
 * loses nothing; only its place on the page and in the stacking order can
 * change.
 */
export interface KeptElement extends ElementBase {
  readonly type: "kept";
  readonly record: Readonly<Record<string, unknown>>;
  /** The box it fills in its own space, when its record says, so it can be shown and picked up. */
  readonly box: { readonly width: number; readonly height: number } | null;
}

export type PageElement =
  | StrokeElement
  | ShapeElement
  | TextElement
  | StickerElement
  | ImageElement
  | WebElement
  | TableElement
  | KeptElement;

/** One page and what is on it. Width and height are in points (1/72 inch). */
export interface PageFile {
  readonly width: number;
  readonly height: number;
  readonly elements: readonly PageElement[];
  /** Records that could not be read at all, written back unchanged after the rest. */
  readonly unread: readonly unknown[];
}

export const PAGE_FORMAT = "bansho-page";
export const PAGE_VERSION = 1;

/** A4 in points, as the iPhone and iPad app starts its page. */
export const A4_WIDTH = 595.28;
export const A4_HEIGHT = 841.89;

/** Limits on typed words, as on Android. */
export const TEXT_MIN_SIDE = 4;
export const TEXT_MAX_SIDE = 4000;
export const TEXT_MIN_FONT_SIZE = 4;
export const TEXT_MAX_FONT_SIZE = 400;
export const TEXT_MAX_BYTES = 20_000;
const FONT_MAX_ID = 40;

/** Limits on stickers, as on Android (`StickerElement`). */
export const STICKER_MIN_SIDE = 1;
export const STICKER_MAX_SIDE = 4000;
export const STICKER_MAX_KEY_LENGTH = 96;
const STICKER_KEY = /^[a-z0-9]+(-[a-z0-9]+)*\/[a-z0-9]+(-[a-z0-9]+)*$/;

/** Limits on pictures, as on Android (`ImageElement`). */
export const IMAGE_MIN_SIDE = 1;
export const IMAGE_MAX_SIDE = 4000;
/** At most this many points of erasing are kept on one picture, all its erasures together. */
export const MAX_ERASED_POINTS = 20_000;

/** Limits on web cards, as on Android (`WebElement`). */
export const WEB_MIN_SIDE = 8;
export const WEB_MAX_SIDE = 4000;
export const WEB_MAX_TITLE = 300;
export const WEB_MAX_DESCRIPTION = 600;
export const WEB_MAX_SITE = 120;

/** Limits on tables, as on Android (`TableElement`). */
export const TABLE_MAX_ROWS = 60;
export const TABLE_MAX_COLUMNS = 20;
export const TABLE_MAX_CELL_BYTES = 4_000;
export const TABLE_DEFAULT_COLUMN = 110;
export const TABLE_MIN_COLUMN = 24;
export const TABLE_MAX_COLUMN = 2000;
/** Room round the words of a cell, in page points. */
export const TABLE_PADDING = 6;

/** The shortest a table row can be: one line of words and the room round it. */
export function tableMinRowHeight(fontSize: number): number {
  return fontSize * 1.25 + TABLE_PADDING * 2;
}

/** The longest link kept, as on Android (`Links`). */
export const LINK_MAX_LENGTH = 2048;
export const PAGE_LINK_PREFIX = "bansho://page/";

/**
 * A well-formed sticker name: two words of lower-case letters, digits and
 * single hyphens, joined by one slash. Nothing else is ever accepted from a
 * page, because the name ends up as part of a file's address.
 */
export function isValidStickerKey(key: string): boolean {
  return key.length <= STICKER_MAX_KEY_LENGTH && STICKER_KEY.test(key);
}

/** A blob's hash: exactly 64 lower case hex digits, since it becomes a file's name. */
export function isValidHash(hash: string): boolean {
  return /^[0-9a-f]{64}$/.test(hash);
}

/** A lower-case UUID of any version, as Android's `Ids.isValid`. */
export function isValidId(value: string): boolean {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
}

/** An `http` or `https` address, as Android's `Links.isWeb`. */
export function isWebLink(link: string): boolean {
  return /^https?:\/\//i.test(link);
}

/**
 * A link that may be stored, as Android's `Links.isValid`: a web address
 * whose host has a dot in it, or a page of the notebook, and nothing with
 * spaces or control characters in it.
 */
export function isValidLink(link: string): boolean {
  if (link.length > LINK_MAX_LENGTH || /[\u0000-\u001f\u007f-\u009f ]/.test(link)) return false;
  if (link.startsWith(PAGE_LINK_PREFIX)) return isValidId(link.slice(PAGE_LINK_PREFIX.length));
  if (!isWebLink(link)) return false;
  const rest = link.slice(link.indexOf("://") + 3);
  const slash = rest.indexOf("/");
  return (slash < 0 ? rest : rest.slice(0, slash)).includes(".");
}

/** The bare host of a web address, without `www.`, as Android's `Links.site`. */
export function linkSite(url: string): string {
  const start = url.indexOf("://");
  let host = start < 0 ? url : url.slice(start + 3);
  for (const stop of ["/", "?", ":"]) {
    const at = host.indexOf(stop);
    if (at >= 0) host = host.slice(0, at);
  }
  if (host.startsWith("www.")) host = host.slice(4);
  return host.toLowerCase();
}

/** Where an element leads, when its record carries a link that may be stored; null for nowhere. */
export function elementLink(element: PageElement): string | null {
  const link = element.type === "kept" ? element.record.link : element.extra?.link;
  return typeof link === "string" && isValidLink(link) ? link : null;
}

const BLACK = 0xff000000;

export function emptyPage(): PageFile {
  return { width: A4_WIDTH, height: A4_HEIGHT, elements: [], unread: [] };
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

/** The fields each type of element is read from; anything else in its record is kept in `extra`. */
const BASE_FIELDS = ["id", "z", "transform", "type"];
type KnownType = "stroke" | "shape" | "text" | "sticker" | "image" | "web" | "table";
const FIELDS: Record<KnownType, ReadonlySet<string>> = {
  stroke: new Set([...BASE_FIELDS, "brush", "color", "size", "samples"]),
  shape: new Set([
    ...BASE_FIELDS,
    "kind", "width", "height", "points", "lineType", "startHead", "endHead", "stroke", "fill",
    "fillStyle", "strokeWidth", "strokeStyle", "roughness", "roundEdges", "opacity", "seed",
  ]),
  text: new Set([
    ...BASE_FIELDS,
    "text", "width", "height", "fontSize", "color", "font", "autoWidth", "bold", "italic", "underline", "strike", "align",
  ]),
  sticker: new Set([...BASE_FIELDS, "sticker", "width", "height", "tint"]),
  image: new Set([...BASE_FIELDS, "file", "width", "height", "erased"]),
  web: new Set([...BASE_FIELDS, "kind", "url", "title", "description", "site", "image", "width", "height"]),
  table: new Set([...BASE_FIELDS, "rows", "columns", "columnWidths", "rowHeights", "cells", "fontSize", "header", "color"]),
};

/**
 * The page as the iPhone and iPad app writes it (`ios/BanshoModel`'s
 * `PageFile`): a JSON object with `format`, `version`, `width`, `height` and
 * `elements`. Each element is written with the field names and values of the
 * linked-folder format's element record (`docs/spec/folder-format.md`).
 * Keys are sorted and indented, as there.
 */
export function encodePage(page: PageFile): string {
  const file = {
    elements: [...page.elements.map(elementRecord), ...page.unread],
    format: PAGE_FORMAT,
    height: page.height,
    version: PAGE_VERSION,
    width: page.width,
  };
  return JSON.stringify(file, null, 2);
}

/**
 * An element as its record in the page file, and in a linked folder or a
 * sync store: its own fields, keys sorted, without a stamp or a page.
 */
export function elementRecord(element: PageElement): Record<string, unknown> {
  const record: Record<string, unknown> =
    element.type === "kept" ? { ...element.record } : { ...element.extra, ...ownFields(element) };
  record.id = element.id;
  record.z = element.z;
  if (isIdentity(element.transform)) delete record.transform;
  else record.transform = [...element.transform];
  return sortKeys(record);
}

function ownFields(element: Exclude<PageElement, KeptElement>): Record<string, unknown> {
  switch (element.type) {
    case "sticker": {
      const fields: Record<string, unknown> = { type: "sticker", sticker: element.sticker, width: element.width, height: element.height };
      if (element.tint !== 0) fields.tint = colorText(element.tint);
      return fields;
    }
    case "image": {
      const fields: Record<string, unknown> = { type: "image", file: element.file, width: element.width, height: element.height };
      if (element.erased.length > 0) {
        fields.erased = element.erased.map((erasure) => ({ points: pairs(erasure.points), radius: erasure.radius }));
      }
      return fields;
    }
    case "web": {
      const fields: Record<string, unknown> = { type: "web", kind: element.kind, url: element.url, title: element.title };
      if (element.description !== "") fields.description = element.description;
      if (element.site !== "") fields.site = element.site;
      if (element.image !== null) fields.image = element.image;
      fields.width = element.width;
      fields.height = element.height;
      return fields;
    }
    case "table":
      return {
        type: "table",
        rows: element.rows,
        columns: element.columns,
        columnWidths: [...element.columnWidths],
        rowHeights: [...element.rowHeights],
        cells: element.cells.map((row) => [...row]),
        fontSize: element.fontSize,
        header: element.header,
        color: colorText(element.color),
      };
    case "stroke":
      return {
        type: "stroke",
        brush: element.brush.kind,
        color: colorText(element.brush.colorArgb),
        samples: toBase64(encodeStroke(element.points)),
        size: element.brush.size,
      };
    case "text": {
      const fields: Record<string, unknown> = {
        type: "text",
        text: element.text,
        width: element.width,
        height: element.height,
        fontSize: element.fontSize,
        color: colorText(element.color),
      };
      if (element.font !== "") fields.font = element.font;
      if (element.autoWidth) fields.autoWidth = true;
      if (element.bold) fields.bold = true;
      if (element.italic) fields.italic = true;
      if (element.underline) fields.underline = true;
      if (element.strike) fields.strike = true;
      if (element.align !== "start") fields.align = element.align;
      return fields;
    }
    case "shape": {
      const { shape } = element;
      const { style } = shape;
      const fields: Record<string, unknown> = { type: "shape", kind: shape.kind };
      if (shape.kind !== "line") {
        fields.width = shape.width;
        fields.height = shape.height;
      } else {
        fields.points = pairs(shape.points);
        fields.lineType = shape.lineType;
        fields.startHead = shape.startHead;
        fields.endHead = shape.endHead;
      }
      fields.stroke = colorText(style.strokeColor);
      if (style.fillColor >>> 24 !== 0) {
        fields.fill = colorText(style.fillColor);
        fields.fillStyle = style.fillStyle;
      }
      fields.strokeWidth = style.strokeWidth;
      fields.strokeStyle = style.strokeStyle;
      fields.roughness = style.roughness;
      if (style.roundEdges) fields.roundEdges = true;
      fields.opacity = style.opacity;
      fields.seed = shape.seed;
      return fields;
    }
  }
}

/** `[x0, y0, x1, y1, ...]` as `[[x0, y0], [x1, y1], ...]`, the way points are written. */
function pairs(values: readonly number[]): number[][] {
  const out: number[][] = [];
  for (let i = 0; i + 1 < values.length; i += 2) out.push([values[i]!, values[i + 1]!]);
  return out;
}

function sortKeys(record: Record<string, unknown>): Record<string, unknown> {
  const sorted: Record<string, unknown> = {};
  for (const key of Object.keys(record).sort()) sorted[key] = record[key];
  return sorted;
}

/**
 * Reads a page file. An element that cannot be read is kept as it is and
 * written back, and never stops the rest of the page from loading.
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
  const { version, width, height, elements: records } = file;
  if (!Number.isInteger(version) || !isNumber(width) || !isNumber(height) || !Array.isArray(records)) {
    throw new PageReadError("not-a-page", "the page is missing its version, size or elements");
  }
  if ((version as number) > PAGE_VERSION) {
    throw new PageReadError("newer-version", `the page is version ${String(version)}, written by a newer app`);
  }
  const elements: PageElement[] = [];
  const unread: unknown[] = [];
  const seen = new Set<string>();
  for (const record of records) {
    const element = readElement(record);
    if (element && !seen.has(element.id)) {
      seen.add(element.id);
      elements.push(element);
    } else {
      unread.push(record);
    }
  }
  return { width, height, elements, unread };
}

/** An element read back from its record, as `decodePage` reads each one; null when it cannot be read. */
export function readElementRecord(record: unknown): PageElement | null {
  return readElement(record);
}

function readElement(record: unknown): PageElement | null {
  if (!isRecord(record)) return null;
  const { id, z, type } = record;
  if (typeof id !== "string" || id === "" || typeof type !== "string") return null;
  if (z !== undefined && !Number.isSafeInteger(z)) return null;
  const transform = readTransform(record.transform);
  if (!transform) return null;
  const base = { id, z: (z as number | undefined) ?? 0, transform };
  switch (type) {
    case "stroke":
      return readStroke(record, base);
    case "text":
      return readText(record, base);
    case "shape":
      return readShape(record, base);
    case "sticker":
      return readSticker(record, base);
    case "image":
      return readImage(record, base);
    case "web":
      return readWeb(record, base);
    case "table":
      return readTable(record, base);
    default:
      return { ...base, type: "kept", record, box: keptBox(record) };
  }
}

type Base = Pick<ElementBase, "id" | "z" | "transform">;

function extraOf(record: Record<string, unknown>, type: KnownType): Record<string, unknown> | null {
  const known = FIELDS[type];
  let extra: Record<string, unknown> | null = null;
  for (const [key, value] of Object.entries(record)) {
    if (known.has(key)) continue;
    extra ??= {};
    extra[key] = value;
  }
  return extra;
}

function withExtra<T extends PageElement>(element: T, record: Record<string, unknown>, type: KnownType): T {
  const extra = extraOf(record, type);
  return extra ? { ...element, extra } : element;
}

function readStroke(record: Record<string, unknown>, base: Base): StrokeElement | null {
  const { brush, color, size, samples } = record;
  if (typeof brush !== "string" || !BRUSH_KINDS.includes(brush as BrushKind)) return null;
  if (!isNumber(size) || !(size > 0) || !Number.isFinite(size)) return null;
  if (typeof color !== "string" || typeof samples !== "string") return null;
  const argb = parseColor(color);
  if (argb === null) return null;
  const bytes = fromBase64(samples);
  if (!bytes) return null;
  let points: StrokePoints;
  try {
    points = decodeStroke(bytes);
  } catch {
    return null;
  }
  if (points.x.length === 0) return null;
  const element: StrokeElement = { ...base, type: "stroke", brush: brushSpec(brush as BrushKind, argb, size), points };
  return withExtra(element, record, "stroke");
}

function readText(record: Record<string, unknown>, base: Base): TextElement | null {
  const { text, width, height, fontSize, color, font, align } = record;
  if (typeof text !== "string" || new TextEncoder().encode(text).length > TEXT_MAX_BYTES) return null;
  if (!isFiniteNumber(width) || !isFiniteNumber(fontSize)) return null;
  const argb = typeof color === "string" ? parseColor(color) : null;
  const element: TextElement = {
    ...base,
    type: "text",
    text,
    width: clamp(width, TEXT_MIN_SIDE, TEXT_MAX_SIDE),
    height: isFiniteNumber(height) ? clamp(height, TEXT_MIN_SIDE, TEXT_MAX_SIDE) : TEXT_MIN_SIDE,
    fontSize: clamp(fontSize, TEXT_MIN_FONT_SIZE, TEXT_MAX_FONT_SIZE),
    // Words with no colour, or none that shows, are read as black: they are never invisible.
    color: argb === null || argb >>> 24 === 0 ? BLACK : argb,
    font: typeof font === "string" && font.length <= FONT_MAX_ID && /^[\x20-\x7e]*$/.test(font) ? font : "",
    autoWidth: record.autoWidth === true,
    bold: record.bold === true,
    italic: record.italic === true,
    underline: record.underline === true,
    strike: record.strike === true,
    align: align === "center" || align === "end" ? align : "start",
  };
  return withExtra(element, record, "text");
}

function readShape(record: Record<string, unknown>, base: Base): ShapeElement | null {
  const kind = VECTOR_KINDS.find((k) => k === record.kind);
  if (!kind) return null;
  const strokeColor = typeof record.stroke === "string" ? parseColor(record.stroke) : null;
  if (strokeColor === null) return null;
  const fillColor = typeof record.fill === "string" ? parseColor(record.fill) ?? 0 : 0;
  const style = saneStyle({
    strokeColor,
    fillColor,
    fillStyle: FILL_STYLES.find((s) => s === record.fillStyle) ?? "solid",
    strokeWidth: isFiniteNumber(record.strokeWidth) ? record.strokeWidth : 2,
    strokeStyle: STROKE_STYLES.find((s) => s === record.strokeStyle) ?? "solid",
    roughness: Number.isInteger(record.roughness) ? (record.roughness as number) : 1,
    roundEdges: record.roundEdges === true,
    opacity: Number.isInteger(record.opacity) ? (record.opacity as number) : 100,
  });
  const seed = Number.isInteger(record.seed) ? (record.seed as number) | 0 : 1;
  let shape: VectorShape;
  if (kind !== "line") {
    const { width, height } = record;
    if (!isFiniteNumber(width) || !isFiniteNumber(height)) return null;
    shape = {
      kind,
      style,
      seed,
      width: clamp(width, SHAPE_MIN_SIDE, SHAPE_MAX_SIDE),
      height: clamp(height, SHAPE_MIN_SIDE, SHAPE_MAX_SIDE),
      points: [],
      lineType: "straight",
      startHead: "none",
      endHead: "none",
    };
  } else {
    if (!Array.isArray(record.points)) return null;
    const points: number[] = [];
    for (const point of record.points) {
      if (!Array.isArray(point) || !isFiniteNumber(point[0]) || !isFiniteNumber(point[1])) return null;
      points.push(point[0], point[1]);
    }
    if (points.length < 4 || points.length > MAX_POINTS * 2) return null;
    shape = {
      kind,
      style,
      seed,
      width: 0,
      height: 0,
      points,
      lineType: LINE_TYPES.find((t) => t === record.lineType) ?? "straight",
      startHead: LINE_HEADS.find((h) => h === record.startHead) ?? "none",
      endHead: LINE_HEADS.find((h) => h === record.endHead) ?? "none",
    };
  }
  return withExtra({ ...base, type: "shape", shape }, record, "shape");
}

/** A number written as one (not as text), finite: Android's `float`. */
function sizeOf(value: unknown): number | null {
  return isFiniteNumber(value) ? value : null;
}

function readSticker(record: Record<string, unknown>, base: Base): StickerElement | null {
  const { sticker, tint } = record;
  if (typeof sticker !== "string" || !isValidStickerKey(sticker)) return null;
  const width = sizeOf(record.width);
  const height = sizeOf(record.height);
  if (width === null || height === null) return null;
  const element: StickerElement = {
    ...base,
    type: "sticker",
    sticker,
    width: clamp(width, STICKER_MIN_SIDE, STICKER_MAX_SIDE),
    height: clamp(height, STICKER_MIN_SIDE, STICKER_MAX_SIDE),
    tint: typeof tint === "string" ? parseColor(tint) ?? 0 : 0,
  };
  return withExtra(element, record, "sticker");
}

function readImage(record: Record<string, unknown>, base: Base): ImageElement | null {
  const { file } = record;
  if (typeof file !== "string" || !isValidHash(file)) return null;
  const width = sizeOf(record.width);
  const height = sizeOf(record.height);
  if (width === null || height === null) return null;
  const element: ImageElement = {
    ...base,
    type: "image",
    file,
    width: clamp(width, IMAGE_MIN_SIDE, IMAGE_MAX_SIDE),
    height: clamp(height, IMAGE_MIN_SIDE, IMAGE_MAX_SIDE),
    erased: readErased(record.erased),
  };
  return withExtra(element, record, "image");
}

/**
 * Where a picture has been erased. A damaged erasure is passed over, and
 * erasing past the most a picture keeps is left out: the picture itself is
 * still read. As Android's `FolderFormat.readErased`.
 */
function readErased(value: unknown): Erasure[] {
  if (!Array.isArray(value)) return [];
  const erased: Erasure[] = [];
  let total = 0;
  for (const item of value) {
    if (!isRecord(item)) continue;
    const radius = sizeOf(item.radius);
    if (radius === null || !(radius > 0) || !Array.isArray(item.points)) continue;
    const points: number[] = [];
    for (const point of item.points) {
      // A point that cannot be read is passed over; the rest of the erasure stays.
      if (!Array.isArray(point) || !isFiniteNumber(point[0]) || !isFiniteNumber(point[1])) continue;
      points.push(point[0], point[1]);
    }
    if (points.length === 0 || total + points.length / 2 > MAX_ERASED_POINTS) continue;
    total += points.length / 2;
    erased.push({ points, radius });
  }
  return erased;
}

function readWeb(record: Record<string, unknown>, base: Base): WebElement | null {
  const kind = WEB_KINDS.find((k) => k === record.kind);
  const { url, image } = record;
  if (!kind || typeof url !== "string" || !isWebLink(url) || !isValidLink(url)) return null;
  const width = sizeOf(record.width);
  const height = sizeOf(record.height);
  if (width === null || height === null) return null;
  const words = (value: unknown, most: number): string => (typeof value === "string" ? value.slice(0, most) : "");
  const element: WebElement = {
    ...base,
    type: "web",
    kind,
    url,
    title: words(record.title, WEB_MAX_TITLE),
    description: words(record.description, WEB_MAX_DESCRIPTION),
    site: words(record.site, WEB_MAX_SITE),
    image: typeof image === "string" && isValidHash(image) ? image : null,
    width: clamp(width, WEB_MIN_SIDE, WEB_MAX_SIDE),
    height: clamp(height, WEB_MIN_SIDE, WEB_MAX_SIDE),
  };
  return withExtra(element, record, "web");
}

function readTable(record: Record<string, unknown>, base: Base): TableElement | null {
  const { rows, columns, cells } = record;
  if (!Number.isInteger(rows) || (rows as number) < 1 || (rows as number) > TABLE_MAX_ROWS) return null;
  if (!Number.isInteger(columns) || (columns as number) < 1 || (columns as number) > TABLE_MAX_COLUMNS) return null;
  const sizes = (value: unknown, count: number): number[] | null => {
    if (!Array.isArray(value) || value.length !== count) return null;
    return value.every((v) => isFiniteNumber(v) && v > 0) ? (value as number[]) : null;
  };
  const widths = sizes(record.columnWidths, columns as number);
  const heights = sizes(record.rowHeights, rows as number);
  if (!widths || !heights) return null;
  if (!Array.isArray(cells) || cells.length !== rows) return null;
  const grid: string[][] = [];
  for (const row of cells) {
    if (!Array.isArray(row) || row.length !== columns || !row.every((cell) => typeof cell === "string")) return null;
    grid.push([...(row as string[])]);
  }
  const fontSize = sizeOf(record.fontSize);
  if (fontSize === null) return null;
  const argb = typeof record.color === "string" ? parseColor(record.color) : null;
  const element: TableElement = {
    ...base,
    type: "table",
    rows: rows as number,
    columns: columns as number,
    columnWidths: widths.map((w) => clamp(w, TABLE_MIN_COLUMN, TABLE_MAX_COLUMN)),
    rowHeights: [...heights],
    cells: grid,
    fontSize: clamp(fontSize, TEXT_MIN_FONT_SIZE, TEXT_MAX_FONT_SIZE),
    header: typeof record.header === "boolean" ? record.header : true,
    // Words are never drawn invisible.
    color: argb === null || argb >>> 24 === 0 ? BLACK : argb,
  };
  return withExtra(element, record, "table");
}

/** The box a kept element fills, from its own width and height, or a table's columns and rows. */
function keptBox(record: Record<string, unknown>): KeptElement["box"] {
  const { width, height, columnWidths, rowHeights } = record;
  if (isFiniteNumber(width) && isFiniteNumber(height) && width > 0 && height > 0) return { width, height };
  if (Array.isArray(columnWidths) && Array.isArray(rowHeights)) {
    const sum = (values: unknown[]): number => values.reduce<number>((total, v) => total + (isFiniteNumber(v) ? v : 0), 0);
    const w = sum(columnWidths);
    const h = sum(rowHeights);
    if (w > 0 && h > 0) return { width: w, height: h };
  }
  return null;
}

function readTransform(value: unknown): Affine | null {
  if (value === undefined || value === null) return IDENTITY;
  if (!Array.isArray(value) || value.length !== 6 || !value.every(isFiniteNumber)) return null;
  return value as unknown as Affine;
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

function isFiniteNumber(value: unknown): value is number {
  return typeof value === "number" && Number.isFinite(value);
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value));
}

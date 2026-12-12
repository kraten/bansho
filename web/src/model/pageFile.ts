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
 * An element this app cannot draw yet: a picture, a sticker, a web card, a
 * table, or a kind from a newer app. Its whole record is kept and written
 * back, so a page that passes through the web loses nothing; only its place
 * on the page and in the stacking order can change.
 */
export interface KeptElement extends ElementBase {
  readonly type: "kept";
  readonly record: Readonly<Record<string, unknown>>;
  /** The box it fills in its own space, when its record says, so it can be shown and picked up. */
  readonly box: { readonly width: number; readonly height: number } | null;
}

export type PageElement = StrokeElement | ShapeElement | TextElement | KeptElement;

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
const FIELDS: Record<"stroke" | "shape" | "text", ReadonlySet<string>> = {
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

function elementRecord(element: PageElement): Record<string, unknown> {
  const record: Record<string, unknown> =
    element.type === "kept" ? { ...element.record } : { ...element.extra, ...ownFields(element) };
  record.id = element.id;
  record.z = element.z;
  if (isIdentity(element.transform)) delete record.transform;
  else record.transform = [...element.transform];
  return sortKeys(record);
}

function ownFields(element: StrokeElement | ShapeElement | TextElement): Record<string, unknown> {
  switch (element.type) {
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
        const points: number[][] = [];
        for (let i = 0; i + 1 < shape.points.length; i += 2) points.push([shape.points[i]!, shape.points[i + 1]!]);
        fields.points = points;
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
    default:
      return { ...base, type: "kept", record, box: keptBox(record) };
  }
}

type Base = Pick<ElementBase, "id" | "z" | "transform">;

function extraOf(record: Record<string, unknown>, type: keyof typeof FIELDS): Record<string, unknown> | null {
  const known = FIELDS[type];
  let extra: Record<string, unknown> | null = null;
  for (const [key, value] of Object.entries(record)) {
    if (known.has(key)) continue;
    extra ??= {};
    extra[key] = value;
  }
  return extra;
}

function withExtra<T extends PageElement>(element: T, record: Record<string, unknown>, type: keyof typeof FIELDS): T {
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

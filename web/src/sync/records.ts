/*
 * The records a sync store carries, and the files that hold them, read and
 * written exactly as Android's `FolderFormat` does (`docs/spec/folder-format.md`
 * and `docs/spec/sync-format.md`): folders, notebooks, pages, elements and
 * settings, each with the clock stamp of its last change and the device that
 * made it.
 *
 * Reading is forgiving below the file: one record that cannot be understood
 * is skipped, never the whole file. A file of a newer version is refused.
 */

import { isValidHash, isValidId } from "../model/pageFile";
import { PAPER_TEMPLATES, PAPER_TONES, type PaperTemplate, type PaperTone } from "../store/types";
import { MalformedFileError, NewerFormatError } from "./errors";

export const FORMAT = "bansho";
export const VERSION = 1;
export const KIND_CHANGES = "changes";

/** Longest title or folder name kept, as Android's `FolderFormat`. */
const MAX_NAME = 200;
const MAX_ORDER_KEY = 64;
const MAX_SETTING_KEY = 120;
const MAX_SETTING_VALUE = 4_000;
/** The page sides a notebook or page may have, in points (Android's `PageSize`). */
const PAGE_MIN_SIDE = 36;
const PAGE_MAX_SIDE = 14_400;
/** The largest stamp there can be: a signed 64-bit number, as Android keeps it. */
const MAX_STAMP = (1n << 63n) - 1n;

/** What every record has: its id, its stamp and the device that made this version ("" when not known). */
interface Stamped {
  readonly id: string;
  readonly stamp: bigint;
  readonly deleted: boolean;
  readonly by: string;
}

export interface FolderRec extends Stamped {
  readonly name: string;
  readonly parent: string | null;
  readonly colour: number;
  readonly created: number;
}

export interface NotebookRec extends Stamped {
  readonly title: string;
  readonly folder: string | null;
  readonly cover: number;
  readonly paper: PaperTemplate;
  readonly tone: PaperTone;
  readonly width: number;
  readonly height: number;
  readonly favorite: boolean;
  readonly created: number;
  /** When ink or pages last changed, in wall-clock milliseconds. */
  readonly changed: number;
  readonly trashed: number | null;
}

export interface PageRec extends Stamped {
  readonly notebook: string;
  readonly order: string;
  readonly width: number;
  readonly height: number;
  readonly paper: PaperTemplate;
  readonly tone: PaperTone;
  readonly pdf: { readonly file: string; readonly page: number } | null;
}

/**
 * Something on a page, or its deletion. `fields` are the element's own fields
 * as the page file writes them (`type`, `z`, `transform` and the rest), or
 * null when this records that it was removed.
 */
export interface ElementRec {
  readonly id: string;
  readonly page: string;
  readonly stamp: bigint;
  readonly by: string;
  readonly fields: Readonly<Record<string, unknown>> | null;
}

/** One setting the person wants the same everywhere; `value` is null when it went back to its default. */
export interface SettingRec {
  readonly key: string;
  readonly value: string | null;
  readonly stamp: bigint;
  readonly by: string;
}

/** A set of changes: what one device sent at once, or one part of a snapshot. */
export interface Changes {
  /** Who made the changes, in words. */
  readonly author: string;
  /** The device that wrote the set; empty when not said. */
  readonly device: string;
  readonly folders: readonly FolderRec[];
  readonly notebooks: readonly NotebookRec[];
  readonly pages: readonly PageRec[];
  readonly elements: readonly ElementRec[];
  readonly settings: readonly SettingRec[];
}

export function changesSize(changes: Changes): number {
  return changes.folders.length + changes.notebooks.length + changes.pages.length + changes.elements.length + changes.settings.length;
}

/**
 * Whether a version stamped `stamp` by `by` replaces one stamped
 * `currentStamp` by `currentBy`: the larger stamp wins, and of two equal
 * stamps the larger device id as text. Every device that sees both keeps the
 * same one, in whichever order they arrive.
 */
export function wins(stamp: bigint, by: string, currentStamp: bigint, currentBy: string): boolean {
  return stamp > currentStamp || (stamp === currentStamp && by > currentBy);
}

// ---- Files -------------------------------------------------------------------------------

/** A Bansho file of `kind`: the three fields every file opens with, then `body`, as UTF-8. */
export function document(kind: string, body: Record<string, unknown>, compact = false): Uint8Array {
  const root = { format: FORMAT, kind, version: VERSION, ...body };
  const text = compact ? JSON.stringify(root) : JSON.stringify(root, null, 4);
  return new TextEncoder().encode(`${text}\n`);
}

/** Opens a Bansho file, refusing one that is not of `kind` or is of a newer version. */
export function open(bytes: Uint8Array, kind: string): Record<string, unknown> {
  let root: unknown;
  try {
    root = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(bytes));
  } catch (broken) {
    throw new MalformedFileError(`not JSON: ${broken instanceof Error ? broken.message : String(broken)}`);
  }
  if (!isRecord(root)) throw new MalformedFileError("not a JSON object");
  if (root.format !== FORMAT) throw new MalformedFileError("not a Bansho file");
  if (root.kind !== kind) throw new MalformedFileError(`expected a ${kind} file, found ${typeof root.kind === "string" ? root.kind : "nothing"}`);
  const version = intOf(root.version);
  if (version === null) throw new MalformedFileError("no version");
  if (version > VERSION) throw new NewerFormatError(version);
  return root;
}

/** A set of changes as JSON bytes. `compact` leaves out the spaces, as a sync store keeps it. */
export function encodeChanges(changes: Changes, compact = true): Uint8Array {
  const body: Record<string, unknown> = { author: changes.author };
  if (changes.device !== "") body.device = changes.device;
  body.folders = changes.folders.map(folderJson);
  body.notebooks = changes.notebooks.map(notebookJson);
  body.pages = changes.pages.map(pageJson);
  body.elements = changes.elements.map(elementJson);
  if (changes.settings.length > 0) body.settings = changes.settings.map(settingJson);
  return document(KIND_CHANGES, body, compact);
}

export function decodeChanges(bytes: Uint8Array): Changes {
  const root = open(bytes, KIND_CHANGES);
  const device = typeof root.device === "string" && isValidId(root.device) ? root.device : "";
  return {
    author: typeof root.author === "string" ? root.author : "",
    device,
    folders: readAll(root.folders, readFolder),
    notebooks: readAll(root.notebooks, readNotebook),
    pages: readAll(root.pages, readPage),
    elements: readAll(root.elements, readElement),
    settings: readAll(root.settings, readSetting),
  };
}

function readAll<T>(value: unknown, read: (item: unknown) => T | null): T[] {
  if (!Array.isArray(value)) return [];
  const out: T[] = [];
  for (const item of value) {
    const record = read(item);
    if (record !== null) out.push(record);
  }
  return out;
}

// ---- Rows --------------------------------------------------------------------------------

function stampFields(record: Stamped): Record<string, unknown> {
  const out: Record<string, unknown> = { id: record.id, stamp: record.stamp.toString() };
  if (record.deleted) out.deleted = true;
  if (record.by !== "") out.by = record.by;
  return out;
}

function folderJson(record: FolderRec): Record<string, unknown> {
  return { ...stampFields(record), name: record.name, parent: record.parent, colour: record.colour, created: record.created };
}

function notebookJson(record: NotebookRec): Record<string, unknown> {
  return {
    ...stampFields(record),
    title: record.title,
    folder: record.folder,
    cover: record.cover,
    paper: record.paper,
    tone: record.tone,
    width: record.width,
    height: record.height,
    favorite: record.favorite,
    created: record.created,
    changed: record.changed,
    trashed: record.trashed,
  };
}

function pageJson(record: PageRec): Record<string, unknown> {
  const out: Record<string, unknown> = {
    ...stampFields(record),
    notebook: record.notebook,
    order: record.order,
    width: record.width,
    height: record.height,
    paper: record.paper,
    tone: record.tone,
  };
  if (record.pdf) out.pdf = { file: record.pdf.file, page: record.pdf.page };
  return out;
}

function elementJson(record: ElementRec): Record<string, unknown> {
  const out: Record<string, unknown> = { id: record.id, stamp: record.stamp.toString() };
  if (record.fields === null) out.deleted = true;
  if (record.by !== "") out.by = record.by;
  out.page = record.page;
  if (record.fields === null) return out;
  for (const [key, value] of Object.entries(record.fields)) {
    if (key === "id" || key === "stamp" || key === "deleted" || key === "by" || key === "page") continue;
    out[key] = value;
  }
  return out;
}

function settingJson(record: SettingRec): Record<string, unknown> {
  const out: Record<string, unknown> = { key: record.key, stamp: record.stamp.toString() };
  if (record.by !== "") out.by = record.by;
  if (record.value === null) out.deleted = true;
  else out.value = record.value;
  return out;
}

/** id, stamp, deleted and by of a record, or null when its id or stamp cannot be read. */
function stamped(obj: Record<string, unknown>): Stamped | null {
  const id = obj.id;
  if (typeof id !== "string" || !isValidId(id)) return null;
  const stamp = stampOf(obj.stamp);
  if (stamp === null) return null;
  return { id, stamp, deleted: obj.deleted === true, by: originOf(obj.by) };
}

function readFolder(item: unknown): FolderRec | null {
  if (!isRecord(item)) return null;
  const base = stamped(item);
  if (!base || typeof item.name !== "string") return null;
  const parent = optionalId(item.parent);
  if (parent === undefined) return null;
  return {
    ...base,
    name: item.name.slice(0, MAX_NAME),
    parent,
    colour: intOf(item.colour) ?? -1,
    created: longOf(item.created) ?? 0,
  };
}

function readNotebook(item: unknown): NotebookRec | null {
  if (!isRecord(item)) return null;
  const base = stamped(item);
  if (!base || typeof item.title !== "string") return null;
  const folder = optionalId(item.folder);
  if (folder === undefined) return null;
  const size = pageSize(item);
  if (!size) return null;
  return {
    ...base,
    title: item.title.slice(0, MAX_NAME),
    folder,
    cover: intOf(item.cover) ?? 0,
    ...paperOf(item),
    ...size,
    favorite: typeof item.favorite === "boolean" ? item.favorite : false,
    created: longOf(item.created) ?? 0,
    changed: longOf(item.changed) ?? 0,
    trashed: longOf(item.trashed),
  };
}

function readPage(item: unknown): PageRec | null {
  if (!isRecord(item)) return null;
  const base = stamped(item);
  if (!base) return null;
  const { notebook, order } = item;
  if (typeof notebook !== "string" || !isValidId(notebook)) return null;
  if (typeof order !== "string" || order === "" || order.length > MAX_ORDER_KEY) return null;
  const size = pageSize(item);
  if (!size) return null;
  let pdf: PageRec["pdf"] = null;
  if (isRecord(item.pdf)) {
    const file = item.pdf.file;
    const index = intOf(item.pdf.page);
    if (typeof file === "string" && isValidHash(file) && index !== null && index >= 0) pdf = { file, page: index };
  }
  return { ...base, notebook, order, ...size, ...paperOf(item), pdf };
}

function readElement(item: unknown): ElementRec | null {
  if (!isRecord(item)) return null;
  const base = stamped(item);
  if (!base) return null;
  const page = item.page;
  if (typeof page !== "string" || !isValidId(page)) return null;
  if (base.deleted) return { id: base.id, page, stamp: base.stamp, by: base.by, fields: null };
  // What the element is, as the page file reads it; checked when it is put on a page.
  if (typeof item.type !== "string") return null;
  const fields: Record<string, unknown> = {};
  for (const [key, value] of Object.entries(item)) {
    if (key === "stamp" || key === "deleted" || key === "by" || key === "page") continue;
    fields[key] = value;
  }
  return { id: base.id, page, stamp: base.stamp, by: base.by, fields };
}

function readSetting(item: unknown): SettingRec | null {
  if (!isRecord(item)) return null;
  const key = item.key;
  if (typeof key !== "string" || key === "" || key.length > MAX_SETTING_KEY) return null;
  const stamp = stampOf(item.stamp);
  if (stamp === null) return null;
  let value: string | null = null;
  if (item.deleted !== true) {
    if (typeof item.value !== "string") return null;
    value = item.value.slice(0, MAX_SETTING_VALUE);
  }
  return { key, value, stamp, by: originOf(item.by) };
}

// ---- Values ------------------------------------------------------------------------------

/** A stamp, written as text or as a number; null unless it is positive and fits 64 bits. */
export function stampOf(value: unknown): bigint | null {
  let stamp: bigint;
  if (typeof value === "string") {
    if (!/^\d{1,19}$/.test(value)) return null;
    stamp = BigInt(value);
  } else if (typeof value === "number" && Number.isSafeInteger(value)) {
    stamp = BigInt(value);
  } else {
    return null;
  }
  return stamp > 0n && stamp <= MAX_STAMP ? stamp : null;
}

/** The device that made a version: a well-formed id, or empty. */
function originOf(value: unknown): string {
  return typeof value === "string" && isValidId(value) ? value : "";
}

/** An id that may be absent: the id, null for JSON null or a missing key, undefined for anything else. */
function optionalId(value: unknown): string | null | undefined {
  if (value === undefined || value === null) return null;
  return typeof value === "string" && isValidId(value) ? value : undefined;
}

/** A whole number that fits 32 bits, written as a number (Kotlin's `intOrNull`). */
export function intOf(value: unknown): number | null {
  return typeof value === "number" && Number.isInteger(value) && value >= -2147483648 && value <= 2147483647 ? value : null;
}

/** A whole number, written as a number (Kotlin's `longOrNull`, within what JavaScript holds exactly). */
export function longOf(value: unknown): number | null {
  return typeof value === "number" && Number.isSafeInteger(value) ? value : null;
}

/** A number written as one, finite (Kotlin's `float`). */
function floatOf(value: unknown): number | null {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function paperOf(obj: Record<string, unknown>): { paper: PaperTemplate; tone: PaperTone } {
  // As Android's `PaperTemplate.fromId` and `PaperTone.fromId`: anything unknown is blank, on white.
  const paper = PAPER_TEMPLATES.find((t) => t === obj.paper) ?? "blank";
  const tone = PAPER_TONES.find((t) => t === obj.tone) ?? "white";
  return { paper, tone };
}

function pageSize(obj: Record<string, unknown>): { width: number; height: number } | null {
  const width = floatOf(obj.width);
  const height = floatOf(obj.height);
  if (width === null || height === null) return null;
  const clamp = (side: number) => Math.min(PAGE_MAX_SIDE, Math.max(PAGE_MIN_SIDE, side));
  return { width: clamp(width), height: clamp(height) };
}

export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

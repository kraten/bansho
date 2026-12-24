/*
 * The settings that sync, as `docs/spec/sync-format.md` names them and
 * Android's `SettingsStore` writes their values, read from and written to
 * where this browser keeps them: the tools (`bansho.tools`), the library's
 * preferences (`bansho.library`), the page flow and the locked notebooks.
 * Appearance and whether a pen has been seen stay on this device; the tool in
 * hand is not kept at all.
 *
 * Every change the person makes to one of them is handed to the recorder
 * (the library store, which stamps it for sync) by `changingSettings`; what
 * arrives from another device is written by `applySynced` and announced to
 * the screens, without being recorded again.
 */

import { loadFlow, loadLocked, saveFlow, saveLocked } from "../app/notebookPrefs";
import {
  ERASER_MODES,
  ERASER_RADII,
  FINGER_MODES,
  SHAPE_KINDS,
  defaultTools,
  loadStoredTools,
  restoreTools,
  storeTools,
  type InkPreset,
  type ToolState,
  type VectorLook,
} from "../app/tools";
import { DEFAULT_PREFS, loadPrefs, savePrefs, type LibraryPrefs } from "../library/prefs";
import { LIBRARY_SORTS, type LibrarySort } from "../library/state";
import { FILL_STYLES, LINE_HEADS, LINE_TYPES, STROKE_STYLES, saneStyle } from "../model/vector";
import { PAPER_TEMPLATES, PAPER_TONES } from "../store/types";

export const LOCKED_PREFIX = "notebooks.locked.";
const MAX_ID_LENGTH = 64;
/** Android's `BrushSpec.MIN_SIZE` and `MAX_SIZE`: a preset with a size outside them is not read. */
const MIN_SIZE = 0.3;
const MAX_SIZE = 40;

const PRESETS = {
  "tools.pen": "pen",
  "tools.ballpoint": "ballpoint",
  "tools.highlighter": "highlighter",
  "tools.shape": "shape",
  "tools.arrow": "arrow",
  "tools.text": "text",
} as const;

// ---- Values, as Android writes them ----------------------------------------------------------

/** A number as Kotlin's `Float.toString` writes it: `1.0`, `1.4`, `0.6`. */
export function kotlinFloat(value: number): string {
  const f = Math.fround(value);
  if (Number.isInteger(f) && Math.abs(f) < 1e7) return `${f}.0`;
  for (let digits = 1; digits <= 9; digits++) {
    const text = f.toPrecision(digits);
    if (Math.fround(Number(text)) === f) return String(Number(text));
  }
  return String(f);
}

/** A colour as Java's `Integer.toHexString`: lower case, no leading zeros. */
function hex(argb: number): string {
  return (argb >>> 0).toString(16);
}

/** "colours|colour index|sizes|size index", colours as hex and sizes as decimals. */
export function encodePreset(preset: InkPreset): string {
  return [preset.colors.map(hex).join(","), String(preset.colorIndex), preset.sizes.map(kotlinFloat).join(","), String(preset.sizeIndex)].join("|");
}

/** A preset as written, or null when any part of it is not as expected. */
export function decodePreset(text: string, fallback: InkPreset): InkPreset | null {
  const parts = text.split("|");
  if (parts.length !== 4) return null;
  const colors = parts[0]!.split(",").map((part) => (/^[0-9a-fA-F]{1,8}$/.test(part) ? (parseInt(part, 16) | 0xff000000) >>> 0 : NaN));
  const sizes = parts[2]!.split(",").map((part) => (/^-?\d+(\.\d+)?([eE][-+]?\d+)?$/.test(part) ? Number(part) : NaN));
  const colorIndex = whole(parts[1]!);
  const sizeIndex = whole(parts[3]!);
  if (colors.some(Number.isNaN) || colors.length !== fallback.colors.length || sizes.length !== fallback.sizes.length) return null;
  if (sizes.some((size) => !Number.isFinite(size) || size < MIN_SIZE || size > MAX_SIZE) || colorIndex === null || sizeIndex === null) return null;
  return {
    colors,
    colorIndex: Math.min(Math.max(colorIndex, 0), colors.length - 1),
    sizes,
    sizeIndex: Math.min(Math.max(sizeIndex, 0), sizes.length - 1),
  };
}

/** "fill|fill style|stroke style|roughness|round|opacity", the fill as hex. Colour and width live in the preset. */
export function encodeLook(look: VectorLook): string {
  return [hex(look.fillColor), FILL_STYLES.indexOf(look.fillStyle), STROKE_STYLES.indexOf(look.strokeStyle), look.roughness, look.roundEdges ? 1 : 0, look.opacity].join("|");
}

export function decodeLook(text: string, fallback: VectorLook): VectorLook | null {
  const parts = text.split("|");
  if (parts.length !== 6) return null;
  const numbers = parts.slice(1).map(whole);
  if (!/^[0-9a-fA-F]{1,8}$/.test(parts[0]!) || numbers.some((n) => n === null)) return null;
  const [fillStyle, strokeStyle, roughness, round, opacity] = numbers as number[];
  return saneStyle({
    ...fallback,
    fillColor: parseInt(parts[0]!, 16) >>> 0,
    fillStyle: FILL_STYLES[fillStyle!] ?? "solid",
    strokeStyle: STROKE_STYLES[strokeStyle!] ?? "solid",
    roughness: roughness!,
    roundEdges: round === 1,
    opacity: opacity!,
  });
}

function whole(text: string): number | null {
  return /^-?\d{1,9}$/.test(text) ? Number(text) : null;
}

// ---- Reading and writing them -----------------------------------------------------------------

function toolValues(tools: ToolState, out: Map<string, string>): void {
  for (const [name, tool] of Object.entries(PRESETS)) out.set(name, encodePreset(tools[tool]));
  out.set("tools.textFont", tools.textFont);
  out.set("tools.shapeKind", String(SHAPE_KINDS.indexOf(tools.shapeKind) + 1));
  out.set("tools.shapeLook", encodeLook(tools.shapeLook));
  out.set("tools.arrowLook", encodeLook(tools.arrowLook));
  out.set("tools.arrowKind", [LINE_TYPES.indexOf(tools.arrowType), LINE_HEADS.indexOf(tools.arrowStart), LINE_HEADS.indexOf(tools.arrowEnd)].join(","));
  out.set("tools.eraserMode", tools.eraserMode);
  out.set("tools.eraserSize", String(tools.eraserIndex));
  out.set("tools.fingers", tools.fingerMode);
}

function libraryValues(prefs: LibraryPrefs, out: Map<string, string>): void {
  out.set("library.sort", prefs.sort);
  out.set("library.newPaper", prefs.paper.template);
  out.set("library.newTone", prefs.paper.tone);
  out.set("library.newLandscape", String(prefs.landscape));
  out.set("library.newLetter", String(prefs.letterSize));
  out.set("library.newCover", String(prefs.cover));
}

/** The value of every setting that syncs, as this browser holds it now. */
export function syncedValues(): Map<string, string> {
  const out = new Map<string, string>();
  toolValues(loadStoredTools(), out);
  libraryValues(loadPrefs(), out);
  out.set("notebooks.pageFlow", loadFlow());
  for (const id of loadLocked()) out.set(LOCKED_PREFIX + id, "true");
  return out;
}

/** What every setting that syncs reads as when it was never set: such a value is never seeded. */
export function defaultValues(): Map<string, string> {
  const out = new Map<string, string>();
  toolValues(defaultTools(), out);
  libraryValues(DEFAULT_PREFS, out);
  out.set("notebooks.pageFlow", "vertical");
  return out;
}

/** The settings this browser chose before it synced: the ones that differ from the defaults. */
export function seedValues(): Map<string, string> {
  const defaults = defaultValues();
  return new Map([...syncedValues()].filter(([name, value]) => defaults.get(name) !== value));
}

/**
 * Takes in settings changed on another device, null meaning back to the
 * default. A value that cannot be read is dropped: reading falls back as ever.
 * Nothing is recorded to be sent back.
 */
export function applySynced(changes: ReadonlyMap<string, string | null>): void {
  if (changes.size === 0) return;
  const tools = loadStoredTools();
  const defaults = defaultTools();
  let prefs: LibraryPrefs = loadPrefs();
  const locked = loadLocked();
  let toolsTouched = false;
  let prefsTouched = false;
  let lockedTouched = false;
  for (const [name, value] of changes) {
    if (name.startsWith(LOCKED_PREFIX)) {
      const id = name.slice(LOCKED_PREFIX.length);
      if (id.length === 0 || id.length > MAX_ID_LENGTH) continue;
      if (value === "true") locked.add(id);
      else locked.delete(id);
      lockedTouched = true;
      continue;
    }
    if (name in PRESETS) {
      const tool = PRESETS[name as keyof typeof PRESETS];
      const preset = value === null ? defaults[tool] : decodePreset(value, defaults[tool]);
      if (preset) {
        tools[tool] = preset;
        toolsTouched = true;
      }
      continue;
    }
    toolsTouched = applyTool(tools, defaults, name, value) || toolsTouched;
    const next = applyLibrary(prefs, name, value);
    if (next !== prefs) {
      prefs = next;
      prefsTouched = true;
    }
    if (name === "notebooks.pageFlow") saveFlow(value === "horizontal" ? "horizontal" : "vertical");
  }
  // Every value passes the same checks as one read back from storage.
  if (toolsTouched) storeTools(restoreTools(JSON.parse(JSON.stringify(tools)) as unknown));
  if (prefsTouched) savePrefs(prefs);
  if (lockedTouched) saveLocked(locked);
}

function applyTool(tools: ToolState, defaults: ToolState, name: string, value: string | null): boolean {
  switch (name) {
    case "tools.textFont":
      tools.textFont = value ?? defaults.textFont;
      return true;
    case "tools.shapeKind": {
      const kind = value === null ? defaults.shapeKind : SHAPE_KINDS[(whole(value) ?? 0) - 1];
      if (!kind) return false;
      tools.shapeKind = kind;
      return true;
    }
    case "tools.shapeLook":
    case "tools.arrowLook": {
      const key = name === "tools.shapeLook" ? "shapeLook" : "arrowLook";
      const look = value === null ? defaults[key] : decodeLook(value, defaults[key]);
      if (!look) return false;
      tools[key] = look;
      return true;
    }
    case "tools.arrowKind": {
      const ids = value === null ? null : value.split(",").map(whole);
      tools.arrowType = ids ? (LINE_TYPES[ids[0] ?? -1] ?? defaults.arrowType) : defaults.arrowType;
      tools.arrowStart = ids ? (LINE_HEADS[ids[1] ?? -1] ?? defaults.arrowStart) : defaults.arrowStart;
      tools.arrowEnd = ids ? (LINE_HEADS[ids[2] ?? -1] ?? defaults.arrowEnd) : defaults.arrowEnd;
      return true;
    }
    case "tools.eraserMode":
      tools.eraserMode = ERASER_MODES.find((mode) => mode === value) ?? defaults.eraserMode;
      return true;
    case "tools.eraserSize": {
      const index = value === null ? defaults.eraserIndex : whole(value);
      if (index === null) return false;
      tools.eraserIndex = Math.min(Math.max(index, 0), ERASER_RADII.length - 1);
      return true;
    }
    case "tools.fingers":
      tools.fingerMode = FINGER_MODES.find((mode) => mode === value) ?? defaults.fingerMode;
      return true;
    default:
      return false;
  }
}

function applyLibrary(prefs: LibraryPrefs, name: string, value: string | null): LibraryPrefs {
  const flag = (fallback: boolean) => (value === "true" ? true : value === "false" ? false : value === null ? fallback : null);
  switch (name) {
    case "library.sort":
      return { ...prefs, sort: value === null ? DEFAULT_PREFS.sort : (LIBRARY_SORTS.find((sort): sort is LibrarySort => sort === value) ?? prefs.sort) };
    case "library.newPaper":
      return { ...prefs, paper: { ...prefs.paper, template: PAPER_TEMPLATES.find((t) => t === value) ?? DEFAULT_PREFS.paper.template } };
    case "library.newTone":
      return { ...prefs, paper: { ...prefs.paper, tone: PAPER_TONES.find((t) => t === value) ?? DEFAULT_PREFS.paper.tone } };
    case "library.newLandscape": {
      const landscape = flag(DEFAULT_PREFS.landscape);
      return landscape === null ? prefs : { ...prefs, landscape };
    }
    case "library.newLetter": {
      const letterSize = flag(DEFAULT_PREFS.letterSize);
      return letterSize === null ? prefs : { ...prefs, letterSize };
    }
    case "library.newCover": {
      const cover = value === null ? DEFAULT_PREFS.cover : whole(value);
      return cover === null || cover < 0 ? prefs : { ...prefs, cover };
    }
    default:
      return prefs;
  }
}

// ---- Recording and announcing -------------------------------------------------------------------

type Recorder = (changes: Map<string, string | null>) => void;
let recorder: Recorder | null = null;
const arrivals = new Set<() => void>();

/** Where the person's changes to settings that sync are recorded: the library store, at start. */
export function setSettingsRecorder(record: Recorder | null): void {
  recorder = record;
}

/**
 * Makes a change to settings, and tells the recorder which of those that
 * sync it changed, null meaning back to the default.
 */
export function changingSettings<T>(change: () => T): T {
  const before = syncedValues();
  const result = change();
  const after = syncedValues();
  const changed = new Map<string, string | null>();
  for (const name of new Set([...before.keys(), ...after.keys()])) {
    if (before.get(name) !== after.get(name)) changed.set(name, after.get(name) ?? null);
  }
  if (changed.size > 0) recorder?.(changed);
  return result;
}

/** Tells `listener` when settings arrive from another device, so a screen can read them again. */
export function onSettingsArrived(listener: () => void): () => void {
  arrivals.add(listener);
  return () => arrivals.delete(listener);
}

export function announceSettings(): void {
  for (const listener of [...arrivals]) listener();
}

import { TEXT_FONTS } from "../ink/text";
import { MAX_BRUSH_SIZE, MIN_BRUSH_SIZE, brushSpec, type BrushKind, type BrushSpec } from "../model/brush";
import type { TextAlign } from "../model/pageFile";
import {
  FILL_STYLES,
  LINE_HEADS,
  LINE_TYPES,
  MAX_ROUGHNESS,
  STROKE_STYLES,
  saneStyle,
  vectorStyle,
  type FillStyle,
  type LineHead,
  type LineType,
  type StrokeStyle,
  type VectorStyle,
} from "../model/vector";
import { browserStorage } from "./storage";

/*
 * Everything about the tools that can be changed, as Android's `ToolState`
 * (`editor/Tools.kt`) holds it, with the same starting inks, widths and
 * looks (`Defaults`), and kept between visits as Android's `SettingsStore`
 * keeps it: on the web, in this browser's storage under `bansho.tools`.
 */

/**
 * What can be in hand. The lasso picks things up; `hand` is nothing held, when
 * a finger, a pen and a mouse all move the page, as every notebook opens; the
 * rest put something on the page or take it away.
 */
export type Tool = BrushKind | "eraser" | "lasso" | "shape" | "text" | "arrow" | "hand";
export const TOOLS: readonly Tool[] = ["pen", "ballpoint", "highlighter", "eraser", "lasso", "shape", "text", "arrow", "hand"];

/** True for the tools that put ink on the page and so have a colour and a width. */
export function hasInk(tool: Tool): boolean {
  return tool === "pen" || tool === "ballpoint" || tool === "highlighter" || tool === "shape" || tool === "arrow";
}

/** True for the tools that draw shapes and lines with a style rather than ink. */
export function drawsVectors(tool: Tool): tool is "shape" | "arrow" {
  return tool === "shape" || tool === "arrow";
}

/**
 * What the shape tool draws, in the order Android's `ShapeKind` lists them:
 * a line and an arrow, then the shapes drawn in a box.
 */
export type ShapeKind = "line" | "arrow" | "rectangle" | "ellipse" | "triangle" | "diamond";
export const SHAPE_KINDS: readonly ShapeKind[] = ["line", "arrow", "rectangle", "ellipse", "triangle", "diamond"];

/** Whether touching a stroke takes all of it, or only the part under the eraser. */
export type EraserMode = "stroke" | "precise";
export const ERASER_MODES: readonly EraserMode[] = ["stroke", "precise"];

/** What a finger does on the page: draw until a pen is used once, always draw, or only move the page. */
export type FingerMode = "auto" | "draw" | "navigate";
export const FINGER_MODES: readonly FingerMode[] = ["auto", "draw", "navigate"];

/** The colours and widths one tool keeps at hand, and which of each is picked. Both lists can be edited in place. */
export interface InkPreset {
  colors: readonly number[];
  colorIndex: number;
  sizes: readonly number[];
  sizeIndex: number;
}

/** How new words are set, beyond their font, size and colour: the web's text bar keeps these. */
export interface TextLook {
  bold: boolean;
  italic: boolean;
  underline: boolean;
  strike: boolean;
  align: TextAlign;
}

/** How new shapes or lines look: a whole style, its outline colour and width taken from the tool's preset. */
export type VectorLook = VectorStyle;

const INK_BLACK = 0xff1c2120;
const INK_BLUE = 0xff27479b;
const INK_RED = 0xffc2382e;
const INK_GREEN = 0xff1f7a54;
const CHALK_WHITE = 0xfff6f4ea;
const INK_ORANGE = 0xffe2742b;
const INK_YELLOW = 0xfff2c94c;
const INK_PURPLE = 0xff6e52df;
const INK_MAGENTA = 0xffcf4a8f;
const INK_GREY = 0xff929292;
const INK_WHITE = 0xffffffff;

/** Thin, bold and extra bold, in page points: the three widths of shapes and arrows. */
const VECTOR_WIDTHS: readonly number[] = [1, 2, 4];

/**
 * The ten inks a pen keeps at hand, in the order the tray shows them:
 * the warm colours, the cool ones, then grey, black and white.
 */
const INKS: readonly number[] = [INK_RED, INK_ORANGE, INK_YELLOW, INK_GREEN, INK_BLUE, INK_PURPLE, INK_MAGENTA, INK_GREY, INK_BLACK, INK_WHITE];
const BLUE = 4;
const BLACK = 8;

/** Starting colours and widths, Android's `Defaults`. Colours are opaque ARGB. */
export const DEFAULTS = {
  INK_BLACK,
  INK_BLUE,
  INK_RED,
  INK_GREEN,
  INK_ORANGE,
  INK_YELLOW,
  INK_PURPLE,
  INK_MAGENTA,
  INK_GREY,
  INK_WHITE,
  CHALK_WHITE,
  VECTOR_WIDTHS,
  PEN: { colors: INKS, colorIndex: BLACK, sizes: [0.6, 1.0, 1.4, 2.0, 2.8, 4.0], sizeIndex: 2 } as InkPreset,
  BALLPOINT: { colors: INKS, colorIndex: BLUE, sizes: [0.4, 0.7, 1.0, 1.4, 2.0, 2.8], sizeIndex: 2 } as InkPreset,
  HIGHLIGHTER: {
    colors: [0xffff9c7a, 0xffffc25c, 0xffffdf3d, 0xff8ee06c, 0xff7cc8ff, 0xffe7a3f0, 0xffff93b8, 0xffb9c4d0, 0xffc9e86a, 0xff7be0c3],
    colorIndex: 2,
    sizes: [8, 12, 16, 20, 26, 32],
    sizeIndex: 2,
  } as InkPreset,
  /** Shapes come in three widths, as on a whiteboard: thin, bold and extra bold. */
  SHAPE: { colors: INKS, colorIndex: BLACK, sizes: VECTOR_WIDTHS, sizeIndex: 1 } as InkPreset,
  ARROW: { colors: INKS, colorIndex: BLACK, sizes: VECTOR_WIDTHS, sizeIndex: 1 } as InkPreset,
  /** Letter sizes in page points: from a small note to a heading. */
  TEXT: { colors: INKS, colorIndex: BLACK, sizes: [12, 16, 20, 26, 34, 44], sizeIndex: 1 } as InkPreset,
  /** How new shapes look at first: sketched by a steady hand, with round corners. */
  SHAPE_LOOK: vectorStyle(INK_BLACK, { roughness: 1, roundEdges: true }),
  ARROW_LOOK: vectorStyle(INK_BLACK, { roughness: 1 }),
  /** The backgrounds a shape can have: none, and five light washes. */
  BACKGROUNDS: [0, 0xffffc9c9, 0xffb2f2bb, 0xffa5d8ff, 0xffffec99, 0xffd0bfff] as readonly number[],
  /** The wider palette offered when a colour slot is edited, as rows of five. */
  PALETTE: [
    INK_BLACK, 0xff55605c, 0xff8d9893, 0xffc9d0cb, CHALK_WHITE,
    0xff7a1f1a, INK_RED, 0xffe2674b, 0xfff09a3e, 0xfff2c94c,
    0xff14523a, INK_GREEN, 0xff4fa56b, 0xff8ec26a, 0xffc6d96b,
    0xff16305f, INK_BLUE, 0xff3f7fc4, 0xff5fb3d9, 0xff8ad3d0,
    0xff5a2a4a, 0xff9c3b6b, 0xffd0608f, 0xff8a5a3c, 0xffb98a5e,
  ] as readonly number[],
  /** Palette for highlighters: light, clear colours that multiply well over text. */
  HIGHLIGHT_PALETTE: [
    0xffffdf3d, 0xffffc25c, 0xffff9c7a, 0xffff93b8, 0xffe7a3f0,
    0xffc9e86a, 0xff8ee06c, 0xff7be0c3, 0xff7cc8ff, 0xffb9c4d0,
  ] as readonly number[],
} as const;

/** The backgrounds a shape can have: none, and five light washes, as on Android. */
export const BACKGROUNDS: readonly number[] = DEFAULTS.BACKGROUNDS;

/** Eraser radii in page points: small, medium, large. */
export const ERASER_RADII = [5, 10, 20] as const;

/** The finest and widest each tool may be set to on its card, in page points; letter sizes for text. */
export function sizeRange(tool: Tool): { min: number; max: number } {
  switch (tool) {
    case "highlighter":
      return { min: 4, max: 36 };
    case "shape":
      return { min: 0.4, max: 8 };
    case "ballpoint":
      return { min: 0.3, max: 5 };
    case "text":
      return { min: 8, max: 96 };
    default:
      return { min: 0.3, max: 6 };
  }
}

/** Everything about the tools that the user can change, as Android's `ToolState`. Saved between visits, all but the tool in hand. */
export interface ToolState {
  tool: Tool;
  pen: InkPreset;
  ballpoint: InkPreset;
  highlighter: InkPreset;
  /** The shape tool's colours and its three widths: thin, bold and extra bold. */
  shape: InkPreset;
  /** The text tool's colours, and its letter sizes in page points. */
  text: InkPreset;
  shapeKind: ShapeKind;
  /** Arrows and lines from the arrows card: their colours and widths. */
  arrow: InkPreset;
  /** How new shapes look, beyond their colour and width. */
  shapeLook: VectorLook;
  /** How new arrows look, beyond their colour and width. */
  arrowLook: VectorLook;
  arrowType: LineType;
  arrowStart: LineHead;
  arrowEnd: LineHead;
  eraserMode: EraserMode;
  /** Which of `ERASER_RADII` the eraser is: Android's `eraserSizeIndex`. */
  eraserIndex: number;
  fingerMode: FingerMode;
  /** Whether a pen has been used on this device: from then on, in `auto`, fingers move the page. */
  stylusSeen: boolean;
  /** The font new boxes of words are set in: an id from `TEXT_FONTS`, empty for the plain sans. */
  textFont: string;
  /** How new words are set beyond their font: the web's text bar. */
  textLook: TextLook;
}

function copyPreset(preset: InkPreset): InkPreset {
  return { colors: [...preset.colors], colorIndex: preset.colorIndex, sizes: [...preset.sizes], sizeIndex: preset.sizeIndex };
}

export function defaultTools(): ToolState {
  return {
    // A notebook opens with nothing in hand, to be read and moved about in before anything is written.
    tool: "hand",
    pen: copyPreset(DEFAULTS.PEN),
    ballpoint: copyPreset(DEFAULTS.BALLPOINT),
    highlighter: copyPreset(DEFAULTS.HIGHLIGHTER),
    shape: copyPreset(DEFAULTS.SHAPE),
    text: copyPreset(DEFAULTS.TEXT),
    shapeKind: "rectangle",
    arrow: copyPreset(DEFAULTS.ARROW),
    shapeLook: { ...DEFAULTS.SHAPE_LOOK },
    arrowLook: { ...DEFAULTS.ARROW_LOOK },
    arrowType: "straight",
    arrowStart: "none",
    arrowEnd: "arrow",
    eraserMode: "stroke",
    eraserIndex: 1,
    fingerMode: "auto",
    stylusSeen: false,
    textFont: "",
    textLook: { bold: false, italic: false, underline: false, strike: false, align: "start" },
  };
}

// ---- The presets ---------------------------------------------------------------------------

export function colorOf(preset: InkPreset): number {
  return preset.colors[clampIndex(preset.colorIndex, preset.colors.length)]!;
}

export function sizeOf(preset: InkPreset): number {
  return preset.sizes[clampIndex(preset.sizeIndex, preset.sizes.length)]!;
}

/** The preset a tool keeps, or null for the eraser and the lasso. */
export function presetOf(tools: ToolState, tool: Tool): InkPreset | null {
  switch (tool) {
    case "pen":
    case "ballpoint":
    case "highlighter":
    case "shape":
    case "text":
    case "arrow":
      return tools[tool];
    default:
      return null;
  }
}

/** Puts `preset` in the tool's place; the eraser and the lasso have none. */
export function setPreset(tools: ToolState, tool: Tool, preset: InkPreset): void {
  switch (tool) {
    case "pen":
    case "ballpoint":
    case "highlighter":
    case "shape":
    case "text":
    case "arrow":
      tools[tool] = preset;
  }
}

/** The preset with the colour at `index` swapped for `argb`, and that slot picked. */
export function withColorAt(preset: InkPreset, index: number, argb: number): InkPreset {
  const colors = [...preset.colors];
  colors[index] = opaque(argb);
  return { ...preset, colors, colorIndex: index };
}

/** The preset with the size at `index` set to `size`, and that size picked. */
export function withSizeAt(preset: InkPreset, index: number, size: number): InkPreset {
  const sizes = [...preset.sizes];
  sizes[index] = size;
  return { ...preset, sizes, sizeIndex: index };
}

/** Eraser radius in page points. */
export function eraserRadius(tools: ToolState): number {
  return ERASER_RADII[clampIndex(tools.eraserIndex, ERASER_RADII.length)]!;
}

/** The brush the pen in hand draws with. */
export function brushOf(tools: ToolState, kind: BrushKind): BrushSpec {
  const preset = tools[kind];
  return brushSpec(kind, colorOf(preset), Math.min(Math.max(sizeOf(preset), MIN_BRUSH_SIZE), MAX_BRUSH_SIZE));
}

/** The whole look of what the shape tool or the arrow tool draws next. */
export function vectorStyleOf(tools: ToolState, tool: "shape" | "arrow"): VectorStyle {
  const preset = tool === "arrow" ? tools.arrow : tools.shape;
  const look = tool === "arrow" ? tools.arrowLook : tools.shapeLook;
  return saneStyle({ ...look, strokeColor: colorOf(preset), strokeWidth: sizeOf(preset) });
}

/** Whether a finger on the page draws with the tool in hand: until a pen has been used, in `auto`. */
export function fingerDraws(tools: ToolState, penSeen: boolean = tools.stylusSeen): boolean {
  return tools.fingerMode === "draw" || (tools.fingerMode === "auto" && !penSeen);
}

/** `0xAARRGGBB` as `#rrggbb`. */
export function hexColor(argb: number): string {
  return `#${(argb & 0xffffff).toString(16).padStart(6, "0")}`;
}

// ---- Keeping them ---------------------------------------------------------------------------

/** Where this browser keeps the tools. */
export const TOOLS_KEY = "bansho.tools";

/** The tools as they were last left in this browser, or the defaults. */
export function loadStoredTools(storage: Pick<Storage, "getItem"> | null = browserStorage()): ToolState {
  try {
    const text = storage?.getItem(TOOLS_KEY);
    return restoreTools(text ? (JSON.parse(text) as unknown) : null);
  } catch {
    return defaultTools();
  }
}

/** Keeps the tools in this browser. Losing them loses nothing written, so a full or refused storage is let be. */
export function storeTools(tools: ToolState, storage: Pick<Storage, "setItem"> | null = browserStorage()): void {
  try {
    const { tool: _held, ...kept } = tools;
    storage?.setItem(TOOLS_KEY, JSON.stringify(kept));
  } catch {
    // The tools are a convenience.
  }
}

/**
 * Tools as they were saved, where each part still makes sense, and the
 * defaults for anything else: a damaged or hand-edited record never breaks
 * the tray, as Android's `SettingsStore` reads its file.
 */
export function restoreTools(saved: unknown): ToolState {
  const tools = defaultTools();
  if (!isRecord(saved)) return tools;
  for (const tool of ["pen", "ballpoint", "highlighter", "shape", "arrow", "text"] as const) {
    tools[tool] = restorePreset(saved[tool], tools[tool], tool);
  }
  if (SHAPE_KINDS.includes(saved.shapeKind as ShapeKind)) tools.shapeKind = saved.shapeKind as ShapeKind;
  tools.shapeLook = restoreLook(saved.shapeLook, tools.shapeLook);
  tools.arrowLook = restoreLook(saved.arrowLook, tools.arrowLook);
  if (LINE_TYPES.includes(saved.arrowType as LineType)) tools.arrowType = saved.arrowType as LineType;
  if (LINE_HEADS.includes(saved.arrowStart as LineHead)) tools.arrowStart = saved.arrowStart as LineHead;
  if (LINE_HEADS.includes(saved.arrowEnd as LineHead)) tools.arrowEnd = saved.arrowEnd as LineHead;
  if (ERASER_MODES.includes(saved.eraserMode as EraserMode)) tools.eraserMode = saved.eraserMode as EraserMode;
  const eraser = saved.eraserIndex ?? saved.eraserSizeIndex;
  if (isIndex(eraser, ERASER_RADII.length)) tools.eraserIndex = eraser;
  if (FINGER_MODES.includes(saved.fingerMode as FingerMode)) tools.fingerMode = saved.fingerMode as FingerMode;
  if (typeof saved.stylusSeen === "boolean") tools.stylusSeen = saved.stylusSeen;
  // Only a font the app carries; any other is the plain sans, as Android's `TextFonts.known`.
  if (typeof saved.textFont === "string" && TEXT_FONTS.some((font) => font.id === saved.textFont)) tools.textFont = saved.textFont;
  if (isRecord(saved.textLook)) {
    const look = saved.textLook;
    for (const key of ["bold", "italic", "underline", "strike"] as const) {
      if (typeof look[key] === "boolean") tools.textLook[key] = look[key];
    }
    if (look.align === "start" || look.align === "center" || look.align === "end") tools.textLook.align = look.align;
  }
  return tools;
}

/**
 * A preset as saved: its colours and sizes only when there are as many as
 * the tool keeps and each is one it can use, its picks only when they point
 * at one of them.
 */
function restorePreset(saved: unknown, fallback: InkPreset, tool: Tool): InkPreset {
  if (!isRecord(saved)) return fallback;
  const preset = copyPreset(fallback);
  const colors = saved.colors;
  if (Array.isArray(colors) && colors.length === fallback.colors.length && colors.every(isColor)) {
    preset.colors = colors.map((argb: number) => opaque(argb));
  }
  const sizes = saved.sizes;
  const range = sizeRange(tool);
  const lowest = Math.min(range.min, ...fallback.sizes);
  const highest = Math.max(range.max, ...fallback.sizes);
  if (
    Array.isArray(sizes) &&
    sizes.length === fallback.sizes.length &&
    sizes.every((size) => typeof size === "number" && Number.isFinite(size) && size >= lowest && size <= highest)
  ) {
    preset.sizes = [...(sizes as number[])];
  }
  if (isIndex(saved.colorIndex, preset.colors.length)) preset.colorIndex = saved.colorIndex;
  if (isIndex(saved.sizeIndex, preset.sizes.length)) preset.sizeIndex = saved.sizeIndex;
  return preset;
}

function restoreLook(saved: unknown, fallback: VectorLook): VectorLook {
  if (!isRecord(saved)) return fallback;
  return saneStyle({
    strokeColor: isColor(saved.strokeColor) ? opaque(saved.strokeColor) : fallback.strokeColor,
    fillColor: isColor(saved.fillColor) ? saved.fillColor >>> 0 : fallback.fillColor,
    fillStyle: FILL_STYLES.includes(saved.fillStyle as FillStyle) ? (saved.fillStyle as FillStyle) : fallback.fillStyle,
    strokeWidth: typeof saved.strokeWidth === "number" && Number.isFinite(saved.strokeWidth) ? saved.strokeWidth : fallback.strokeWidth,
    strokeStyle: STROKE_STYLES.includes(saved.strokeStyle as StrokeStyle) ? (saved.strokeStyle as StrokeStyle) : fallback.strokeStyle,
    roughness: isIndex(saved.roughness, MAX_ROUGHNESS + 1) ? saved.roughness : fallback.roughness,
    roundEdges: typeof saved.roundEdges === "boolean" ? saved.roundEdges : fallback.roundEdges,
    opacity: isIndex(saved.opacity, 101) ? saved.opacity : fallback.opacity,
  });
}

function opaque(argb: number): number {
  return (argb | 0xff000000) >>> 0;
}

function isColor(value: unknown): value is number {
  return Number.isInteger(value) && (value as number) >= 0 && (value as number) <= 0xffffffff;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isIndex(value: unknown, length: number): value is number {
  return Number.isInteger(value) && (value as number) >= 0 && (value as number) < length;
}

function clampIndex(index: number, length: number): number {
  return Math.min(Math.max(Number.isInteger(index) ? index : 0, 0), length - 1);
}

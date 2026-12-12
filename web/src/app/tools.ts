import { brushSpec, type BrushKind, type BrushSpec } from "../model/brush";
import type { TextAlign } from "../model/pageFile";
import {
  FILL_STYLES,
  LINE_HEADS,
  LINE_TYPES,
  STROKE_STYLES,
  saneStyle,
  type FillStyle,
  type LineHead,
  type LineType,
  type StrokeStyle,
  type VectorStyle,
} from "../model/vector";

/** What can be in hand. The lasso picks things up; the rest put something on the page or take it away. */
export type Tool = BrushKind | "eraser" | "lasso" | "shape" | "text" | "arrow";
export const TOOLS: readonly Tool[] = ["pen", "ballpoint", "highlighter", "eraser", "lasso", "shape", "text", "arrow"];

/** The shapes the shape tool draws; a line is the arrow tool's. */
export type ShapeKind = "rectangle" | "diamond" | "ellipse" | "triangle";
export const SHAPE_KINDS: readonly ShapeKind[] = ["rectangle", "diamond", "ellipse", "triangle"];

/** Whether touching a stroke takes all of it, or only the part under the eraser. */
export type EraserMode = "stroke" | "precise";

/** What a finger does on the page: draw until a pen is used once, always draw, or only move the page. */
export type FingerMode = "auto" | "draw" | "navigate";
export const FINGER_MODES: readonly FingerMode[] = ["auto", "draw", "navigate"];

export interface InkPreset {
  readonly colors: readonly number[];
  colorIndex: number;
  readonly sizes: readonly number[];
  sizeIndex: number;
}

/** How new words are set, beyond their font, size and colour. */
export interface TextLook {
  bold: boolean;
  italic: boolean;
  underline: boolean;
  strike: boolean;
  align: TextAlign;
}

/** How new shapes or lines look, beyond their colour and width. */
export interface VectorLook {
  fillColor: number;
  fillStyle: FillStyle;
  strokeStyle: StrokeStyle;
  roughness: number;
  roundEdges: boolean;
}

const INK_BLACK = 0xff1c2120;
const INK_BLUE = 0xff27479b;
const INK_RED = 0xffc2382e;
const INK_GREEN = 0xff1f7a54;
const INK_ORANGE = 0xffe2742b;
const INK_YELLOW = 0xfff2c94c;
const INK_PURPLE = 0xff6e52df;
const INK_MAGENTA = 0xffcf4a8f;
const INK_GREY = 0xff929292;
const INK_WHITE = 0xffffffff;

/**
 * The ten inks a pen keeps at hand, in the order Android's tray shows them:
 * the warm colours, the cool ones, then grey, black and white.
 */
const INKS = [INK_RED, INK_ORANGE, INK_YELLOW, INK_GREEN, INK_BLUE, INK_PURPLE, INK_MAGENTA, INK_GREY, INK_BLACK, INK_WHITE];
const BLUE = 4;
const BLACK = 8;

/** Light, clear colours that multiply well over writing. */
const HIGHLIGHTS = [
  0xffff9c7a, 0xffffc25c, 0xffffdf3d, 0xff8ee06c, 0xff7cc8ff, 0xffe7a3f0, 0xffff93b8, 0xffb9c4d0, 0xffc9e86a, 0xff7be0c3,
];

/** The backgrounds a shape can have: none, and five light washes, as on Android. */
export const BACKGROUNDS: readonly number[] = [0, 0xffffc9c9, 0xffb2f2bb, 0xffa5d8ff, 0xffffec99, 0xffd0bfff];

/** Eraser radii in page points: small, medium, large. */
export const ERASER_RADII = [5, 10, 20] as const;

/** What is in hand and how each tool is set: the same starting inks, widths and looks as Android's. */
export interface ToolState {
  tool: Tool;
  pen: InkPreset;
  ballpoint: InkPreset;
  highlighter: InkPreset;
  /** The shape tool's colours and its three widths: thin, bold and extra bold. */
  shape: InkPreset;
  /** The arrow tool's colours and widths. */
  arrow: InkPreset;
  /** The text tool's colours, and its letter sizes in page points. */
  text: InkPreset;
  shapeKind: ShapeKind;
  shapeLook: VectorLook;
  arrowLook: VectorLook;
  arrowType: LineType;
  arrowStart: LineHead;
  arrowEnd: LineHead;
  textFont: string;
  textLook: TextLook;
  eraserIndex: number;
  eraserMode: EraserMode;
  fingerMode: FingerMode;
}

export function defaultTools(): ToolState {
  return {
    tool: "pen",
    pen: { colors: INKS, colorIndex: BLACK, sizes: [0.6, 1.0, 1.4, 2.0, 2.8, 4.0], sizeIndex: 2 },
    ballpoint: { colors: INKS, colorIndex: BLUE, sizes: [0.4, 0.7, 1.0, 1.4, 2.0, 2.8], sizeIndex: 2 },
    highlighter: { colors: HIGHLIGHTS, colorIndex: 2, sizes: [8, 12, 16, 20, 26, 32], sizeIndex: 2 },
    shape: { colors: INKS, colorIndex: BLACK, sizes: [1, 2, 4], sizeIndex: 1 },
    arrow: { colors: INKS, colorIndex: BLACK, sizes: [1, 2, 4], sizeIndex: 1 },
    text: { colors: INKS, colorIndex: BLACK, sizes: [12, 16, 20, 26, 34, 44], sizeIndex: 1 },
    shapeKind: "rectangle",
    // Sketched by a steady hand; shapes with round corners.
    shapeLook: { fillColor: 0, fillStyle: "solid", strokeStyle: "solid", roughness: 1, roundEdges: true },
    arrowLook: { fillColor: 0, fillStyle: "solid", strokeStyle: "solid", roughness: 1, roundEdges: false },
    arrowType: "straight",
    arrowStart: "none",
    arrowEnd: "arrow",
    textFont: "",
    textLook: { bold: false, italic: false, underline: false, strike: false, align: "start" },
    eraserIndex: 1,
    eraserMode: "stroke",
    fingerMode: "auto",
  };
}

/** Tools as they were saved, where they still make sense; the defaults for anything else. */
export function restoreTools(saved: unknown): ToolState {
  const tools = defaultTools();
  if (!isRecord(saved)) return tools;
  if (TOOLS.includes(saved.tool as Tool)) tools.tool = saved.tool as Tool;
  for (const kind of ["pen", "ballpoint", "highlighter", "shape", "arrow", "text"] as const) {
    const preset = saved[kind];
    if (!isRecord(preset)) continue;
    if (isIndex(preset.colorIndex, tools[kind].colors.length)) tools[kind].colorIndex = preset.colorIndex;
    if (isIndex(preset.sizeIndex, tools[kind].sizes.length)) tools[kind].sizeIndex = preset.sizeIndex;
  }
  if (SHAPE_KINDS.includes(saved.shapeKind as ShapeKind)) tools.shapeKind = saved.shapeKind as ShapeKind;
  tools.shapeLook = restoreLook(saved.shapeLook, tools.shapeLook);
  tools.arrowLook = restoreLook(saved.arrowLook, tools.arrowLook);
  if (LINE_TYPES.includes(saved.arrowType as LineType)) tools.arrowType = saved.arrowType as LineType;
  if (LINE_HEADS.includes(saved.arrowStart as LineHead)) tools.arrowStart = saved.arrowStart as LineHead;
  if (LINE_HEADS.includes(saved.arrowEnd as LineHead)) tools.arrowEnd = saved.arrowEnd as LineHead;
  if (typeof saved.textFont === "string" && saved.textFont.length <= 40) tools.textFont = saved.textFont;
  if (isRecord(saved.textLook)) {
    const look = saved.textLook;
    for (const key of ["bold", "italic", "underline", "strike"] as const) {
      if (typeof look[key] === "boolean") tools.textLook[key] = look[key];
    }
    if (look.align === "start" || look.align === "center" || look.align === "end") tools.textLook.align = look.align;
  }
  if (isIndex(saved.eraserIndex, ERASER_RADII.length)) tools.eraserIndex = saved.eraserIndex;
  if (saved.eraserMode === "stroke" || saved.eraserMode === "precise") tools.eraserMode = saved.eraserMode;
  if (FINGER_MODES.includes(saved.fingerMode as FingerMode)) tools.fingerMode = saved.fingerMode as FingerMode;
  return tools;
}

function restoreLook(saved: unknown, fallback: VectorLook): VectorLook {
  if (!isRecord(saved)) return fallback;
  return {
    fillColor: BACKGROUNDS.includes(saved.fillColor as number) ? (saved.fillColor as number) : fallback.fillColor,
    fillStyle: FILL_STYLES.includes(saved.fillStyle as FillStyle) ? (saved.fillStyle as FillStyle) : fallback.fillStyle,
    strokeStyle: STROKE_STYLES.includes(saved.strokeStyle as StrokeStyle) ? (saved.strokeStyle as StrokeStyle) : fallback.strokeStyle,
    roughness: isIndex(saved.roughness, 3) ? saved.roughness : fallback.roughness,
    roundEdges: typeof saved.roundEdges === "boolean" ? saved.roundEdges : fallback.roundEdges,
  };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isIndex(value: unknown, length: number): value is number {
  return Number.isInteger(value) && (value as number) >= 0 && (value as number) < length;
}

export function colorOf(preset: InkPreset): number {
  return preset.colors[preset.colorIndex]!;
}

export function sizeOf(preset: InkPreset): number {
  return preset.sizes[preset.sizeIndex]!;
}

/** The brush the pen in hand draws with. */
export function brushOf(tools: ToolState, kind: BrushKind): BrushSpec {
  const preset = tools[kind];
  return brushSpec(kind, colorOf(preset), sizeOf(preset));
}

/** The whole look of what the shape tool or the arrow tool draws next. */
export function vectorStyleOf(tools: ToolState, tool: "shape" | "arrow"): VectorStyle {
  const preset = tool === "arrow" ? tools.arrow : tools.shape;
  const look = tool === "arrow" ? tools.arrowLook : tools.shapeLook;
  return saneStyle({ ...look, strokeColor: colorOf(preset), strokeWidth: sizeOf(preset), opacity: 100 });
}

/** Whether a finger on the page draws with the tool in hand, given whether a pen has been used yet. */
export function fingerDraws(tools: ToolState, penSeen: boolean): boolean {
  return tools.fingerMode === "draw" || (tools.fingerMode === "auto" && !penSeen);
}

/** `0xAARRGGBB` as `#rrggbb`. */
export function hexColor(argb: number): string {
  return `#${(argb & 0xffffff).toString(16).padStart(6, "0")}`;
}

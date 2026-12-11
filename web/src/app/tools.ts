import { brushSpec, type BrushKind, type BrushSpec } from "../model/brush";

export type Tool = BrushKind | "eraser";

export interface InkPreset {
  readonly colors: readonly number[];
  colorIndex: number;
  readonly sizes: readonly number[];
  sizeIndex: number;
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

/** Light, clear colours that multiply well over writing. */
const HIGHLIGHTS = [
  0xffff9c7a, 0xffffc25c, 0xffffdf3d, 0xff8ee06c, 0xff7cc8ff, 0xffe7a3f0, 0xffff93b8, 0xffb9c4d0, 0xffc9e86a, 0xff7be0c3,
];

/** Eraser radii in page points: small, medium, large. */
export const ERASER_RADII = [5, 10, 20] as const;

/** What is in hand and how each pen is set: the same starting inks and widths as Android's. */
export interface ToolState {
  tool: Tool;
  pen: InkPreset;
  ballpoint: InkPreset;
  highlighter: InkPreset;
  eraserIndex: number;
}

export function defaultTools(): ToolState {
  return {
    tool: "pen",
    pen: { colors: INKS, colorIndex: 8, sizes: [0.6, 1.0, 1.4, 2.0, 2.8, 4.0], sizeIndex: 2 },
    ballpoint: { colors: INKS, colorIndex: 4, sizes: [0.4, 0.7, 1.0, 1.4, 2.0, 2.8], sizeIndex: 2 },
    highlighter: { colors: HIGHLIGHTS, colorIndex: 2, sizes: [8, 12, 16, 20, 26, 32], sizeIndex: 2 },
    eraserIndex: 1,
  };
}

/** Tools as they were saved, where they still make sense; the defaults for anything else. */
export function restoreTools(saved: unknown): ToolState {
  const tools = defaultTools();
  if (typeof saved !== "object" || saved === null) return tools;
  const record = saved as Record<string, unknown>;
  if (record.tool === "pen" || record.tool === "ballpoint" || record.tool === "highlighter" || record.tool === "eraser") {
    tools.tool = record.tool;
  }
  for (const kind of ["pen", "ballpoint", "highlighter"] as const) {
    const preset = record[kind] as Record<string, unknown> | undefined;
    if (!preset) continue;
    if (isIndex(preset.colorIndex, tools[kind].colors.length)) tools[kind].colorIndex = preset.colorIndex;
    if (isIndex(preset.sizeIndex, tools[kind].sizes.length)) tools[kind].sizeIndex = preset.sizeIndex;
  }
  if (isIndex(record.eraserIndex, ERASER_RADII.length)) tools.eraserIndex = record.eraserIndex;
  return tools;
}

function isIndex(value: unknown, length: number): value is number {
  return Number.isInteger(value) && (value as number) >= 0 && (value as number) < length;
}

/** The brush the pen in hand draws with. */
export function brushOf(tools: ToolState, kind: BrushKind): BrushSpec {
  const preset = tools[kind];
  return brushSpec(kind, preset.colors[preset.colorIndex]!, preset.sizes[preset.sizeIndex]!);
}

/** `0xAARRGGBB` as `#rrggbb`. */
export function hexColor(argb: number): string {
  return `#${(argb & 0xffffff).toString(16).padStart(6, "0")}`;
}

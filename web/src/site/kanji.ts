/*
 * The few kanji the homepage writes, stroke by stroke in the order a hand
 * writes them: 板書, which is Bansho's name, and 木, a tree, which grows into
 * woods and a forest on one of its pages.
 */

import { drawStroke } from "../ink/draw";
import type { StrokeElement } from "../model/pageFile";
import { whenCome } from "./arrive";
import { fitCanvas } from "./canvas";
import { begun, penStroke, rounded } from "./hand";
import { during } from "./turns";

/** Each stroke as x, y and width in turn, in a square of a thousand. */
type Drawn = readonly (readonly number[])[];

/** 板, board: 木 (a tree), then 反. */
export const BAN: Drawn = [
  [66, 352, 40, 90, 356, 58, 240, 332, 42, 372, 306, 50, 412, 304, 62],
  [252, 84, 58, 262, 130, 62, 260, 420, 50, 258, 760, 50, 258, 900, 58, 256, 926, 44],
  [250, 344, 40, 214, 470, 50, 150, 610, 46, 62, 716, 14],
  [272, 400, 26, 330, 462, 48, 392, 540, 66, 406, 562, 54],
  [520, 176, 36, 548, 182, 56, 700, 158, 42, 850, 126, 50, 892, 122, 64],
  [548, 196, 50, 552, 380, 52, 540, 580, 50, 504, 760, 44, 430, 912, 12],
  [566, 404, 34, 600, 408, 52, 720, 386, 42, 822, 368, 60, 846, 388, 64, 820, 480, 52, 742, 640, 46, 620, 800, 36, 490, 908, 12],
  [588, 498, 24, 640, 600, 46, 730, 726, 62, 850, 836, 78, 916, 872, 64, 966, 884, 14],
];

/** 書, to write: a hand holding a brush (聿), over 日. */
export const SHO: Drawn = [
  [262, 172, 32, 294, 178, 50, 480, 154, 40, 690, 134, 56, 716, 152, 60, 704, 230, 50, 688, 328, 44],
  [74, 268, 36, 110, 274, 52, 480, 244, 40, 860, 222, 54, 926, 224, 62],
  [272, 356, 32, 300, 360, 48, 500, 340, 38, 690, 330, 44],
  [262, 446, 34, 292, 450, 50, 500, 428, 40, 700, 416, 54, 748, 418, 58],
  [128, 548, 36, 164, 554, 54, 500, 526, 42, 830, 510, 54, 886, 512, 62],
  [488, 44, 56, 500, 88, 60, 500, 300, 48, 498, 520, 48, 496, 596, 40],
  [282, 648, 50, 294, 690, 56, 298, 820, 48, 300, 958, 54],
  [312, 666, 34, 344, 668, 48, 500, 650, 40, 690, 638, 58, 716, 654, 62, 712, 800, 50, 710, 962, 58],
  [322, 794, 34, 350, 796, 44, 540, 780, 40, 690, 774, 42],
  [322, 930, 36, 352, 932, 48, 540, 918, 42, 694, 912, 44],
];

/** 木, a tree. */
const TREE: Drawn = [
  [92, 336, 44, 126, 342, 56, 480, 318, 46, 820, 292, 56, 900, 290, 60],
  [486, 60, 58, 498, 108, 62, 500, 420, 54, 498, 780, 52, 496, 944, 46],
  [480, 334, 44, 404, 500, 52, 268, 672, 46, 90, 804, 16],
  [518, 334, 34, 610, 486, 50, 760, 640, 66, 938, 762, 26],
];

const LETTERS = { board: BAN, write: SHO, tree: TREE };
/** The room between the two letters of the name, in thousandths of a letter. */
const APART = 90;

const ROUNDED = Object.fromEntries(Object.entries(LETTERS).map(([name, letter]) => [name, letter.map((stroke) => rounded(stroke))])) as Record<
  keyof typeof LETTERS,
  ReturnType<typeof rounded>[]
>;

/** One letter as pen strokes, in a square of `side` with its corner at `x`, `y`, narrowed or flattened as it stands in a larger one. */
export function kanjiStrokes(letter: keyof typeof LETTERS, x: number, y: number, side: number, color: number, wide = 1, high = 1): StrokeElement[] {
  const unit = side / 1000;
  return ROUNDED[letter].map((points) =>
    penStroke(
      points.map((point) => ({ x: x + point.x * unit * wide, y: y + point.y * unit * high, width: point.width * unit })),
      color,
    ),
  );
}

/** How long the name takes to write. */
const WRITING_MILLIS = 2600;

/** Bansho's name in ink, as wide as its canvas, written once as the visitor comes to it. */
export function mountName(canvas: HTMLCanvasElement, color: number): void {
  /** How much of it is there, 0 to 1. */
  let written = 1;
  const draw = (): void => {
    const width = canvas.clientWidth;
    const ctx = width > 0 ? fitCanvas(canvas, width, canvas.clientHeight) : null;
    if (!ctx) return;
    const side = width / (2 + APART / 1000);
    const strokes = [...kanjiStrokes("board", 0, 0, side, color), ...kanjiStrokes("write", side * (1 + APART / 1000), 0, side, color)];
    // The pen takes a little time from one stroke to the next, too.
    const lengths = strokes.map((stroke) => stroke.points.x.length + 6);
    let left = written === 1 ? Infinity : written * lengths.reduce((sum, length) => sum + length, 0);
    strokes.forEach((stroke, i) => {
      const count = Math.min(stroke.points.x.length, Math.round(left));
      if (count > 1) drawStroke(ctx, count < stroke.points.x.length ? begun(stroke, count) : stroke);
      left = Math.max(0, left - lengths[i]!);
    });
  };
  const write = (much: number): void => {
    written = much;
    draw();
  };
  new ResizeObserver(draw).observe(canvas);
  whenCome(canvas, () => write(0), () => during(WRITING_MILLIS, write), "0px 0px -12% 0px");
}

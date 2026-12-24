/*
 * The notes the homepage shows: ten pages of the kind anyone keeps, written
 * and drawn in Bansho's own strokes and shapes. Five are the papers' own, one
 * for each; the other five stand at the front of the folders at the top.
 */

import { brushSpec } from "../model/brush";
import type { PageElement, ShapeElement, StrokeElement } from "../model/pageFile";
import { strokePoints } from "../model/strokePoints";
import { vectorStyle, type VectorShape, type VectorStyle } from "../model/vector";
import type { PaperTemplate, PaperTone } from "../store/types";
import { penStroke, rounded, steady, writeLine, type Hand } from "./hand";
import letters from "./hand.json";
import { kanjiStrokes } from "./kanji";

export const HAND = letters as Hand;

export const BLACK = 0xff1c2120;
export const BLUE = 0xff27479b;
export const RED = 0xffc2382e;
export const GREEN = 0xff1f7a54;
export const YELLOW = 0xffffdf3d;

/** The colours a page is written in: dark inks by day, pale ones on night paper. */
export interface Inks {
  readonly ink: number;
  readonly blue: number;
  readonly red: number;
  readonly green: number;
  /** Highlighters: for the words that matter, and for colouring in. */
  readonly yellow: number;
  readonly orange: number;
  readonly pink: number;
  readonly sky: number;
  readonly leaf: number;
}

export const DAY: Inks = {
  ink: BLACK,
  blue: BLUE,
  red: RED,
  green: GREEN,
  yellow: YELLOW,
  orange: 0xffffb45c,
  pink: 0xffff93b8,
  sky: 0xff7cc8ff,
  leaf: 0xff8ee06c,
};
export const NIGHT: Inks = {
  ink: 0xffe9eeea,
  blue: 0xffa9c2ff,
  red: 0xffff9d8f,
  green: 0xff8fdcb0,
  yellow: 0xff665a1a,
  orange: 0xff7a4a2c,
  pink: 0xff74394e,
  sky: 0xff2b4f6b,
  leaf: 0xff3a5c31,
};

export type Point = readonly [number, number];

let serial = 0;
const id = (): string => `note-${++serial}`;

// ---- Marks --------------------------------------------------------------------------------------

/** A pen line along `points`, light where it starts and leaves, with the small wander of a hand. */
export function penLine(points: readonly Point[], color: number, width: number, seed = 1): StrokeElement {
  const chance = steady(seed);
  let [dx, dy] = [0, 0];
  return penStroke(
    points.map(([x, y], i) => {
      dx = dx * 0.8 + (chance() - 0.5) * 0.34;
      dy = dy * 0.8 + (chance() - 0.5) * 0.34;
      const edge = Math.min(i, points.length - 1 - i) / Math.max(1, points.length * 0.12);
      return { x: x + dx, y: y + dy, width: width * (0.7 + 0.3 * Math.min(1, edge)) };
    }),
    color,
  );
}

/** `count` points of a curve given as a function of 0 to 1. */
export const along = (count: number, at: (t: number) => Point): Point[] => Array.from({ length: count }, (_, i) => at(i / (count - 1)));

/** A line drawn freehand, swinging through a few points. */
export const free = (points: readonly Point[], color: number, width = 3.6, seed = 1): StrokeElement =>
  penLine(
    rounded(points.flatMap(([x, y]) => [x, y, 1]), 7, 0.5).map(({ x, y }) => [x, y]),
    color,
    width,
    seed,
  );

/** A line from corner to corner, each side a stroke of its own, as a hand draws edges. */
export const edges = (points: readonly Point[], color: number, width = 3.6, seed = 1): StrokeElement[] =>
  points.slice(1).map((to, i) => {
    const from = points[i]!;
    return penLine(
      along(Math.max(4, Math.round(Math.hypot(to[0] - from[0], to[1] - from[1]) / 9)), (t) => [from[0] + (to[0] - from[0]) * t, from[1] + (to[1] - from[1]) * t]),
      color,
      width,
      seed + i,
    );
  });

/** Part of an oval, from one angle to another, in turns; a little past the whole one closes it as a hand does. */
export const oval = (cx: number, cy: number, rx: number, ry: number, color: number, width = 3.6, from = 0, to = 1.03, seed = 1): StrokeElement =>
  penLine(
    along(Math.max(10, Math.round((rx + ry) * Math.abs(to - from) * 0.4)), (t) => {
      const turn = (from + (to - from) * t) * 2 * Math.PI;
      return [cx + rx * Math.cos(turn), cy + ry * Math.sin(turn)];
    }),
    color,
    width,
    seed,
  );

const DIM = new Set([NIGHT.yellow, NIGHT.orange, NIGHT.pink, NIGHT.sky, NIGHT.leaf]);

/**
 * One pass of the highlighter through `points`. It darkens what it goes over,
 * so on night paper, where it would not show, a broad ballpoint takes its place.
 */
function marker(points: readonly Point[], size: number, color: number): StrokeElement {
  return {
    type: "stroke",
    id: id(),
    z: 0,
    transform: [1, 0, 0, 1, 0, 0],
    brush: brushSpec(DIM.has(color) ? "ballpoint" : "highlighter", color, size),
    points: strokePoints(
      points.map(([x, y], i) => ({ x, y, t: i * 14 })),
      "mouse",
      { pressure: false, tilt: false, orientation: false },
    ),
  };
}

/** A curl from its middle out to `r`, in so many turns. */
const curl = (cx: number, cy: number, r: number, turns: number): Point[] =>
  along(Math.round(turns * 9), (t) => {
    const turn = t * turns * 2 * Math.PI;
    return [cx + r * t * Math.cos(turn), cy + r * 0.92 * t * Math.sin(turn)];
  });

/** One pass of the highlighter from left to right, a little wavy, as a hand makes it. */
export const highlight = (left: number, right: number, y: number, size: number, color: number): StrokeElement =>
  marker(
    along(24, (t) => [left + size / 2 + (right - left - size) * t, y + Math.sin(t * 4.1 + 0.4) * size * 0.05 - t * size * 0.06]),
    size,
    color,
  );

/** A patch coloured in with one pass of the highlighter, to and fro. */
export const coloured = (rows: readonly (readonly [number, number, number])[], size: number, color: number): StrokeElement =>
  marker(
    rows.flatMap(([left, right, y], i) => along(9, (t): Point => (i % 2 === 0 ? [left + (right - left) * t, y] : [right + (left - right) * t, y]))),
    size,
    color,
  );

/** A shape or line of the shape tool's, at `x`, `y`. */
export function shape(kind: VectorShape["kind"], x: number, y: number, rest: Partial<VectorShape> & { look: VectorStyle }): ShapeElement {
  const { look, ...given } = rest;
  return {
    type: "shape",
    id: id(),
    z: 1,
    transform: [1, 0, 0, 1, x, y],
    shape: { kind, style: look, seed: 7, width: 0, height: 0, points: [], lineType: "straight", startHead: "none", endHead: "none", ...given },
  };
}

/** An arrow of the shape tool's through `points`. */
export function arrow(points: readonly Point[], color: number, strokeWidth: number, seed = 5, roughness = 1): ShapeElement {
  const [x, y] = points[0]!;
  return shape("line", x, y, {
    look: vectorStyle(color, { strokeWidth, roughness }),
    points: points.flatMap(([px, py]) => [px - x, py - y]),
    lineType: points.length > 2 ? "curved" : "straight",
    endHead: "arrow",
    seed,
  });
}

/** A line of words in the page's hand. */
export const say = (text: string, x: number, y: number, size: number, color: number, seed = Math.round(x + y)): StrokeElement[] =>
  writeLine(HAND, text, { x, y, size, color, seed });

/** A box to tick, ticked or not, beside a word that sits on the line `y`. */
export function item(text: string, x: number, y: number, done: boolean, inks: Inks, size = 38): StrokeElement[] {
  const side = size * 0.6;
  const top = y - side - 1;
  return [
    ...edges([[x, top], [x + side, top + 1], [x + side - 1, top + side], [x, top + side], [x, top]], inks.ink, 2.6 * Math.min(1, size / 28), Math.round(y)),
    ...(done ? [tick(x, y, inks, size)] : []),
    ...say(text, x + side + 6 + size * 0.37, y, size, inks.ink),
  ];
}

/** The tick in the box of the item that stands there. */
export function tick(x: number, y: number, inks: Inks, size = 38): StrokeElement {
  const side = size * 0.6;
  const top = y - side - 1;
  return free([[x + 3, top + side * 0.45], [x + side * 0.42, top + side * 0.86], [x + side * 1.2, top - side * 0.36]], inks.red, 4.4 * Math.min(1, size / 28), 9);
}

// ---- The pages at the front of the folders ---------------------------------------------------------

/** A tent under the hills, and what to pack. */
function camping(inks: Inks): PageElement[] {
  const star = (x: number, y: number, r: number, seed: number): StrokeElement[] => [
    ...edges([[x - r, y], [x + r, y]], inks.ink, 2.4, seed),
    ...edges([[x, y - r], [x, y + r]], inks.ink, 2.4, seed + 3),
  ];
  return [
    coloured([[298, 384, 342], [310, 396, 364], [322, 408, 386], [336, 420, 406], [350, 428, 418]], 25, inks.orange),
    ...say("Camping, Friday", 52, 104, 60, inks.blue, 4),
    // The hills, the nearer ones over the further.
    free([[36, 372], [92, 300], [138, 236], [160, 226], [184, 252], [232, 318]], inks.ink, 3.8, 2),
    free([[186, 256], [246, 196], [292, 158], [318, 170], [372, 246], [408, 296]], inks.ink, 3.8, 3),
    free([[398, 280], [446, 238], [470, 236], [512, 290], [560, 356]], inks.ink, 3.8, 5),
    free([[262, 184], [282, 206], [296, 190], [312, 212], [340, 200]], inks.ink, 2.6, 6),
    free([[128, 252], [148, 266], [160, 250], [184, 254]], inks.ink, 2.6, 7),
    // The moon and three stars.
    free([[492, 132], [470, 142], [462, 166], [474, 190], [500, 196], [484, 180], [480, 156], [492, 132]], inks.blue, 3.8, 8),
    ...star(410, 156, 7, 11),
    ...star(88, 186, 6, 13),
    ...star(222, 150, 5, 15),
    // The tent.
    free([[206, 436], [236, 386], [274, 322]], inks.red, 5, 21),
    free([[274, 322], [312, 382], [346, 436]], inks.red, 5, 22),
    free([[274, 322], [330, 318], [384, 324]], inks.red, 5, 23),
    free([[384, 324], [416, 376], [444, 426]], inks.red, 5, 24),
    free([[346, 436], [396, 432], [444, 426]], inks.red, 5, 25),
    free([[274, 328], [270, 384], [246, 436]], inks.red, 3.4, 26),
    free([[275, 328], [286, 384], [308, 436]], inks.red, 3.4, 27),
    free([[36, 446], [150, 440], [214, 440]], inks.ink, 3, 28),
    free([[340, 442], [450, 434], [560, 442]], inks.ink, 3, 29),
    ...item("Tent and pegs", 58, 522, true, inks),
    ...item("Torch", 58, 580, true, inks),
    ...item("Rain coats", 58, 638, false, inks),
    ...item("Marshmallows!", 58, 696, false, inks),
  ];
}

/** A stack of pancakes, and what goes in them. */
function pancakes(inks: Inks): PageElement[] {
  const [cx, top] = [300, 196];
  const cakes = [0, 1, 2, 3].map((i) => ({ x: cx + [3, -7, 6, -2][i]!, y: top + i * 27, r: [118, 126, 122, 130][i]! }));
  return [
    coloured([[cx - 92, cx + 92, top - 8], [cx - 100, cx + 100, top + 16], [cx - 104, cx + 104, top + 40], [cx - 104, cx + 104, top + 64], [cx - 100, cx + 104, top + 88]], 30, inks.orange),
    ...say("Sunday pancakes", 52, 96, 60, inks.red, 6),
    oval(cx, top, 118, 29, inks.ink, 3.8, 0.02, 1.05, 2),
    // Each cake below shows only its side: round the ends and along the foot.
    ...cakes.map(({ x, y, r }, i) =>
      free([[x - r + 4, y - 3], [x - r - 2, y + 9], [x - r + 14, y + 23], [x - r * 0.5, y + 34], [x, y + 38], [x + r * 0.5, y + 34], [x + r - 14, y + 23], [x + r + 2, y + 9], [x + r - 4, y - 3]], inks.ink, 3.8, 31 + i),
    ),
    // Butter, and syrup running down.
    ...edges([[cx - 24, top - 10], [cx + 6, top - 20], [cx + 30, top - 8], [cx, top + 3], [cx - 24, top - 10]], inks.ink, 3, 41),
    ...edges([[cx - 24, top - 10], [cx - 23, top + 1], [cx + 1, top + 14], [cx + 30, top + 2], [cx + 30, top - 8]], inks.ink, 3, 46),
    free([[cx - 66, top + 4], [cx - 40, top + 17], [cx - 34, top + 48], [cx - 26, top + 60], [cx - 18, top + 46], [cx - 12, top + 22], [cx + 26, top + 22], [cx + 34, top + 74], [cx + 43, top + 84], [cx + 51, top + 70], [cx + 54, top + 18], [cx + 74, top + 6]], inks.red, 3.6, 52),
    // The plate.
    free([[cx - 172, top + 104], [cx - 150, top + 128], [cx - 60, top + 142], [cx + 60, top + 142], [cx + 150, top + 128], [cx + 172, top + 104]], inks.ink, 3.8, 55),
    free([[cx - 172, top + 104], [cx - 154, top + 97], [cx - 134, top + 95]], inks.ink, 3.4, 56),
    free([[cx + 172, top + 104], [cx + 154, top + 97], [cx + 136, top + 95]], inks.ink, 3.4, 57),
    ...say("2 eggs", 58, 408, 42, inks.ink, 7),
    ...say("a mug of flour", 58, 456, 42, inks.ink, 8),
    ...say("a mug of milk", 58, 504, 42, inks.ink, 9),
    ...say("a pinch of salt", 58, 552, 42, inks.ink, 10),
    ...say("Whisk, rest, fry in butter.", 58, 648, 42, inks.blue, 11),
    ...say("The first one is for the cook.", 58, 696, 42, inks.blue, 12),
  ];
}

/** Where rain comes from. */
function waterCycle(inks: Inks): PageElement[] {
  const wave = (y: number, from: number, to: number, seed: number): StrokeElement =>
    penLine(along(60, (t) => [from + (to - from) * t, y + Math.sin(t * (to - from) * 0.085) * 6]), inks.blue, 3.6, seed);
  const rays = Array.from({ length: 10 }, (_, i) => {
    const turn = (i / 10) * 2 * Math.PI + 0.2;
    return edges([[476 + 50 * Math.cos(turn), 176 + 50 * Math.sin(turn)], [476 + (i % 2 ? 66 : 74) * Math.cos(turn), 176 + (i % 2 ? 66 : 74) * Math.sin(turn)]], inks.ink, 3.4, 60 + i);
  }).flat();
  return [
    coloured([[458, 494, 160], [452, 500, 184]], 27, inks.yellow),
    coloured([[314, 552, 486], [322, 552, 510], [334, 552, 534]], 26, inks.sky),
    coloured([[74, 150, 404], [56, 196, 432], [50, 236, 460], [50, 262, 488], [50, 280, 516]], 30, inks.leaf),
    ...say("Where rain comes from", 46, 92, 52, inks.blue, 5),
    oval(476, 176, 38, 37, inks.ink, 3.8, -0.2, 0.84, 61),
    ...rays,
    // The cloud.
    free([[96, 262], [70, 250], [72, 220], [104, 212], [118, 180], [160, 172], [186, 194], [218, 184], [250, 204], [246, 230], [270, 246], [254, 264], [200, 268], [140, 266], [96, 262]], inks.ink, 3.8, 63),
    ...[[104, 288], [138, 284], [172, 290], [206, 284], [240, 290], [120, 322], [155, 320], [190, 324], [222, 318]].flatMap(([x, y], i) => edges([[x!, y!], [x! - 7, y! + 21]], inks.blue, 3.8, 70 + i)),
    // The hill, and a river down it.
    free([[36, 454], [84, 396], [124, 372], [168, 396], [226, 446], [296, 500], [324, 540]], inks.ink, 3.8, 81),
    free([[132, 378], [148, 412], [138, 438], [176, 466], [196, 500], [250, 528], [318, 536]], inks.blue, 3.8, 82),
    wave(478, 300, 560, 83),
    wave(506, 318, 560, 84),
    wave(534, 338, 560, 85),
    // Up it goes again.
    arrow([[424, 456], [414, 372], [348, 272], [288, 236]], inks.red, 4, 5, 0.8),
    ...say("sun", 446, 296, 40, inks.ink, 12),
    ...say("cloud", 128, 238, 38, inks.ink, 13),
    ...say("rain", 262, 334, 40, inks.ink, 14),
    ...say("sea", 420, 584, 40, inks.ink, 15),
    ...say("up it goes", 440, 372, 34, inks.red, 16),
    ...say("Then round again, for ever.", 50, 668, 42, inks.ink, 17),
  ];
}

/** One, two and three: as many strokes as they count. */
function count(inks: Inks): PageElement[] {
  const stroke = (left: number, right: number, y: number): readonly Point[] => along(30, (t) => [left + (right - left) * t, y - 10 * t + 5 * Math.sin(t * Math.PI)]);
  const heavy = (left: number, right: number, y: number, seed: number): StrokeElement => penLine(stroke(left, right, y), inks.ink, 11, seed);
  return [
    heavy(74, 246, 146, 2),
    heavy(96, 224, 300, 3),
    heavy(74, 246, 372, 4),
    heavy(92, 228, 488, 5),
    heavy(104, 216, 536, 6),
    heavy(72, 248, 590, 7),
    ...say("one", 318, 164, 66, inks.red, 3),
    ...say("two", 318, 356, 66, inks.red, 4),
    ...say("three", 318, 560, 66, inks.red, 5),
    ...say("Four breaks the rule.", 58, 742, 46, inks.blue, 6),
  ];
}

/** One tree, two trees, three: tree, woods, forest. */
function trees(inks: Inks): PageElement[] {
  return [
    ...kanjiStrokes("tree", 74, 62, 170, inks.ink),
    ...kanjiStrokes("tree", 66, 262, 122, inks.ink, 0.68, 1.42),
    ...kanjiStrokes("tree", 150, 262, 122, inks.ink, 0.72, 1.42),
    ...kanjiStrokes("tree", 100, 446, 112, inks.ink, 1, 0.8),
    ...kanjiStrokes("tree", 58, 530, 104, inks.ink, 0.92, 1),
    ...kanjiStrokes("tree", 150, 530, 104, inks.ink, 0.98, 1),
    ...say("tree", 318, 172, 66, inks.red, 3),
    ...say("woods", 318, 370, 66, inks.red, 4),
    ...say("forest", 318, 568, 66, inks.red, 5),
    ...say("Easy one to remember!", 58, 742, 46, inks.blue, 6),
  ];
}

// ---- One page for each paper ----------------------------------------------------------------------

/** The cat, asleep. */
function cat(inks: Inks): PageElement[] {
  return [
    coloured([[284, 390, 284], [262, 436, 314], [176, 450, 344], [156, 458, 376], [158, 456, 408], [186, 430, 440]], 34, inks.orange),
    ...say("Miso, asleep again", 54, 104, 56, inks.blue, 7),
    // Back, from behind the ears round to the tail.
    free([[232, 306], [284, 262], [352, 256], [424, 286], [470, 346], [474, 404], [438, 450], [372, 470], [292, 474], [212, 468], [166, 446]], inks.ink, 4.4, 2),
    // Head, with its ears.
    free([[166, 446], [138, 420], [130, 382], [140, 350], [138, 312], [168, 332], [198, 326], [226, 300], [234, 340], [250, 366], [250, 404], [234, 434], [204, 450], [166, 446]], inks.ink, 4.4, 3),
    // Eyes shut, a nose, whiskers.
    free([[156, 388], [166, 397], [178, 390]], inks.ink, 3.6, 4),
    free([[206, 384], [217, 393], [228, 385]], inks.ink, 3.6, 5),
    free([[188, 404], [196, 404], [192, 411], [188, 404]], inks.red, 3.8, 6),
    free([[192, 411], [186, 420], [176, 418]], inks.ink, 2.8, 7),
    free([[192, 411], [200, 420], [209, 416]], inks.ink, 2.8, 8),
    free([[146, 402], [118, 396]], inks.ink, 2.4, 9),
    free([[148, 412], [120, 416]], inks.ink, 2.4, 10),
    free([[238, 398], [266, 390]], inks.ink, 2.4, 11),
    free([[238, 408], [268, 408]], inks.ink, 2.4, 12),
    // The tail, round the front.
    free([[470, 380], [492, 424], [474, 474], [408, 500], [316, 504], [254, 494], [250, 478], [282, 472]], inks.ink, 4.4, 13),
    // Stripes.
    free([[336, 262], [344, 290], [340, 312]], inks.ink, 3.6, 14),
    free([[378, 268], [390, 298], [386, 324]], inks.ink, 3.6, 15),
    free([[418, 290], [430, 318], [426, 344]], inks.ink, 3.6, 16),
    free([[180, 338], [184, 352]], inks.ink, 3, 17),
    free([[196, 334], [198, 350]], inks.ink, 3, 18),
    ...say("z", 268, 246, 40, inks.blue, 19),
    ...say("z", 296, 214, 52, inks.blue, 20),
    ...say("z", 332, 174, 66, inks.blue, 21),
    ...say("On my clean jumper, too.", 62, 600, 44, inks.ink, 22),
    ...say("Draw the ears smaller next time.", 62, 660, 34, inks.red, 23),
  ];
}

/** A day worth writing down. Its words sit on the ruled lines. */
function saturday(inks: Inks): PageElement[] {
  const line = (n: number): number => 72 + 24 * n - 3;
  return [
    highlight(44, 478, line(11) - 13, 40, inks.pink),
    ...say("Saturday", 54, line(1), 62, inks.blue, 4),
    ...say("Slept in. Rain all morning.", 54, line(5), 42, inks.ink, 5),
    ...say("The old bakery is open again!", 54, line(8), 42, inks.ink, 6),
    ...say("Cinnamon buns, still warm.", 54, line(11), 42, inks.ink, 7),
    // The bun, on its plate.
    free(curl(300, 462, 86, 3.1), inks.red, 5, 8),
    oval(300, 462, 108, 98, inks.ink, 4, 0.55, 1.6, 9),
    free([[176, 540], [216, 562], [300, 570], [384, 562], [424, 540]], inks.ink, 3.8, 10),
    ...say("Walked home the long way,", 54, line(24), 42, inks.ink, 11),
    ...say("by the river.", 54, line(26), 42, inks.ink, 12),
  ];
}

/** The new room, one square to every ten centimetres. */
function room(inks: Inks): PageElement[] {
  const g = 14.173;
  const at = (column: number, row: number): Point => [column * g, row * g];
  const box = (column: number, row: number, wide: number, high: number, fill: number, seed: number): ShapeElement =>
    shape("rectangle", ...at(column, row), {
      width: wide * g,
      height: high * g,
      seed,
      look: vectorStyle(inks.ink, { strokeWidth: 3, fillColor: fill, fillStyle: "hachure", roughness: 0.8, roundEdges: true }),
    });
  const wall = (points: readonly Point[], seed: number): StrokeElement[] => edges(points.map(([x, y]) => at(x, y)), inks.ink, 6.4, seed);
  return [
    ...say("New room", 54, 92, 60, inks.blue, 8),
    // The walls, with a gap for the door and thin lines for the window.
    ...wall([[14, 11], [4, 11], [4, 43], [38, 43], [38, 11], [24, 11]], 3),
    ...edges([at(14, 10.7), at(24, 10.7)], inks.blue, 3, 4),
    ...edges([at(14, 11.4), at(24, 11.4)], inks.blue, 3, 5),
    ...say("window", 224, 190, 32, inks.blue, 9),
    box(5, 24, 12, 17, inks.sky, 11),
    box(6, 25, 10, 4, inks.sky, 12),
    ...say("bed", 112, 510, 44, inks.ink, 10),
    box(28, 13, 9, 14, inks.orange, 13),
    ...say("desk", 424, 298, 40, inks.ink, 11),
    shape("ellipse", ...at(22.5, 17.5), { width: 4.6 * g, height: 4.6 * g, seed: 14, look: vectorStyle(inks.ink, { strokeWidth: 3, fillColor: inks.orange, fillStyle: "hachure", roughness: 0.8 }) }),
    // A plant in the corner.
    ...Array.from({ length: 7 }, (_, i) => {
      const turn = (i / 7) * 2 * Math.PI;
      const [x, y] = at(34, 39);
      return free([[x, y], [x + 18 * Math.cos(turn - 0.3), y + 18 * Math.sin(turn - 0.3)], [x + 34 * Math.cos(turn), y + 34 * Math.sin(turn)], [x + 18 * Math.cos(turn + 0.3), y + 18 * Math.sin(turn + 0.3)], [x, y]], inks.green, 3.4, 20 + i);
    }),
    ...say("plant!", 344, 562, 36, inks.green, 12),
    ...say("Will the bed fit? Measure first.", 56, 700, 40, inks.red, 13),
  ];
}

/** What is for dinner. */
function dinners(inks: Inks): PageElement[] {
  const days = [
    ["Mon", "soup"],
    ["Tue", "tacos"],
    ["Wed", "leftovers"],
    ["Thu", "pasta"],
    ["Fri", "pizza!"],
  ] as const;
  const y = (i: number): number => 196 + i * 74;
  return [
    highlight(46, 366, y(4) - 13, 44, inks.yellow),
    ...say("Dinners this week", 54, 104, 58, inks.green, 6),
    ...days.flatMap(([day, dish], i) => [...say(day, 58, y(i), 48, inks.blue, i + 2), ...say(dish, 186, y(i), 48, inks.ink, i + 12)]),
    ...[0, 1].map((i) => free([[448, y(i) - 14], [462, y(i) + 1], [492, y(i) - 38]], inks.red, 5, 7 + i)),
    // A slice.
    coloured([[404, 502, 452], [416, 494, 480], [430, 482, 508]], 28, inks.orange),
    free([[388, 430], [420, 418], [462, 414], [500, 420], [528, 434]], inks.ink, 4.4, 31),
    free([[388, 430], [396, 448], [420, 440], [462, 436], [506, 442], [522, 452], [528, 434]], inks.ink, 3.8, 32),
    free([[398, 450], [430, 512], [460, 566]], inks.ink, 4, 33),
    free([[460, 566], [488, 516], [518, 452]], inks.ink, 4, 34),
    oval(446, 468, 11, 10, inks.red, 3.6, 0, 1.05, 35),
    oval(478, 480, 10, 10, inks.red, 3.6, 0.2, 1.24, 36),
    oval(458, 512, 9, 9, inks.red, 3.6, 0.4, 1.44, 37),
    ...say("Buy: tortillas, limes, basil", 58, 660, 42, inks.ink, 9),
  ];
}

/** Notes from a talk, on Cornell paper: a question at the side, the answer beside it, the point at the foot. */
function sleep(inks: Inks): PageElement[] {
  const x = 595 * 0.3 + 20;
  return [
    highlight(x - 8, 540, 842 - 74, 40, inks.yellow),
    ...say("Why do we sleep?", 34, 54, 52, inks.blue, 4),
    ...say("How long?", 24, 126, 36, inks.red, 5),
    ...say("7 to 9 hours", x, 126, 44, inks.ink, 6),
    ...say("for most adults", x, 172, 44, inks.ink, 7),
    ...say("What for?", 24, 262, 36, inks.red, 8),
    ...say("The brain sorts", x, 262, 44, inks.ink, 9),
    ...say("the day's memories", x, 308, 44, inks.ink, 10),
    // Someone in bed, under a moon.
    coloured([[262, 480, 512], [246, 500, 540], [244, 506, 568]], 34, inks.sky),
    free([[212, 600], [212, 470]], inks.ink, 5, 11),
    free([[212, 588], [360, 592], [524, 588]], inks.ink, 5, 12),
    free([[524, 604], [524, 520]], inks.ink, 5, 13),
    oval(262, 506, 24, 22, inks.ink, 4, 0.1, 1.13, 14),
    free([[222, 528], [250, 534], [292, 530]], inks.ink, 3.6, 15),
    free([[288, 528], [316, 492], [360, 486], [404, 500], [470, 502], [512, 524], [520, 560]], inks.ink, 4, 16),
    free([[252, 508], [259, 513], [266, 508]], inks.ink, 3, 17),
    free([[476, 372], [452, 384], [446, 410], [460, 434], [488, 438], [470, 420], [466, 396], [476, 372]], inks.blue, 4, 18),
    ...say("z", 296, 466, 36, inks.blue, 19),
    ...say("z", 320, 436, 48, inks.blue, 20),
    ...say("So:", 34, 842 - 60, 46, inks.ink, 21),
    ...say("sleep before the exam", x, 842 - 60, 42, inks.ink, 22),
  ];
}

/** What is written on each of the five papers. */
export const PAGES: Record<PaperTemplate, (inks: Inks) => PageElement[]> = {
  blank: cat,
  ruled: saturday,
  grid: room,
  dots: dinners,
  cornell: sleep,
};

/** A page and the sheet it is on. */
export interface Note {
  readonly paper: PaperTemplate;
  readonly tone: PaperTone;
  readonly write: (inks: Inks) => PageElement[];
}

/** Every note there is, by name: the homepage shows the five above, and `dev/library.ts` fills its sample shelf with all of them. */
export const NOTES = {
  camping: { paper: "blank", tone: "night", write: camping },
  pancakes: { paper: "ruled", tone: "ivory", write: pancakes },
  water: { paper: "blank", tone: "white", write: waterCycle },
  trees: { paper: "grid", tone: "white", write: trees },
  count: { paper: "grid", tone: "ivory", write: count },
  cat: { paper: "blank", tone: "ivory", write: cat },
  saturday: { paper: "ruled", tone: "white", write: saturday },
  room: { paper: "grid", tone: "mist", write: room },
  dinners: { paper: "dots", tone: "white", write: dinners },
  sleep: { paper: "cornell", tone: "white", write: sleep },
} satisfies Record<string, Note>;

export type NoteName = keyof typeof NOTES;

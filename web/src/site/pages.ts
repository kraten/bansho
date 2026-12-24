/*
 * The page in the homepage's notebook: a lesson on photosynthesis, kept with
 * every tool the app has, round a painted sunflower. Its upper part is
 * a picture of its own, for that is all a wide tablet shows of a page at once;
 * the rest is there for whoever moves down it, and for phones.
 */

import { newTable } from "../ink/place";
import type { ImageElement, PageElement, StrokeElement, TableElement } from "../model/pageFile";
import { vectorStyle } from "../model/vector";
import type { Paper } from "../store/types";
import { lineWidth } from "./hand";
import { along, arrow, BLACK, BLUE, coloured, DAY, edges, GREEN, HAND, highlight, item, oval, penLine, RED, say, shape, type Point } from "./notes";
import plant from "./pictures/plant.webp";

/** A painting that can stand on a page. Its file goes by the name a page's record gives one: 64 hex digits, here just counted. */
export interface Painting {
  readonly file: string;
  readonly url: string;
  readonly width: number;
  readonly height: number;
}

export const painting = (n: number, url: string, width: number, height: number): Painting => ({ file: String(n).padStart(64, "0"), url, width, height });

const PLANT = painting(1, plant, 735, 1000);

export interface SamplePage {
  readonly paper: Paper;
  readonly painting: Painting;
  /** What is on the page. */
  readonly drawn: () => PageElement[];
  /** The line that ends it, which Bansho writes on the homepage while the visitor looks on. */
  readonly last: () => StrokeElement[];
}

let serial = 0;

export function picture({ file, width: w, height: h }: Painting, x: number, y: number, width: number): ImageElement {
  return { type: "image", id: `painting-${++serial}`, z: 0, transform: [1, 0, 0, 1, x, y], file, width, height: (width * h) / w, erased: [] };
}

/** Words on one line in more than one ink, or with the highlighter over some of them, laid one after the other. */
export function line(x: number, y: number, size: number, words: readonly (readonly [text: string, color: number, marker?: number])[]): PageElement[] {
  let at = x;
  const under: PageElement[] = [];
  const over = words.flatMap(([text, color, marker], i) => {
    const long = lineWidth(HAND, text, size);
    if (marker !== undefined) under.push(highlight(at - size * 0.24, at + long + size * 0.2, y - size * 0.3, size * 0.96, marker));
    const written = say(text, at, y, size, color, i + Math.round(y));
    at += long + size * 0.34;
    return written;
  });
  return [...under, ...over];
}

/** A typed table with its corner at `x`, `y`. */
function table(x: number, y: number, widths: readonly number[], cells: readonly (readonly string[])[], fontSize = 15): TableElement {
  const made = newTable(cells.length, widths.length, { x: 0, y: 0 }, undefined, { fontSize });
  return { ...made, id: `table-${++serial}`, transform: [1, 0, 0, 1, x, y], columnWidths: widths, cells };
}

/** A name in a box of the shape tool's, its words in the middle. */
function boxed(text: string, x: number, y: number, width: number, height: number, fill: number, seed: number, size = 13.5): PageElement[] {
  return [
    shape("rectangle", x, y, { width, height, seed, look: vectorStyle(BLACK, { strokeWidth: 1.2, fillColor: fill, roughness: 1, roundEdges: true }) }),
    ...say(text, x + (width - lineWidth(HAND, text, size)) / 2, y + height / 2 + size * 0.3, size, BLACK, seed),
  ];
}

/** A line from a name to what it names, with a dot at the end, as in a botany book. */
function leader(from: Point, to: Point, seed: number): StrokeElement[] {
  return [...edges([from, to], GREEN, 1, seed), oval(to[0], to[1], 1.3, 1.3, GREEN, 2, 0, 1.03, seed)];
}

/** What a leaf looks like cut across: skin, tall green cells, loose ones, and a pore at the foot. */
function leafInside(x: number, y: number): PageElement[] {
  const wide = 220;
  /** A long line that rises and falls a little: the leaf's skin. */
  const skin = (at: number, from: number, to: number, seed: number): StrokeElement => penLine(along(40, (t) => [x + from + (to - from) * t, at + Math.sin(t * 7 + seed) * 1.6]), BLACK, 1.5, seed);
  const grains = (cx: number, cy: number, spots: readonly Point[], seed: number): StrokeElement[] => spots.map(([dx, dy], i) => oval(cx + dx, cy + dy, 1.7, 1.4, GREEN, 2.6, 0, 1.03, seed + i));
  return [
    coloured([[x + 4, x + wide - 4, y + 9]], 13, DAY.yellow),
    coloured([[x + 6, x + wide - 6, y + 28], [x + 6, x + wide - 6, y + 46]], 20, DAY.leaf),
    skin(y, 0, wide, 2),
    skin(y + 16, 0, wide, 3),
    // The skin's own cells.
    ...Array.from({ length: 8 }, (_, i) => edges([[x + 14 + i * 27, y + 1], [x + 12 + i * 27, y + 15]], BLACK, 1.1, 10 + i)).flat(),
    // The tall cells, with their green grains.
    ...Array.from({ length: 11 }, (_, i) => [
      oval(x + 14 + i * 19.2, y + 38, 8, 18.5, BLACK, 1.4, 0.05 * i, 1.03 + 0.05 * i, 20 + i),
      ...grains(x + 14 + i * 19.2, y + 38, [[-3, -9], [3, -2], [-2.6, 5], [2.4, 11]], 40 + i),
    ]).flat(),
    // The loose ones, and air between them.
    ...([[22, 74, 13, 9], [54, 82, 15, 9], [90, 73, 13, 8], [150, 74, 14, 9], [184, 83, 15, 9], [206, 69, 9, 7]] as const).flatMap(([cx, cy, rx, ry], i) => [
      oval(x + cx, y + cy, rx, ry, BLACK, 1.4, 0.1 * i, 1.03 + 0.1 * i, 60 + i),
      ...grains(x + cx, y + cy, [[-rx * 0.4, 0], [rx * 0.4, -1]], 70 + i),
    ]),
    // The lower skin, open at the pore, with a lip on either side.
    skin(y + 98, 0, 96, 4),
    skin(y + 110, 0, 96, 5),
    skin(y + 98, 144, wide, 6),
    skin(y + 110, 144, wide, 7),
    oval(x + 101, y + 104, 5, 8, GREEN, 1.8, 0, 1.03, 8),
    oval(x + 139, y + 104, 5, 8, GREEN, 1.8, 0, 1.03, 9),
    arrow([[x + 80, y + 146], [x + 106, y + 134], [x + 115, y + 92]], BLUE, 1.5, 3, 0.6),
    arrow([[x + 126, y + 92], [x + 136, y + 132], [x + 164, y + 142]], RED, 1.5, 4, 0.6),
    ...say("carbon dioxide in", x - 10, y + 160, 12.5, BLUE, 81),
    ...say("oxygen out", x + 169, y + 147, 12.5, RED, 82),
  ];
}

/** More light, more sugar, until something else runs short. */
function lightCurve(x: number, y: number): PageElement[] {
  const [wide, high] = [206, 112];
  const curve = along(46, (t): Point => [x + t * (wide - 14), y - (high - 26) * (1 - Math.exp(-t * 4.4))]);
  return [
    coloured([[x + 96, x + wide - 10, y - high + 27]], 16, DAY.yellow),
    arrow([[x, y + 4], [x, y - high]], BLACK, 1.5, 3, 0.5),
    arrow([[x - 4, y], [x + wide, y]], BLACK, 1.5, 4, 0.5),
    penLine(curve, RED, 2.6, 5),
    ...say("sugar made", x + 8, y - high + 6, 12.5, BLACK, 83),
    ...say("light", x + wide - 28, y + 15, 12.5, BLACK, 84),
    ...say("no faster than this", x + 88, y - high + 14, 12.5, RED, 85),
    ...say("more light helps", x + 48, y - 26, 12.5, BLUE, 86),
    arrow([[x + 92, y - 39], [x + 86, y - 50], [x + 70, y - 58]], BLUE, 1.4, 6, 0.6),
  ];
}

/** Photosynthesis, as someone who takes good notes would keep it. */
function plantPage(): PageElement[] {
  const [left, size] = [36, 14.5];
  return [
    picture(PLANT, 432, 10, 146),
    highlight(30, 300, 45, 17, DAY.leaf),
    ...say("Photosynthesis", left, 50, 41, BLUE, 4),
    ...say("how a leaf makes its own food", left + 2, 73, 15, GREEN, 5),
    // What goes in and what comes out.
    ...boxed("light", 36, 88, 96, 20, 0xfffff0a8, 21),
    ...boxed("water", 36, 114, 96, 20, 0xffd3ebfc, 22),
    ...boxed("carbon dioxide", 36, 140, 96, 20, 0xffe9ecea, 23, 12.5),
    ...boxed("green leaf", 178, 97, 92, 54, 0xffd9f2c6, 24, 16.5),
    ...boxed("sugar", 316, 97, 76, 22, 0xffffdfb8, 25),
    ...boxed("oxygen", 316, 129, 76, 22, 0xffffd8e2, 26),
    arrow([[136, 98], [174, 112]], BLACK, 1.4, 3, 0.7),
    arrow([[136, 124], [174, 124]], BLACK, 1.4, 4, 0.7),
    arrow([[136, 150], [174, 136]], BLACK, 1.4, 5, 0.7),
    arrow([[274, 118], [312, 108]], BLACK, 1.4, 6, 0.7),
    arrow([[274, 130], [312, 140]], BLACK, 1.4, 7, 0.7),
    // The two halves of it.
    ...say("1", 40, 193, 19, RED, 31),
    oval(44.5, 187, 9.5, 9.5, RED, 1.6, -0.2, 0.84, 32),
    ...line(64, 193, size, [["In the light:", BLUE], ["water is split,", BLACK, DAY.sky], ["oxygen drifts out.", BLACK]]),
    ...say("The leaf keeps the energy.", 64, 211, size, BLACK, 33),
    ...say("2", 40, 239, 19, RED, 34),
    oval(44.5, 233, 9.5, 9.5, RED, 1.6, -0.2, 0.84, 35),
    ...line(64, 239, size, [["Light or dark:", BLUE], ["it turns carbon dioxide", BLACK], ["into sugar.", BLACK, DAY.orange]]),
    // The plant, with its parts named.
    ...say("flower", 394, 34, 13, GREEN, 41),
    ...leader([429, 31], [476, 38], 42),
    ...say("leaf: it all", 388, 180, 13, GREEN, 43),
    ...say("happens here", 388, 195, 13, GREEN, 44),
    ...leader([428, 167], [474, 112], 45),
    ...say("stem", 540, 150, 13, GREEN, 46),
    ...leader([537, 147], [505, 150], 47),
    ...say("roots drink", 522, 222, 13, GREEN, 48),
    ...leader([534, 211], [513, 184], 49),
    // Further down the page.
    ...line(left, 324, 21, [["Inside a leaf", BLUE, DAY.leaf]]),
    ...leafInside(46, 344),
    ...line(330, 324, 21, [["How fast?", BLUE, DAY.leaf]]),
    ...lightCurve(338, 476),
    ...line(left, 552, 21, [["Where it all goes", BLUE, DAY.leaf]]),
    table(38, 568, [104, 118, 118], [["Goes in", "Through", "Ends up as"], ["Light", "the leaf's face", "energy"], ["Water", "roots and stem", "oxygen"], ["Carbon dioxide", "pores below", "sugar"]], 11.5),
    ...say("oxygen comes from", 406, 612, 14, RED, 51),
    ...say("the water, not the air!", 406, 629, 14, RED, 52),
    arrow([[402, 612], [390, 616], [384, 624]], RED, 1.5, 8, 0.7),
    ...line(left, 734, 21, [["Can I explain...", BLUE, DAY.leaf]]),
    ...item("why leaves are green", 38, 762, true, DAY, 15),
    ...item("what a pore is for", 38, 786, true, DAY, 15),
    ...item("why plants need water", 250, 762, true, DAY, 15),
    ...item("why sugar, not light, is food", 250, 786, false, DAY, 15),
  ];
}

export const PLANT_PAGE: SamplePage = {
  paper: { template: "dots", tone: "white" },
  painting: PLANT,
  drawn: plantPage,
  last: () => say("Test on Friday: know both steps", 64, 268, 18, RED, 60),
};

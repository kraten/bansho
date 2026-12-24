/* More painted pages, for the notebooks in the homepage's pictures of the app: a bowl of ramen, three days at a lake, and the moon. */

import type { PageElement, StrokeElement } from "../src/model/pageFile";
import { arrow, BLACK, BLUE, coloured, DAY, edges, free, GREEN, item, NIGHT, oval, RED, say, type Point } from "../src/site/notes";
import { SHOPPING } from "../src/site/sync";
import { line, painting, picture, type SamplePage } from "../src/site/pages";
import lake from "./pictures/lake.webp";
import moon from "./pictures/moon.webp";
import ramen from "./pictures/ramen.webp";

const RAMEN = painting(2, ramen, 760, 728);
const LAKE = painting(3, lake, 1000, 673);
const MOON = painting(4, moon, 553, 560);

/** Ramen for two, with what to buy. Its boxes stand empty: the homepage ticks them itself (`SHOPPING`). */
function ramenPage(): PageElement[] {
  return [
    picture(RAMEN, 316, 12, 238),
    ...say("Ramen for two", 36, 48, 40, RED, 6),
    ...SHOPPING.items.flatMap((text, row) => item(text, SHOPPING.x, SHOPPING.first + row * SHOPPING.apart, false, DAY, SHOPPING.size)),
    ...say("nori", 556, 56, 17, GREEN, 10),
    arrow([[572, 62], [562, 76], [542, 84]], GREEN, 1.8, 3, 0.6),
    ...say("egg: 6 min", 218, 148, 17, BLUE, 11),
    arrow([[290, 137], [312, 131], [342, 136]], BLUE, 2, 4, 0.7),
    ...say("pork", 550, 188, 17, RED, 12),
    arrow([[562, 172], [554, 160], [528, 152]], RED, 1.8, 5, 0.6),
    // Further down the page.
    ...say("How", 36, 382, 32, RED, 30),
    ...say("1. Warm the stock. Do not boil it.", 38, 426, 23, BLACK, 31),
    ...say("2. Stir the miso in off the heat.", 38, 462, 23, BLACK, 32),
    ...say("3. Noodles: one minute less than it says.", 38, 498, 23, BLACK, 33),
    ...say("4. Bowl, noodles, stock, then the rest.", 38, 534, 23, BLACK, 34),
    ...say("Next time", 36, 620, 32, RED, 35),
    ...say("Two eggs each. One was not enough.", 38, 664, 23, BLACK, 36),
  ];
}

/** Three days at a lake. */
function lakePage(): PageElement[] {
  const route: readonly Point[] = [[90, 626], [130, 586], [196, 598], [240, 556], [300, 546], [352, 494], [420, 486]];
  return [
    picture(LAKE, 276, 14, 300),
    ...say("The lake, 3 days", 36, 48, 38, GREEN, 6),
    ...say("Fri", 38, 80, 21.5, BLUE, 7),
    ...say("drive up, swim", 88, 80, 21.5, BLACK, 6),
    ...say("Sat", 38, 103, 21.5, BLUE, 9),
    ...line(88, 103, 21.5, [["up the mountain!", BLACK, DAY.leaf]]),
    ...say("Sun", 38, 126, 21.5, BLUE, 11),
    ...say("pancakes, home", 88, 126, 21.5, BLACK, 12),
    ...say("our cabin", 514, 190, 17, RED, 13),
    arrow([[542, 173], [536, 146], [510, 124]], RED, 2, 4, 0.7),
    // Further down the page: the way there.
    ...say("The way there", 36, 382, 32, GREEN, 30),
    coloured([[392, 520, 456], [380, 528, 476], [392, 520, 496]], 26, DAY.sky),
    ...[0, 1, 2, 3, 4, 5].flatMap((i) => edges([route[i]!, route[i + 1]!], BLACK, 2.6, 40 + i)),
    oval(90, 626, 7, 7, RED, 3, 0, 1.05, 50),
    free([[418, 472], [428, 486], [446, 460]], RED, 3.4, 51),
    ...say("home", 58, 662, 22, BLACK, 31),
    ...say("shop: get bread", 214, 608, 22, BLACK, 32),
    ...say("lake", 434, 526, 22, BLUE, 33),
    ...item("Boots", 38, 736, true, DAY, 23),
    ...item("Tent", 182, 736, true, DAY, 23),
    ...item("Torch", 316, 736, false, DAY, 23),
  ];
}

const PALE = 0xfff1e2a6;

/** The moon, on night paper. */
function moonPage(): PageElement[] {
  const { ink, blue, red, yellow } = NIGHT;
  /** The moon in one of its shapes, the lit part filled in. */
  const phase = (x: number, lit: "none" | "right" | "all" | "left", seed: number): StrokeElement[] => {
    const rows = [-15, -5, 5, 15].map((dy): [number, number, number] => {
      const half = Math.sqrt(24 * 24 - dy * dy) - 5;
      return [x - (lit === "right" ? 0 : half), x + (lit === "left" ? 0 : half), 446 + dy];
    });
    return [...(lit === "none" ? [] : [coloured(rows, 11, PALE)]), oval(x, 446, 25, 25, ink, 2.2, 0, 1.03, seed)];
  };
  return [
    picture(MOON, 350, 16, 218),
    ...say("The moon", 36, 48, 40, PALE, 6),
    ...say("We only ever see", 38, 80, 21.5, ink, 5),
    ...line(38, 103, 21.5, [["the same side.", ink, yellow]]),
    ...say("It turns as it goes round.", 38, 126, 21.5, ink, 7),
    ...say("old lava", 274, 66, 17, blue, 9),
    arrow([[332, 62], [352, 66], [386, 88]], blue, 1.8, 3, 0.6),
    ...say("crater", 548, 196, 17, red, 11),
    arrow([[562, 180], [554, 166], [532, 156]], red, 1.8, 4, 0.6),
    // Further down the page.
    ...say("One month", 36, 382, 32, PALE, 30),
    ...phase(80, "none", 41),
    ...phase(218, "right", 42),
    ...phase(356, "all", 43),
    ...phase(494, "left", 44),
    ...say("new", 60, 502, 22, ink, 31),
    ...say("half", 200, 502, 22, ink, 32),
    ...say("full", 340, 502, 22, ink, 33),
    ...say("half", 476, 502, 22, ink, 34),
    ...say("How far?", 36, 604, 32, PALE, 35),
    ...say("384,400 km. Thirty Earths in a row", 38, 648, 23, ink, 36),
    ...say("would fit in the gap.", 38, 682, 23, ink, 37),
  ];
}

export const RAMEN_PAGE: SamplePage = { paper: { template: "dots", tone: "ivory" }, painting: RAMEN, drawn: ramenPage, last: () => say("Invite Sam!", 38, 226, 22, RED, 61) };
export const LAKE_PAGE: SamplePage = { paper: { template: "blank", tone: "white" }, painting: LAKE, drawn: lakePage, last: () => say("Bring the good camera", 38, 151, 22, RED, 62) };
export const MOON_PAGE: SamplePage = { paper: { template: "blank", tone: "night" }, painting: MOON, drawn: moonPage, last: () => say("Look up tonight!", 38, 151, 22, NIGHT.red, 63) };

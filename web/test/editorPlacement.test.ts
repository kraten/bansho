import { describe, expect, test } from "vitest";
import {
  EDITOR_BAR_REACH,
  TRAY_REACH_WITH_MENU,
  barsOnOneLine,
  besideSelection,
  editorBarReach,
  hangBelow,
  menuSpot,
  pageCountText,
  pageIndicator,
  selectionBarSpot,
  zoomNoteLift,
  type Rect,
} from "../src/editor/placement";

const tablet = { width: 1280, height: 800 };

function overlaps(a: Rect, b: Rect): boolean {
  return Math.min(a.right, b.right) > Math.max(a.left, b.left) && Math.min(a.bottom, b.bottom) > Math.max(a.top, b.top);
}

describe("the bars at the top", () => {
  test("keep to one line down to 560 wide, and take a second line under it", () => {
    expect(barsOnOneLine(1280)).toBe(true);
    expect(barsOnOneLine(560)).toBe(true);
    expect(barsOnOneLine(559)).toBe(false);
    expect(editorBarReach(1280)).toBe(EDITOR_BAR_REACH);
    expect(editorBarReach(411)).toBe(EDITOR_BAR_REACH + 56);
  });

  test("say where the page in view stands, counted from one", () => {
    expect(pageIndicator(1, 5)).toBe("2 of 5");
    expect(pageIndicator(0, 1)).toBe("1 of 1");
    expect(pageCountText(1)).toBe("1 page");
    expect(pageCountText(5)).toBe("5 pages");
  });

  test("the zoom note stands beside the tray on a wide screen, above it on a narrow one, and low when locked", () => {
    expect(zoomNoteLift(1280, false)).toBe(4);
    expect(zoomNoteLift(800, false)).toBe(TRAY_REACH_WITH_MENU);
    expect(zoomNoteLift(800, true)).toBe(4);
  });
});

describe("the selection bar", () => {
  const bar = { width: 258, height: 48 };
  const top = EDITOR_BAR_REACH + 10;
  const foot = tablet.height - TRAY_REACH_WITH_MENU - 10;

  test("stands above the selection, centred on it, as Android's render has it", () => {
    const selection = { left: 450, top: 260, right: 750, bottom: 380 };
    expect(selectionBarSpot(selection, bar, tablet, top, foot, 10)).toEqual({ x: 471, y: 202 });
  });

  test("keeps clear of the bars at the top, going below a selection right under them", () => {
    const selection = { left: 450, top: 20, right: 650, bottom: 100 };
    const spot = selectionBarSpot(selection, bar, tablet, top, foot, 10);
    expect(spot.y).toBeGreaterThanOrEqual(EDITOR_BAR_REACH + 10);
    expect(spot).toEqual({ x: 421, y: 110 });
    expect(overlaps(selection, { left: spot.x, top: spot.y, right: spot.x + bar.width, bottom: spot.y + bar.height })).toBe(false);
  });

  test("never covers a shape it could stand beside", () => {
    const selection = { left: 450, top: 310, right: 650, bottom: 450 };
    const wide = { width: 340, height: 48 };
    const spot = selectionBarSpot(selection, wide, tablet, top, foot, 10);
    expect(overlaps(selection, { left: spot.x, top: spot.y, right: spot.x + wide.width, bottom: spot.y + wide.height })).toBe(false);
  });

  test("goes to the side when there is no room above or below", () => {
    const selection = { left: 300, top: 80, right: 600, bottom: 660 };
    const spot = selectionBarSpot(selection, bar, tablet, top, foot, 10);
    expect(spot.x).toBe(610);
    expect(overlaps(selection, { left: spot.x, top: spot.y, right: spot.x + bar.width, bottom: spot.y + bar.height })).toBe(false);
  });

  test("stands at the top when the selection fills the screen", () => {
    const selection = { left: 0, top: 0, right: 1280, bottom: 800 };
    const spot = selectionBarSpot(selection, bar, tablet, top, foot, 10);
    expect(spot.y).toBe(top);
    expect(spot.x).toBe(511);
  });

  test("stays inside the canvas at its edges", () => {
    const selection = { left: 1200, top: 300, right: 1270, bottom: 400 };
    const spot = selectionBarSpot(selection, bar, tablet, top, foot, 10);
    expect(spot.x + bar.width).toBeLessThanOrEqual(tablet.width - 10);
    expect(spot.x).toBeGreaterThanOrEqual(10);
  });
});

describe("a card about the selection", () => {
  test("opens to the selection's right, level with its top", () => {
    expect(besideSelection(tablet, { left: 450, top: 260, right: 750, bottom: 380 }, { width: 200, height: 220 }, 10, 14)).toEqual({ x: 764, y: 260 });
  });

  test("opens to its left when the right has no room", () => {
    expect(besideSelection(tablet, { left: 700, top: 260, right: 1150, bottom: 380 }, { width: 200, height: 220 }, 10, 14)).toEqual({ x: 486, y: 260 });
  });

  test("goes against the roomier edge when neither side fits, and stays in the window", () => {
    const spot = besideSelection(tablet, { left: 300, top: 700, right: 1100, bottom: 790 }, { width: 400, height: 300 }, 10, 14);
    expect(spot).toEqual({ x: 10, y: 490 });
  });
});

describe("the paper card", () => {
  test("hangs under its button, centred on it as far as the window allows", () => {
    const button = { left: 1062, top: 10, right: 1110, bottom: 58 };
    expect(hangBelow(button, { width: 372, height: 240 }, tablet, 10, 11)).toEqual({ x: 1280 - 372 - 11, y: 68 });
    expect(hangBelow({ left: 600, top: 10, right: 648, bottom: 58 }, { width: 372, height: 240 }, tablet, 10, 11)).toEqual({ x: 438, y: 68 });
  });
});

describe("a drop-down menu", () => {
  test("hangs from the more button, its end on the button's end, six below it", () => {
    const more = { left: 1218, top: 10, right: 1266, bottom: 58 };
    expect(menuSpot(more, { width: 256, height: 554 }, tablet)).toEqual({ x: 1010, y: 64 });
  });

  test("starts at its button's start when it fits there", () => {
    const button = { left: 521, top: 336, right: 569, bottom: 376 };
    expect(menuSpot(button, { width: 160, height: 304 }, tablet)).toEqual({ x: 521, y: 382 });
  });

  test("goes above its button when there is no room below", () => {
    const button = { left: 521, top: 600, right: 569, bottom: 640 };
    expect(menuSpot(button, { width: 160, height: 304 }, tablet)).toEqual({ x: 521, y: 600 - 6 - 304 });
  });
});

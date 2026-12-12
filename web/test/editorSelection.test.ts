import { describe, expect, test } from "vitest";
import { cleanWeb, isWeb, linkedPage, nextAlign, pageLink, selectionButtons, sizeSteps, type SelectionInfo, type SelectionLook } from "../src/editor/model";
import { vectorStyle } from "../src/model/vector";
import {
  HANDLE_REACH,
  KNOB_OFFSET,
  chromeReach,
  frameAround,
  frameDegrees,
  frameOf,
  knobOf,
  onHandle,
  onKnob,
  onSide,
  pointOf,
  type Point,
} from "../src/editor/selectionChrome";

const box = { left: 450, top: 260, right: 750, bottom: 380, count: 1 };
const ink = 0xff1c2120;

const shapeLook: SelectionLook = {
  style: vectorStyle(ink, { roundEdges: true }),
  lines: false,
  boxes: true,
  roundable: true,
  kind: "rectangle",
  lineType: null,
  startHead: null,
  endHead: null,
};

const arrowLook: SelectionLook = { ...shapeLook, lines: true, boxes: false, roundable: false, kind: null, lineType: "curved", startHead: "none", endHead: "arrow" };

const tail = ["link", "arrange", "duplicate", "delete", "rule", "done"];

describe("the selection bar's buttons", () => {
  test("ink alone offers its colour, a link, arrange, duplicate, delete and done", () => {
    expect(selectionButtons(box)).toEqual(["colour", ...tail]);
  });

  test("stickers alone offer no colour", () => {
    expect(selectionButtons({ ...box, canRecolour: false })).toEqual(tail);
  });

  test("a shape has its style and its fill before its colour", () => {
    expect(selectionButtons({ ...box, look: shapeLook })).toEqual(["style", "fill", "colour", ...tail]);
  });

  test("an arrow has its style, but nothing to fill", () => {
    expect(selectionButtons({ ...box, look: arrowLook })).toEqual(["style", "colour", ...tail]);
  });

  test("words put their font, size and look first, between rules", () => {
    const words: SelectionInfo = {
      ...box,
      words: { font: "lora", fontSize: 18, bold: true, italic: false, underline: false, strike: false, align: "start" },
    };
    expect(selectionButtons(words)).toEqual([
      "font", "size", "rule", "bold", "italic", "underline", "strike", "align", "rule",
      "colour", ...tail,
    ]);
  });

  test("a table alone has its rows and columns", () => {
    expect(selectionButtons({ ...box, table: { rows: 3, columns: 3, header: true } })).toEqual(["colour", "table", ...tail]);
  });

  test("a picture alone can lose its background, and takes no colour", () => {
    expect(selectionButtons({ ...box, canRecolour: false, picture: true })).toEqual(["cutout", ...tail]);
  });

  test("alignment steps from start to centre to end and round again", () => {
    expect(nextAlign("start")).toBe("center");
    expect(nextAlign("center")).toBe("end");
    expect(nextAlign("end")).toBe("start");
  });

  test("the letter size shows in whole points, a point less or more a touch", () => {
    expect(sizeSteps(18)).toEqual({ whole: 18, smaller: 17, larger: 19 });
    expect(sizeSteps(16.6)).toEqual({ whole: 17, smaller: 16, larger: 18 });
  });
});

describe("links", () => {
  test("a page is linked by its id", () => {
    const id = "01890a5d-ac96-774b-bcce-b302099a8057";
    expect(pageLink(id)).toBe(`bansho://page/${id}`);
    expect(linkedPage(pageLink(id))).toBe(id);
    expect(linkedPage("https://example.org")).toBeNull();
    expect(linkedPage(null)).toBeNull();
  });

  test("a web address as typed is made whole, or refused", () => {
    expect(cleanWeb("example.org/a")).toBe("https://example.org/a");
    expect(cleanWeb("  <https://en.wikipedia.org/wiki/Cell>  ")).toBe("https://en.wikipedia.org/wiki/Cell");
    expect(cleanWeb("")).toBeNull();
    expect(cleanWeb("not a link")).toBeNull();
    expect(cleanWeb("localhost")).toBeNull();
    expect(isWeb("https://example.org")).toBe(true);
    expect(isWeb("bansho://page/x")).toBe(false);
  });
});

describe("the selection's frame", () => {
  // As SelectionChromeTest draws it, at one pixel to the dp.
  const upright = frameAround(70, 110, 230, 190);

  function turned(degrees: number): ReturnType<typeof frameAround> {
    return { ...upright, angle: (degrees * Math.PI) / 180 };
  }

  test("the knob stands above the middle of the top edge and turns with the box", () => {
    expect(knobOf(upright)).toEqual({ x: 150, y: 110 - KNOB_OFFSET });
    const quarter = knobOf(turned(90));
    expect(quarter.x).toBeCloseTo(150 + 40 + KNOB_OFFSET);
    expect(quarter.y).toBeCloseTo(150);
    expect(onKnob(turned(90), quarter.x + 5, quarter.y - 5)).toBe(true);
    expect(onKnob(turned(90), 150, 150)).toBe(false);
  });

  test("the sizing handle is on the bottom right corner, the side handles on the sides", () => {
    expect(onHandle(upright, 230 + HANDLE_REACH - 1, 190)).toBe(true);
    expect(onHandle(upright, 70, 110)).toBe(false);
    expect(onSide(upright, 230, 150)).toBe(1);
    expect(onSide(upright, 72, 152)).toBe(-1);
    expect(onSide(upright, 150, 150)).toBe(0);
  });

  test("its corners give back the frame they came from, turned or not", () => {
    const frame = turned(30);
    const corners = ([[-1, -1], [1, -1], [1, 1], [-1, 1]] as const).map(([sx, sy]) => pointOf(frame, sx * frame.halfW, sy * frame.halfH));
    const again = frameOf(corners as [Point, Point, Point, Point]);
    expect(again.cx).toBeCloseTo(frame.cx);
    expect(again.cy).toBeCloseTo(frame.cy);
    expect(again.halfW).toBeCloseTo(frame.halfW);
    expect(again.halfH).toBeCloseTo(frame.halfH);
    expect(again.angle).toBeCloseTo(frame.angle);
  });

  test("the turn reads in whole degrees, from -179 to 180", () => {
    expect(frameDegrees((30 * Math.PI) / 180)).toBe(30);
    expect(frameDegrees((-45 * Math.PI) / 180)).toBe(-45);
    expect(frameDegrees(Math.PI)).toBe(180);
    expect(frameDegrees((190 * Math.PI) / 180)).toBe(-170);
    expect(frameDegrees(0)).toBe(0);
  });

  test("what the bar keeps clear of holds the frame and its knob, with room", () => {
    for (const degrees of [0, 30]) {
      const frame = turned(degrees);
      const reach = chromeReach(frame);
      const knob = knobOf(frame);
      expect(reach.top).toBeLessThanOrEqual(knob.y - 13);
      for (const [sx, sy] of [[-1, -1], [1, -1], [1, 1], [-1, 1]] as const) {
        const corner = pointOf(frame, sx * frame.halfW, sy * frame.halfH);
        expect(corner.x).toBeGreaterThanOrEqual(reach.left + 10 - 1e-9);
        expect(corner.x).toBeLessThanOrEqual(reach.right - 10 + 1e-9);
        expect(corner.y).toBeLessThanOrEqual(reach.bottom - 10 + 1e-9);
      }
    }
    expect(chromeReach(upright)).toEqual({ left: 60, top: 110 - KNOB_OFFSET - 15, right: 240, bottom: 200 });
  });
});

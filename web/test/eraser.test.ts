import { describe, expect, test } from "vitest";
import { brushSpec, type BrushKind } from "../src/model/brush";
import { cut, erasePrecisely, sweepsAlong, touches, type Sweep } from "../src/model/eraser";
import { IDENTITY, fromBase64, type Affine, type StrokeElement } from "../src/model/pageFile";
import { decodeStroke } from "../src/model/strokeCodec";
import { strokePoints, type Sample, type StrokePoints } from "../src/model/strokePoints";

const pressureOnly = { pressure: true, tilt: false, orientation: false };
const none = { pressure: false, tilt: false, orientation: false };

function element(id: string, kind: BrushKind, size: number, points: StrokePoints, transform: Affine = IDENTITY): StrokeElement {
  return { type: "stroke", id, z: 1, brush: brushSpec(kind, 0xff000000, size), points, transform };
}

/** A horizontal line from x = 0 to x = 100 at y = 50, one sample every 10 points; pressure is x / 100. */
function horizontal(width = 2, transform: Affine = IDENTITY): StrokeElement {
  const samples: Sample[] = Array.from({ length: 11 }, (_, i) => ({ x: i * 10, y: 50, t: i * 10, pressure: i / 10 }));
  return element("s", "ballpoint", width, strokePoints(samples, "stylus", pressureOnly), transform);
}

function dot(x: number, y: number): StrokeElement {
  return element("d", "ballpoint", 2, strokePoints([{ x, y, t: 0 }], "unknown", none));
}

function tap(x: number, y: number, radius: number): Sweep {
  return { x0: x, y0: y, x1: x, y1: y, radius };
}

function sweep(x0: number, y0: number, x1: number, y1: number, radius: number): Sweep {
  return { x0, y0, x1, y1, radius };
}

function first(values: ArrayLike<number> | null | undefined): number {
  return values![0]!;
}

function last(values: ArrayLike<number> | null | undefined): number {
  return values![values!.length - 1]!;
}

/** A seeded random source in [0, 1), so the long test is the same on every run. */
function seeded(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let r = Math.imul(state ^ (state >>> 15), 1 | state);
    r = (r + Math.imul(r ^ (r >>> 7), 61 | r)) ^ r;
    return ((r ^ (r >>> 14)) >>> 0) / 4294967296;
  };
}

function counter(): () => string {
  let n = 0;
  return () => `piece-${++n}`;
}

describe("eraser, as on Android", () => {
  test("touches when the eraser disc overlaps the line", () => {
    expect(touches(horizontal(), tap(45, 53, 4))).toBe(true);
  });

  test("does not touch when the disc stops short of the ink", () => {
    // Line edge is at y = 51 (half of width 2). Disc reaches down to y = 51.5.
    expect(touches(horizontal(), tap(45, 56, 4.5))).toBe(false);
  });

  test("brush width counts toward a touch", () => {
    // Same disc as above, but a 12 point wide stroke reaches y = 56.
    expect(touches(horizontal(12), tap(45, 58, 4.5))).toBe(true);
  });

  test("a fast sweep that crosses the line touches it", () => {
    expect(touches(horizontal(), sweep(45, 0, 47, 100, 1))).toBe(true);
  });

  test("touch respects the element transform", () => {
    const moved = horizontal(2, [1, 0, 0, 1, 0, 200]);
    expect(touches(moved, tap(45, 50, 4))).toBe(false);
    expect(touches(moved, tap(45, 250, 4))).toBe(true);
  });

  test("cut returns null when nothing is under the eraser", () => {
    expect(cut(horizontal(), tap(45, 80, 4))).toBeNull();
  });

  test("cutting the middle leaves two pieces ending at the eraser edge", () => {
    // Reach = eraser radius 4 + half width 1 = 5, centred on x = 45.
    const pieces = cut(horizontal(), tap(45, 50, 4))!;
    expect(pieces).toHaveLength(2);
    const [left, right] = pieces as [StrokePoints, StrokePoints];
    expect(first(left.x)).toBeCloseTo(0, 3);
    expect(last(left.x)).toBeCloseTo(40, 2);
    expect(first(right.x)).toBeCloseTo(50, 2);
    expect(last(right.x)).toBeCloseTo(100, 3);
  });

  test("cut ends interpolate pressure and restart time at zero", () => {
    const pieces = cut(horizontal(), tap(45, 50, 2))!;
    const [left, right] = pieces as [StrokePoints, StrokePoints];
    // Reach 3, so the cut runs from x = 42 to x = 48. Pressure is x / 100.
    expect(last(left.x)).toBeCloseTo(42, 2);
    expect(Math.abs(last(left.pressure) - 0.42)).toBeLessThanOrEqual(0.002);
    expect(first(right.x)).toBeCloseTo(48, 2);
    expect(Math.abs(first(right.pressure) - 0.48)).toBeLessThanOrEqual(0.002);
    expect(right.t[0]).toBe(0);
    expect(left.tool).toBe("stylus");
    expect(right.tool).toBe("stylus");
    for (let i = 1; i < right.t.length; i++) expect(right.t[i]!).toBeGreaterThanOrEqual(right.t[i - 1]!);
  });

  test("cutting the start leaves one piece", () => {
    const pieces = cut(horizontal(), tap(0, 50, 4))!;
    expect(pieces).toHaveLength(1);
    expect(first(pieces[0]!.x)).toBeCloseTo(5, 2);
    expect(last(pieces[0]!.x)).toBeCloseTo(100, 3);
  });

  test("a sweep along the whole line erases everything", () => {
    expect(cut(horizontal(), sweep(-5, 50, 105, 50, 3))).toEqual([]);
  });

  test("a wide cut spanning several samples leaves clean ends", () => {
    const pieces = cut(horizontal(), sweep(30, 50, 70, 50, 4))!;
    expect(pieces).toHaveLength(2);
    expect(last(pieces[0]!.x)).toBeCloseTo(25, 2);
    expect(first(pieces[1]!.x)).toBeCloseTo(75, 2);
  });

  test("cut works in the element's own space when it is scaled", () => {
    // Drawn twice as large: page x runs 0 to 200, page y = 100.
    const scaled = horizontal(2, [2, 0, 0, 2, 0, 0]);
    const pieces = cut(scaled, tap(90, 100, 8))!;
    // Page reach = 8 + scaled half width 2 = 10, so the gap is page x 80 to 100,
    // which is local x 40 to 50.
    expect(pieces).toHaveLength(2);
    expect(Math.abs(last(pieces[0]!.x) - 40)).toBeLessThanOrEqual(0.02);
    expect(Math.abs(first(pieces[1]!.x) - 50)).toBeLessThanOrEqual(0.02);
  });

  test("a dot is erased whole or not at all", () => {
    expect(cut(dot(10, 10), tap(12, 10, 4))).toEqual([]);
    expect(cut(dot(10, 10), tap(30, 10, 4))).toBeNull();
    expect(touches(dot(10, 10), tap(12, 10, 4))).toBe(true);
  });

  test("tiny leftovers are dropped instead of becoming specks", () => {
    // Erase everything except the last 0.01 of a point.
    expect(cut(horizontal(), sweep(0, 50, 96.99, 50, 2))).toEqual([]);
  });

  // Long winding strokes, cut by an eraser wandering across them: the eraser
  // that removes only what it covers must agree, every step, with the one that
  // removes a whole stroke on whether it touched the stroke at all. Pieces it
  // skips without measuring must never be pieces it should have cut.
  test("cutting agrees with touching on long winding strokes", () => {
    const random = seeded(7);
    for (let strokeIndex = 0; strokeIndex < 12; strokeIndex++) {
      let x = 300;
      let y = 400;
      let heading = random() * 6;
      const samples: Sample[] = [];
      for (let i = 0; i < 1500; i++) {
        heading += (random() - 0.5) * 0.7;
        x = Math.min(Math.max(x + Math.cos(heading) * 1.6, 10), 590);
        y = Math.min(Math.max(y + Math.sin(heading) * 1.6, 10), 830);
        samples.push({ x, y, t: i * 4 });
      }
      const stroke = element(`s${strokeIndex}`, "pen", 1.4, strokePoints(samples, "unknown", none));
      for (let step = 0; step < 60; step++) {
        const x0 = random() * 600;
        const y0 = random() * 840;
        const s = sweep(x0, y0, x0 + random() * 20 - 10, y0 + random() * 20 - 10, 4 + random() * 12);
        const left = cut(stroke, s);
        expect(left !== null).toBe(touches(stroke, s));
        if (left !== null) {
          // What is left never has more samples than there were, give or take the two new ends of each piece.
          const total = left.reduce((sum, piece) => sum + piece.x.length, 0);
          expect(total).toBeLessThanOrEqual(stroke.points.x.length + 2 * left.length);
        }
      }
    }
  });
});

describe("erasePrecisely", () => {
  test("a cut through the middle gives two pieces whose samples decode", () => {
    const stroke = horizontal();
    const result = erasePrecisely(stroke, [{ x: 45, y: 50 }], 4, counter())!;
    expect(result.pieces).toHaveLength(2);
    for (const piece of result.pieces) {
      const decoded = decodeStroke(fromBase64(piece.samples)!);
      expect(decoded.x.length).toBe(piece.points.x.length);
      expect(decoded.x.length).toBeGreaterThanOrEqual(2);
      expect(decoded.t[0]).toBe(0);
      for (let i = 1; i < decoded.t.length; i++) expect(decoded.t[i]!).toBeGreaterThanOrEqual(decoded.t[i - 1]!);
      for (let i = 0; i < decoded.x.length; i++) {
        expect(Math.abs(decoded.x[i]! - piece.points.x[i]!)).toBeLessThanOrEqual(0.005);
        expect(Math.abs(decoded.y[i]! - piece.points.y[i]!)).toBeLessThanOrEqual(0.005);
      }
      expect(piece.element.points).toBe(piece.points);
    }
    expect(last(result.pieces[0]!.points.x)).toBeCloseTo(40, 2);
    expect(first(result.pieces[1]!.points.x)).toBeCloseTo(50, 2);
  });

  test("pieces get new ids and keep the stroke's z, brush, transform and other fields", () => {
    const stroke: StrokeElement = { ...horizontal(2, [1, 0, 0, 1, 0, 200]), extra: { link: "page-2" } };
    const result = erasePrecisely(stroke, [{ x: 45, y: 250 }], 4, counter())!;
    expect(result.pieces.map((p) => p.element.id)).toEqual(["piece-1", "piece-2"]);
    for (const { element: piece } of result.pieces) {
      expect(piece.z).toBe(stroke.z);
      expect(piece.brush).toBe(stroke.brush);
      expect(piece.transform).toBe(stroke.transform);
      expect(piece.type).toBe("stroke");
      expect(piece.extra).toBe(stroke.extra);
    }
  });

  test("a cut at an end gives one piece", () => {
    const result = erasePrecisely(horizontal(), [{ x: 100, y: 50 }], 4, counter())!;
    expect(result.pieces).toHaveLength(1);
    const points = result.pieces[0]!.points;
    expect(first(points.x)).toBeCloseTo(0, 3);
    expect(last(points.x)).toBeCloseTo(95, 2);
  });

  test("a miss returns null", () => {
    expect(erasePrecisely(horizontal(), [{ x: 45, y: 80 }], 4, counter())).toBeNull();
    expect(erasePrecisely(horizontal(), [], 4, counter())).toBeNull();
  });

  test("erasing all of it leaves no pieces", () => {
    const result = erasePrecisely(horizontal(), [{ x: -5, y: 50 }, { x: 105, y: 50 }], 3, counter());
    expect(result).toEqual({ pieces: [] });
  });

  test("a drag that crosses the line twice leaves three pieces", () => {
    // Down across x = 20, along below the line, then up across x = 70.
    const path = [
      { x: 20, y: 30 },
      { x: 20, y: 70 },
      { x: 70, y: 70 },
      { x: 70, y: 30 },
    ];
    const result = erasePrecisely(horizontal(), path, 2, counter())!;
    expect(result.pieces).toHaveLength(3);
    const [a, b, c] = result.pieces.map((p) => p.points) as [StrokePoints, StrokePoints, StrokePoints];
    // Reach 3 around each crossing.
    expect(last(a.x)).toBeCloseTo(17, 2);
    expect(first(b.x)).toBeCloseTo(23, 2);
    expect(last(b.x)).toBeCloseTo(67, 2);
    expect(first(c.x)).toBeCloseTo(73, 2);
  });

  test("a transformed stroke is cut where it appears on the page", () => {
    // Turned a quarter turn about the origin, then moved: local (x, 50) shows at page (300 - 50, 100 + x).
    const quarter: Affine = [0, 1, -1, 0, 300, 100];
    const stroke = horizontal(2, quarter);
    // Where the stroke was before the transform, nothing is there now.
    expect(erasePrecisely(stroke, [{ x: 45, y: 50 }], 4, counter())).toBeNull();
    // Local x = 45 shows at page (250, 145).
    const result = erasePrecisely(stroke, [{ x: 250, y: 145 }], 4, counter())!;
    expect(result.pieces).toHaveLength(2);
    expect(last(result.pieces[0]!.points.x)).toBeCloseTo(40, 2);
    expect(first(result.pieces[1]!.points.x)).toBeCloseTo(50, 2);
    for (const piece of result.pieces) expect(piece.element.transform).toBe(quarter);
  });

  test("a stroke drawn larger is cut in its own space", () => {
    // Scaled by 3: page reach 9 = radius 6 + half width 3, so local 42 to 48.
    const stroke = horizontal(2, [3, 0, 0, 3, 0, 0]);
    const result = erasePrecisely(stroke, [{ x: 135, y: 150 }], 6, counter())!;
    expect(last(result.pieces[0]!.points.x)).toBeCloseTo(42, 2);
    expect(first(result.pieces[1]!.points.x)).toBeCloseTo(48, 2);
  });

  test("pressure channels survive into pieces", () => {
    const result = erasePrecisely(horizontal(), [{ x: 45, y: 50 }], 2, counter())!;
    for (const piece of result.pieces) {
      expect(piece.points.pressure).not.toBeNull();
      expect(piece.points.pressure!.length).toBe(piece.points.x.length);
      expect(piece.points.tilt).toBeNull();
      expect(piece.points.orientation).toBeNull();
      expect(piece.points.tool).toBe("stylus");
      const decoded = decodeStroke(fromBase64(piece.samples)!);
      expect(decoded.pressure).not.toBeNull();
      expect(decoded.tool).toBe("stylus");
      // Pressure is x / 100 all along the line.
      for (let i = 0; i < decoded.x.length; i++) {
        expect(Math.abs(decoded.pressure![i]! - decoded.x[i]! / 100)).toBeLessThanOrEqual(0.003);
      }
    }
  });

  test("tilt and orientation are interpolated too, orientation the short way round", () => {
    const turn = 2 * Math.PI;
    const points = strokePoints(
      [
        { x: 0, y: 0, t: 0, tilt: 0.2, orientation: turn - 0.1 },
        { x: 10, y: 0, t: 10, tilt: 0.4, orientation: 0.1 },
      ],
      "stylus",
      { pressure: false, tilt: true, orientation: true },
    );
    const stroke = element("o", "pen", 1, points);
    // Reach 1.5 around x = 5 leaves 0 to 3.5 and 6.5 to 10.
    const result = erasePrecisely(stroke, [{ x: 5, y: 0 }], 1, counter())!;
    const [left, right] = result.pieces.map((p) => p.points) as [StrokePoints, StrokePoints];
    expect(last(left.tilt)).toBeCloseTo(0.27, 3);
    // From 2 pi - 0.1 through 0 to 0.1: at 35% it is 2 pi - 0.03, at 65% it is 0.03.
    expect(last(left.orientation)).toBeCloseTo(turn - 0.03, 3);
    expect(first(right.orientation)).toBeCloseTo(0.03, 3);
  });

  test("sweepsAlong makes a tap of one point and a step between each pair", () => {
    expect(sweepsAlong([], 3)).toEqual([]);
    expect(sweepsAlong([{ x: 1, y: 2 }], 3)).toEqual([tap(1, 2, 3)]);
    expect(sweepsAlong([{ x: 1, y: 2 }, { x: 4, y: 6 }, { x: 5, y: 5 }], 3)).toEqual([
      sweep(1, 2, 4, 6, 3),
      sweep(4, 6, 5, 5, 3),
    ]);
  });
});

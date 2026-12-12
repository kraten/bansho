import { describe, expect, test } from "vitest";
import { Lasso, compose, elementAt, transformElement, translation, turnAndScaleAbout, unionBounds } from "../src/app/selection";
import { layoutWords } from "../src/ink/text";
import { brushSpec } from "../src/model/brush";
import { IDENTITY, type KeptElement, type ShapeElement, type StrokeElement, type TextElement } from "../src/model/pageFile";
import { strokePoints } from "../src/model/strokePoints";

const room = { pageWidth: 595.28 };

function line(id: string, x0: number, y0: number, x1: number, y1: number): StrokeElement {
  const points = strokePoints(
    [
      { x: x0, y: y0, t: 0 },
      { x: x1, y: y1, t: 10 },
    ],
    "mouse",
    { pressure: false, tilt: false, orientation: false },
  );
  return { type: "stroke", id, z: 0, brush: brushSpec("ballpoint", 0xff27479b, 1), points, transform: IDENTITY };
}

const square = (points: [number, number][]) => new Lasso(points.map(([x, y]) => ({ x, y })));

const box: ShapeElement = {
  type: "shape",
  id: "box",
  z: 1,
  transform: [1, 0, 0, 1, 100, 100],
  shape: {
    kind: "rectangle",
    style: { strokeColor: 0xff1c2120, fillColor: 0, fillStyle: "solid", strokeWidth: 2, strokeStyle: "solid", roughness: 0, roundEdges: false, opacity: 100 },
    seed: 1,
    width: 40,
    height: 20,
    points: [],
    lineType: "straight",
    startHead: "none",
    endHead: "none",
  },
};

describe("the lasso", () => {
  const loop = square([
    [0, 0],
    [50, 0],
    [50, 50],
    [0, 50],
  ]);

  test("takes a stroke when most of its length is inside", () => {
    expect(loop.takes(line("in", 10, 10, 40, 10), room)).toBe(true);
    // Two thirds inside: taken. A third inside: left.
    expect(loop.takes(line("mostly", 10, 20, 70, 20), room)).toBe(true);
    expect(loop.takes(line("barely", 30, 30, 90, 30), room)).toBe(false);
    expect(loop.takes(line("out", 60, 60, 90, 90), room)).toBe(false);
  });

  test("takes anything else when it goes round its middle", () => {
    expect(loop.takes(box, room)).toBe(false);
    const around = square([
      [90, 90],
      [130, 90],
      [130, 130],
      [90, 130],
    ]);
    expect(around.takes(box, room)).toBe(true);
  });

  test("a stray tap is not a loop", () => {
    expect(square([[1, 1]]).isUsable).toBe(false);
    expect(loop.isUsable).toBe(true);
  });

  test("a tap picks the topmost thing under it", () => {
    const under = { ...line("under", 100, 110, 140, 110), z: 0 };
    expect(elementAt([under, box], 100, 110, 3, room)?.id).toBe("box");
    expect(elementAt([under, box], 300, 300, 3, room)).toBeNull();
  });
});

describe("moving, turning and sizing", () => {
  test("compose runs the inner transform first", () => {
    const m = compose(translation(5, 0), [2, 0, 0, 2, 1, 1]);
    expect(m).toEqual([2, 0, 0, 2, 6, 1]);
  });

  test("ink and kept elements take the change into their transform", () => {
    const stroke = line("a", 0, 0, 10, 0);
    expect(transformElement(stroke, translation(3, 4)).transform).toEqual([1, 0, 0, 1, 3, 4]);
    const kept: KeptElement = { type: "kept", id: "k", z: 0, transform: IDENTITY, record: { type: "image" }, box: { width: 10, height: 10 } };
    expect(transformElement(kept, turnAndScaleAbout(0, 0, 0, 2)).transform).toEqual([2, 0, 0, 2, 0, 0]);
  });

  test("a shape grows by its box, not its transform, so its outline keeps its width", () => {
    const grown = transformElement(box, turnAndScaleAbout(100, 100, 0, 2)) as ShapeElement;
    expect(grown.shape.width).toBe(80);
    expect(grown.shape.height).toBe(40);
    expect(grown.shape.style.strokeWidth).toBe(2);
    expect(grown.transform).toEqual([1, 0, 0, 1, 100, 100]);
    // The far corner lands where the scaled box puts it.
    expect(unionBounds([grown], room)!.right).toBeCloseTo(181, 0);
  });

  test("a quarter turn stays exact", () => {
    const turned = transformElement(box, turnAndScaleAbout(120, 110, Math.PI / 2, 1));
    // The box's corner swings round its middle, (120, 110), which stays put.
    expect(turned.transform).toEqual([0, 1, -1, 0, 130, 90]);
    const [a, b, c, d, e, f] = turned.transform;
    expect([a * 20 + c * 10 + e, b * 20 + d * 10 + f]).toEqual([120, 110]);
  });

  test("words grow by their letters", () => {
    const words: TextElement = {
      type: "text",
      id: "w",
      z: 0,
      transform: [1, 0, 0, 1, 10, 10],
      text: "Hi",
      width: 50,
      height: 20,
      fontSize: 16,
      color: 0xff000000,
      font: "",
      autoWidth: false,
      bold: false,
      italic: false,
      underline: false,
      strike: false,
      align: "start",
    };
    const grown = transformElement(words, turnAndScaleAbout(10, 10, 0, 1.5)) as TextElement;
    expect(grown.fontSize).toBe(24);
    expect(grown.width).toBe(75);
    expect(grown.transform).toEqual([1, 0, 0, 1, 10, 10]);
  });
});

describe("laying out words", () => {
  // Every letter one unit wide, so lines are easy to count.
  const measure = (s: string) => s.length;

  test("wraps at word breaks within the width", () => {
    const layout = layoutWords("one two three four", 9, measure, 10, 9, 3);
    expect(layout.lines.map((l) => l.text)).toEqual(["one two", "three", "four"]);
    // Lines 1.25 letter sizes apart, with nothing above the first or below the last.
    expect(layout.height).toBe(2 * 12.5 + 12);
  });

  test("keeps the lines that were typed, empty ones too", () => {
    expect(layoutWords("a\n\nb", 50, measure, 10, 9, 3).lines.map((l) => l.text)).toEqual(["a", "", "b"]);
  });

  test("breaks a word longer than the box between its letters", () => {
    expect(layoutWords("abcdefghij", 4, measure, 10, 9, 3).lines.map((l) => l.text)).toEqual(["abcd", "efgh", "ij"]);
  });
});

import { describe, expect, test } from "vitest";
import { arranged, editedTable, frameAfter, frameHugging, linked, movedHandle, recoloured, restyled, selectionLook, snappedAngle, withCell } from "../src/app/edits";
import { turnAndScaleAbout, translation } from "../src/app/selection";
import { newTable } from "../src/ink/place";
import { elementLink, type PageElement, type ShapeElement } from "../src/model/pageFile";
import { vectorStyle } from "../src/model/vector";

const ink = 0xff1c2120;

function shape(id: string, kind: ShapeElement["shape"]["kind"], z: number, x = 0): ShapeElement {
  return {
    type: "shape",
    id,
    z,
    transform: [1, 0, 0, 1, x, 0],
    shape: {
      kind,
      style: vectorStyle(ink),
      seed: 1,
      width: kind === "line" ? 0 : 40,
      height: kind === "line" ? 0 : 30,
      points: kind === "line" ? [0, 0, 100, 0] : [],
      lineType: "straight",
      startHead: "none",
      endHead: kind === "line" ? "arrow" : "none",
    },
  };
}

const box = (e: PageElement) => {
  const x = e.transform[4];
  return { left: x, top: 0, right: x + 40, bottom: 30 };
};

describe("the stack", () => {
  const page = [shape("a", "rectangle", 0), shape("b", "ellipse", 1, 10), shape("c", "rectangle", 2, 500)];

  test("to the front and to the back move past everything", () => {
    const front = arranged(page, new Set(["a"]), "toFront", box);
    expect(Object.fromEntries(front.map((e) => [e.id, e.z]))).toEqual({ a: 2, b: 0, c: 1 });
    expect(arranged(page, new Set(["a"]), "toBack", box)).toEqual([]);
  });

  test("forward steps past the next thing that overlaps it, not past what is far away", () => {
    const forward = arranged(page, new Set(["a"]), "forward", box);
    expect(Object.fromEntries(forward.map((e) => [e.id, e.z]))).toEqual({ a: 1, b: 0 });
  });
});

describe("shapes and lines restyled", () => {
  test("a background goes to a shape, never to a line; a head goes to a line", () => {
    const filled = restyled(shape("a", "rectangle", 0), { kind: "background", argb: 0xffb2f2bb });
    expect(filled.shape.style.fillColor).toBe(0xffb2f2bb);
    const line = shape("l", "line", 0);
    expect(restyled(line, { kind: "background", argb: 0xffb2f2bb })).toBe(line);
    expect(restyled(line, { kind: "endHead", head: "triangle" }).shape.endHead).toBe("triangle");
  });

  test("a straight line made curved bows to the left of its way", () => {
    const curved = restyled(shape("l", "line", 0), { kind: "type", type: "curved" });
    expect(curved.shape.lineType).toBe("curved");
    expect(curved.shape.points).toHaveLength(6);
    expect(curved.shape.points[3]).toBeCloseTo(-20);
  });

  test("a line's middle pulled bends it; its ends go where they are put", () => {
    const line = shape("l", "line", 0).shape;
    const bent = movedHandle(line, 1, 50, 30);
    expect(bent.points).toEqual([0, 0, 50, 30, 100, 0]);
    expect(bent.lineType).toBe("curved");
    expect(movedHandle(line, 2, 120, 10).points).toEqual([0, 0, 120, 10]);
  });

  test("the look of a selection says what applies", () => {
    const look = selectionLook([shape("a", "rectangle", 0), shape("b", "rectangle", 1)]);
    expect(look?.boxes).toBe(true);
    expect(look?.lines).toBe(false);
    expect(look?.kind).toBe("rectangle");
    expect(selectionLook([shape("a", "rectangle", 0), shape("l", "line", 1)])?.kind).toBeNull();
  });
});

describe("colour and links", () => {
  test("ink and shapes take a colour", () => {
    expect((recoloured(shape("a", "rectangle", 0), 0xffc2382e) as ShapeElement).shape.style.strokeColor).toBe(0xffc2382e);
  });

  test("a link is set, and taken off again", () => {
    const element = shape("a", "rectangle", 0);
    const to = linked(element, "https://example.org/a");
    expect(elementLink(to)).toBe("https://example.org/a");
    expect(elementLink(linked(to, null))).toBeNull();
  });
});

describe("tables", () => {
  const table = newTable(3, 3, { x: 200, y: 200 });

  test("grow and shrink a row or a column at a time, within their limits", () => {
    const grown = editedTable(editedTable(table, "addRow"), "addColumn");
    expect(grown.rows).toBe(4);
    expect(grown.columns).toBe(4);
    expect(grown.cells.every((row) => row.length === 4)).toBe(true);
    const shrunk = editedTable(grown, "removeRow");
    expect(shrunk.rows).toBe(3);
    expect(editedTable(table, "toggleHeader").header).toBe(false);
  });

  test("a cell typed into keeps its words", () => {
    const typed = withCell(table, 1, 2, "Mitosis");
    expect(typed.cells[1]![2]).toBe("Mitosis");
    expect(typed.cells[0]![0]).toBe("");
  });
});

describe("the selection's frame", () => {
  test("hugs a turned box and turns with what it holds", () => {
    const frame = frameHugging(0, 0, 40, 30, translation(10, 10));
    expect(frame).toEqual({ cx: 30, cy: 25, halfW: 20, halfH: 15, angle: 0 });
    const turned = frameAfter(frame, turnAndScaleAbout(30, 25, Math.PI / 2, 1));
    expect(turned.cx).toBeCloseTo(30);
    expect(turned.angle).toBeCloseTo(Math.PI / 2);
    expect(turned.halfW).toBeCloseTo(20);
  });

  test("a turn settles on an eighth of a circle when it comes near", () => {
    expect(snappedAngle(Math.PI / 4 + 0.05)).toBeCloseTo(Math.PI / 4);
    expect(snappedAngle(0.3)).toBeCloseTo(0.3);
  });
});

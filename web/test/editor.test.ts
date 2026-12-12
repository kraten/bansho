import { describe, expect, test } from "vitest";
import { Editor } from "../src/app/editor";
import { brushOf, defaultTools, restoreTools } from "../src/app/tools";
import { penAngles } from "../src/ink/capture";
import { eraserTouches } from "../src/ink/draw";
import { brushSpec } from "../src/model/brush";
import { IDENTITY, emptyPage, type StrokeElement } from "../src/model/pageFile";
import { strokePoints } from "../src/model/strokePoints";

const none = { pressure: false, tilt: false, orientation: false };

function line(id: string, fromX: number, toX: number, y: number): Omit<StrokeElement, "z"> {
  const points = strokePoints(
    [
      { x: fromX, y, t: 0 },
      { x: toX, y, t: 10 },
    ],
    "mouse",
    none,
  );
  return { id, brush: brushSpec("ballpoint", 0xff27479b, 1), points, transform: IDENTITY };
}

describe("editor", () => {
  test("a new stroke goes on top, and undo and redo step through the page", () => {
    const editor = new Editor(emptyPage());
    editor.addStroke(line("a", 10, 50, 10));
    editor.addStroke(line("b", 10, 50, 20));
    expect(editor.page.strokes.map((s) => [s.id, s.z])).toEqual([
      ["a", 0],
      ["b", 1],
    ]);
    editor.undo();
    expect(editor.page.strokes.map((s) => s.id)).toEqual(["a"]);
    expect(editor.canRedo).toBe(true);
    editor.redo();
    expect(editor.page.strokes.map((s) => s.id)).toEqual(["a", "b"]);
    editor.undo();
    editor.addStroke(line("c", 10, 50, 30));
    expect(editor.canRedo).toBe(false);
  });

  test("an eraser sweep is one step in the history", () => {
    const editor = new Editor(emptyPage());
    editor.addStroke(line("a", 10, 50, 10));
    editor.addStroke(line("b", 10, 50, 20));
    const before = editor.page;
    editor.eraseLive(new Set(["a"]));
    editor.eraseLive(new Set(["b"]));
    editor.endErasing(before);
    expect(editor.page.strokes).toHaveLength(0);
    editor.undo();
    expect(editor.page.strokes.map((s) => s.id)).toEqual(["a", "b"]);
  });

  test("a sweep that takes nothing leaves no step behind", () => {
    const editor = new Editor(emptyPage());
    editor.addStroke(line("a", 10, 50, 10));
    const before = editor.page;
    editor.eraseLive(new Set(["nothing"]));
    editor.endErasing(before);
    editor.undo();
    expect(editor.page.strokes).toHaveLength(0);
  });
});

describe("eraser", () => {
  test("touches ink within its radius and the stroke's half width", () => {
    const stroke = { ...line("a", 0, 100, 50), z: 0 };
    expect(eraserTouches(stroke, 50, 55, 5)).toBe(true);
    expect(eraserTouches(stroke, 50, 56, 5)).toBe(false);
    expect(eraserTouches(stroke, 104, 50, 5)).toBe(true);
  });

  test("follows the stroke's transform", () => {
    const moved = { ...line("a", 0, 100, 50), z: 0, transform: [1, 0, 0, 1, 0, 100] as const };
    expect(eraserTouches(moved, 50, 50, 5)).toBe(false);
    expect(eraserTouches(moved, 50, 150, 5)).toBe(true);
  });
});

describe("tools", () => {
  test("start as Android's do: black pen, blue ballpoint, yellow highlighter", () => {
    const tools = defaultTools();
    expect(brushOf(tools, "pen")).toEqual({ kind: "pen", colorArgb: 0xff1c2120, size: 1.4 });
    expect(brushOf(tools, "ballpoint")).toEqual({ kind: "ballpoint", colorArgb: 0xff27479b, size: 1 });
    expect(brushOf(tools, "highlighter")).toEqual({ kind: "highlighter", colorArgb: 0xffffdf3d, size: 16 });
  });

  test("are restored where they make sense and fall back where they do not", () => {
    const tools = restoreTools({ tool: "eraser", pen: { colorIndex: 0, sizeIndex: 99 }, eraserIndex: 2 });
    expect(tools.tool).toBe("eraser");
    expect(tools.pen.colorIndex).toBe(0);
    expect(tools.pen.sizeIndex).toBe(2);
    expect(tools.eraserIndex).toBe(2);
    expect(restoreTools("nonsense")).toEqual(defaultTools());
  });
});

describe("pen angles", () => {
  const event = (fields: Record<string, number>) => ({ tiltX: 0, tiltY: 0, ...fields }) as unknown as PointerEvent;

  test("an upright pen has no tilt", () => {
    expect(penAngles(event({ altitudeAngle: Math.PI / 2, azimuthAngle: 0 })).tilt).toBe(0);
    expect(penAngles(event({})).tilt).toBe(0);
  });

  test("tilt is 0 upright to pi/2 flat, and orientation is 0 with the back end pointing left", () => {
    // Back end pointing right (azimuth 0), leaning 30 degrees from upright.
    const right = penAngles(event({ altitudeAngle: Math.PI / 3, azimuthAngle: 0 }));
    expect(right.tilt).toBeCloseTo(Math.PI / 6);
    expect(right.orientation).toBeCloseTo(Math.PI);
    // Back end pointing left.
    expect(penAngles(event({ altitudeAngle: Math.PI / 3, azimuthAngle: Math.PI })).orientation).toBeCloseTo(0);
    // Every orientation is below a full turn.
    expect(penAngles(event({ altitudeAngle: 1, azimuthAngle: Math.PI - 1e-12 })).orientation).toBeLessThan(Math.PI * 2);
  });

  test("older browsers' tilts in degrees give the same angles", () => {
    const fromTilt = penAngles(event({ tiltX: 30, tiltY: 0 }));
    expect(fromTilt.tilt).toBeCloseTo(Math.PI / 6);
    expect(fromTilt.orientation).toBeCloseTo(Math.PI);
    const down = penAngles(event({ tiltX: 0, tiltY: 45 }));
    expect(down.tilt).toBeCloseTo(Math.PI / 4);
    expect(down.orientation).toBeCloseTo((3 * Math.PI) / 2);
  });
});

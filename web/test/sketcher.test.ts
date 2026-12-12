import { describe, expect, test } from "vitest";
import { drawShape, shapeSketch } from "../src/ink/drawShape";
import type { Affine } from "../src/model/pageFile";
import {
  Lehmer,
  distanceTo,
  flatten,
  hit,
  hitOutline,
  insideFilled,
  route,
  sketch,
  touches,
  touchesLines,
  type SketchPath,
} from "../src/model/sketcher";
import {
  headLength,
  localBounds,
  paddedLocalBounds,
  saneStyle,
  vectorStyle,
  type FillStyle,
  type LineHead,
  type LineType,
  type StrokeStyle,
  type VectorKind,
  type VectorShape,
  type VectorStyle,
} from "../src/model/vector";

const INK = 0xff1e1e1e;

function box(kind: VectorKind, width: number, height: number, seed: number, style: Partial<VectorStyle> = {}): VectorShape {
  return {
    kind,
    style: vectorStyle(INK, style),
    seed,
    width,
    height,
    points: [],
    lineType: "straight",
    startHead: "none",
    endHead: "none",
  };
}

function line(
  points: number[],
  seed: number,
  lineType: LineType,
  startHead: LineHead,
  endHead: LineHead,
  style: Partial<VectorStyle> = {},
): VectorShape {
  return { kind: "line", style: vectorStyle(INK, style), seed, width: 0, height: 0, points, lineType, startHead, endHead };
}

function rough(fillColor: number, fillStyle: FillStyle, strokeWidth: number, strokeStyle: StrokeStyle, roughness: number, roundEdges: boolean) {
  return { fillColor, fillStyle, strokeWidth, strokeStyle, roughness, roundEdges };
}

/** VectorTest's diamond: cross-hatched, dashed, a quick hand, round edges. */
const diamond = box("diamond", 120, 80, 123_456, { ...rough(0xffa5d8ff, "cross-hatch", 4, "dashed", 2, true), opacity: 60 });

/** VectorTest's arrow: a ruled line with a dot at its start and an arrowhead at its end. */
function arrow(length: number, lineType: LineType = "straight", points: number[] = [0, 0, length, 0]): VectorShape {
  return line(points, 7, lineType, "dot", "arrow", { strokeWidth: 2, roughness: 0 });
}

const ruled = (width: number, height: number, fillColor = 0) => box("rectangle", width, height, 1, { roughness: 0, fillColor });

const coords = (path: SketchPath | null) => path?.coords ?? [];

describe("the hand's random numbers", () => {
  test("are rough.js's Lehmer generator, read as 32-bit floats", () => {
    // 123456 * 48271 = 5959344576, which wraps in 32 bits to 1664377280. As a
    // float that is 1664377344 (a tie, rounded to even), and over 2^31 it is
    // 0.775036096572876. The rest are what Android's Sketcher gives.
    const r = new Lehmer(123_456);
    expect([r.next(), r.next(), r.next(), r.next()]).toEqual([
      0.775036096572876, 0.7659790515899658, 0.5762379169464111, 0.5790503025054932,
    ]);
    // A seed of 0 starts as 1: 48271 / 2^31.
    const zero = new Lehmer(0);
    expect(zero.next()).toBe(48271 / 2 ** 31);
    expect(zero.next()).toBe(0.08503244817256927);
    // (2^31 - 1) * 48271 wraps to 2^31 - 48271, which rounds as a float to 2147435392.
    const max = new Lehmer(2_147_483_647);
    expect(max.next()).toBe(2_147_435_392 / 2 ** 31);
    expect(max.next()).toBe(0.9149675369262695);
  });
});

describe("the sketcher", () => {
  test("draws the same sketch every time, and another seed another hand", () => {
    const a = coords(sketch(diamond).outline);
    expect(coords(sketch({ ...diamond }).outline)).toEqual(a);
    expect(coords(sketch({ ...diamond, seed: 99 }).outline)).not.toEqual(a);
  });

  test("draws a ruled rectangle exactly", () => {
    const points = flatten(sketch(ruled(30, 20)).outline);
    expect(points).toEqual([
      [0, 0],
      [30, 0],
      [30, 20],
      [0, 20],
    ]);
  });

  // Each row is what Android's Sketcher.kt draws for the same shape: the
  // number of commands, of coordinates, the first point and the sum of every
  // coordinate. Any change in the order random numbers are drawn shows here.
  const shapes: Record<string, VectorShape> = {
    diamond,
    roughRect: box("rectangle", 100, 60, 1, rough(0xffffec99, "solid", 2, "solid", 1, false)),
    hachureEllipse: box("ellipse", 150.5, 90.25, 42, rough(0x80b2f2bb, "hachure", 2.5, "solid", 2, false)),
    tinyDottedEllipse: box("ellipse", 12, 8, -7, rough(0, "solid", 1, "dotted", 1, false)),
    roundTriangle: box("triangle", 200, 140, 2024, rough(0xffffc9c9, "cross-hatch", 1.3, "solid", 1, true)),
    bigRect: box("rectangle", 1000, 600, 2_147_483_647, rough(0xffd0bfff, "hachure", 3, "solid", 2, false)),
    minSeedDiamond: box("diamond", 40, 30, -2_147_483_648, rough(0, "solid", 2, "solid", 2, false)),
    zeroSeedRect: box("rectangle", 18, 16, 0, rough(0, "solid", 2, "solid", 1, false)),
    smallRect: box("rectangle", 9, 6, 5, rough(0, "solid", 2, "solid", 2, false)),
    ruledRoundRect: box("rectangle", 300, 200, 1, rough(0xffffffff, "solid", 2, "solid", 0, true)),
    ruledEllipse: box("ellipse", 80, 50, 1, rough(0, "solid", 2, "solid", 0, false)),
    curvedArrow: line([0, 0, 50, -30, 120, 20, 160, -10], 99, "curved", "triangle", "arrow", { strokeWidth: 2, roughness: 2 }),
    elbowDown: line([0, 0, 30, 80], 5, "elbow", "bar", "dot", { strokeWidth: 3, roughness: 1 }),
    straightArrow: arrow(80),
    roughPolyline: line([10.1, 20.2, 300.3, 40.4, 310.5, 700.7, 5, 6], -123_456_789, "straight", "arrow", "bar", {
      strokeWidth: 0.7,
      roughness: 2,
    }),
  };
  type Part = "outline" | "hatches" | "fill" | "heads" | "solidHeads";
  const android: [string, Part, number, number, [number, number], number][] = [
    ["diamond", "outline", 9, 50, [69.42064666748047, 6.6109185218811035], 2472.284187078476],
    ["diamond", "hatches", 20, 80, [91.75001525878906, 20.227481842041016], 3943.9480204582214],
    ["roughRect", "outline", 16, 64, [0.8572635650634766, 0.9638848304748535], 2480.9240761995316],
    ["roughRect", "fill", 5, 8, [0, 0], 320],
    ["hachureEllipse", "outline", 30, 172, [27.135421752929688, 13.233257293701172], 10152.565410137177],
    ["hachureEllipse", "hatches", 26, 104, [119.49807739257812, 13.806234359741211], 6038.320417881012],
    ["tinyDottedEllipse", "outline", 11, 62, [6.939372539520264, 0.09554839134216309], 309.35132978111506],
    ["roundTriangle", "outline", 14, 76, [109.26265716552734, 13.451687812805176], 7219.58460521698],
    ["roundTriangle", "hatches", 122, 488, [98.87271118164062, 8.022727966308594], 47849.402468681335],
    ["bigRect", "hatches", 192, 768, [993.7774658203125, -1.3732435703277588], 299707.6449753791],
    ["minSeedDiamond", "outline", 16, 64, [16, -4], 928.0000057220459],
    ["zeroSeedRect", "outline", 16, 64, [0.7715373039245605, 0.8674962520599365], 528.8703165054321],
    ["smallRect", "outline", 16, 64, [0.08589522540569305, 0.24582712352275848], 243.45217302197125],
    ["ruledRoundRect", "outline", 10, 34, [32, 0], 4032.0000076293945],
    ["ruledEllipse", "outline", 6, 26, [80, 25], 885.0000076293945],
    ["curvedArrow", "outline", 8, 40, [0.1763627529144287, 1.2167136669158936], 1589.6349084377289],
    ["curvedArrow", "heads", 20, 80, [145.2375946044922, -5.413868427276611], 2440.9481703042984],
    ["curvedArrow", "solidHeads", 4, 6, [0, 0], 4.142886638641357],
    ["elbowDown", "outline", 12, 48, [0.2863173484802246, 0.8194236755371094], 1287.2305699586868],
    ["elbowDown", "heads", 4, 16, [10.295265197753906, -1.060328722000122], 16.49247717857361],
    ["straightArrow", "solidHeads", 25, 48, [-2.0981465809200017e-7, -4.799999713897705], -7.200493428172194e-7],
    ["roughPolyline", "outline", 12, 48, [9.228511810302734, 21.893939971923828], 10722.386092662811],
    ["roughPolyline", "heads", 12, 48, [8.609223365783691, 3.909207582473755], 671.9601013660431],
  ];
  test.each(android)("draws %s's %s as Android does", (name, part, verbs, count, first, sum) => {
    const path = sketch(shapes[name]!)[part];
    expect(path).not.toBeNull();
    expect(path!.verbs.length).toBe(verbs);
    expect(path!.coords.length).toBe(count);
    expect(path!.coords.slice(0, 2)).toEqual(first);
    expect(path!.coords.reduce((total, v) => total + v, 0)).toBe(sum);
  });

  test("rounds a ruled rectangle's corners a quarter of its short side, at most 32 points", () => {
    const outline = sketch(shapes.ruledRoundRect!).outline;
    // Leaves the top left corner 32 along the top, runs to 32 short of the top right, and curves round it.
    expect(outline.coords.slice(0, 10)).toEqual([32, 0, 268, 0, 289.3333435058594, 0, 300, 10.666666030883789, 300, 32]);
  });

  test("draws a dashed or dotted outline in one pass, a solid one in two", () => {
    const moves = (shape: VectorShape) => sketch(shape).outline.verbs.filter((verb) => verb === 0).length;
    const solid = box("rectangle", 100, 60, 3, { roughness: 1 });
    expect(moves(solid)).toBe(8);
    expect(moves({ ...solid, style: { ...solid.style, strokeStyle: "dashed" } })).toBe(4);
    expect(moves({ ...solid, style: { ...solid.style, strokeStyle: "dotted" } })).toBe(4);
  });

  test("gives a line's heads the same size however long the line", () => {
    const headSpan = (shape: VectorShape) => {
      const head = flatten(sketch(shape).heads!);
      return Math.max(...head.map(([x]) => x)) - Math.min(...head.map(([x]) => x));
    };
    const short = headSpan(arrow(80));
    const long = headSpan(arrow(800));
    expect(Math.abs(short - long)).toBeLessThan(0.01);
    expect(Math.abs(short - headLength(2) * Math.cos((25 * Math.PI) / 180))).toBeLessThan(1);
    expect(headLength(2)).toBe(15);
  });

  test("runs an elbow across, down and across when it goes further across", () => {
    const elbow = arrow(0, "elbow", [0, 0, 100, 60]);
    expect(route(elbow)).toEqual([
      [0, 0],
      [50, 0],
      [50, 60],
      [100, 60],
    ]);
    // Its middle point says where it turns.
    expect(route({ ...elbow, points: [0, 0, 20, 999, 100, 60] })).toEqual([
      [0, 0],
      [20, 0],
      [20, 60],
      [100, 60],
    ]);
    expect(route({ ...elbow, points: [0, 0, 30, 30, 100, 60] })).toEqual([
      [0, 0],
      [30, 0],
      [30, 60],
      [100, 60],
    ]);
  });

  test("runs an elbow down, across and down when it goes further down", () => {
    const elbow = arrow(0, "elbow", [0, 0, 30, 80]);
    expect(route(elbow)).toEqual([
      [0, 0],
      [0, 40],
      [30, 40],
      [30, 80],
    ]);
    expect(route({ ...elbow, points: [0, 0, 999, 20, 30, 80] })).toEqual([
      [0, 0],
      [0, 20],
      [30, 20],
      [30, 80],
    ]);
    // As far down as across, it goes across first.
    expect(route({ ...elbow, points: [0, 0, -40, 40] })[1]).toEqual([-20, 0]);
  });

  test("runs a curve through the point it was pulled to, with no corner there", () => {
    const bent = arrow(100, "curved", [0, 0, 50, -40, 100, 0]);
    const path = hitOutline(bent)[0]!;
    let i = 0;
    path.forEach(([, y], k) => {
      if (y < path[i]![1]) i = k;
    });
    const top = path[i]!;
    expect(Math.abs(top[1] - -40)).toBeLessThan(0.5);
    const before = Math.atan2(top[1] - path[i - 1]![1], top[0] - path[i - 1]![0]);
    const after = Math.atan2(path[i + 1]![1] - top[1], path[i + 1]![0] - top[0]);
    // Between neighbouring samples a curve turns a little; a corner would turn 77 degrees.
    expect(Math.abs(after - before)).toBeLessThan(0.5);
  });
});

describe("finding a shape", () => {
  /** A point on the page in the shape's own space: the inverse of a move by (`dx`, `dy`). */
  const placed: Affine = [1, 0, 0, 1, 200, 100];
  const toLocal = (x: number, y: number): [number, number] => [x - placed[4], y - placed[5]];

  test("the eraser finds the outline and a filled inside", () => {
    const hollow = ruled(100, 60);
    expect(touches(hollow, ...toLocal(190, 130), ...toLocal(205, 130), 2)).toBe(true);
    // Hollow, its middle is paper: the eraser passes.
    expect(touches(hollow, ...toLocal(240, 125), ...toLocal(260, 135), 2)).toBe(false);
    const filled = ruled(100, 60, 0xffffec99);
    expect(touches(filled, ...toLocal(240, 125), ...toLocal(260, 135), 2)).toBe(true);
    // The precise eraser cuts only lines.
    expect(touchesLines(filled, ...toLocal(240, 125), ...toLocal(260, 135), 2)).toBe(false);
    expect(touchesLines(filled, ...toLocal(190, 130), ...toLocal(205, 130), 2)).toBe(true);
  });

  test("a tap hits the outline within the slop and half the outline's width, or a filled inside", () => {
    const hollow = ruled(100, 60);
    expect(distanceTo(hollow, 50, -5)).toBe(5);
    expect(hit(hollow, 50, -1.9, 1)).toBe(true);
    expect(hit(hollow, 50, -2.1, 1)).toBe(false);
    expect(hit(hollow, 50, 30, 1)).toBe(false);
    expect(hit(ruled(100, 60, 0xffffec99), 50, 30, 1)).toBe(true);
    expect(insideFilled(hollow, 50, 30)).toBe(false);
  });

  test("an ellipse is found by its curve, not its box", () => {
    const ellipse = box("ellipse", 100, 60, 4, { fillColor: 0xff000000 });
    expect(insideFilled(ellipse, 50, 30)).toBe(true);
    expect(insideFilled(ellipse, 3, 3)).toBe(false);
    expect(hit(ellipse, 3, 3, 1)).toBe(false);
    expect(hit(ellipse, 100, 30, 1)).toBe(true);
  });

  test("a line is found along its route, and is never filled", () => {
    const straight = arrow(100);
    expect(hit(straight, 50, 1.9, 1)).toBe(true);
    expect(hit(straight, 50, 2.1, 1)).toBe(false);
    expect(insideFilled(straight, 50, 0)).toBe(false);
    const elbow = arrow(0, "elbow", [0, 0, 100, 60]);
    expect(hit(elbow, 50, 30, 1)).toBe(true);
    expect(hit(elbow, 25, 30, 1)).toBe(false);
  });

  test("a closed outline's run ends where it began", () => {
    const run = hitOutline(box("triangle", 40, 30, 1))[0]!;
    expect(run).toEqual([
      [20, 0],
      [40, 30],
      [0, 30],
      [20, 0],
    ]);
  });
});

describe("a shape's extent", () => {
  test("is its box, or its points, padded for its width, its wobble and its heads", () => {
    expect(localBounds(diamond)).toEqual({ left: 0, top: 0, right: 120, bottom: 80 });
    // Half the outline's 4 points and 3 for each step of roughness.
    expect(paddedLocalBounds(diamond)).toEqual({ left: -8, top: -8, right: 128, bottom: 88 });
    const bent = arrow(100, "curved", [0, 0, 50, -40, 100, 0]);
    expect(localBounds(bent)).toEqual({ left: 0, top: -40, right: 100, bottom: 0 });
    // A ruled line with heads: half its width and an arrowhead's length, 1 + 15.
    expect(paddedLocalBounds(bent)).toEqual({ left: -16, top: -56, right: 116, bottom: 16 });
  });

  test("a style is kept within what can be stored and drawn", () => {
    const wild = vectorStyle(INK, { strokeWidth: 99, roughness: 7, opacity: 140 });
    expect(saneStyle(wild)).toMatchObject({ strokeWidth: 40, roughness: 2, opacity: 100 });
    expect(saneStyle({ ...wild, strokeWidth: Number.NaN, roughness: -1, opacity: -5 })).toMatchObject({
      strokeWidth: 2,
      roughness: 0,
      opacity: 0,
    });
  });
});

describe("drawing a shape", () => {
  /** A canvas that writes down what is done to it. */
  function recorder() {
    const calls: string[] = [];
    const ctx = {
      globalAlpha: 1,
      lineCap: "butt",
      lineJoin: "miter",
      lineWidth: 1,
      lineDashOffset: 0,
      strokeStyle: "",
      fillStyle: "",
      save: () => calls.push("save"),
      restore: () => calls.push("restore"),
      transform: (...m: number[]) => calls.push(`transform ${m.join(" ")}`),
      setLineDash: (dash: number[]) => calls.push(`dash ${dash.join(" ")}`),
      beginPath: () => calls.push("begin"),
      moveTo: () => {},
      lineTo: () => {},
      bezierCurveTo: () => {},
      closePath: () => {},
      fill: () => calls.push(`fill ${ctx.fillStyle}`),
      stroke: () => calls.push(`stroke ${ctx.strokeStyle} ${ctx.lineWidth} alpha ${ctx.globalAlpha}`),
    };
    return { ctx, calls };
  }

  test("paints the background, then the outline dashed and a little wider, then the heads", () => {
    const { ctx, calls } = recorder();
    const shape = box("rectangle", 100, 60, 2, { fillColor: 0x80ff0000, fillStyle: "hachure", strokeStyle: "dashed" });
    drawShape(ctx as unknown as CanvasRenderingContext2D, shape, [1, 0, 0, 1, 10, 20]);
    expect(calls).toEqual([
      "save",
      "transform 1 0 0 1 10 20",
      "dash ",
      "begin",
      `stroke rgb(255 0 0 / ${0x80 / 255}) 1 alpha 1`,
      "dash 8 10.5",
      "begin",
      "stroke rgb(30 30 30 / 1) 2.5 alpha 1",
      "dash ",
      "restore",
    ]);
    expect(ctx.lineCap).toBe("round");
    expect(shapeSketch(shape)).toBe(shapeSketch(shape));
  });

  test("fills solid heads and strokes the rest at the outline's width, never dashed", () => {
    const { ctx, calls } = recorder();
    const shape = line([0, 0, 100, 0], 1, "straight", "triangle", "arrow", { strokeStyle: "dotted", strokeWidth: 2 });
    drawShape(ctx as unknown as CanvasRenderingContext2D, shape, [1, 0, 0, 1, 0, 0]);
    expect(calls).toEqual([
      "save",
      "dash ",
      "dash 0.01 8.75",
      "begin",
      "stroke rgb(30 30 30 / 1) 2.5 alpha 1",
      "dash ",
      "begin",
      "fill rgb(30 30 30 / 1)",
      "begin",
      "stroke rgb(30 30 30 / 1) 2 alpha 1",
      "restore",
    ]);
  });

  test("fades the whole shape, and draws nothing at no opacity", () => {
    const { ctx, calls } = recorder();
    const shape = box("ellipse", 50, 50, 1, { opacity: 40 });
    drawShape(ctx as unknown as CanvasRenderingContext2D, shape, [1, 0, 0, 1, 0, 0]);
    expect(calls.filter((call) => call.startsWith("stroke"))).toEqual(["stroke rgb(30 30 30 / 1) 2 alpha 0.4"]);
    const none = recorder();
    drawShape(none.ctx as unknown as CanvasRenderingContext2D, { ...shape, style: { ...shape.style, opacity: 0 } }, [1, 0, 0, 1, 0, 0]);
    expect(none.calls).toEqual([]);
  });
});

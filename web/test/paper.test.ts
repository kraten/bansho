import { describe, expect, test } from "vitest";
import {
  CORNELL_HEAD_HEIGHT,
  CORNELL_SUMMARY_HEIGHT,
  GRID_SPACING,
  RULE_SPACING,
  RULED_BOTTOM_MARGIN,
  RULED_TOP_MARGIN,
  drawPaper,
  isBlank,
  isDarkTone,
  ruling,
  toneColor,
} from "../src/ink/paper";
import { A4, LETTER, PAPER_TEMPLATES, type PaperTemplate, type PaperTone } from "../src/store/types";

const f = Math.fround;

function rows(lines: Float32Array): number[][] {
  const out: number[][] = [];
  for (let i = 0; i < lines.length; i += 4) out.push([lines[i]!, lines[i + 1]!, lines[i + 2]!, lines[i + 3]!]);
  return out;
}

describe("ruling, as Android's Paper.kt lays it out", () => {
  test("ruled paper spaces its lines evenly inside the margins", () => {
    const rule = ruling("ruled", A4.width, A4.height);
    const lines = rows(rule.lines);
    // From 72 down to no lower than 842 - 36: 31 lines, 24 apart, the last at 792.
    expect(lines).toHaveLength(31);
    expect(lines[0]).toEqual([0, RULED_TOP_MARGIN, A4.width, RULED_TOP_MARGIN]);
    expect(lines[1]![1]! - lines[0]![1]!).toBe(RULE_SPACING);
    expect(lines[30]![1]).toBe(792);
    expect(lines[30]![1]).toBeLessThanOrEqual(A4.height - RULED_BOTTOM_MARGIN);
    expect(rule.accentLines).toHaveLength(0);
    expect(rule.dotSpacing).toBe(0);
  });

  test("grid lines are centred so both margins match", () => {
    const rule = ruling("grid", A4.width, A4.height);
    const lines = rows(rule.lines);
    const columns = lines.filter(([x0, , x1]) => x0 === x1);
    const across = lines.filter(([, y0, , y1]) => y0 === y1);
    // 595 / 14.173 holds 41 squares with 13.907 left over, split between the edges.
    expect(columns).toHaveLength(42);
    expect(across).toHaveLength(60);
    expect(columns[0]![0]).toBe(f(f(595 - f(41 * f(GRID_SPACING))) / 2));
    expect(columns[0]![0]).toBeCloseTo(6.9535, 4);
    expect(across[0]![1]).toBeCloseTo(2.8965, 4);
    const lastX = columns[41]![0]!;
    expect(A4.width - lastX).toBeCloseTo(columns[0]![0]!, 2);
    expect(columns[0]!.slice(1)).toEqual([0, columns[0]![0], A4.height]);
    expect(across[0]![2]).toBe(A4.width);
  });

  test("dots sit where the grid's lines cross", () => {
    const grid = rows(ruling("grid", A4.width, A4.height).lines);
    const dots = ruling("dots", A4.width, A4.height);
    expect(dots.lines).toHaveLength(0);
    expect(dots.dotSpacing).toBe(f(GRID_SPACING));
    expect(dots.dotOriginX).toBe(grid[0]![0]);
    expect(dots.dotOriginY).toBe(grid[42]![1]);
  });

  test("cornell paper has a title band, a cue column and a summary, and its strong lines meet", () => {
    for (const size of [A4, { width: A4.height, height: A4.width }, LETTER]) {
      const rule = ruling("cornell", size.width, size.height);
      const strong = rows(rule.accentLines);
      const head = CORNELL_HEAD_HEIGHT;
      const summaryY = size.height - CORNELL_SUMMARY_HEIGHT;
      const cueX = f(size.width * f(0.3));
      expect(strong).toEqual([
        [0, head, size.width, head],
        [cueX, head, cueX, summaryY],
        [0, summaryY, size.width, summaryY],
      ]);
      const ys = rows(rule.lines).map((line) => line[1]!);
      expect(ys.filter((y) => y > head && y < summaryY).length).toBeGreaterThan(10);
      expect(ys.filter((y) => y > summaryY).length).toBeGreaterThanOrEqual(3);
      for (const y of ys) {
        expect(Math.abs(y - head)).toBeGreaterThanOrEqual(RULE_SPACING / 2);
        expect(Math.abs(y - summaryY)).toBeGreaterThanOrEqual(RULE_SPACING / 2);
        expect(y).toBeLessThan(size.height);
      }
    }
  });

  test("cornell on A4: 25 rules for notes from 96, and 4 in the summary from 722", () => {
    const ys = rows(ruling("cornell", A4.width, A4.height).lines).map((line) => line[1]);
    expect(ys).toHaveLength(29);
    expect(ys[0]).toBe(96);
    expect(ys[24]).toBe(672);
    expect(ys.slice(25)).toEqual([722, 746, 770, 794]);
    expect(rows(ruling("cornell", A4.width, A4.height).accentLines)[1]![0]).toBe(178.5);
  });

  test("a short page keeps its cornell head and summary apart", () => {
    const rule = rows(ruling("cornell", 400, 200).accentLines);
    // The head is at most a quarter of the page, and the summary at least two lines below it.
    expect(rule[0]![1]).toBe(50);
    expect(rule[2]![1]).toBe(98);
  });

  test("blank paper has no ruling, and every other template has some", () => {
    for (const template of PAPER_TEMPLATES) {
      expect(isBlank(ruling(template, A4.width, A4.height))).toBe(template === "blank");
    }
  });
});

describe("tones", () => {
  test("the sheet colours are Android's", () => {
    expect(toneColor("white")).toBe("rgb(255, 255, 255)");
    expect(toneColor("ivory")).toBe("rgb(251, 245, 228)");
    expect(toneColor("mist")).toBe("rgb(233, 239, 234)");
    expect(toneColor("night")).toBe("rgb(27, 36, 33)");
    expect(isDarkTone("night")).toBe(true);
    expect(isDarkTone("ivory")).toBe(false);
  });
});

/** A canvas that writes down what is drawn on it. */
function recorder(scale: number) {
  const calls: { op: string; style?: string; width?: number; args?: number[] }[] = [];
  const ctx = {
    fillStyle: "",
    strokeStyle: "",
    lineWidth: 1,
    lineCap: "butt",
    save: () => calls.push({ op: "save" }),
    restore: () => calls.push({ op: "restore" }),
    getTransform: () => ({ a: scale, b: 0, c: 0, d: scale, e: 0, f: 0 }),
    setLineDash: () => undefined,
    fillRect: (...args: number[]) => calls.push({ op: "fillRect", style: ctx.fillStyle, args }),
    beginPath: () => undefined,
    moveTo: () => undefined,
    lineTo: () => undefined,
    arc: () => calls.push({ op: "arc" }),
    stroke: () => calls.push({ op: "stroke", style: ctx.strokeStyle, width: ctx.lineWidth }),
    fill: () => calls.push({ op: "fill", style: ctx.fillStyle }),
  };
  return { ctx: ctx as unknown as CanvasRenderingContext2D, calls };
}

describe("drawPaper", () => {
  const page = (paper: PaperTemplate, tone: PaperTone) => ({ width: A4.width, height: A4.height, paper, tone });

  test("fills the sheet in its tone, then rules it in the tone's colours", () => {
    const { ctx, calls } = recorder(4);
    drawPaper(ctx, page("cornell", "ivory"));
    expect(calls.find((c) => c.op === "fillRect")).toEqual({ op: "fillRect", style: "rgb(251, 245, 228)", args: [0, 0, A4.width, A4.height] });
    const strokes = calls.filter((c) => c.op === "stroke");
    expect(strokes).toEqual([
      { op: "stroke", style: "rgb(217, 207, 180)", width: 0.6 },
      { op: "stroke", style: "rgb(176, 159, 120)", width: 0.6 * 1.6 },
    ]);
  });

  test("lines are never thinner than a pixel on the screen", () => {
    const { ctx, calls } = recorder(0.5);
    drawPaper(ctx, page("ruled", "white"));
    expect(calls.find((c) => c.op === "stroke")).toEqual({ op: "stroke", style: "rgb(203, 211, 206)", width: 2 });
  });

  test("dots are filled in the stronger colour, and blank paper is only the sheet", () => {
    const dotted = recorder(2);
    drawPaper(dotted.ctx, page("dots", "night"));
    expect(dotted.calls.filter((c) => c.op === "arc")).toHaveLength(42 * 60);
    expect(dotted.calls.find((c) => c.op === "fill")).toEqual({ op: "fill", style: "rgb(94, 115, 107)" });
    const blank = recorder(2);
    drawPaper(blank.ctx, page("blank", "mist"));
    expect(blank.calls.map((c) => c.op)).toEqual(["save", "fillRect", "restore"]);
  });
});

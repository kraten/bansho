import { describe, expect, test } from "vitest";
import { defaultTools } from "../src/app/tools";
import { argbToHsv, hexCode, hsvToArgb } from "../src/tray/colour";
import { arrowTypeGlyph, edgesGlyph, fillGlyph, headGlyph, shapeGlyph, sloppinessGlyph, strokeStyleGlyph, towardBlack, widthGlyph } from "../src/tray/glyphs";
import { cleanWeb } from "../src/tray/insert";
import { aboveAnchor, abovePanel, aboveTool, dropDown, springEasing } from "../src/tray/kit";
import { editToolLook, withLookEdit } from "../src/tray/look";
import { vectorSample } from "../src/tray/panel";
import {
  SHAPE_CIRCLE,
  SHAPE_SQUARE,
  SHAPE_TRIANGLE,
  SLOT_WIDTH,
  ShapeStand,
  StickerStand,
  TRAY_REACH,
  TRAY_REACH_WITH_MENU,
  TRAY_SCALE,
} from "../src/tray/stand";
import { LINE_HEADS, LINE_TYPES, STROKE_STYLES } from "../src/model/vector";

describe("the tray's size", () => {
  test("is AFFiNE's 64-point toolbar drawn an eighth larger, sixteen clear of the foot", () => {
    expect(TRAY_SCALE).toBe(1.125);
    expect(TRAY_REACH).toBe(88);
    expect(TRAY_REACH_WITH_MENU).toBe(128);
  });

  test("its slots add up to Android's tray, 749 points across at the page's own size", () => {
    const pens = SLOT_WIDTH.pen + SLOT_WIDTH.ballpoint + SLOT_WIDTH.highlighter + SLOT_WIDTH.eraser + 3 * 4;
    const rest = SLOT_WIDTH.shape + SLOT_WIDTH.text + SLOT_WIDTH.picture + SLOT_WIDTH.web + SLOT_WIDTH.table + SLOT_WIDTH.stickers + SLOT_WIDTH.arrows;
    expect((pens + rest + 2 * 12) * TRAY_SCALE).toBeCloseTo(749.25);
  });
});

describe("the three shapes in their slot", () => {
  const rest = [0, 0, 0];

  test("the one in front is found first where they overlap", () => {
    // Where the circle and the triangle cross, at rest the triangle is drawn over the circle.
    expect(ShapeStand.shapeAt(0, 28, rest, -1)).toBe(SHAPE_TRIANGLE);
    // Brought to the front, the circle is found there instead.
    expect(ShapeStand.shapeAt(0, 28, rest, SHAPE_CIRCLE)).toBe(SHAPE_CIRCLE);
  });

  test("each is found where only it stands", () => {
    expect(ShapeStand.shapeAt(-25, -12, rest, -1)).toBe(SHAPE_SQUARE);
    expect(ShapeStand.shapeAt(-38, 28, rest, -1)).toBe(SHAPE_CIRCLE);
    expect(ShapeStand.shapeAt(18, 2, rest, -1)).toBe(SHAPE_TRIANGLE);
    expect(ShapeStand.shapeAt(40, -28, rest, -1)).toBe(-1);
  });

  test("a raised shape is found higher up", () => {
    expect(ShapeStand.shapeAt(-25, -20, rest, -1)).toBe(-1);
    expect(ShapeStand.shapeAt(-25, -20, [1, 0, 0], SHAPE_SQUARE)).toBe(SHAPE_SQUARE);
    expect(ShapeStand.squareTop(1)).toBe(-24);
    expect(ShapeStand.circleTop(1)).toBe(-11);
    expect(ShapeStand.triangleTop(1)).toBe(-20);
  });

  test("the one in front is drawn last", () => {
    expect(ShapeStand.paintOrder(-1)).toEqual([SHAPE_SQUARE, SHAPE_CIRCLE, SHAPE_TRIANGLE]);
    expect(ShapeStand.paintOrder(SHAPE_SQUARE).at(-1)).toBe(SHAPE_SQUARE);
    expect(ShapeStand.paintOrder(SHAPE_CIRCLE).at(-1)).toBe(SHAPE_CIRCLE);
  });
});

describe("the sticker and the arrow", () => {
  test("stand where Android stands them, and rise eight", () => {
    expect(StickerStand.left("face")).toBe(-39);
    expect(StickerStand.left("arrow")).toBe(-23);
    expect(StickerStand.top("face", 0)).toBe(-22);
    expect(StickerStand.top("arrow", 1)).toBe(-12);
  });
});

describe("where cards stand", () => {
  const window = { width: 1280, height: 800 };

  test("a card over a tool is centred on it, twenty above, and kept inside the window", () => {
    const tool = { left: 600, top: 712, right: 680, bottom: 784 };
    expect(aboveTool(tool, { width: 372, height: 300 }, window)).toEqual({ left: 454, top: 392 });
    const nearEdge = { left: 1240, top: 712, right: 1270, bottom: 784 };
    expect(aboveTool(nearEdge, { width: 396, height: 535 }, window).left).toBe(1280 - 396 - 11);
    expect(aboveTool(tool, { width: 372, height: 900 }, window).top).toBe(0);
  });

  test("a tool's settings card stands with its right edge past its button, never closer than 22 to the top", () => {
    const button = { left: 900, top: 677.5, right: 928, bottom: 705.5 };
    expect(abovePanel(button, { width: 332, height: 624 }, window)).toEqual({ left: 928 + 14 - 332, top: 33.5 });
    expect(abovePanel(button, { width: 332, height: 700 }, window).top).toBe(22);
    expect(abovePanel({ left: 10, top: 677, right: 38, bottom: 705 }, { width: 332, height: 300 }, window).left).toBe(12);
  });

  test("the palette is centred over its colour, fourteen above it", () => {
    const dot = { left: 400, top: 681.5, right: 420, bottom: 701.5 };
    expect(aboveAnchor(dot, { width: 196, height: 254 }, window)).toEqual({ left: 312, top: 413.5 });
  });

  test("a drop-down hangs under its button, or over it, or fills the window", () => {
    const low = { left: 300, top: 680, right: 450, bottom: 712 };
    expect(dropDown(low, { width: 280, height: 100 }, window)).toEqual({ left: 300, top: 574, maxHeight: 800 });
    expect(dropDown({ left: 300, top: 40, right: 450, bottom: 72 }, { width: 280, height: 100 }, window).top).toBe(78);
    expect(dropDown(low, { width: 280, height: 1500 }, window).top).toBe(0);
  });
});

describe("Compose's springs as easings", () => {
  test("start still, end where they are going, and the bouncier one overshoots", () => {
    const rise = springEasing(0.82, 520);
    const tilt = springEasing(0.55, 520);
    for (const spring of [rise, tilt]) {
      const points = spring.easing.slice("linear(".length, -1).split(", ").map(Number);
      expect(points[0]).toBe(0);
      expect(points.at(-1)).toBe(1);
      expect(spring.duration).toBeGreaterThan(150);
      expect(spring.duration).toBeLessThan(1000);
    }
    const peak = (easing: string) => Math.max(...easing.slice(7, -1).split(", ").map(Number));
    expect(peak(tilt.easing)).toBeGreaterThan(peak(rise.easing));
    expect(peak(tilt.easing)).toBeGreaterThan(1.1);
  });
});

describe("any colour", () => {
  test("goes round from hue, saturation and value and back", () => {
    for (const argb of [0xffc2382e, 0xff27479b, 0xff1f7a54, 0xfff2c94c, 0xff929292, 0xff000000, 0xffffffff]) {
      const [hue, saturation, value] = argbToHsv(argb);
      expect(hsvToArgb(hue, saturation, value)).toBe(argb);
    }
  });

  test("is pure at full saturation and value, and its code is upper case", () => {
    expect(hsvToArgb(0, 1, 1)).toBe(0xffff0000);
    expect(hsvToArgb(120, 1, 1)).toBe(0xff00ff00);
    expect(hsvToArgb(240, 1, 0.5)).toBe(0xff000080);
    expect(hexCode(0xff26bfa1)).toBe("#26BFA1");
  });
});

describe("a web address", () => {
  test("is made whole, as Android's Links.cleanWeb makes it", () => {
    expect(cleanWeb("en.wikipedia.org/wiki/Cell")).toBe("https://en.wikipedia.org/wiki/Cell");
    expect(cleanWeb("  <http://example.com/a>  ")).toBe("http://example.com/a");
    expect(cleanWeb("https://www.youtube.com/watch?v=dQw4w9WgXcQ")).toBe("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
  });

  test("is refused when it is not one", () => {
    expect(cleanWeb("")).toBeNull();
    expect(cleanWeb("localhost")).toBeNull();
    expect(cleanWeb("two words.com")).toBeNull();
    expect(cleanWeb("javascript://alert(1)")).toBeNull();
    expect(cleanWeb("ftp://example.com")).toBeNull();
  });
});

describe("a shape's look from its options", () => {
  test("each change is made to the look and nothing else", () => {
    const look = defaultTools().shapeLook;
    expect(withLookEdit(look, { kind: "background", argb: 0xffffc9c9 }).fillColor).toBe(0xffffc9c9);
    expect(withLookEdit(look, { kind: "fill", fill: "cross-hatch" }).fillStyle).toBe("cross-hatch");
    expect(withLookEdit(look, { kind: "line", style: "dotted" }).strokeStyle).toBe("dotted");
    expect(withLookEdit(look, { kind: "sloppiness", roughness: 0 }).roughness).toBe(0);
    expect(withLookEdit(look, { kind: "edges", round: false }).roundEdges).toBe(false);
    expect(withLookEdit(look, { kind: "opacity", opacity: 30 }).opacity).toBe(30);
    expect(withLookEdit(look, { kind: "startHead", head: "dot" })).toEqual(look);
  });

  test("the tools take a width as one of their own three, and heads as the arrow's", () => {
    const tools = defaultTools();
    editToolLook(tools, "shape", { kind: "width", width: 4 });
    expect(tools.shape.sizeIndex).toBe(2);
    editToolLook(tools, "shape", { kind: "width", width: 3 });
    expect(tools.shape.sizeIndex).toBe(2);
    editToolLook(tools, "arrow", { kind: "startHead", head: "bar" });
    editToolLook(tools, "arrow", { kind: "endHead", head: "triangle" });
    expect([tools.arrowStart, tools.arrowEnd]).toEqual(["bar", "triangle"]);
    editToolLook(tools, "arrow", { kind: "sloppiness", roughness: 2 });
    expect(tools.arrowLook.roughness).toBe(2);
    expect(tools.shapeLook.roughness).toBe(1);
  });
});

describe("what a tool's card shows it will draw", () => {
  test("a shape fills a box in the middle of the window", () => {
    const tools = defaultTools();
    tools.shapeKind = "diamond";
    const { shape, transform } = vectorSample(tools, "shape");
    expect(shape).toMatchObject({ kind: "diamond", width: 90, height: 56 });
    expect(transform).toEqual([1, 0, 0, 1, 105, 12]);
  });

  test("the shape tool's arrow is a straight line with a head at its end", () => {
    const tools = defaultTools();
    tools.shapeKind = "arrow";
    expect(vectorSample(tools, "shape").shape).toMatchObject({ kind: "line", lineType: "straight", startHead: "none", endHead: "arrow", points: [0, 0, 180, -24] });
  });

  test("a curved arrow bows through a middle point, an elbow runs from high to low", () => {
    const tools = defaultTools();
    tools.arrowType = "curved";
    expect(vectorSample(tools, "arrow").shape.points).toHaveLength(6);
    tools.arrowType = "elbow";
    const elbow = vectorSample(tools, "arrow");
    expect(elbow.shape.points).toEqual([0, 0, 180, 44]);
    expect(elbow.transform).toEqual([1, 0, 0, 1, 60, 18]);
  });
});

describe("the choices' drawings", () => {
  test("are whole drawings with no number left out", () => {
    const drawings = [
      ...(["line", "arrow", "rectangle", "ellipse", "triangle", "diamond"] as const).map((kind) => shapeGlyph(kind, "#a5d8ff")),
      ...LINE_TYPES.map(arrowTypeGlyph),
      ...[0, 1, 2].map(widthGlyph),
      ...STROKE_STYLES.map(strokeStyleGlyph),
      ...[0, 1, 2].map(sloppinessGlyph),
      edgesGlyph(true),
      edgesGlyph(false),
      ...(["solid", "hachure", "cross-hatch"] as const).map((fill) => fillGlyph(fill, "#ffc9c9")),
      ...LINE_HEADS.flatMap((head) => [headGlyph(head, true), headGlyph(head, false)]),
    ];
    for (const drawing of drawings) {
      expect(drawing).toMatch(/^<svg class="bt-glyph" viewBox="0 0 2[04] 2[04]"/);
      expect(drawing).not.toMatch(/NaN|undefined/);
    }
  });

  test("a line and an arrow are never filled; the closed shapes are", () => {
    expect(shapeGlyph("line", "#ffffff")).not.toContain('fill="#ffffff"');
    expect(shapeGlyph("triangle", "#ffffff")).toContain('fill="#ffffff"');
  });

  test("hachure is drawn a shade deeper than its wash", () => {
    expect(towardBlack("#ffffff", 0.22)).toBe("#c7c7c7");
    expect(fillGlyph("hachure", "#ffffff")).toContain("#c7c7c7");
  });
});

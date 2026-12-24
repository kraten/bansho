import { describe, expect, test } from "vitest";
import {
  BACKGROUNDS,
  DEFAULTS,
  ERASER_RADII,
  SHAPE_KINDS,
  TOOLS,
  TOOLS_KEY,
  brushOf,
  colorOf,
  defaultTools,
  drawsVectors,
  eraserRadius,
  fingerDraws,
  hasInk,
  hexColor,
  loadStoredTools,
  presetOf,
  restoreTools,
  setPreset,
  sizeOf,
  sizeRange,
  storeTools,
  vectorStyleOf,
  withColorAt,
  withSizeAt,
} from "../src/app/tools";

/** A storage that keeps what it is given, as a browser's would. */
function memory(): Storage {
  const kept = new Map<string, string>();
  return {
    get length() {
      return kept.size;
    },
    clear: () => kept.clear(),
    getItem: (key) => kept.get(key) ?? null,
    key: (index) => [...kept.keys()][index] ?? null,
    removeItem: (key) => void kept.delete(key),
    setItem: (key, value) => void kept.set(key, value),
  };
}

describe("nothing in hand", () => {
  test("is how every notebook opens, whatever was held in the last one", () => {
    const storage = memory();
    const tools = defaultTools();
    expect(tools.tool).toBe("hand");
    tools.tool = "highlighter";
    tools.highlighter.colorIndex = 4;
    storeTools(tools, storage);
    expect(loadStoredTools(storage).tool).toBe("hand");
    expect(loadStoredTools(storage).highlighter.colorIndex).toBe(4);
    // Kept by the app before this was so.
    storage.setItem(TOOLS_KEY, JSON.stringify({ ...tools, tool: "pen" }));
    expect(loadStoredTools(storage).tool).toBe("hand");
  });

  test("has no ink, no width and nothing to draw with", () => {
    expect(presetOf(defaultTools(), "hand")).toBeNull();
    expect(hasInk("hand")).toBe(false);
    expect(drawsVectors("hand")).toBe(false);
  });
});

describe("the tools start as Android's do", () => {
  test("in the same order, with the same ids", () => {
    expect(TOOLS).toEqual(["pen", "ballpoint", "highlighter", "eraser", "lasso", "shape", "text", "arrow", "hand"]);
    expect(SHAPE_KINDS).toEqual(["line", "arrow", "rectangle", "ellipse", "triangle", "diamond"]);
  });

  test("with Android's inks, widths and picks", () => {
    const tools = defaultTools();
    expect(hexColor(colorOf(tools.pen))).toBe("#1c2120");
    expect(sizeOf(tools.pen)).toBe(1.4);
    expect(hexColor(colorOf(tools.ballpoint))).toBe("#27479b");
    expect(hexColor(colorOf(tools.highlighter))).toBe("#ffdf3d");
    expect(sizeOf(tools.highlighter)).toBe(16);
    expect(tools.shape.sizes).toEqual([1, 2, 4]);
    expect(sizeOf(tools.shape)).toBe(2);
    expect(sizeOf(tools.text)).toBe(16);
    expect(tools.pen.colors.map(hexColor)).toEqual([
      "#c2382e", "#e2742b", "#f2c94c", "#1f7a54", "#27479b", "#6e52df", "#cf4a8f", "#929292", "#1c2120", "#ffffff",
    ]);
    expect(tools.shapeKind).toBe("rectangle");
    expect(tools.arrowType).toBe("straight");
    expect(tools.arrowStart).toBe("none");
    expect(tools.arrowEnd).toBe("arrow");
    expect(tools.eraserMode).toBe("stroke");
    expect(eraserRadius(tools)).toBe(10);
    expect(tools.fingerMode).toBe("auto");
    expect(tools.stylusSeen).toBe(false);
    expect(tools.textFont).toBe("");
  });

  test("shapes sketched by a steady hand with round corners, arrows with sharp ones, both whole", () => {
    const tools = defaultTools();
    expect(tools.shapeLook).toMatchObject({ roughness: 1, roundEdges: true, opacity: 100, fillColor: 0, fillStyle: "solid", strokeStyle: "solid" });
    expect(tools.arrowLook).toMatchObject({ roughness: 1, roundEdges: false, opacity: 100 });
  });

  test("with the palettes and backgrounds Android offers", () => {
    expect(DEFAULTS.PALETTE).toHaveLength(25);
    expect(DEFAULTS.HIGHLIGHT_PALETTE).toHaveLength(10);
    expect(BACKGROUNDS.map(hexColor)).toEqual(["#000000", "#ffc9c9", "#b2f2bb", "#a5d8ff", "#ffec99", "#d0bfff"]);
    expect(ERASER_RADII).toEqual([5, 10, 20]);
  });

  test("each start of its own, so editing one leaves the defaults alone", () => {
    const one = defaultTools();
    one.pen = withColorAt(one.pen, 0, 0xff123456);
    expect(defaultTools().pen.colors[0]).toBe(0xffc2382e);
    expect(DEFAULTS.PEN.colors[0]).toBe(0xffc2382e);
  });
});

describe("what the tools draw with", () => {
  test("ink goes on the page from the pens, the shapes and the arrows", () => {
    expect(TOOLS.filter(hasInk)).toEqual(["pen", "ballpoint", "highlighter", "shape", "arrow"]);
    expect(TOOLS.filter(drawsVectors)).toEqual(["shape", "arrow"]);
  });

  test("a pen's brush is its colour and width, kept within what can be drawn", () => {
    const tools = defaultTools();
    expect(brushOf(tools, "pen")).toEqual({ kind: "pen", colorArgb: 0xff1c2120, size: 1.4 });
    tools.pen = withSizeAt(tools.pen, 2, 0.01);
    expect(brushOf(tools, "pen").size).toBe(0.3);
  });

  test("a shape's style is its look with the preset's colour and width, its opacity kept", () => {
    const tools = defaultTools();
    tools.shapeLook = { ...tools.shapeLook, opacity: 40, fillColor: 0xffa5d8ff, fillStyle: "hachure" };
    tools.shape = { ...tools.shape, colorIndex: 0, sizeIndex: 2 };
    expect(vectorStyleOf(tools, "shape")).toMatchObject({ strokeColor: 0xffc2382e, strokeWidth: 4, opacity: 40, fillColor: 0xffa5d8ff, fillStyle: "hachure", roundEdges: true });
    expect(vectorStyleOf(tools, "arrow")).toMatchObject({ strokeColor: 0xff1c2120, strokeWidth: 2, opacity: 100, roundEdges: false });
  });

  test("a colour slot and a size are edited in place and picked", () => {
    const preset = withSizeAt(withColorAt(DEFAULTS.PEN, 3, 0x00abcdef), 4, 2.5);
    expect(preset.colors[3]).toBe(0xffabcdef);
    expect(preset.colorIndex).toBe(3);
    expect(preset.sizes[4]).toBe(2.5);
    expect(preset.sizeIndex).toBe(4);
  });

  test("the eraser and the lasso keep no preset", () => {
    const tools = defaultTools();
    expect(presetOf(tools, "eraser")).toBeNull();
    expect(presetOf(tools, "lasso")).toBeNull();
    setPreset(tools, "eraser", DEFAULTS.TEXT);
    expect(tools).toEqual(defaultTools());
    setPreset(tools, "text", { ...DEFAULTS.TEXT, sizeIndex: 3 });
    expect(sizeOf(tools.text)).toBe(26);
  });

  test("each tool's card reaches as fine and as wide as Android's", () => {
    expect(sizeRange("highlighter")).toEqual({ min: 4, max: 36 });
    expect(sizeRange("ballpoint")).toEqual({ min: 0.3, max: 5 });
    expect(sizeRange("text")).toEqual({ min: 8, max: 96 });
    expect(sizeRange("pen")).toEqual({ min: 0.3, max: 6 });
  });

  test("fingers draw until a pen has been used, unless told otherwise", () => {
    const tools = defaultTools();
    expect(fingerDraws(tools)).toBe(true);
    tools.stylusSeen = true;
    expect(fingerDraws(tools)).toBe(false);
    expect(fingerDraws(tools, false)).toBe(true);
    tools.fingerMode = "draw";
    expect(fingerDraws(tools)).toBe(true);
    tools.fingerMode = "navigate";
    expect(fingerDraws(tools, false)).toBe(false);
  });
});

describe("the tools are kept between visits", () => {
  test("everything Android keeps comes back as it was left", () => {
    const tools = defaultTools();
    tools.tool = "arrow";
    tools.pen = withColorAt(tools.pen, 1, 0xff26bfa1);
    tools.text = withSizeAt(tools.text, 2, 60);
    tools.shapeKind = "arrow";
    tools.shapeLook = { ...tools.shapeLook, fillColor: 0xff8ad3d0, fillStyle: "cross-hatch", strokeStyle: "dotted", roughness: 2, roundEdges: false, opacity: 55 };
    tools.arrowType = "elbow";
    tools.arrowStart = "dot";
    tools.arrowEnd = "triangle";
    tools.eraserMode = "precise";
    tools.eraserIndex = 2;
    tools.fingerMode = "navigate";
    tools.stylusSeen = true;
    tools.textFont = "lora";
    const storage = memory();
    storeTools(tools, storage);
    expect(storage.getItem(TOOLS_KEY)).not.toBeNull();
    expect(loadStoredTools(storage)).toEqual({ ...tools, tool: "hand" });
  });

  test("nothing kept, or a record that cannot be read, gives the defaults", () => {
    expect(loadStoredTools(memory())).toEqual(defaultTools());
    const storage = memory();
    storage.setItem(TOOLS_KEY, "{not json");
    expect(loadStoredTools(storage)).toEqual(defaultTools());
    expect(loadStoredTools(null)).toEqual(defaultTools());
  });

  test("a part that makes no sense falls back alone", () => {
    const tools = restoreTools({
      tool: "chisel",
      pen: { colors: [1, 2, 3], colorIndex: 4, sizes: [0.6, 1, 1.4, 2, 2.8, 900], sizeIndex: 1 },
      highlighter: { colors: Array(10).fill(0xffff0000), colorIndex: 12 },
      shapeKind: "hexagon",
      shapeLook: { fillStyle: "zigzag", roughness: 7, opacity: 101, roundEdges: "yes", fillColor: 0xffb2f2bb },
      arrowType: "spiral",
      eraserMode: "partial",
      eraserIndex: 3,
      textFont: "comic-sans",
    });
    expect(tools.pen.colors).toEqual(DEFAULTS.PEN.colors);
    expect(tools.pen.sizes).toEqual(DEFAULTS.PEN.sizes);
    expect(tools.pen.sizeIndex).toBe(1);
    expect(tools.highlighter.colors).toEqual(Array(10).fill(0xffff0000));
    expect(tools.highlighter.colorIndex).toBe(2);
    expect(tools.shapeKind).toBe("rectangle");
    expect(tools.shapeLook).toMatchObject({ fillStyle: "solid", roughness: 1, opacity: 100, roundEdges: true, fillColor: 0xffb2f2bb });
    expect(tools.arrowType).toBe("straight");
    expect(tools.eraserMode).toBe("stroke");
    expect(tools.eraserIndex).toBe(1);
    expect(tools.textFont).toBe("");
  });

  test("a letter size past what a pen may draw is kept for words", () => {
    const tools = restoreTools({ text: { sizes: [12, 16, 96, 26, 34, 44], sizeIndex: 2 } });
    expect(sizeOf(tools.text)).toBe(96);
  });

  test("Android's name for the eraser's size is read too, and kept colours are made opaque", () => {
    const tools = restoreTools({ eraserSizeIndex: 0, ballpoint: { colors: Array(10).fill(0x00123456) } });
    expect(tools.eraserIndex).toBe(0);
    expect(tools.ballpoint.colors[0]).toBe(0xff123456);
  });

  test("tools kept by the web's first tray still read", () => {
    const tools = restoreTools({
      tool: "shape",
      pen: { colorIndex: 0, sizeIndex: 3 },
      shapeKind: "diamond",
      shapeLook: { fillColor: 0, fillStyle: "solid", strokeStyle: "dashed", roughness: 0, roundEdges: false },
      eraserIndex: 0,
    });
    expect(tools.pen.colorIndex).toBe(0);
    expect(sizeOf(tools.pen)).toBe(2);
    expect(tools.shapeKind).toBe("diamond");
    expect(tools.shapeLook).toMatchObject({ strokeStyle: "dashed", roughness: 0, roundEdges: false, opacity: 100 });
  });
});

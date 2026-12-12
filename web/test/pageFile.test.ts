import { describe, expect, test } from "vitest";
import { brushSpec, type BrushKind } from "../src/model/brush";
import { formatId, nextId } from "../src/model/ids";
import {
  IDENTITY,
  PageReadError,
  decodePage,
  emptyPage,
  encodePage,
  toBase64,
  type Affine,
  type KeptElement,
  type PageFile,
  type ShapeElement,
  type StrokeElement,
  type TextElement,
} from "../src/model/pageFile";
import { decodeStroke, encodeStroke } from "../src/model/strokeCodec";
import { strokePoints } from "../src/model/strokePoints";

function stroke(id: string, z: number, kind: BrushKind = "pen", transform: Affine = IDENTITY): StrokeElement {
  const raw = strokePoints(
    [
      { x: 10, y: 30, t: 0, pressure: 0.2 },
      { x: 12.5, y: 31, t: 8, pressure: 0.5 },
      { x: 20, y: 29.75, t: 16, pressure: 0.4 },
    ],
    "stylus",
    { pressure: true, tilt: false, orientation: false },
  );
  return { type: "stroke", id, z, brush: brushSpec(kind, 0xff1e3a78, 2.5), points: decodeStroke(encodeStroke(raw)), transform };
}

function json(page: PageFile): Record<string, unknown> & { elements: Record<string, unknown>[] } {
  return JSON.parse(encodePage(page)) as Record<string, unknown> & { elements: Record<string, unknown>[] };
}

describe("page file", () => {
  test("a page reads back as it was written", () => {
    const page: PageFile = {
      ...emptyPage(),
      elements: [stroke("a", 0), stroke("b", 1, "highlighter", [1, 0, 0, 1, 40, -12.5])],
    };
    expect(decodePage(encodePage(page))).toEqual(page);
  });

  test("the file has the iPhone and iPad app's shape", () => {
    const file = json(emptyPage());
    expect(Object.keys(file)).toEqual(["elements", "format", "height", "version", "width"]);
    expect(file.format).toBe("bansho-page");
    expect(file.version).toBe(1);
    expect(file.width).toBe(595.28);
    expect(file.height).toBe(841.89);
  });

  test("elements use the linked folder's names and values", () => {
    const element = json({ ...emptyPage(), elements: [stroke("a", 3, "ballpoint", [1, 0, 0, 1, 5, 0])] }).elements[0]!;
    expect(Object.keys(element)).toEqual(["brush", "color", "id", "samples", "size", "transform", "type", "z"]);
    expect(element.type).toBe("stroke");
    expect(element.brush).toBe("ballpoint");
    expect(element.color).toBe("#FF1E3A78");
    expect(element.z).toBe(3);
    expect(element.size).toBe(2.5);
    expect(element.transform).toEqual([1, 0, 0, 1, 5, 0]);
    expect(typeof element.samples).toBe("string");
  });

  test("an untransformed stroke has no transform", () => {
    const element = json({ ...emptyPage(), elements: [stroke("a", 0)] }).elements[0]!;
    expect("transform" in element).toBe(false);
  });

  test("a damaged stroke is skipped and the rest of the page still loads", () => {
    const file = json({ ...emptyPage(), elements: [stroke("a", 0)] });
    const good = file.elements[0]!;
    file.elements.push(
      { ...good, id: "broken", samples: toBase64(Uint8Array.of(0x02, 0x00, 0x00)) },
      { ...good, id: "unknown brush", brush: "crayon" },
      { ...good, id: "not base64", samples: "%%%" },
      { ...good, id: "bad colour", color: "blue" },
      { ...good, id: "no size", size: 0 },
      { ...good, id: "short transform", transform: [1, 0, 0, 1] },
      { ...good, id: "fractional z", z: 1.5 },
      { ...good, id: "not a stroke", type: "text" },
      "not even an object" as unknown as Record<string, unknown>,
    );
    const page = decodePage(JSON.stringify(file));
    expect(page.elements.map((s) => s.id)).toEqual(["a"]);
    // Nothing is lost: what could not be read is written back as it came.
    expect(page.unread).toHaveLength(9);
    expect(json(page).elements.slice(1)).toEqual(file.elements.slice(1));
  });

  test("a page from a newer app is refused rather than misread", () => {
    const file = json(emptyPage());
    file.version = 2;
    expect(() => decodePage(JSON.stringify(file))).toThrow(PageReadError);
    try {
      decodePage(JSON.stringify(file));
    } catch (error) {
      expect((error as PageReadError).reason).toBe("newer-version");
    }
  });

  test("something that is not a page is refused", () => {
    expect(() => decodePage("not json")).toThrow(PageReadError);
    expect(() => decodePage("{}")).toThrow(PageReadError);
    expect(() => decodePage(JSON.stringify({ format: "bansho-page", version: 1 }))).toThrow(PageReadError);
  });

  test("colours are read as #AARRGGBB, and #RRGGBB as opaque", () => {
    const file = json({ ...emptyPage(), elements: [stroke("a", 0)] });
    file.elements[0]!.color = "#336699";
    expect((decodePage(JSON.stringify(file)).elements[0] as StrokeElement).brush.colorArgb).toBe(0xff336699);
  });

  test("a page written by the iPhone and iPad app reads", () => {
    // As Swift's JSONEncoder writes it: sorted keys, a space before each colon.
    const text = `{
  "elements" : [
    {
      "brush" : "pen",
      "color" : "#FF1C2120",
      "id" : "019b0f5e-8a00-7000-8000-000000000000",
      "samples" : "ATEBkAPYBAD+Dw==",
      "size" : 1.4,
      "type" : "stroke",
      "z" : 0
    }
  ],
  "format" : "bansho-page",
  "height" : 841.89,
  "version" : 1,
  "width" : 595.28
}`;
    const page = decodePage(text);
    expect(page.elements).toHaveLength(1);
    const read = page.elements[0] as StrokeElement;
    expect(read.brush).toEqual({ kind: "pen", colorArgb: 0xff1c2120, size: 1.4 });
    expect(read.points.tool).toBe("stylus");
    expect(Array.from(read.points.x)).toEqual([2]);
    expect(Array.from(read.points.pressure!)).toEqual([1]);
  });
});

describe("elements other than ink", () => {
  const text: TextElement = {
    type: "text",
    id: "words",
    z: 4,
    transform: [1, 0, 0, 1, 40, 60],
    text: "Hi there",
    width: 100,
    height: 20,
    fontSize: 16,
    color: 0xff27479b,
    font: "lora",
    autoWidth: true,
    bold: true,
    italic: false,
    underline: true,
    strike: false,
    align: "center",
  };
  const box: ShapeElement = {
    type: "shape",
    id: "box",
    z: 5,
    transform: [1, 0, 0, 1, 10, 10],
    shape: {
      kind: "rectangle",
      style: { strokeColor: 0xff1c2120, fillColor: 0xffffec99, fillStyle: "hachure", strokeWidth: 2, strokeStyle: "dashed", roughness: 1, roundEdges: true, opacity: 100 },
      seed: -123456,
      width: 80,
      height: 50,
      points: [],
      lineType: "straight",
      startHead: "none",
      endHead: "none",
    },
  };
  const arrow: ShapeElement = {
    type: "shape",
    id: "arrow",
    z: 6,
    transform: IDENTITY,
    shape: {
      kind: "line",
      style: { strokeColor: 0xffc2382e, fillColor: 0, fillStyle: "solid", strokeWidth: 4, strokeStyle: "solid", roughness: 0, roundEdges: false, opacity: 60 },
      seed: 7,
      width: 0,
      height: 0,
      points: [0, 0, 120, 40, 200, 0],
      lineType: "curved",
      startHead: "dot",
      endHead: "triangle",
    },
  };

  test("words and shapes go round as they were", () => {
    const page: PageFile = { ...emptyPage(), elements: [text, box, arrow] };
    expect(decodePage(encodePage(page))).toEqual(page);
  });

  test("they are written with the folder format's names", () => {
    const [words, shape, line] = json({ ...emptyPage(), elements: [text, box, arrow] }).elements;
    expect(words).toEqual({
      align: "center",
      autoWidth: true,
      bold: true,
      color: "#FF27479B",
      font: "lora",
      fontSize: 16,
      height: 20,
      id: "words",
      text: "Hi there",
      transform: [1, 0, 0, 1, 40, 60],
      type: "text",
      underline: true,
      width: 100,
      z: 4,
    });
    expect(shape).toMatchObject({ kind: "rectangle", width: 80, height: 50, stroke: "#FF1C2120", fill: "#FFFFEC99", fillStyle: "hachure", strokeStyle: "dashed", roundEdges: true, seed: -123456 });
    expect(line).toMatchObject({ kind: "line", points: [[0, 0], [120, 40], [200, 0]], lineType: "curved", startHead: "dot", endHead: "triangle", opacity: 60 });
    expect("fill" in line!).toBe(false);
  });

  test("pictures, stickers, tables and links are kept whole, and can still be moved", () => {
    const picture = { file: "ab".repeat(32), height: 150, id: "pic", type: "image", width: 200, z: 2, erased: [{ radius: 5, points: [[10, 20]] }] };
    const table = { id: "tab", type: "table", z: 3, rows: 1, columns: 2, columnWidths: [40, 60], rowHeights: [20], cells: [["a", "b"]], fontSize: 12, header: false, color: "#FF000000" };
    const file = { ...json(emptyPage()), elements: [picture, table] };
    const page = decodePage(JSON.stringify(file));
    const [kept, grid] = page.elements as KeptElement[];
    expect(kept!.type).toBe("kept");
    expect(kept!.box).toEqual({ width: 200, height: 150 });
    expect(grid!.box).toEqual({ width: 100, height: 20 });
    const moved: PageFile = { ...page, elements: [{ ...kept!, transform: [1, 0, 0, 1, 30, 40] }, grid!] };
    const written = json(moved).elements;
    expect(written[0]).toEqual({ ...picture, transform: [1, 0, 0, 1, 30, 40] });
    expect(written[1]).toEqual(table);
  });

  test("fields this app does not use ride along", () => {
    const file = json({ ...emptyPage(), elements: [stroke("a", 0), text] });
    file.elements[0]!.link = "https://example.org";
    file.elements[0]!.shape = "arrow";
    file.elements[1]!.link = "bansho://page/x";
    const written = json(decodePage(JSON.stringify(file))).elements;
    expect(written[0]).toMatchObject({ link: "https://example.org", shape: "arrow" });
    expect(written[1]).toMatchObject({ link: "bansho://page/x" });
  });

  test("words with no colour that shows are read as black, and a font from a newer app is kept", () => {
    const file = json({ ...emptyPage(), elements: [text] });
    file.elements[0]!.color = "#00FF0000";
    file.elements[0]!.font = "a-font-from-later";
    const read = decodePage(JSON.stringify(file)).elements[0] as TextElement;
    expect(read.color).toBe(0xff000000);
    expect(read.font).toBe("a-font-from-later");
  });
});

describe("ids", () => {
  test("ids are UUID version 7, laid out as on Android", () => {
    const entropy = Uint8Array.from({ length: 16 }, (_, i) => i);
    expect(formatId(0x0123_4567_89ab, entropy)).toBe("01234567-89ab-7607-8809-0a0b0c0d0e0f");
  });

  test("new ids are unique and sort by time", () => {
    const early = nextId(1_000_000);
    const late = nextId(2_000_000);
    expect(early).not.toBe(late);
    expect(early < late).toBe(true);
    expect(early).toHaveLength(36);
    expect(early).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
  });
});

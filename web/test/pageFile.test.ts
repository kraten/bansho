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
  type PageFile,
  type StrokeElement,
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
  return { id, z, brush: brushSpec(kind, 0xff1e3a78, 2.5), points: decodeStroke(encodeStroke(raw)), transform };
}

function json(page: PageFile): Record<string, unknown> & { elements: Record<string, unknown>[] } {
  return JSON.parse(encodePage(page)) as Record<string, unknown> & { elements: Record<string, unknown>[] };
}

describe("page file", () => {
  test("a page reads back as it was written", () => {
    const page: PageFile = {
      ...emptyPage(),
      strokes: [stroke("a", 0), stroke("b", 1, "highlighter", [1, 0, 0, 1, 40, -12.5])],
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
    const element = json({ ...emptyPage(), strokes: [stroke("a", 3, "ballpoint", [1, 0, 0, 1, 5, 0])] }).elements[0]!;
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
    const element = json({ ...emptyPage(), strokes: [stroke("a", 0)] }).elements[0]!;
    expect("transform" in element).toBe(false);
  });

  test("a damaged stroke is skipped and the rest of the page still loads", () => {
    const file = json({ ...emptyPage(), strokes: [stroke("a", 0)] });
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
    expect(decodePage(JSON.stringify(file)).strokes.map((s) => s.id)).toEqual(["a"]);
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
    const file = json({ ...emptyPage(), strokes: [stroke("a", 0)] });
    file.elements[0]!.color = "#336699";
    expect(decodePage(JSON.stringify(file)).strokes[0]!.brush.colorArgb).toBe(0xff336699);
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
    expect(page.strokes).toHaveLength(1);
    const read = page.strokes[0]!;
    expect(read.brush).toEqual({ kind: "pen", colorArgb: 0xff1c2120, size: 1.4 });
    expect(read.points.tool).toBe("stylus");
    expect(Array.from(read.points.x)).toEqual([2]);
    expect(Array.from(read.points.pressure!)).toEqual([1]);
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

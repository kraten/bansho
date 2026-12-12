import { describe, expect, test } from "vitest";
import { transformElement } from "../src/app/selection";
import { elementBounds, elementHit, localBox } from "../src/ink/draw";
import { erasePicture } from "../src/ink/pictures";
import { PICTURE_PAGE_SHARE, STICKER_PAGE_SHARE, cleanWebLink, newImage, newSticker, newTable, newWebCard, youTubeId } from "../src/ink/place";
import { fittedTable, resizedTable } from "../src/ink/tables";
import { resizedWebCard, webCardSize } from "../src/ink/webCards";
import { IDENTITY, MAX_ERASED_POINTS, tableMinRowHeight, type ImageElement, type StickerElement, type TableElement } from "../src/model/pageFile";
import { placedStickerSize } from "../src/stickers/shelf";

const HASH = "ab".repeat(32);
const A4 = { width: 595, height: 842 };
const room = { pageWidth: A4.width };

describe("placing, as Android's InkCanvasView places", () => {
  test("a sticker arrives at its pack's size, centred, with a fresh id", () => {
    const size = placedStickerSize("paper/star")!;
    const placed = newSticker("paper/star", 0, { x: 300, y: 400 }, A4)!;
    expect(placed).toMatchObject({ type: "sticker", sticker: "paper/star", z: 0, tint: 0, width: size.width, height: size.height });
    expect(placed.transform).toEqual([1, 0, 0, 1, 300 - size.width / 2, 400 - size.height / 2]);
    expect(placed.id).toMatch(/^[0-9a-f-]{36}$/);
    expect(newSticker("paper/star", 0, { x: 300, y: 400 }, A4)!.id).not.toBe(placed.id);
  });

  test("only an arrow keeps its tint", () => {
    expect(newSticker("arrows/arrow-28", 0xffe53935, { x: 100, y: 100 }, A4)!.tint).toBe(0xffe53935);
    expect(newSticker("paper/star", 0xffe53935, { x: 100, y: 100 }, A4)!.tint).toBe(0);
  });

  test("a sticker too large for a small page is made smaller, and kept on the page", () => {
    const art = placedStickerSize("paper/star")!;
    const page = { width: 40, height: 400 };
    const placed = newSticker("paper/star", 0, { x: 0, y: 0 }, page)!;
    const fit = Math.min(1, Math.min((40 * STICKER_PAGE_SHARE) / art.width, (400 * STICKER_PAGE_SHARE) / art.height));
    expect(placed.width).toBeCloseTo(art.width * fit, 9);
    expect(placed.transform[4]).toBe(0);
    expect(placed.transform[5]).toBe(0);
    expect(newSticker("nowhere/none", 0, { x: 0, y: 0 }, A4)).toBeNull();
  });

  test("a picture is a little over half the page, in its own shape", () => {
    const wide = newImage(HASH, 4000, 3000, { x: 297.5, y: 421 }, A4)!;
    const fit = Math.min((595 * PICTURE_PAGE_SHARE) / 4000, (842 * PICTURE_PAGE_SHARE) / 3000);
    expect(wide.width).toBeCloseTo(4000 * fit, 9);
    expect(wide.height).toBeCloseTo(3000 * fit, 9);
    expect(wide.erased).toEqual([]);
    expect(wide.transform[4]).toBeCloseTo(297.5 - wide.width / 2, 9);
    // Near an edge it stays on the page.
    const corner = newImage(HASH, 100, 100, { x: 590, y: 840 }, A4)!;
    expect(corner.transform[4]).toBeCloseTo(595 - corner.width, 9);
    expect(corner.transform[5]).toBeCloseTo(842 - corner.height, 9);
    expect(newImage(HASH, 0, 10, { x: 0, y: 0 }, A4)).toBeNull();
    expect(newImage("nope", 10, 10, { x: 0, y: 0 }, A4)).toBeNull();
  });

  test("a web address with no preview is a line of linked words with its site", () => {
    const card = newWebCard("https://www.example.org/a", "", { x: 300, y: 300 }, A4)!;
    expect(card).toMatchObject({ type: "web", kind: "link", title: "", description: "", site: "example.org", image: null });
    expect(card.height).toBeCloseTo(14 * 1.6, 9);
    expect(card.width).toBe(webCardSize("link", "https://www.example.org/a").width);
    expect(newWebCard("https://www.example.org/a", "A title")!.title).toBe("A title");
    expect(newWebCard("javascript:alert(1)", "")).toBeNull();
    expect(newWebCard("https://localhost", "")).toBeNull();
  });

  test("a preview card is 320 by 96, narrowed to fit a small page", () => {
    const card = newWebCard("https://example.org", "Title", { x: 0, y: 0 }, A4, { kind: "card", description: "Words" })!;
    expect([card.width, card.height]).toEqual([320, 96]);
    const narrow = newWebCard("https://example.org", "Title", { x: 0, y: 0 }, { width: 200, height: 300 }, { kind: "video" })!;
    expect(narrow.width).toBeCloseTo(152, 9);
    expect(narrow.height).toBeCloseTo(228 * (152 / 320), 9);
  });

  test("a table starts with a heading row and columns 110 wide, narrowing on a small page", () => {
    const table = newTable(3, 4, { x: 297.5, y: 421 }, A4);
    expect(table).toMatchObject({ type: "table", rows: 3, columns: 4, header: true, fontSize: 16, color: 0xff000000, z: 0 });
    expect(table.columnWidths).toEqual([110, 110, 110, 110]);
    expect(table.rowHeights).toEqual([32, 32, 32]);
    expect(table.cells).toEqual([["", "", "", ""], ["", "", "", ""], ["", "", "", ""]]);
    expect(table.transform).toEqual([1, 0, 0, 1, 297.5 - 220, 421 - 48]);
    const narrow = newTable(2, 8, { x: 0, y: 0 }, A4, { fontSize: 20, color: 0xff27479b });
    expect(narrow.columnWidths.every((w) => w === (595 - 48) / 8)).toBe(true);
    expect(narrow.rowHeights).toEqual([tableMinRowHeight(20), tableMinRowHeight(20)]);
    expect(narrow.color).toBe(0xff27479b);
    expect(newTable(99, 0, { x: 0, y: 0 }).rows).toBe(60);
    expect(newTable(99, 0, { x: 0, y: 0 }).columns).toBe(1);
  });

  test("a typed address is made whole, and a YouTube one is known by its video", () => {
    expect(cleanWebLink("  example.org/a ")).toBe("https://example.org/a");
    expect(cleanWebLink("<http://example.org>")).toBe("http://example.org");
    expect(cleanWebLink("not a link")).toBeNull();
    expect(youTubeId("https://youtu.be/URUJD5NEXC8")).toBe("URUJD5NEXC8");
    expect(youTubeId("https://www.youtube.com/watch?v=URUJD5NEXC8&t=3")).toBe("URUJD5NEXC8");
    expect(youTubeId("https://example.org/watch?v=URUJD5NEXC8")).toBeNull();
  });
});

describe("moving and sizing", () => {
  const sticker: StickerElement = { type: "sticker", id: "s", z: 0, transform: [1, 0, 0, 1, 10, 10], sticker: "paper/star", width: 50, height: 40, tint: 0 };

  test("a sticker and a picture take the change into their transform", () => {
    const grown = transformElement(sticker, [2, 0, 0, 2, 0, 0]);
    expect(grown).toMatchObject({ width: 50, height: 40, transform: [2, 0, 0, 2, 20, 20] });
  });

  test("a web card's box grows, and only the turn and the move stay in its transform", () => {
    const card = newWebCard("https://example.org", "t", undefined, undefined, { kind: "card" })!;
    const turned = resizedWebCard(card, [0, 2, -2, 0, 100, 50]);
    expect([turned.width, turned.height]).toEqual([640, 192]);
    expect(turned.transform).toEqual([0, 1, -1, 0, 100, 50]);
    expect(transformElement({ ...card, transform: IDENTITY }, [1.5, 0, 0, 1.5, 0, 0])).toMatchObject({ width: 480, height: 144, transform: [1, 0, 0, 1, 0, 0] });
  });

  test("a table's columns widen and its rows fit again; moved only, it keeps its columns", () => {
    const table: TableElement = { ...newTable(2, 2, { x: 0, y: 0 }), transform: IDENTITY };
    const moved = resizedTable(table, [1, 0, 0, 1, 30, 40]);
    expect(moved.columnWidths).toEqual(table.columnWidths);
    expect(moved.transform).toEqual([1, 0, 0, 1, 30, 40]);
    const wide = resizedTable(table, [2, 0, 0, 2, 0, 0]);
    expect(wide.columnWidths).toEqual([220, 220]);
    expect(wide.rowHeights).toEqual(table.rowHeights);
    expect(wide.transform).toEqual([1, 0, 0, 1, 0, 0]);
  });

  test("a row grows to hold words that wrap, and never shrinks below one line", () => {
    const table: TableElement = { ...newTable(1, 1, { x: 0, y: 0 }), cells: [["a long run of words that will surely wrap in a narrow column"]] };
    const fitted = fittedTable(table);
    expect(fitted.rowHeights[0]!).toBeGreaterThan(tableMinRowHeight(16));
    expect(fittedTable({ ...table, cells: [[""]] }).rowHeights).toEqual([tableMinRowHeight(16)]);
  });
});

describe("finding them on the page", () => {
  test("their boxes, bounds and hits", () => {
    const sticker: StickerElement = { type: "sticker", id: "s", z: 0, transform: [1, 0, 0, 1, 10, 20], sticker: "paper/star", width: 50, height: 40, tint: 0 };
    expect(elementBounds(sticker, room)).toEqual({ left: 10, top: 20, right: 60, bottom: 60 });
    expect(elementHit(sticker, 30, 30, 0, room)).toBe(true);
    expect(elementHit(sticker, 70, 30, 5, room)).toBe(false);
    expect(elementHit(sticker, 63, 30, 5, room)).toBe(true);
    const table = newTable(2, 3, { x: 200, y: 200 });
    expect(localBox(table, room)).toEqual({ left: 0, top: 0, right: 330, bottom: 64 });
  });

  test("a sticker from a pack this app does not carry cannot be found, as on Android", () => {
    const unknown: StickerElement = { type: "sticker", id: "u", z: 0, transform: IDENTITY, sticker: "later/new", width: 50, height: 40, tint: 0 };
    expect(elementBounds(unknown, room)).toBeNull();
    expect(elementHit(unknown, 10, 10, 2, room)).toBe(false);
  });
});

describe("erasing a picture, as Android's PictureEraser", () => {
  const picture: ImageElement = { type: "image", id: "p", z: 0, transform: [2, 0, 0, 2, 100, 100], file: HASH, width: 100, height: 50, erased: [] };

  test("a rub is kept in the picture's own box, its width scaled with it", () => {
    const erased = erasePicture(picture, [
      { x0: 110, y0: 110, x1: 130, y1: 120, radius: 8 },
      { x0: 130, y0: 120, x1: 150, y1: 120, radius: 8 },
    ])!;
    expect(erased.erased).toEqual([{ points: [5, 5, 15, 10, 25, 10], radius: 4 }]);
  });

  test("a rub carried on over another frame extends the last erasure", () => {
    const first = erasePicture(picture, [{ x0: 110, y0: 110, x1: 130, y1: 120, radius: 8 }])!;
    const second = erasePicture(first, [{ x0: 130, y0: 120, x1: 150, y1: 140, radius: 8 }])!;
    expect(second.erased).toEqual([{ points: [5, 5, 15, 10, 25, 20], radius: 4 }]);
  });

  test("a tap clears a dot, and a rub that never reaches the picture leaves it alone", () => {
    expect(erasePicture(picture, [{ x0: 120, y0: 120, x1: 120, y1: 120, radius: 4 }])!.erased).toEqual([{ points: [10, 10], radius: 2 }]);
    expect(erasePicture(picture, [{ x0: 0, y0: 0, x1: 50, y1: 50, radius: 4 }])).toBeNull();
  });

  test("erasing past the most a picture keeps is left out", () => {
    const full: ImageElement = { ...picture, erased: [{ points: Array.from({ length: MAX_ERASED_POINTS * 2 }, () => 1), radius: 1 }] };
    const after = erasePicture(full, [{ x0: 120, y0: 120, x1: 140, y1: 140, radius: 4 }])!;
    expect(after.erased).toHaveLength(1);
  });
});

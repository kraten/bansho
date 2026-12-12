import { readFileSync } from "node:fs";
import { describe, expect, test } from "vitest";
import { isValidStickerKey } from "../src/model/pageFile";
import {
  STICKER_MARKS,
  STICKER_PACKS,
  isTintable,
  placedStickerSize,
  stickerArtSize,
  stickerCover,
  stickerPackOf,
  stickerUrl,
} from "../src/stickers/shelf";

const FOLDER = new URL("../../android/app/src/main/assets/stickers/", import.meta.url);

interface IndexFile {
  packs: { id: string; name: string; scale: number; tintable: boolean; cover: string; stickers: { id: string; name: string }[] }[];
}

const index = JSON.parse(readFileSync(new URL("index.json", FOLDER), "utf8")) as IndexFile;

/** A drawing's size as its file says, by its `viewBox`. */
function viewBox(key: string): { width: number; height: number } {
  const svg = readFileSync(new URL(`${key}.svg`, FOLDER), "utf8");
  const box = /viewBox="([^"]*)"/.exec(svg)![1]!.trim().split(/[\s,]+/).map(Number);
  return { width: box[2]!, height: box[3]! };
}

describe("the sticker shelf", () => {
  test("lists every pack and every sticker in Android's index.json, in its order", () => {
    expect(STICKER_PACKS.map((pack) => pack.id)).toEqual(index.packs.map((pack) => pack.id));
    STICKER_PACKS.forEach((pack, i) => {
      const listed = index.packs[i]!;
      expect(pack.name).toBe(listed.name);
      expect(pack.tintable).toBe(listed.tintable);
      expect(pack.stickers.map((s) => s.key)).toEqual(listed.stickers.map((s) => `${listed.id}/${s.id}`));
      expect(pack.stickers.map((s) => s.name)).toEqual(listed.stickers.map((s) => s.name));
    });
    expect(STICKER_PACKS.reduce((sum, pack) => sum + pack.stickers.length, 0)).toBe(229);
  });

  test("has the four packs, with only the arrows taking a tint", () => {
    expect(STICKER_PACKS.map((pack) => [pack.id, pack.stickers.length, pack.tintable])).toEqual([
      ["cheeky-piggies", 15, false],
      ["contorted", 14, false],
      ["paper", 15, false],
      ["arrows", 185, true],
    ]);
    expect(isTintable("arrows/arrow-1")).toBe(true);
    expect(isTintable("paper/star")).toBe(false);
    expect(isTintable("nowhere/none")).toBe(false);
  });

  test("every key is well formed, and a search finds a sticker by its pack's name", () => {
    for (const pack of STICKER_PACKS) {
      for (const sticker of pack.stickers) {
        expect(isValidStickerKey(sticker.key)).toBe(true);
        expect(sticker.tags).toEqual([pack.name]);
      }
    }
  });

  test("each pack is stood for by the cover its index names", () => {
    expect(STICKER_PACKS.map((pack) => stickerCover(pack)?.key)).toEqual(index.packs.map((pack) => `${pack.id}/${pack.cover}`));
    expect(stickerPackOf(STICKER_MARKS.face)?.id).toBe("cheeky-piggies");
    expect(stickerPackOf(STICKER_MARKS.arrow)?.id).toBe("arrows");
  });

  test("knows each drawing's size from its file, and places it at its pack's scale", () => {
    for (const pack of index.packs) {
      for (const sticker of pack.stickers) {
        const key = `${pack.id}/${sticker.id}`;
        const art = viewBox(key);
        expect(stickerArtSize(key)).toEqual(art);
        const placed = placedStickerSize(key)!;
        expect(placed.width).toBeCloseTo(art.width * pack.scale, 6);
        expect(placed.height).toBeCloseTo(art.height * pack.scale, 6);
      }
    }
    expect(placedStickerSize("nowhere/none")).toBeNull();
  });

  test("serves each drawing beside the page, and nothing it does not list", () => {
    expect(stickerUrl("paper/star")).toBe("/stickers/paper/star.svg");
    expect(stickerUrl("arrows/arrow-28")).toBe("/stickers/arrows/arrow-28.svg");
    expect(stickerUrl("paper/not-there")).toBe("");
    expect(stickerUrl("../index")).toBe("");
  });
});

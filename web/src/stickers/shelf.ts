/// <reference path="./virtual.d.ts" />
/*
 * The stickers that come with the app, as Android's `StickerShelf` carries
 * them: the same four packs (AFFiNE's, under MIT), from the same files. The
 * index arrives with the script, built from the Android app's
 * `stickers/index.json`, and each drawing is an SVG file served beside the
 * page at `stickers/<pack>/<sticker>.svg`, loaded the first time it is drawn.
 */

import shelf from "virtual:bansho-stickers";
import { isValidStickerKey } from "../model/pageFile";

/** One sticker on the shelf. `key` is what a page stores to say which sticker it holds. */
export interface Sticker {
  key: string;
  name: string;
  /**
   * Other words a search finds it by. Android's search looks through each
   * sticker's name and its pack's name, so a sticker's tag is its pack's name.
   */
  tags: readonly string[];
}

/** A named set of stickers. `tintable` is true for line art of a single colour, which can be drawn in any other: the arrows. */
export interface StickerPack {
  id: string;
  name: string;
  tintable: boolean;
  stickers: readonly Sticker[];
}

/** What the shelf knows about a pack beyond what the tray shows. */
interface PackFacts {
  readonly pack: StickerPack;
  /** Page points per unit of the art when a sticker is first placed. */
  readonly scale: number;
  readonly cover: Sticker | null;
}

const DEFAULT_SCALE = 0.3;
const MIN_SCALE = 0.01;
const MAX_SCALE = 10;
/** Drawings done in a colour of the user's choosing are let go, oldest first, past this many. */
const MAX_TINTED = 256;
/** The most pixels along either side of a tinted drawing. */
const MAX_TINT_PIXELS = 2048;

const facts = new Map<string, PackFacts>();
const packOfKey = new Map<string, PackFacts>();
const sizes = new Map<string, { readonly width: number; readonly height: number }>();

/** The packs, in the order they are shown. */
export const STICKER_PACKS: readonly StickerPack[] = shelf.map((listed) => {
  const stickers: Sticker[] = [];
  for (const art of listed.stickers) {
    const key = `${listed.id}/${art.id}`;
    if (!isValidStickerKey(key)) continue;
    stickers.push({ key, name: art.name, tags: [listed.name] });
    sizes.set(key, { width: art.width, height: art.height });
  }
  const pack: StickerPack = { id: listed.id, name: listed.name, tintable: listed.tintable, stickers };
  const cover = `${listed.id}/${listed.cover}`;
  const known: PackFacts = {
    pack,
    scale: Math.min(MAX_SCALE, Math.max(MIN_SCALE, listed.scale ?? DEFAULT_SCALE)),
    // A pack that names no cover, or one it does not hold, is stood for by its first sticker.
    cover: stickers.find((s) => s.key === cover) ?? stickers[0] ?? null,
  };
  facts.set(pack.id, known);
  for (const sticker of stickers) packOfKey.set(sticker.key, known);
  return pack;
});

/** The two stickers that stand for all the others where the app needs a small picture of "stickers" or of "arrows". */
export const STICKER_MARKS = {
  /** A pig drawn looking over an edge, which is how it stands in the tray: looking over the tray's own. */
  face: "cheeky-piggies/love-blows",
  arrow: "arrows/arrow-28",
} as const;

/** Where a sticker's drawing is served; empty for a name the shelf does not list. */
export function stickerUrl(key: string): string {
  return packOfKey.has(key) ? `${import.meta.env.BASE_URL}stickers/${key}.svg` : "";
}

/** The pack a sticker is in, or null when the shelf does not carry it. */
export function stickerPackOf(key: string): StickerPack | null {
  return packOfKey.get(key)?.pack ?? null;
}

/** The sticker shown wherever one picture has to stand for the whole pack, or null for a pack with nothing in it. */
export function stickerCover(pack: StickerPack): Sticker | null {
  return facts.get(pack.id)?.cover ?? null;
}

/** True when the sticker is line art of one colour, which a tint can change. */
export function isTintable(key: string): boolean {
  return packOfKey.get(key)?.pack.tintable === true;
}

/** The drawing's own size, in the units it was drawn in; null for a sticker the shelf does not carry. */
export function stickerArtSize(key: string): { width: number; height: number } | null {
  const size = sizes.get(key);
  return size ? { width: size.width, height: size.height } : null;
}

/** The size, in page points, a sticker has when it is first placed, as Android's `StickerShelf.placedSize`. */
export function placedStickerSize(key: string): { width: number; height: number } | null {
  const size = sizes.get(key);
  const known = packOfKey.get(key);
  if (!size || !known) return null;
  return { width: size.width * known.scale, height: size.height * known.scale };
}

// ---- Drawings ------------------------------------------------------------------------

interface Art {
  readonly image: HTMLImageElement;
  state: "loading" | "ready" | "failed";
}

const arts = new Map<string, Art>();
const tinted = new Map<string, CanvasImageSource>();
const listeners = new Set<() => void>();

/** Tells `listener` each time a sticker's drawing arrives, so the page can be drawn again with it. Returns a way to stop. */
export function onStickerArt(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

/**
 * The decoded drawing for a sticker, or null while it loads, when its file
 * cannot be read, or when the shelf does not carry it. Loading starts the
 * first time a sticker is asked for; listeners hear when it is ready.
 */
export function stickerImage(key: string): HTMLImageElement | null {
  const known = arts.get(key);
  if (known) return known.state === "ready" ? known.image : null;
  const url = stickerUrl(key);
  if (url === "" || typeof Image === "undefined") return null;
  const image = new Image();
  const art: Art = { image, state: "loading" };
  arts.set(key, art);
  image.decoding = "async";
  image.src = url;
  image
    .decode()
    .then(() => {
      art.state = "ready";
      for (const listener of listeners) listener();
    })
    .catch(() => {
      // A drawing that cannot be read is left out, as on Android: the sticker stays on the page, unseen.
      art.state = "failed";
    });
  return null;
}

/**
 * Draws a sticker's drawing filling the box from (0, 0) to (`width`,
 * `height`) under the context's current transform, done in `tint` when its
 * pack takes one. Every fill and line of a tintable drawing is in the tint,
 * its edges smoothed as drawn. False when the drawing is not ready, so
 * nothing was drawn.
 */
export function drawStickerArt(ctx: CanvasRenderingContext2D, key: string, tint: number, width: number, height: number): boolean {
  const image = stickerImage(key);
  if (!image) return false;
  const colour = tint !== 0 && isTintable(key) ? tint : 0;
  if (colour === 0) {
    ctx.drawImage(image, 0, 0, width, height);
    return true;
  }
  // A tinted drawing is laid down once at about the size it shows, in steps, so zooming does not redo it every frame.
  const m = ctx.getTransform();
  const scale = Math.sqrt(Math.abs(m.a * m.d - m.b * m.c)) || 1;
  const step = 2 ** (Math.ceil(Math.log2(scale) * 2) / 2);
  let pixelWidth = Math.max(1, Math.ceil(width * step));
  let pixelHeight = Math.max(1, Math.ceil(height * step));
  const longer = Math.max(pixelWidth, pixelHeight);
  if (longer > MAX_TINT_PIXELS) {
    pixelWidth = Math.max(1, Math.round((pixelWidth * MAX_TINT_PIXELS) / longer));
    pixelHeight = Math.max(1, Math.round((pixelHeight * MAX_TINT_PIXELS) / longer));
  }
  const art = tintedArt(key, image, colour, pixelWidth, pixelHeight);
  if (!art) return false;
  ctx.drawImage(art, 0, 0, width, height);
  return true;
}

function tintedArt(key: string, image: HTMLImageElement, tint: number, pixelWidth: number, pixelHeight: number): CanvasImageSource | null {
  const name = `${key}#${tint >>> 0}#${pixelWidth}x${pixelHeight}`;
  const known = tinted.get(name);
  if (known) {
    tinted.delete(name);
    tinted.set(name, known);
    return known;
  }
  const canvas = surface(pixelWidth, pixelHeight);
  const ctx = canvas?.getContext("2d") as CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D | null | undefined;
  if (!canvas || !ctx) return null;
  ctx.drawImage(image, 0, 0, pixelWidth, pixelHeight);
  ctx.globalCompositeOperation = "source-in";
  ctx.fillStyle = argbCss(tint);
  ctx.fillRect(0, 0, pixelWidth, pixelHeight);
  tinted.set(name, canvas);
  if (tinted.size > MAX_TINTED) {
    const oldest = tinted.keys().next().value;
    if (oldest !== undefined) tinted.delete(oldest);
  }
  return canvas;
}

function surface(width: number, height: number): HTMLCanvasElement | OffscreenCanvas | null {
  if (typeof OffscreenCanvas !== "undefined") return new OffscreenCanvas(width, height);
  if (typeof document === "undefined") return null;
  const canvas = document.createElement("canvas");
  canvas.width = width;
  canvas.height = height;
  return canvas;
}

function argbCss(argb: number): string {
  const a = (argb >>> 24) & 0xff;
  return `rgba(${(argb >>> 16) & 0xff}, ${(argb >>> 8) & 0xff}, ${argb & 0xff}, ${a / 255})`;
}

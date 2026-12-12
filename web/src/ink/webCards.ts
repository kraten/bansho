/*
 * Web addresses on a page, sized and drawn as Android's `WebCards`
 * (`WebItems.kt`) does: a line of linked words after a chain, a preview card
 * with its picture, or a video with a play mark. Everything is in the card's
 * own space, its box from (0, 0); the caller applies its transform.
 */

import { WEB_MAX_SIDE, WEB_MIN_SIDE, type Affine, type WebElement, type WebKind } from "../model/pageFile";
import { pictureImage } from "./pictures";
import { fontFamily, layoutWords } from "./text";

const LINK_SIZE = 14;
export const LINK_LIGHT = "rgb(31, 95, 208)";
export const LINK_DARK = "rgb(138, 180, 255)";
const CARD_LIGHT = "rgb(255, 255, 255)";
const CARD_DARK = "rgb(38, 48, 44)";
const INK_LIGHT = "rgb(27, 28, 32)";
const INK_DARK = "rgb(241, 239, 234)";
const QUIET_LIGHT = "rgb(102, 106, 117)";
const QUIET_DARK = "rgb(162, 158, 151)";
const EDGE_LIGHT = "rgb(217, 220, 227)";
const EDGE_DARK = "rgb(59, 58, 55)";
/** The screen of a video whose picture was never fetched. */
const NO_PICTURE = "rgb(46, 43, 40)";
const NIGHT_PAPER = "rgb(27, 36, 33)";

/** The size of the chain mark at the top right of anything that leads somewhere, in page points. */
export const BADGE = 16;

// ---- Measuring words --------------------------------------------------------------------

/** The platform's plain sans, as Android's `Typeface.DEFAULT`. */
const SANS = fontFamily("");

export function sansFont(size: number, bold: boolean): string {
  return `${bold ? 700 : 400} ${size}px ${SANS}`;
}

let measuring: CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D | null | undefined;

function measureContext(): CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D | null {
  if (measuring !== undefined) return measuring;
  if (typeof OffscreenCanvas !== "undefined") measuring = new OffscreenCanvas(1, 1).getContext("2d");
  else if (typeof document !== "undefined") measuring = document.createElement("canvas").getContext("2d");
  else measuring = null;
  return measuring;
}

/** How wide words are set in the plain sans, and how far it reaches above and below its baseline. */
export interface SansMetrics {
  readonly measure: (text: string) => number;
  readonly ascent: number;
  readonly descent: number;
}

export function sansMetrics(size: number, bold: boolean): SansMetrics {
  const ctx = measureContext();
  if (!ctx) {
    // No canvas to measure with (tests): an even guess, so layout still runs.
    return { measure: (s) => Array.from(s).length * size * 0.5, ascent: size * 0.93, descent: size * 0.24 };
  }
  const font = sansFont(size, bold);
  ctx.font = font;
  const metrics = ctx.measureText("Hg");
  const ascent = metrics.fontBoundingBoxAscent > 0 ? metrics.fontBoundingBoxAscent : size * 0.93;
  const descent = metrics.fontBoundingBoxDescent > 0 ? metrics.fontBoundingBoxDescent : size * 0.24;
  return {
    measure: (s) => {
      ctx.font = font;
      return ctx.measureText(s).width;
    },
    ascent,
    descent,
  };
}

/** Words cut to fit `width`, with an ellipsis where they were cut, as Android's `TextUtils.ellipsize` at the end. */
export function ellipsize(text: string, width: number, measure: (text: string) => number): string {
  if (measure(text) <= width) return text;
  const letters = Array.from(text);
  let low = 0;
  let high = letters.length;
  while (low < high) {
    const mid = Math.ceil((low + high) / 2);
    if (measure(letters.slice(0, mid).join("").trimEnd() + "…") <= width) low = mid;
    else high = mid - 1;
  }
  if (low === 0) return measure("…") <= width ? "…" : "";
  return letters.slice(0, low).join("").trimEnd() + "…";
}

/** Words set in lines within `width`, at most `maxLines` of them, the last cut with an ellipsis when there is more. */
export interface WordBlock {
  readonly lines: readonly string[];
  readonly height: number;
  readonly ascent: number;
  /** From one baseline to the next. */
  readonly step: number;
}

function wordBlock(words: string, width: number, size: number, bold: boolean, maxLines: number): WordBlock {
  const metrics = sansMetrics(size, bold);
  const laid = layoutWords(words, width, metrics.measure, size, metrics.ascent, metrics.descent).lines.map((l) => l.text);
  let lines = laid;
  if (laid.length > maxLines) {
    const last = laid.slice(maxLines - 1).join(" ");
    lines = [...laid.slice(0, maxLines - 1), ellipsize(last, width, metrics.measure)];
  }
  const step = metrics.ascent + metrics.descent;
  return { lines, height: lines.length * step, ascent: metrics.ascent, step };
}

function drawBlock(ctx: CanvasRenderingContext2D, block: WordBlock, x: number, y: number, size: number, bold: boolean, colour: string): void {
  ctx.font = sansFont(size, bold);
  ctx.fillStyle = colour;
  ctx.textBaseline = "alphabetic";
  ctx.textAlign = "left";
  block.lines.forEach((line, i) => ctx.fillText(line, x, y + block.ascent + i * block.step));
}

// ---- Sizes ---------------------------------------------------------------------------------

/** The box a new card starts in, in page points, as Android's `WebCards.defaultSize`. */
export function webCardSize(kind: WebKind, title: string): { width: number; height: number } {
  switch (kind) {
    case "link": {
      const words = sansMetrics(LINK_SIZE, false).measure(title === "" ? " " : title);
      return { width: Math.min(words + LINK_SIZE * 1.6 + 4, 420), height: LINK_SIZE * 1.6 };
    }
    case "card":
      return { width: 320, height: 96 };
    case "video":
      return { width: 320, height: 180 + 48 };
  }
}

/**
 * A card moved, turned or enlarged, as Android's `WebCards.resized`:
 * enlargement goes into its box, so its words stay sharp and the same size;
 * turning and moving stay in the transform.
 */
export function resizedWebCard(card: WebElement, [a, b, c, d, e, f]: Affine): WebElement {
  const sx = Math.hypot(a, b);
  const sy = Math.hypot(c, d);
  const angle = Math.atan2(b, a);
  const cos = Math.cos(angle) + 0;
  const sin = Math.sin(angle) + 0;
  return {
    ...card,
    width: Math.min(WEB_MAX_SIDE, Math.max(WEB_MIN_SIDE, card.width * sx)),
    height: Math.min(WEB_MAX_SIDE, Math.max(WEB_MIN_SIDE, card.height * sy)),
    transform: [tidy(cos), tidy(sin), tidy(-sin), tidy(cos), e, f],
  };
}

/** A turn by a quarter stays exact. */
function tidy(value: number): number {
  const round = Math.round(value);
  return Math.abs(value - round) < 1e-9 ? round + 0 : value;
}

// ---- Drawing ------------------------------------------------------------------------------

/** Draws the card in its own space, its box from (0, 0). */
export function drawWebCard(ctx: CanvasRenderingContext2D, card: WebElement, darkPaper: boolean): void {
  ctx.save();
  switch (card.kind) {
    case "link":
      drawLink(ctx, card, darkPaper);
      break;
    case "card":
      drawCard(ctx, card, darkPaper);
      break;
    case "video":
      drawVideo(ctx, card, darkPaper);
      break;
  }
  ctx.restore();
}

/** The address as linked words: a chain, then the title or the address, underlined. */
function drawLink(ctx: CanvasRenderingContext2D, card: WebElement, darkPaper: boolean): void {
  const colour = darkPaper ? LINK_DARK : LINK_LIGHT;
  const size = Math.min(LINK_SIZE, card.height / 1.6);
  const glyph = size * 1.1;
  drawChain(ctx, glyph / 2 + 1, card.height / 2, glyph, colour, false, darkPaper);
  const metrics = sansMetrics(size, false);
  const words = card.title === "" ? card.url : card.title;
  const room = Math.max(0, card.width - glyph - 6);
  const shown = ellipsize(words, room, metrics.measure);
  const baseline = card.height / 2 + (metrics.ascent - metrics.descent) / 2;
  ctx.font = sansFont(size, false);
  ctx.fillStyle = colour;
  ctx.textBaseline = "alphabetic";
  ctx.textAlign = "left";
  ctx.fillText(shown, glyph + 6, baseline);
  ctx.strokeStyle = colour;
  ctx.lineWidth = Math.max(0.6, size / 16);
  ctx.lineCap = "butt";
  const underline = baseline + size * 0.18;
  ctx.beginPath();
  ctx.moveTo(glyph + 6, underline);
  ctx.lineTo(glyph + 6 + metrics.measure(shown), underline);
  ctx.stroke();
}

function drawCard(ctx: CanvasRenderingContext2D, card: WebElement, darkPaper: boolean): void {
  const { width, height } = card;
  const radius = Math.min(10, Math.min(width, height) / 6);
  ctx.fillStyle = darkPaper ? CARD_DARK : CARD_LIGHT;
  ctx.beginPath();
  ctx.roundRect(0, 0, width, height, radius);
  ctx.fill();
  const pad = Math.min(10, height / 8);
  let textLeft = pad;
  const picture = card.image ? pictureImage(card.image) : null;
  if (picture) {
    const side = height - pad * 2;
    ctx.save();
    ctx.beginPath();
    ctx.roundRect(pad, pad, side, side, radius * 0.6);
    ctx.clip();
    drawCover(ctx, picture, pad, pad, side, side);
    ctx.restore();
    textLeft = pad * 2 + side;
  }
  const ink = darkPaper ? INK_DARK : INK_LIGHT;
  const quiet = darkPaper ? QUIET_DARK : QUIET_LIGHT;
  const room = Math.max(10, width - textLeft - pad);
  const titleSize = Math.min(13, height / 6.5);
  const titleWords = card.title !== "" ? card.title : card.site !== "" ? card.site : card.url;
  const title = wordBlock(titleWords, room, titleSize, true, 2);
  const about = wordBlock(card.description, room, titleSize * 0.85, false, 2);
  let y = pad;
  drawBlock(ctx, title, textLeft, y, titleSize, true, ink);
  y += title.height + 3;
  if (card.description !== "" && y + about.height < height - titleSize * 1.4) {
    drawBlock(ctx, about, textLeft, y, titleSize * 0.85, false, quiet);
  }
  // Where it leads, at the foot: a small chain and the site.
  const siteSize = titleSize * 0.8;
  const siteY = height - pad - siteSize * 0.5;
  drawChain(ctx, textLeft + siteSize * 0.55, siteY, siteSize, quiet, false, darkPaper);
  const metrics = sansMetrics(siteSize, false);
  const site = ellipsize(card.site !== "" ? card.site : card.url, Math.max(0, room - siteSize * 1.4), metrics.measure);
  ctx.font = sansFont(siteSize, false);
  ctx.fillStyle = quiet;
  ctx.textBaseline = "alphabetic";
  ctx.textAlign = "left";
  ctx.fillText(site, textLeft + siteSize * 1.4, siteY + (metrics.ascent - metrics.descent) / 2);
  drawEdge(ctx, width, height, radius, darkPaper);
}

function drawVideo(ctx: CanvasRenderingContext2D, card: WebElement, darkPaper: boolean): void {
  const { width, height } = card;
  const radius = Math.min(10, Math.min(width, height) / 8);
  ctx.fillStyle = darkPaper ? CARD_DARK : CARD_LIGHT;
  ctx.beginPath();
  ctx.roundRect(0, 0, width, height, radius);
  ctx.fill();
  const foot = Math.min(48, height * 0.3);
  const screenHeight = height - foot;
  const picture = card.image ? pictureImage(card.image) : null;
  ctx.save();
  ctx.beginPath();
  ctx.roundRect(0, 0, width, screenHeight, [radius, radius, 0, 0]);
  ctx.clip();
  if (picture) {
    drawCover(ctx, picture, 0, 0, width, screenHeight);
  } else {
    ctx.fillStyle = NO_PICTURE;
    ctx.fillRect(0, 0, width, screenHeight);
  }
  ctx.restore();
  // The play button, its weight a little right of centre, as such a triangle sits: a dark disc with a
  // white triangle over a picture, and the other way round on the plain screen of a video with none.
  const r = Math.min(width, screenHeight) * 0.14;
  const cx = width / 2;
  const cy = screenHeight / 2;
  ctx.fillStyle = picture ? "rgba(0, 0, 0, 0.8)" : "rgba(255, 255, 255, 0.949)";
  ctx.beginPath();
  ctx.arc(cx, cy, r, 0, Math.PI * 2);
  ctx.fill();
  ctx.fillStyle = picture ? "rgb(255, 255, 255)" : NO_PICTURE;
  ctx.beginPath();
  ctx.moveTo(cx - r * 0.32, cy - r * 0.45);
  ctx.lineTo(cx + r * 0.5, cy);
  ctx.lineTo(cx - r * 0.32, cy + r * 0.45);
  ctx.closePath();
  ctx.fill();

  const ink = darkPaper ? INK_DARK : INK_LIGHT;
  const quiet = darkPaper ? QUIET_DARK : QUIET_LIGHT;
  // Android keeps 8 points of room round the words whatever the card's size, so on a card made small
  // the site runs into the title. Here the room shrinks with the foot, 8 at the full 48, so the words
  // keep their places on a card of any size.
  const pad = foot / 6;
  const titleSize = Math.min(12, foot / 3.4);
  const title = wordBlock(card.title === "" ? "Video" : card.title, width - pad * 2, titleSize, true, 1);
  drawBlock(ctx, title, pad, screenHeight + pad * 0.8, titleSize, true, ink);
  ctx.font = sansFont(titleSize * 0.85, false);
  ctx.fillStyle = quiet;
  ctx.textBaseline = "alphabetic";
  ctx.fillText(card.site === "" ? "youtube.com" : card.site, pad, height - pad);
  drawEdge(ctx, width, height, radius, darkPaper);
}

function drawEdge(ctx: CanvasRenderingContext2D, width: number, height: number, radius: number, darkPaper: boolean): void {
  ctx.strokeStyle = darkPaper ? EDGE_DARK : EDGE_LIGHT;
  ctx.lineWidth = 1;
  ctx.beginPath();
  ctx.roundRect(0.5, 0.5, width - 1, height - 1, radius);
  ctx.stroke();
}

/** The picture filling the box, cut to fit rather than squeezed. */
function drawCover(ctx: CanvasRenderingContext2D, image: ImageBitmap, x: number, y: number, width: number, height: number): void {
  const scale = Math.max(width / image.width, height / image.height);
  const w = width / scale;
  const h = height / scale;
  ctx.drawImage(image, (image.width - w) / 2, (image.height - h) / 2, w, h, x, y, width, height);
}

/**
 * A small chain of two links, centred on (`cx`, `cy`) and `size` across: the
 * mark of a link. With `halo`, an edge in the paper's colour keeps it clear
 * of ink it lies over.
 */
export function drawChain(
  ctx: CanvasRenderingContext2D,
  cx: number,
  cy: number,
  size: number,
  colour: string,
  halo: boolean,
  darkPaper: boolean,
): void {
  const u = size / 16;
  const link = (stroke: string, width: number): void => {
    // Two rounded links, each tilted forty-five degrees, overlapping in the middle.
    for (const sign of [-1, 1]) {
      ctx.save();
      ctx.translate(cx + sign * 2.6 * u, cy - sign * 2.6 * u);
      ctx.rotate(-Math.PI / 4);
      ctx.strokeStyle = stroke;
      ctx.lineWidth = width;
      ctx.beginPath();
      ctx.roundRect(-5 * u, -2.6 * u, 10 * u, 5.2 * u, 2.6 * u);
      ctx.stroke();
      ctx.restore();
    }
  };
  if (halo) link(darkPaper ? NIGHT_PAPER : "rgb(255, 255, 255)", 4.2 * u);
  link(colour, 1.7 * u);
}

/** The box, in page points, of the chain drawn at the top right of anything that leads somewhere, as Android's `WebCards.badge`. */
export function badgeBox(bounds: { left: number; top: number; right: number; bottom: number }): {
  left: number;
  top: number;
  right: number;
  bottom: number;
} {
  return {
    left: bounds.right - BADGE * 0.35,
    top: bounds.top - BADGE * 0.65,
    right: bounds.right + BADGE * 0.65,
    bottom: bounds.top + BADGE * 0.35,
  };
}

/** The chain on anything that leads somewhere, at the top right of its box on the page, in page points. */
export function drawLinkBadge(
  ctx: CanvasRenderingContext2D,
  bounds: { left: number; top: number; right: number; bottom: number },
  darkPaper: boolean,
): void {
  const badge = badgeBox(bounds);
  ctx.save();
  drawChain(ctx, (badge.left + badge.right) / 2, (badge.top + badge.bottom) / 2, BADGE * 0.9, darkPaper ? LINK_DARK : LINK_LIGHT, true, darkPaper);
  ctx.restore();
}

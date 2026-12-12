import { cssColor, widthFactor } from "../model/brush";
import { touches as sweepTouches, type Sweep } from "../model/eraser";
import {
  elementLink,
  isIdentity,
  type Affine,
  type ImageElement,
  type KeptElement,
  type PageElement,
  type StickerElement,
  type StrokeElement,
  type TableElement,
  type WebElement,
} from "../model/pageFile";
import { touches as shapeTouches, hit as shapeHit } from "../model/sketcher";
import { sampleBounds } from "../model/strokePoints";
import { paddedLocalBounds } from "../model/vector";
import { drawStickerArt, stickerPackOf } from "../stickers/shelf";
import { drawShape } from "./drawShape";
import { drawPicture } from "./pictures";
import { drawTable, tableHeight, tableWidth } from "./tables";
import { drawText, textBox } from "./text";
import { drawLinkBadge, drawWebCard } from "./webCards";

/**
 * How strongly a highlighter covers what is beneath it, as on Android. It is
 * multiplied into the page, so words under it stay fully dark, and a second
 * stroke over the first deepens the colour. One stroke is one even wash,
 * however it crosses itself, because it is laid down as a single path.
 */
export const HIGHLIGHT_ALPHA = 0.38;

export interface Box {
  left: number;
  top: number;
  right: number;
  bottom: number;
}

/**
 * Draws one stroke from its samples, in page points: the caller sets the
 * page-to-screen transform. The web shapes its own line, as each platform
 * does, from the same stored samples and brush:
 *
 * - the pen is as wide as its brush at full pressure, narrower as it is
 *   pressed more lightly, and a medium press where no pressure was stored;
 * - the ballpoint and the highlighter keep one width.
 *
 * The line runs through the midpoints between samples, with each sample as
 * the control point of a curve, so it is smooth without moving off the
 * samples by more than half a step.
 */
export function drawStroke(ctx: CanvasRenderingContext2D, element: StrokeElement): void {
  const { brush, points } = element;
  const n = points.x.length;
  if (n === 0) return;
  ctx.save();
  if (!isIdentity(element.transform)) ctx.transform(...element.transform);
  const color = cssColor(brush.colorArgb);
  ctx.strokeStyle = color;
  ctx.fillStyle = color;
  ctx.lineCap = "round";
  ctx.lineJoin = "round";
  if (brush.kind === "highlighter") {
    ctx.globalAlpha = HIGHLIGHT_ALPHA;
    ctx.globalCompositeOperation = "multiply";
  }
  const { x, y } = points;
  const pressure = brush.kind === "pen" ? points.pressure : null;
  const width = (i: number) => brush.size * widthFactor(brush.kind, pressure ? pressure[i]! : null);

  if (n === 1) {
    ctx.beginPath();
    ctx.arc(x[0]!, y[0]!, width(0) / 2, 0, Math.PI * 2);
    ctx.fill();
  } else if (!pressure) {
    // One width all the way: a single path, so a translucent line never darkens where it crosses itself.
    ctx.lineWidth = width(0);
    ctx.beginPath();
    ctx.moveTo(x[0]!, y[0]!);
    for (let i = 1; i < n - 1; i++) {
      ctx.quadraticCurveTo(x[i]!, y[i]!, (x[i]! + x[i + 1]!) / 2, (y[i]! + y[i + 1]!) / 2);
    }
    ctx.lineTo(x[n - 1]!, y[n - 1]!);
    ctx.stroke();
  } else {
    // The pen's width changes along the line, so each piece is stroked at the
    // width of the sample it bends round. Pen ink is opaque, so the round
    // ends where pieces meet never show.
    let fromX = x[0]!;
    let fromY = y[0]!;
    for (let i = 0; i < n; i++) {
      ctx.beginPath();
      ctx.moveTo(fromX, fromY);
      if (i === 0 || i === n - 1) {
        const toX = i === 0 ? (x[0]! + x[1]!) / 2 : x[i]!;
        const toY = i === 0 ? (y[0]! + y[1]!) / 2 : y[i]!;
        ctx.lineTo(toX, toY);
        fromX = toX;
        fromY = toY;
      } else {
        const toX = (x[i]! + x[i + 1]!) / 2;
        const toY = (y[i]! + y[i + 1]!) / 2;
        ctx.quadraticCurveTo(x[i]!, y[i]!, toX, toY);
        fromX = toX;
        fromY = toY;
      }
      ctx.lineWidth = width(i);
      ctx.stroke();
    }
  }
  ctx.restore();
}

const boundsCache = new WeakMap<StrokeElement, Box | null>();

/** The box a stroke's ink covers on the page, its width included; null for a stroke with no samples. */
export function strokeBounds(element: StrokeElement): Box | null {
  if (boundsCache.has(element)) return boundsCache.get(element)!;
  const samples = sampleBounds(element.points);
  let box: Box | null = null;
  if (samples) {
    const half = element.brush.size / 2;
    const inner = {
      left: samples.left - half,
      top: samples.top - half,
      right: samples.right + half,
      bottom: samples.bottom + half,
    };
    box = isIdentity(element.transform) ? inner : transformBox(inner, element.transform);
  }
  boundsCache.set(element, box);
  return box;
}

function transformBox(box: Box, [a, b, c, d, e, f]: Affine): Box {
  const xs: number[] = [];
  const ys: number[] = [];
  for (const [px, py] of [
    [box.left, box.top],
    [box.right, box.top],
    [box.left, box.bottom],
    [box.right, box.bottom],
  ] as const) {
    xs.push(a * px + c * py + e);
    ys.push(b * px + d * py + f);
  }
  return { left: Math.min(...xs), top: Math.min(...ys), right: Math.max(...xs), bottom: Math.max(...ys) };
}

export function boxesMeet(one: Box, other: Box): boolean {
  return one.left <= other.right && other.left <= one.right && one.top <= other.bottom && other.top <= one.bottom;
}

/**
 * Whether a round eraser of `radius` page points, centred at a point on the
 * page, touches a stroke's ink.
 */
export function eraserTouches(element: StrokeElement, pageX: number, pageY: number, radius: number): boolean {
  const box = strokeBounds(element);
  if (!box || !boxesMeet(box, { left: pageX - radius, top: pageY - radius, right: pageX + radius, bottom: pageY + radius })) {
    return false;
  }
  let px = pageX;
  let py = pageY;
  let reach = radius;
  if (!isIdentity(element.transform)) {
    const [a, b, c, d, e, f] = element.transform;
    const det = a * d - b * c;
    if (det === 0) return false;
    const dx = pageX - e;
    const dy = pageY - f;
    px = (d * dx - c * dy) / det;
    py = (a * dy - b * dx) / det;
    reach = radius / Math.sqrt(Math.abs(det));
  }
  const { x, y } = element.points;
  const reachInk = reach + element.brush.size / 2;
  const limit = reachInk * reachInk;
  if (x.length === 1) return (x[0]! - px) ** 2 + (y[0]! - py) ** 2 <= limit;
  for (let i = 1; i < x.length; i++) {
    if (segmentDistanceSquared(px, py, x[i - 1]!, y[i - 1]!, x[i]!, y[i]!) <= limit) return true;
  }
  return false;
}

function segmentDistanceSquared(px: number, py: number, ax: number, ay: number, bx: number, by: number): number {
  const dx = bx - ax;
  const dy = by - ay;
  const length = dx * dx + dy * dy;
  let t = length === 0 ? 0 : ((px - ax) * dx + (py - ay) * dy) / length;
  t = Math.max(0, Math.min(1, t));
  const cx = ax + t * dx - px;
  const cy = ay + t * dy - py;
  return cx * cx + cy * cy;
}

/** What drawing an element needs to know about the page it is on. */
export interface PageRoom {
  /** The page's width, so a box of words that follows its words knows where to wrap. */
  readonly pageWidth: number;
  /** The paper is dark (night), so web cards, tables and link marks take their colours for it. */
  readonly dark?: boolean;
}

/**
 * Draws any element in page points: the caller sets the page-to-screen
 * transform. Anything that leads somewhere wears a small chain at its top
 * right, as on Android; a web card is a link already.
 */
export function drawElement(ctx: CanvasRenderingContext2D, element: PageElement, room: PageRoom): void {
  const dark = room.dark === true;
  switch (element.type) {
    case "stroke":
      drawStroke(ctx, element);
      break;
    case "shape":
      drawShape(ctx, element.shape, element.transform);
      break;
    case "text":
      drawText(ctx, element, growLimit(element, room));
      break;
    case "sticker":
      inOwnSpace(ctx, element.transform, () => drawSticker(ctx, element));
      break;
    case "image":
      inOwnSpace(ctx, element.transform, () => drawPicture(ctx, element));
      break;
    case "web":
      inOwnSpace(ctx, element.transform, () => drawWebCard(ctx, element, dark));
      return;
    case "table":
      inOwnSpace(ctx, element.transform, () => drawTable(ctx, element, dark));
      break;
    case "kept":
      drawKept(ctx, element);
      return;
  }
  if (elementLink(element) !== null) {
    const bounds = elementBounds(element, room);
    if (bounds) drawLinkBadge(ctx, bounds, dark);
  }
}

/** Runs `draw` with the element's own space mapped onto the page. */
function inOwnSpace(ctx: CanvasRenderingContext2D, transform: Affine, draw: () => void): void {
  ctx.save();
  if (!isIdentity(transform)) ctx.transform(...transform);
  draw();
  ctx.restore();
}

/**
 * A sticker's drawing replayed into its box. A sticker from a pack this app
 * does not carry is left unseen, as on Android, and kept on the page for an
 * app that does; one whose drawing is still on its way shows once it arrives.
 */
function drawSticker(ctx: CanvasRenderingContext2D, element: StickerElement): void {
  drawStickerArt(ctx, element.sticker, element.tint, element.width, element.height);
}

/** How wide a box of words that follows its words may grow before it wraps: up to the page's margin. */
export function growLimit(element: PageElement, room: PageRoom): number {
  const left = element.transform[4];
  return Math.max(room.pageWidth - 24 - left, 24);
}


/**
 * An element of a kind from a newer app, kept safe: a quiet dashed frame
 * where it stands, named, so it can be seen, moved and taken away.
 */
function drawKept(ctx: CanvasRenderingContext2D, element: KeptElement): void {
  if (!element.box) return;
  const { width, height } = element.box;
  ctx.save();
  if (!isIdentity(element.transform)) ctx.transform(...element.transform);
  const [a, b] = element.transform;
  const unit = 1 / Math.max(Math.hypot(a, b), 1e-6);
  // One CSS pixel, in this element's own units: the canvas carries the screen's pixel ratio too.
  const screen = ctx.getTransform();
  const view = (globalThis.devicePixelRatio || 1) / Math.hypot(screen.a, screen.b);
  ctx.strokeStyle = "rgba(27, 28, 32, 0.32)";
  ctx.fillStyle = "rgba(27, 28, 32, 0.04)";
  ctx.lineWidth = view;
  ctx.setLineDash([5 * view, 4 * view]);
  ctx.beginPath();
  ctx.roundRect(0, 0, width, height, Math.min(6 * unit, width / 4, height / 4));
  ctx.fill();
  ctx.stroke();
  const label = "Kept from another app";
  const size = Math.min(12 * view, height * 0.4);
  if (size * 4 < width) {
    ctx.font = `500 ${size}px system-ui, sans-serif`;
    ctx.fillStyle = "rgba(27, 28, 32, 0.66)";
    ctx.textBaseline = "middle";
    ctx.textAlign = "center";
    ctx.fillText(label, width / 2, height / 2, width - size);
  }
  ctx.restore();
}

/** The box an element takes in its own space, before its transform; null for one with nothing to show. */
export function localBox(element: PageElement, room: PageRoom): Box | null {
  switch (element.type) {
    case "stroke": {
      const samples = sampleBounds(element.points);
      if (!samples) return null;
      const half = element.brush.size / 2;
      return { left: samples.left - half, top: samples.top - half, right: samples.right + half, bottom: samples.bottom + half };
    }
    case "shape":
      return paddedLocalBounds(element.shape);
    case "text": {
      const box = textBox(element, growLimit(element, room));
      return { left: 0, top: 0, right: box.width, bottom: box.height };
    }
    case "sticker":
      // A sticker this app does not carry is not shown, so it cannot be found or picked up either, as on Android.
      return stickerPackOf(element.sticker) ? boxOf(element) : null;
    case "image":
    case "web":
      return boxOf(element);
    case "table":
      return { left: 0, top: 0, right: tableWidth(element), bottom: tableHeight(element) };
    case "kept":
      return element.box ? { left: 0, top: 0, right: element.box.width, bottom: element.box.height } : null;
  }
}

function boxOf(element: StickerElement | ImageElement | WebElement): Box {
  return { left: 0, top: 0, right: element.width, bottom: element.height };
}

/** The box an element covers on the page. */
export function elementBounds(element: PageElement, room: PageRoom): Box | null {
  if (element.type === "stroke") return strokeBounds(element);
  const box = localBox(element, room);
  if (!box) return null;
  return isIdentity(element.transform) ? box : transformBox(box, element.transform);
}

export { transformBox };

/** A page point in an element's own space, and how far one page point reaches there; null for a transform that flattens. */
export function toLocal(transform: Affine, x: number, y: number): { x: number; y: number; unit: number } | null {
  if (isIdentity(transform)) return { x, y, unit: 1 };
  const [a, b, c, d, e, f] = transform;
  const det = a * d - b * c;
  if (det === 0) return null;
  const dx = x - e;
  const dy = y - f;
  return { x: (d * dx - c * dy) / det, y: (a * dy - b * dx) / det, unit: 1 / Math.sqrt(Math.abs(det)) };
}

/**
 * Whether a tap at a page point, with `slop` page points to spare, lands on
 * an element: on a stroke's ink or a line's outline, on a shape's outline or
 * its filled inside, or anywhere in the box of anything else.
 */
export function elementHit(element: PageElement, x: number, y: number, slop: number, room: PageRoom): boolean {
  switch (element.type) {
    case "stroke":
      return eraserTouches(element, x, y, slop);
    case "shape": {
      const local = toLocal(element.transform, x, y);
      return local !== null && shapeHit(element.shape, local.x, local.y, slop * local.unit);
    }
    case "text":
    case "sticker":
    case "image":
    case "web":
    case "table":
    case "kept": {
      const box = localBox(element, room);
      const local = toLocal(element.transform, x, y);
      if (!box || !local) return false;
      const reach = slop * local.unit;
      return local.x >= box.left - reach && local.x <= box.right + reach && local.y >= box.top - reach && local.y <= box.bottom + reach;
    }
  }
}

/**
 * Whether one step of the eraser touches an element it can take away: the
 * ink of a stroke or the outline of a shape. Words, stickers, web cards,
 * tables and kept elements are never erased; they are taken away with the
 * lasso. A picture is not taken away either: the eraser clears it where it
 * passes (`erasePicture` in `pictures.ts`).
 */
export function eraserSweepTouches(element: PageElement, sweep: Sweep): boolean {
  if (element.type === "stroke") return sweepTouchesStroke(element, sweep);
  if (element.type !== "shape") return false;
  const from = toLocal(element.transform, sweep.x0, sweep.y0);
  const to = toLocal(element.transform, sweep.x1, sweep.y1);
  if (!from || !to) return false;
  return shapeTouches(element.shape, from.x, from.y, to.x, to.y, sweep.radius * from.unit);
}

function sweepTouchesStroke(element: StrokeElement, sweep: Sweep): boolean {
  return sweepTouches(element, sweep);
}

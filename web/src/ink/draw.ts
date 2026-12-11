import { cssColor, widthFactor } from "../model/brush";
import { isIdentity, type Affine, type StrokeElement } from "../model/pageFile";
import { sampleBounds } from "../model/strokePoints";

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

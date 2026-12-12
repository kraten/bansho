import { nextId } from "./ids";
import { isIdentity, toBase64, type StrokeElement } from "./pageFile";
import { encodeStroke } from "./strokeCodec";
import { sampleBounds, type StrokePoints } from "./strokePoints";

/**
 * Erasing, as geometry on stroke samples. A port of Android's
 * `app.bansho.model.geometry.Eraser`, so the eraser takes the same ink on
 * every platform.
 *
 * The eraser is a disc dragged along a path. Between two input events it
 * sweeps a capsule: a segment with a radius. Both eraser modes are defined
 * against that capsule:
 *
 * - {@link touches} answers "did the eraser touch this stroke at all" (the
 *   stroke eraser).
 * - {@link cut} removes only the part of the stroke under the eraser and
 *   returns what is left (the precise eraser).
 */

/** One swept step of the eraser, in page points. */
export interface Sweep {
  readonly x0: number;
  readonly y0: number;
  readonly x1: number;
  readonly y1: number;
  readonly radius: number;
}

/** A point on the page, in page points. */
export interface PagePoint {
  readonly x: number;
  readonly y: number;
}

/** What is left of one stroke after the precise eraser passed over it. */
export interface StrokePiece {
  /** The original stroke with a new id and these points; z, brush and transform are kept. */
  readonly element: StrokeElement;
  /** The same as `element.points`. */
  readonly points: StrokePoints;
  /** The points in the stroke format, base64 encoded, as a page file stores them. */
  readonly samples: string;
}

const SEARCH_STEPS = 24;
const JOIN_TOLERANCE = 1e-4;
const MIN_PIECE = 1e-3;
const MIN_LENGTH = 0.05;
const MIN_DETERMINANT = 1e-12;

/**
 * The steps of an eraser dragged through `path` (page points): one sweep
 * between each pair of neighbouring points, or a single tap when the path is
 * one point. Empty for an empty path.
 */
export function sweepsAlong(path: readonly PagePoint[], radius: number): Sweep[] {
  const first = path[0];
  if (!first) return [];
  if (path.length === 1) return [{ x0: first.x, y0: first.y, x1: first.x, y1: first.y, radius }];
  const sweeps: Sweep[] = [];
  for (let i = 1; i < path.length; i++) {
    const from = path[i - 1]!;
    const to = path[i]!;
    sweeps.push({ x0: from.x, y0: from.y, x1: to.x, y1: to.y, radius });
  }
  return sweeps;
}

/** True when the sweep touches any part of the drawn stroke. */
export function touches(element: StrokeElement, sweep: Sweep): boolean {
  if (!reachable(element, sweep)) return false;
  const local = localSweep(element, sweep);
  if (!local) return false;
  return touchesPoints(element.points, element.brush.size / 2, local);
}

/**
 * Removes the part of the stroke under the sweep.
 *
 * @returns null when the sweep does not reach the stroke (nothing changes),
 *   otherwise the remaining pieces in drawing order. The list is empty when
 *   the whole stroke was erased.
 */
export function cut(element: StrokeElement, sweep: Sweep): StrokePoints[] | null {
  if (!reachable(element, sweep)) return null;
  const local = localSweep(element, sweep);
  if (!local) return null;
  return cutPoints(element.points, element.brush.size / 2, local);
}

/**
 * What is left of a stroke after every sweep of a run has cut it, in drawing
 * order, or null when none reached it. Each sweep cuts the pieces the ones
 * before it left, as Android's eraser does for the sweeps of one frame.
 */
export function cutAll(element: StrokeElement, sweeps: readonly Sweep[]): StrokePoints[] | null {
  let pieces: StrokePoints[] = [element.points];
  let touched = false;
  for (const sweep of sweeps) {
    const next: StrokePoints[] = [];
    for (const piece of pieces) {
      const left = cut(piece === element.points ? element : { ...element, points: piece }, sweep);
      if (left === null) {
        next.push(piece);
      } else {
        touched = true;
        next.push(...left);
      }
    }
    pieces = next;
    if (pieces.length === 0) break;
  }
  return touched ? pieces : null;
}

/**
 * The precise eraser on one stroke: removes the ink under an eraser of
 * `radius` page points dragged through `path` (page points), respecting the
 * stroke's transform.
 *
 * @returns null when the eraser did not reach the stroke. Otherwise the stroke
 *   is replaced by `pieces`, in drawing order, which is empty when all of it
 *   was erased. Each piece is the original stroke with a new id from `makeId`
 *   and its own points: as on Android, it keeps the stroke's z (so it stays
 *   at the stroke's place in the stack), brush, transform and every other
 *   field, and its samples keep the stroke's channels and tool.
 */
export function erasePrecisely(
  stroke: StrokeElement,
  path: readonly PagePoint[],
  radius: number,
  makeId: () => string = nextId,
): { pieces: StrokePiece[] } | null {
  const left = cutAll(stroke, sweepsAlong(path, radius));
  if (left === null) return null;
  return {
    pieces: left.map((points) => ({
      element: { ...stroke, id: makeId(), points },
      points,
      samples: toBase64(encodeStroke(points)),
    })),
  };
}

// ---- Reach ---------------------------------------------------------------------

interface Box {
  readonly left: number;
  readonly top: number;
  readonly right: number;
  readonly bottom: number;
}

const boundsCache = new WeakMap<StrokeElement, Box | null>();

/** The box the stroke's ink covers on the page, half its brush width included; null with no samples. */
function elementBounds(element: StrokeElement): Box | null {
  const cached = boundsCache.get(element);
  if (cached !== undefined) return cached;
  const samples = sampleBounds(element.points);
  let box: Box | null = null;
  if (samples) {
    const half = element.brush.size / 2;
    const left = samples.left - half;
    const top = samples.top - half;
    const right = samples.right + half;
    const bottom = samples.bottom + half;
    if (isIdentity(element.transform)) {
      box = { left, top, right, bottom };
    } else {
      const [a, b, c, d, e, f] = element.transform;
      const xs = [a * left + c * top + e, a * right + c * top + e, a * right + c * bottom + e, a * left + c * bottom + e];
      const ys = [b * left + d * top + f, b * right + d * top + f, b * right + d * bottom + f, b * left + d * bottom + f];
      box = { left: Math.min(...xs), top: Math.min(...ys), right: Math.max(...xs), bottom: Math.max(...ys) };
    }
  }
  boundsCache.set(element, box);
  return box;
}

/** False when the sweep's box and the stroke's box do not meet: then nothing needs measuring. */
function reachable(element: StrokeElement, sweep: Sweep): boolean {
  const box = elementBounds(element);
  if (!box) return false;
  const r = sweep.radius;
  return (
    box.left <= Math.max(sweep.x0, sweep.x1) + r &&
    Math.min(sweep.x0, sweep.x1) - r <= box.right &&
    box.top <= Math.max(sweep.y0, sweep.y1) + r &&
    Math.min(sweep.y0, sweep.y1) - r <= box.bottom
  );
}

/** The same sweep in the stroke's own space, or null when its transform collapses the plane. */
function localSweep(element: StrokeElement, sweep: Sweep): Sweep | null {
  if (isIdentity(element.transform)) return sweep;
  const [a, b, c, d, e, f] = element.transform;
  const det = a * d - b * c;
  if (Math.abs(det) < MIN_DETERMINANT) return null;
  const ia = d / det;
  const ib = -b / det;
  const ic = -c / det;
  const id = a / det;
  const ie = (c * f - d * e) / det;
  const iff = (b * e - a * f) / det;
  return {
    x0: ia * sweep.x0 + ic * sweep.y0 + ie,
    y0: ib * sweep.x0 + id * sweep.y0 + iff,
    x1: ia * sweep.x1 + ic * sweep.y1 + ie,
    y1: ib * sweep.x1 + id * sweep.y1 + iff,
    // The radius scales by the uniform factor that keeps the inverse's change of area.
    radius: sweep.radius * Math.sqrt(Math.abs(ia * id - ib * ic)),
  };
}

// ---- Geometry in the stroke's own space ---------------------------------------

function touchesPoints(points: StrokePoints, halfWidth: number, sweep: Sweep): boolean {
  const { x, y } = points;
  const n = x.length;
  if (n === 0) return false;
  const reach = sweep.radius + halfWidth;
  const reachSq = reach * reach;
  if (n === 1) {
    return pointToSegmentSq(x[0]!, y[0]!, sweep.x0, sweep.y0, sweep.x1, sweep.y1) <= reachSq;
  }
  // The box the sweep could reach: a piece of the stroke wholly outside it is
  // passed over without measuring, so a long stroke costs only the few pieces
  // near the eraser.
  const left = Math.min(sweep.x0, sweep.x1) - reach;
  const right = Math.max(sweep.x0, sweep.x1) + reach;
  const top = Math.min(sweep.y0, sweep.y1) - reach;
  const bottom = Math.max(sweep.y0, sweep.y1) + reach;
  for (let i = 0; i < n - 1; i++) {
    const ax = x[i]!;
    const ay = y[i]!;
    const bx = x[i + 1]!;
    const by = y[i + 1]!;
    if (outside(ax, ay, bx, by, left, top, right, bottom)) continue;
    if (segmentToSegmentSq(ax, ay, bx, by, sweep.x0, sweep.y0, sweep.x1, sweep.y1) <= reachSq) return true;
  }
  return false;
}

function cutPoints(points: StrokePoints, halfWidth: number, sweep: Sweep): StrokePoints[] | null {
  const { x, y } = points;
  const n = x.length;
  if (n === 0) return null;
  const reach = sweep.radius + halfWidth;
  const reachSq = reach * reach;

  if (n === 1) {
    const d = pointToSegmentSq(x[0]!, y[0]!, sweep.x0, sweep.y0, sweep.x1, sweep.y1);
    return d <= reachSq ? [] : null;
  }

  // Erased spans in "stroke parameter" space, where the integer part is the
  // segment index and the fraction is the position along it. The capsule is
  // convex, so each straight segment is covered by at most one span, and
  // spans arrive already sorted.
  const erased: [number, number][] = [];
  const left = Math.min(sweep.x0, sweep.x1) - reach;
  const right = Math.max(sweep.x0, sweep.x1) + reach;
  const top = Math.min(sweep.y0, sweep.y1) - reach;
  const bottom = Math.max(sweep.y0, sweep.y1) + reach;
  for (let i = 0; i < n - 1; i++) {
    const ax = x[i]!;
    const ay = y[i]!;
    const bx = x[i + 1]!;
    const by = y[i + 1]!;
    // Far from the eraser, a piece needs no search at all.
    if (outside(ax, ay, bx, by, left, top, right, bottom)) continue;
    const span = coveredSpan(ax, ay, bx, by, sweep, reachSq);
    if (!span) continue;
    const from = i + span[0];
    const to = i + span[1];
    const last = erased[erased.length - 1];
    if (last && from <= last[1] + JOIN_TOLERANCE) {
      last[1] = Math.max(last[1], to);
    } else {
      erased.push([from, to]);
    }
  }
  if (erased.length === 0) return null;

  const pieces: StrokePoints[] = [];
  let cursor = 0;
  const end = n - 1;
  for (const [from, to] of erased) {
    if (from - cursor > MIN_PIECE) addIfDrawable(pieces, slice(points, cursor, from));
    cursor = to;
  }
  if (end - cursor > MIN_PIECE) addIfDrawable(pieces, slice(points, cursor, end));
  return pieces;
}

/**
 * The part of segment AB, as a [from, to] pair in 0..1, that lies within
 * `sqrt(reachSq)` of the sweep's centre line, or null when none does.
 *
 * Squared distance to a segment is convex along a straight line, so the
 * minimum is found by ternary search and the two crossings by bisection.
 */
function coveredSpan(
  ax: number,
  ay: number,
  bx: number,
  by: number,
  sweep: Sweep,
  reachSq: number,
): [number, number] | null {
  const distanceAt = (t: number): number =>
    pointToSegmentSq(ax + (bx - ax) * t, ay + (by - ay) * t, sweep.x0, sweep.y0, sweep.x1, sweep.y1);

  let lo = 0;
  let hi = 1;
  for (let step = 0; step < SEARCH_STEPS; step++) {
    const m1 = lo + (hi - lo) / 3;
    const m2 = hi - (hi - lo) / 3;
    if (distanceAt(m1) <= distanceAt(m2)) hi = m2;
    else lo = m1;
  }
  const nearest = (lo + hi) / 2;
  const atStart = distanceAt(0);
  const atEnd = distanceAt(1);
  const atNearest = distanceAt(nearest);
  // Endpoints are checked as well: ternary search can settle just inside a
  // flat stretch and miss an endpoint that is equally close.
  if (Math.min(atNearest, atStart, atEnd) > reachSq) return null;
  const inside = atNearest <= reachSq ? nearest : atStart <= reachSq ? 0 : 1;

  const from = atStart <= reachSq ? 0 : crossing(0, inside, distanceAt, reachSq);
  const to = atEnd <= reachSq ? 1 : crossing(1, inside, distanceAt, reachSq);
  return [from, to];
}

/** True when segment AB lies wholly to one side of the box: then it cannot come near the sweep. */
function outside(
  ax: number,
  ay: number,
  bx: number,
  by: number,
  left: number,
  top: number,
  right: number,
  bottom: number,
): boolean {
  return (
    (ax < left && bx < left) || (ax > right && bx > right) || (ay < top && by < top) || (ay > bottom && by > bottom)
  );
}

/** Bisects between a point outside the capsule and a point inside it. */
function crossing(outsideAt: number, insideAt: number, distanceAt: (t: number) => number, reachSq: number): number {
  let out = outsideAt;
  let inn = insideAt;
  for (let step = 0; step < SEARCH_STEPS; step++) {
    const mid = (out + inn) / 2;
    if (distanceAt(mid) <= reachSq) inn = mid;
    else out = mid;
  }
  return inn;
}

// ---- Slicing -------------------------------------------------------------------

/** The stretch of the stroke between two parameters, with interpolated ends and time restarted at 0. */
function slice(points: StrokePoints, from: number, to: number): StrokePoints {
  const firstWhole = Math.floor(from) + 1;
  const lastWhole = Math.ceil(to) - 1;
  const size = Math.max(0, lastWhole - firstWhole + 1) + 2;
  const x = new Float32Array(size);
  const y = new Float32Array(size);
  const t = new Int32Array(size);
  const pressure = points.pressure ? new Float32Array(size) : null;
  const tilt = points.tilt ? new Float32Array(size) : null;
  const orientation = points.orientation ? new Float32Array(size) : null;
  const startTime = timeAt(points, from);
  let k = 0;

  const addInterpolated = (u: number): void => {
    const i = Math.min(Math.floor(u), points.x.length - 2);
    const f = u - i;
    x[k] = lerp(points.x[i]!, points.x[i + 1]!, f);
    y[k] = lerp(points.y[i]!, points.y[i + 1]!, f);
    t[k] = Math.max(0, timeAt(points, u) - startTime);
    if (pressure) pressure[k] = lerp(points.pressure![i]!, points.pressure![i + 1]!, f);
    if (tilt) tilt[k] = lerp(points.tilt![i]!, points.tilt![i + 1]!, f);
    if (orientation) orientation[k] = lerpAngle(points.orientation![i]!, points.orientation![i + 1]!, f);
    k++;
  };

  addInterpolated(from);
  for (let i = firstWhole; i <= lastWhole; i++) {
    x[k] = points.x[i]!;
    y[k] = points.y[i]!;
    t[k] = points.t[i]! - startTime;
    if (pressure) pressure[k] = points.pressure![i]!;
    if (tilt) tilt[k] = points.tilt![i]!;
    if (orientation) orientation[k] = points.orientation![i]!;
    k++;
  }
  addInterpolated(to);
  return { x, y, t, pressure, tilt, orientation, tool: points.tool };
}

/** The time at stroke parameter `u`, in whole milliseconds, truncated as Kotlin's `toInt()` does. */
function timeAt(points: StrokePoints, u: number): number {
  const i = Math.min(Math.floor(u), points.x.length - 2);
  const f = u - i;
  const from = points.t[i]!;
  return Math.trunc(from + (points.t[i + 1]! - from) * f);
}

function lerp(a: number, b: number, f: number): number {
  return a + (b - a) * f;
}

/** Interpolates along the shorter arc so 359 to 1 degrees does not sweep backwards. */
function lerpAngle(a: number, b: number, f: number): number {
  const turn = 2 * Math.PI;
  let delta = (b - a) % turn;
  if (delta > turn / 2) delta -= turn;
  if (delta < -turn / 2) delta += turn;
  let result = (a + delta * f) % turn;
  if (result < 0) result += turn;
  return result;
}

/** Drops leftovers too short to be seen: they would only be stray specks. */
function addIfDrawable(pieces: StrokePoints[], piece: StrokePoints): void {
  if (piece.x.length >= 2 && polylineLength(piece) > MIN_LENGTH) pieces.push(piece);
}

function polylineLength(points: StrokePoints): number {
  const { x, y } = points;
  let total = 0;
  for (let i = 1; i < x.length; i++) total += Math.hypot(x[i]! - x[i - 1]!, y[i]! - y[i - 1]!);
  return total;
}

// ---- Distances (all squared) ---------------------------------------------------

function pointToSegmentSq(px: number, py: number, ax: number, ay: number, bx: number, by: number): number {
  const abx = bx - ax;
  const aby = by - ay;
  const lengthSq = abx * abx + aby * aby;
  if (lengthSq <= 0) {
    const dx = px - ax;
    const dy = py - ay;
    return dx * dx + dy * dy;
  }
  const t = Math.min(Math.max(((px - ax) * abx + (py - ay) * aby) / lengthSq, 0), 1);
  const dx = px - (ax + t * abx);
  const dy = py - (ay + t * aby);
  return dx * dx + dy * dy;
}

function segmentToSegmentSq(
  ax: number,
  ay: number,
  bx: number,
  by: number,
  cx: number,
  cy: number,
  dx: number,
  dy: number,
): number {
  if (segmentsCross(ax, ay, bx, by, cx, cy, dx, dy)) return 0;
  return Math.min(
    pointToSegmentSq(ax, ay, cx, cy, dx, dy),
    pointToSegmentSq(bx, by, cx, cy, dx, dy),
    pointToSegmentSq(cx, cy, ax, ay, bx, by),
    pointToSegmentSq(dx, dy, ax, ay, bx, by),
  );
}

/** True when the two segments share at least one point. */
function segmentsCross(
  ax: number,
  ay: number,
  bx: number,
  by: number,
  cx: number,
  cy: number,
  dx: number,
  dy: number,
): boolean {
  const d1 = cross(cx, cy, dx, dy, ax, ay);
  const d2 = cross(cx, cy, dx, dy, bx, by);
  const d3 = cross(ax, ay, bx, by, cx, cy);
  const d4 = cross(ax, ay, bx, by, dx, dy);
  if (((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))) return true;
  if (d1 === 0 && onSegment(cx, cy, dx, dy, ax, ay)) return true;
  if (d2 === 0 && onSegment(cx, cy, dx, dy, bx, by)) return true;
  if (d3 === 0 && onSegment(ax, ay, bx, by, cx, cy)) return true;
  if (d4 === 0 && onSegment(ax, ay, bx, by, dx, dy)) return true;
  return false;
}

/** Twice the signed area of triangle (o, a, p). */
function cross(ox: number, oy: number, ax: number, ay: number, px: number, py: number): number {
  return (ax - ox) * (py - oy) - (ay - oy) * (px - ox);
}

/** For a point already known to be collinear with the segment. */
function onSegment(ax: number, ay: number, bx: number, by: number, px: number, py: number): boolean {
  return px >= Math.min(ax, bx) && px <= Math.max(ax, bx) && py >= Math.min(ay, by) && py <= Math.max(ay, by);
}

import { hasFill, headLength, isBox, localBounds, type LineHead, type VectorShape } from "./vector";

/**
 * The web's port of Android's `geometry/Sketcher.kt`, as
 * `docs/spec/shape-format.md` asks: the same steps, drawing the random
 * numbers in the same order. Android works in 32-bit floats, so every
 * computation here is rounded to one with `Math.fround`, the way the JVM
 * rounds it: a shape then wobbles the same here as on every other device,
 * down to the last bit.
 */

const f = Math.fround;

/** A point, x then y. */
export type Point = readonly [number, number];

export const MOVE = 0;
export const LINE = 1;
export const CUBIC = 2;
export const CLOSE = 3;

/**
 * A path of straight and cubic pieces, in a shape's own space: what every
 * platform turns into its own path type to draw.
 */
export class SketchPath {
  /** One of `MOVE`, `LINE`, `CUBIC` or `CLOSE` per command. */
  readonly verbs: number[] = [];
  /** Two numbers for a move or a line, six for a cubic, none for a close. */
  readonly coords: number[] = [];

  moveTo(x: number, y: number): void {
    this.verbs.push(MOVE);
    this.coords.push(f(x), f(y));
  }

  lineTo(x: number, y: number): void {
    this.verbs.push(LINE);
    this.coords.push(f(x), f(y));
  }

  cubicTo(x1: number, y1: number, x2: number, y2: number, x: number, y: number): void {
    this.verbs.push(CUBIC);
    this.coords.push(f(x1), f(y1), f(x2), f(y2), f(x), f(y));
  }

  close(): void {
    this.verbs.push(CLOSE);
  }

  get isEmpty(): boolean {
    return this.verbs.length === 0;
  }

  /** Walks the commands in order. */
  forEach(
    move: (x: number, y: number) => void,
    line: (x: number, y: number) => void,
    cubic: (x1: number, y1: number, x2: number, y2: number, x: number, y: number) => void,
    close: () => void,
  ): void {
    const c = this.coords;
    let k = 0;
    for (const verb of this.verbs) {
      if (verb === MOVE) {
        move(c[k]!, c[k + 1]!);
        k += 2;
      } else if (verb === LINE) {
        line(c[k]!, c[k + 1]!);
        k += 2;
      } else if (verb === CUBIC) {
        cubic(c[k]!, c[k + 1]!, c[k + 2]!, c[k + 3]!, c[k + 4]!, c[k + 5]!);
        k += 6;
      } else {
        close();
      }
    }
  }
}

/**
 * How a shape is drawn: what to fill, what to stroke, and with what.
 *
 * - `fill`: filled with the fill colour (a solid background).
 * - `hatches`: stroked with the fill colour, `hatchWidth` wide (a hachure background).
 * - `outline`: stroked with the stroke colour, the outline's width, dashed or dotted as styled.
 * - `heads`: stroked with the stroke colour, the outline's width, never dashed.
 * - `solidHeads`: filled with the stroke colour.
 */
export interface Sketch {
  readonly fill: SketchPath | null;
  readonly hatches: SketchPath | null;
  readonly hatchWidth: number;
  readonly outline: SketchPath;
  readonly heads: SketchPath | null;
  readonly solidHeads: SketchPath | null;
}

// Android's Float constants, as 32-bit floats.
const MAX_OFFSET = 2;
const BOWING = 1;
const CURVE_FITTING = f(0.95);
const CURVE_STEPS = 9;
const HACHURE_ANGLE = 49;
const HEAD_ANGLE = 25;
const MAX_HATCHES = 400;
const TWO_THIRDS = f(2 / 3);
const F_0_1 = f(0.1);
const F_0_2 = f(0.2);
const F_0_22 = f(0.22);
const F_0_32 = f(0.32);
const F_0_4 = f(0.4);
const F_0_9 = f(0.9);
const F_0_98 = f(0.98);
const F_0_01 = f(0.01);
const F_1E_3 = f(1e-3);
const GAIN_SLOPE = f(-0.0016668);
const GAIN_BASE = f(1.233334);
const KAPPA = f(0.5522848);
const TWO_PI_F = f(Math.PI * 2);
const HALF_PI_F = f(Math.PI / 2);
/** Kotlin's `Float.MAX_VALUE`: the distance to an outline with no points. */
const FLOAT_MAX = 3.4028234663852886e38;

/**
 * Draws a shape by hand, the way the rough.js library behind Excalidraw
 * does it: each stroke is a gently bowed curve with its ends a little off,
 * drawn twice, so the shape looks sketched rather than ruled. The wobble
 * comes from the shape's seed, so it looks the same every time and on every
 * device. With a roughness of 0 the geometry is exact.
 */
export function sketch(shape: VectorShape): Sketch {
  const pen = new Pen(shape.seed | 0, adjustedRoughness(shape), shape.style.strokeStyle !== "solid");
  return isBox(shape.kind) ? box(shape, pen) : line(shape, pen);
}

/** Small shapes wobble less, or a hand-drawn box the size of a letter is a scribble. */
function adjustedRoughness(shape: VectorShape): number {
  const roughness = f(shape.style.roughness);
  const extent = localBounds(shape);
  const width = f(f(extent.right) - f(extent.left));
  const height = f(f(extent.bottom) - f(extent.top));
  const maxSize = Math.max(width, height);
  const minSize = Math.min(width, height);
  if ((minSize >= 20 && maxSize >= 50) || minSize >= 15 || (shape.kind === "line" && maxSize >= 50)) {
    return roughness;
  }
  return Math.min(f(roughness / (maxSize < 10 ? 3 : 2)), 2.5);
}

// ---- Shapes -------------------------------------------------------------------------

function box(shape: VectorShape, pen: Pen): Sketch {
  const w = f(shape.width);
  const h = f(shape.height);
  const style = shape.style;
  const strokeWidth = f(style.strokeWidth);
  const outline = new SketchPath();
  let area: Point[];
  if (shape.kind === "ellipse") {
    pen.ellipse(outline, f(w / 2), f(h / 2), w, h);
    area = ellipsePoints(f(w / 2), f(h / 2), f(w / 2), f(h / 2), 72);
  } else {
    const corners = boxCorners(shape.kind, w, h);
    const radius = style.roundEdges ? cornerRadius(shape) : 0;
    pen.polygon(outline, corners, radius);
    area = roundedOutline(corners, radius);
  }
  let fill: SketchPath | null = null;
  let hatches: SketchPath | null = null;
  if (hasFill(style)) {
    if (style.fillStyle === "solid") {
      fill = new SketchPath();
      area.forEach(([x, y], i) => (i === 0 ? fill!.moveTo(x, y) : fill!.lineTo(x, y)));
      fill.close();
    } else {
      const gap = Math.max(f(strokeWidth * 4), 3);
      const hatchPen = pen.forFill();
      hatches = new SketchPath();
      hatch(hatchPen, hatches, area, HACHURE_ANGLE, gap);
      if (style.fillStyle === "cross-hatch") hatch(hatchPen, hatches, area, HACHURE_ANGLE + 90, gap);
    }
  }
  return { fill, hatches, hatchWidth: Math.max(f(strokeWidth / 2), 0.5), outline, heads: null, solidHeads: null };
}

/** The corners of a rectangle, a diamond or a triangle in a box `w` by `h`. */
function boxCorners(kind: VectorShape["kind"], w: number, h: number): Point[] {
  if (kind === "rectangle") return [[0, 0], [w, 0], [w, h], [0, h]];
  if (kind === "diamond") return [[f(w / 2), 0], [w, f(h / 2)], [f(w / 2), h], [0, f(h / 2)]];
  return [[f(w / 2), 0], [w, h], [0, h]];
}

/** How round a shape's corners are: a quarter of its short side, up to 32 points. */
function cornerRadius(shape: VectorShape): number {
  const short = Math.min(f(shape.width), f(shape.height));
  const side = shape.kind === "diamond" || shape.kind === "triangle" ? f(short / 2) : short;
  return side <= 128 ? f(side * 0.25) : 32;
}

// ---- Lines --------------------------------------------------------------------------

function line(shape: VectorShape, pen: Pen): Sketch {
  const path = route(shape);
  const outline = new SketchPath();
  if (path.length === 0) return { fill: null, hatches: null, hatchWidth: 0, outline, heads: null, solidHeads: null };
  if (shape.lineType === "curved" && path.length > 2) pen.curve(outline, path);
  else pen.polyline(outline, path);

  const heads = new SketchPath();
  const solid = new SketchPath();
  const headPen = pen.forHeads();
  const strokeWidth = f(shape.style.strokeWidth);
  const length = headLength(strokeWidth);
  const [start, end] = endDirections(shape, path);
  head(headPen, heads, solid, shape.endHead, path[path.length - 1]!, end, length, strokeWidth);
  head(headPen, heads, solid, shape.startHead, path[0]!, start, length, strokeWidth);
  return {
    fill: null,
    hatches: null,
    hatchWidth: 0,
    outline,
    heads: heads.isEmpty ? null : heads,
    solidHeads: solid.isEmpty ? null : solid,
  };
}

/**
 * The points the line actually runs through: its own points, or for an
 * elbow line the corners of the right-angled path from its first point to
 * its last, turning where its middle point says.
 */
export function route(shape: VectorShape): Point[] {
  const p = shape.points;
  const count = p.length >> 1;
  const all: Point[] = [];
  for (let i = 0; i < count; i++) all.push([f(p[2 * i]!), f(p[2 * i + 1]!)]);
  if (shape.lineType !== "elbow" || count < 2) return all;
  const [sx, sy] = all[0]!;
  const [ex, ey] = all[count - 1]!;
  const across = Math.abs(f(ex - sx)) >= Math.abs(f(ey - sy));
  if (across) {
    const bend = count > 2 ? all[1]![0] : f(f(sx + ex) / 2);
    return [[sx, sy], [bend, sy], [bend, ey], [ex, ey]];
  }
  const bend = count > 2 ? all[1]![1] : f(f(sy + ey) / 2);
  return [[sx, sy], [sx, bend], [ex, bend], [ex, ey]];
}

/** Which way the line arrives at its start and at its end, as unit vectors pointing out of the line. */
function endDirections(shape: VectorShape, path: Point[]): [Point, Point] {
  const run = shape.lineType === "curved" && path.length > 2 ? flatten(cleanCurve(path)) : path;
  const away = (from: Point, others: Point[]): Point => {
    // The first point a little way along, so a tiny last piece does not set the direction.
    const reach = 6;
    let target = others[others.length - 1];
    if (target === undefined) return [1, 0];
    for (const point of others) {
      if (hypot(f(point[0] - from[0]), f(point[1] - from[1])) >= reach) {
        target = point;
        break;
      }
    }
    const dx = f(from[0] - target[0]);
    const dy = f(from[1] - target[1]);
    const length = hypot(dx, dy);
    return length < F_1E_3 ? [1, 0] : [f(dx / length), f(dy / length)];
  };
  const start = away(run[0]!, run.slice(1));
  const end = away(run[run.length - 1]!, run.slice(0, -1).reverse());
  return [start, end];
}

function head(
  pen: Pen,
  strokes: SketchPath,
  solid: SketchPath,
  kind: LineHead,
  tip: Point,
  direction: Point,
  length: number,
  width: number,
): void {
  if (kind === "none") return;
  const [tx, ty] = tip;
  const [dx, dy] = direction;
  const spread = radians(HEAD_ANGLE);
  const barb = (sign: number): Point => {
    const a = f(sign * spread);
    const cos = f(Math.cos(a));
    const sin = f(Math.sin(a));
    // Back along the line from the tip, turned to either side.
    const bx = -f(f(dx * cos) - f(dy * sin));
    const by = -f(f(dx * sin) + f(dy * cos));
    return [f(tx + f(bx * length)), f(ty + f(by * length))];
  };
  switch (kind) {
    case "arrow": {
      const [lx, ly] = barb(1);
      const [rx, ry] = barb(-1);
      pen.segment(strokes, lx, ly, tx, ty);
      pen.segment(strokes, rx, ry, tx, ty);
      break;
    }
    case "triangle": {
      const [lx, ly] = barb(1);
      const [rx, ry] = barb(-1);
      solid.moveTo(tx, ty);
      solid.lineTo(lx, ly);
      solid.lineTo(rx, ry);
      solid.close();
      pen.segment(strokes, tx, ty, lx, ly);
      pen.segment(strokes, lx, ly, rx, ry);
      pen.segment(strokes, rx, ry, tx, ty);
      break;
    }
    case "dot": {
      const r = Math.max(f(length * F_0_32), f(width * 1.5));
      ellipsePoints(tx, ty, r, r, 24).forEach(([x, y], i) => (i === 0 ? solid.moveTo(x, y) : solid.lineTo(x, y)));
      solid.close();
      break;
    }
    case "bar": {
      const half = f(length * 0.5);
      pen.segment(strokes, f(tx - f(dy * half)), f(ty + f(dx * half)), f(tx + f(dy * half)), f(ty - f(dx * half)));
      break;
    }
  }
}

// ---- Fills --------------------------------------------------------------------------

/** Parallel strokes across `area`, `gap` apart, at `degrees` to the horizontal. */
function hatch(pen: Pen, into: SketchPath, area: Point[], degrees: number, gap: number): void {
  if (area.length < 3) return;
  const angle = radians(degrees);
  const c = f(Math.cos(angle));
  const s = f(Math.sin(angle));
  // Turn the area so the strokes run level, cut it with level lines, and turn the cuts back.
  const turned: Point[] = area.map(([x, y]) => [f(f(x * c) + f(y * s)), f(f(-x * s) + f(y * c))]);
  let top = Infinity;
  let bottom = -Infinity;
  for (const [, ty] of turned) {
    top = Math.min(top, ty);
    bottom = Math.max(bottom, ty);
  }
  let y = f(top + f(gap / 2));
  let lines = 0;
  while (y < bottom && lines < MAX_HATCHES) {
    const crossings: number[] = [];
    for (let i = 0; i < turned.length; i++) {
      const [x1, y1] = turned[i]!;
      const [x2, y2] = turned[(i + 1) % turned.length]!;
      if ((y1 <= y && y2 > y) || (y2 <= y && y1 > y)) {
        crossings.push(f(x1 + f(f(f(y - y1) / f(y2 - y1)) * f(x2 - x1))));
      }
    }
    crossings.sort((a, b) => a - b);
    for (let k = 0; k + 1 < crossings.length; k += 2) {
      const ax = crossings[k]!;
      const bx = crossings[k + 1]!;
      pen.segment(
        into,
        f(f(ax * c) - f(y * s)),
        f(f(ax * s) + f(y * c)),
        f(f(bx * c) - f(y * s)),
        f(f(bx * s) + f(y * c)),
      );
    }
    y = f(y + gap);
    lines++;
  }
}

// ---- Geometry, exact ----------------------------------------------------------------

/** Kotlin's `Math.toRadians(degrees).toFloat()`. */
function radians(degrees: number): number {
  return f(degrees * (Math.PI / 180));
}

/** Kotlin's `hypot` on two floats, as a float. */
function hypot(x: number, y: number): number {
  return f(Math.sqrt(x * x + y * y));
}

/** Points round an ellipse, evenly in angle, starting at the top. */
function ellipsePoints(cx: number, cy: number, rx: number, ry: number, steps: number): Point[] {
  const out: Point[] = [];
  for (let i = 0; i < steps; i++) {
    const a = f((2 * Math.PI * i) / steps - Math.PI / 2);
    out.push([f(cx + f(rx * f(Math.cos(a)))), f(cy + f(ry * f(Math.sin(a))))]);
  }
  return out;
}

/** The outline of a polygon with its corners rounded by `radius`, as points close together. */
function roundedOutline(corners: Point[], radius: number): Point[] {
  if (radius <= 0) return corners;
  const out: Point[] = [];
  for (let i = 0; i < corners.length; i++) {
    const [a, v, b] = cornerCut(corners, i, radius);
    for (let step = 0; step <= 6; step++) {
      const t = f(step / 6);
      const u = f(1 - t);
      const uu = f(u * u);
      const ut2 = f(f(2 * u) * t);
      const tt = f(t * t);
      out.push([
        f(f(f(uu * a[0]) + f(ut2 * v[0])) + f(tt * b[0])),
        f(f(f(uu * a[1]) + f(ut2 * v[1])) + f(tt * b[1])),
      ]);
    }
  }
  return out;
}

/** At corner `i`: where the rounding starts, the corner itself, and where it ends. */
function cornerCut(corners: Point[], i: number, radius: number): [Point, Point, Point] {
  const n = corners.length;
  const v = corners[i]!;
  const prev = corners[(i - 1 + n) % n]!;
  const next = corners[(i + 1) % n]!;
  const toPrev = Math.max(hypot(f(prev[0] - v[0]), f(prev[1] - v[1])), F_1E_3);
  const toNext = Math.max(hypot(f(next[0] - v[0]), f(next[1] - v[1])), F_1E_3);
  const r = Math.min(radius, f(Math.min(toPrev, toNext) / 2));
  const a: Point = [f(v[0] + f(f(f(prev[0] - v[0]) * r) / toPrev)), f(v[1] + f(f(f(prev[1] - v[1]) * r) / toPrev))];
  const b: Point = [f(v[0] + f(f(f(next[0] - v[0]) * r) / toNext)), f(v[1] + f(f(f(next[1] - v[1]) * r) / toNext))];
  return [a, v, b];
}

/** A smooth curve through `points`, as Catmull-Rom pieces turned into cubics. */
function cleanCurve(points: Point[]): SketchPath {
  const path = new SketchPath();
  catmull(path, [points[0]!, ...points, points[points.length - 1]!]);
  return path;
}

/** rough.js's curve: `points` carries a lead-in point before the first and one after the last. */
function catmull(path: SketchPath, points: Point[]): void {
  const n = points.length;
  if (n < 3) return;
  const [px1, py1] = points[1]!;
  path.moveTo(px1, py1);
  if (n === 3) {
    const [px2, py2] = points[2]!;
    path.cubicTo(px1, py1, px2, py2, px2, py2);
    return;
  }
  for (let i = 1; i < n - 2; i++) {
    const [x0, y0] = points[i - 1]!;
    const [x1, y1] = points[i]!;
    const [x2, y2] = points[i + 1]!;
    const [x3, y3] = points[i + 2]!;
    path.cubicTo(
      f(x1 + f(f(x2 - x0) / 6)),
      f(y1 + f(f(y2 - y0) / 6)),
      f(x2 - f(f(x3 - x1) / 6)),
      f(y2 - f(f(y3 - y1) / 6)),
      x2,
      y2,
    );
  }
}

/** The path as a run of points close enough together to measure and hit. */
export function flatten(path: SketchPath): Point[] {
  const out: Point[] = [];
  let x = 0;
  let y = 0;
  path.forEach(
    (px, py) => {
      x = px;
      y = py;
      out.push([px, py]);
    },
    (px, py) => {
      x = px;
      y = py;
      out.push([px, py]);
    },
    (x1, y1, x2, y2, px, py) => {
      const steps = 12;
      for (let i = 1; i <= steps; i++) {
        const t = f(i / steps);
        const u = f(1 - t);
        const a = f(f(u * u) * u);
        const b = f(f(f(3 * u) * u) * t);
        const c = f(f(f(3 * u) * t) * t);
        const d = f(f(t * t) * t);
        out.push([
          f(f(f(f(a * x) + f(b * x1)) + f(c * x2)) + f(d * px)),
          f(f(f(f(a * y) + f(b * y1)) + f(c * y2)) + f(d * py)),
        ]);
      }
      x = px;
      y = py;
    },
    () => {},
  );
  return out;
}

// ---- Hitting ------------------------------------------------------------------------

const outlineCache = new WeakMap<VectorShape, readonly (readonly Point[])[]>();

/**
 * The exact outline of a shape, as runs of points in its own space, for
 * finding it under a finger or an eraser. A closed shape's run ends where it
 * began. Kept per shape object, as shapes are never changed in place.
 */
export function hitOutline(shape: VectorShape): readonly (readonly Point[])[] {
  let runs = outlineCache.get(shape);
  if (runs) return runs;
  if (shape.kind === "line") {
    const path = route(shape);
    runs = [shape.lineType === "curved" && path.length > 2 ? flatten(cleanCurve(path)) : path];
  } else {
    const w = f(shape.width);
    const h = f(shape.height);
    const area =
      shape.kind === "ellipse" ? ellipsePoints(f(w / 2), f(h / 2), f(w / 2), f(h / 2), 48) : boxCorners(shape.kind, w, h);
    runs = [[...area, area[0]!]];
  }
  outlineCache.set(shape, runs);
  return runs;
}

/** How far (`x`, `y`) in the shape's own space is from its outline. */
export function distanceTo(shape: VectorShape, x: number, y: number): number {
  let best = FLOAT_MAX;
  for (const run of hitOutline(shape)) {
    for (let i = 1; i < run.length; i++) best = Math.min(best, segmentDistance(x, y, run[i - 1]!, run[i]!));
    if (run.length === 1) best = Math.min(best, Math.hypot(x - run[0]![0], y - run[0]![1]));
  }
  return best;
}

/** True when (`x`, `y`) in its own space is inside a shape with a background, which can be picked up by its middle. */
export function insideFilled(shape: VectorShape, x: number, y: number): boolean {
  if (!isBox(shape.kind) || !hasFill(shape.style)) return false;
  const area = hitOutline(shape)[0]!;
  let inside = false;
  let j = area.length - 1;
  for (let i = 0; i < area.length; i++) {
    const [xi, yi] = area[i]!;
    const [xj, yj] = area[j]!;
    if (yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi) + xi) inside = !inside;
    j = i;
  }
  return inside;
}

/**
 * True when the eraser, sweeping from (`x0`, `y0`) to (`x1`, `y1`) with
 * `radius`, touches the shape: its outline, or the inside of a shape with a
 * background. A shape is never cut; it goes whole. The sweep is in the
 * shape's own space: map it there with the inverse of the shape's transform,
 * which never enlarges, so the radius is the same in both.
 */
export function touches(shape: VectorShape, x0: number, y0: number, x1: number, y1: number, radius: number): boolean {
  return sweep(shape, x0, y0, x1, y1, radius, true);
}

/**
 * True when the sweep, in the shape's own space, crosses the shape's lines,
 * not merely its filled inside: what the precise eraser cuts.
 */
export function touchesLines(shape: VectorShape, x0: number, y0: number, x1: number, y1: number, radius: number): boolean {
  return sweep(shape, x0, y0, x1, y1, radius, false);
}

/** True when (`x`, `y`) in the shape's own space lies on its outline, within `slop`, or inside its background. */
export function hit(shape: VectorShape, x: number, y: number, slop: number): boolean {
  return touches(shape, x, y, x, y, slop);
}

function sweep(shape: VectorShape, x0: number, y0: number, x1: number, y1: number, radius: number, inside: boolean): boolean {
  const reach = radius + shape.style.strokeWidth / 2;
  const count = Math.ceil(Math.hypot(x1 - x0, y1 - y0) / Math.max(radius * 0.5, 0.5));
  const steps = Math.min(Math.max(1, Number.isNaN(count) ? 0 : count), 200);
  for (let i = 0; i <= steps; i++) {
    const t = i / steps;
    const px = x0 + (x1 - x0) * t;
    const py = y0 + (y1 - y0) * t;
    if (distanceTo(shape, px, py) <= reach || (inside && insideFilled(shape, px, py))) return true;
  }
  return false;
}

function segmentDistance(x: number, y: number, a: Point, b: Point): number {
  const dx = b[0] - a[0];
  const dy = b[1] - a[1];
  const lengthSq = dx * dx + dy * dy;
  const t = lengthSq < 1e-6 ? 0 : Math.min(Math.max(((x - a[0]) * dx + (y - a[1]) * dy) / lengthSq, 0), 1);
  return Math.hypot(x - (a[0] + t * dx), y - (a[1] + t * dy));
}

// ---- The hand ------------------------------------------------------------------------

/**
 * rough.js's random numbers: a Lehmer generator (`state = state * 48271`,
 * 32-bit), each value `(state & 0x7FFFFFFF) / 2^31` as a 32-bit float, so the
 * wobble is the same on every platform. A seed of 0 starts as 1.
 */
export class Lehmer {
  private state: number;

  constructor(seed: number) {
    this.state = seed | 0 || 1;
  }

  next(): number {
    this.state = Math.imul(this.state, 48271);
    return f(this.state & 0x7fffffff) / 2147483648;
  }
}

/**
 * Draws strokes with a steady or a shaky hand. With `roughness` 0 every
 * stroke is exact; above it each is bowed and set a little off, twice over
 * unless `single` (a dashed or dotted outline is drawn once, as two dashed
 * passes would blur into a solid line).
 */
class Pen {
  private readonly random: Lehmer;

  constructor(
    private readonly seed: number,
    readonly roughness: number,
    private readonly single: boolean,
  ) {
    this.random = new Lehmer(seed);
  }

  forFill(): Pen {
    return new Pen((Math.imul(this.seed, 31) + 7) | 0, this.roughness, true);
  }

  forHeads(): Pen {
    return new Pen((Math.imul(this.seed, 17) + 3) | 0, this.roughness, false);
  }

  private offset(min: number, max: number, gain = 1): number {
    return f(f(this.roughness * gain) * f(f(this.random.next() * f(max - min)) + min));
  }

  private offsetOpt(x: number, gain = 1): number {
    return this.offset(-x, x, gain);
  }

  /** A straight stroke from one point to another, sketched. */
  segment(path: SketchPath, x1: number, y1: number, x2: number, y2: number): void {
    if (this.roughness === 0) {
      path.moveTo(x1, y1);
      path.lineTo(x2, y2);
      return;
    }
    this.bowed(path, x1, y1, x2, y2, false);
    if (!this.single) this.bowed(path, x1, y1, x2, y2, true);
  }

  /** How much a stroke of `length` wobbles: fully up to 200 points, less beyond. */
  private static gain(length: number): number {
    if (length < 200) return 1;
    if (length > 500) return F_0_4;
    return f(f(GAIN_SLOPE * length) + GAIN_BASE);
  }

  /** rough.js's line: a cubic from end to end with its middle pulled aside and its ends moved a little. */
  private bowed(path: SketchPath, x1: number, y1: number, x2: number, y2: number, overlay: boolean): void {
    const ddx = f(x1 - x2);
    const ddy = f(y1 - y2);
    const lengthSq = f(f(ddx * ddx) + f(ddy * ddy));
    const length = f(Math.sqrt(lengthSq));
    const gain = Pen.gain(length);
    let off = MAX_OFFSET;
    if (MAX_OFFSET * MAX_OFFSET * 100 > lengthSq) off = f(length / 10);
    const reach = overlay ? f(off / 2) : off;
    const diverge = f(F_0_2 + f(this.random.next() * F_0_2));
    const midX = this.offsetOpt(f(f(BOWING * MAX_OFFSET * f(y2 - y1)) / 200), gain);
    const midY = this.offsetOpt(f(f(BOWING * MAX_OFFSET * f(x1 - x2)) / 200), gain);
    path.moveTo(f(x1 + this.offsetOpt(reach, gain)), f(y1 + this.offsetOpt(reach, gain)));
    path.cubicTo(
      f(f(f(midX + x1) + f(f(x2 - x1) * diverge)) + this.offsetOpt(reach, gain)),
      f(f(f(midY + y1) + f(f(y2 - y1) * diverge)) + this.offsetOpt(reach, gain)),
      f(f(f(midX + x1) + f(f(2 * f(x2 - x1)) * diverge)) + this.offsetOpt(reach, gain)),
      f(f(f(midY + y1) + f(f(2 * f(y2 - y1)) * diverge)) + this.offsetOpt(reach, gain)),
      f(x2 + this.offsetOpt(reach, gain)),
      f(y2 + this.offsetOpt(reach, gain)),
    );
  }

  /** Straight strokes from point to point. */
  polyline(path: SketchPath, points: Point[]): void {
    if (this.roughness === 0) {
      points.forEach(([x, y], i) => (i === 0 ? path.moveTo(x, y) : path.lineTo(x, y)));
      return;
    }
    for (let i = 1; i < points.length; i++) {
      const [x1, y1] = points[i - 1]!;
      const [x2, y2] = points[i]!;
      this.segment(path, x1, y1, x2, y2);
    }
  }

  /** A closed polygon, its corners rounded by `radius` when above 0. */
  polygon(path: SketchPath, corners: Point[], radius: number): void {
    const n = corners.length;
    if (radius <= 0) {
      if (this.roughness === 0) {
        corners.forEach(([x, y], i) => (i === 0 ? path.moveTo(x, y) : path.lineTo(x, y)));
        path.close();
      } else {
        for (let i = 0; i < n; i++) {
          const [x1, y1] = corners[i]!;
          const [x2, y2] = corners[(i + 1) % n]!;
          this.segment(path, x1, y1, x2, y2);
        }
      }
      return;
    }
    const cuts = corners.map((_, i) => cornerCut(corners, i, radius));
    if (this.roughness === 0) {
      for (let i = 0; i < n; i++) {
        const leave = cuts[i]![2];
        const [arrive, corner, out] = cuts[(i + 1) % n]!;
        if (i === 0) path.moveTo(leave[0], leave[1]);
        path.lineTo(arrive[0], arrive[1]);
        path.cubicTo(
          f(arrive[0] + f(TWO_THIRDS * f(corner[0] - arrive[0]))),
          f(arrive[1] + f(TWO_THIRDS * f(corner[1] - arrive[1]))),
          f(out[0] + f(TWO_THIRDS * f(corner[0] - out[0]))),
          f(out[1] + f(TWO_THIRDS * f(corner[1] - out[1]))),
          out[0],
          out[1],
        );
      }
      path.close();
      return;
    }
    // By hand: each pass goes round in one unbroken stroke, edge, corner, edge, and
    // ends a little past or short of where it began, as a pen does.
    const passes = this.single ? 1 : 2;
    for (let pass = 0; pass < passes; pass++) {
      const jitter = pass === 0 ? f(MAX_OFFSET * 0.5) : f(MAX_OFFSET * 0.25);
      const first = cuts[0]![2];
      let x = f(first[0] + this.offsetOpt(jitter));
      let y = f(first[1] + this.offsetOpt(jitter));
      path.moveTo(x, y);
      for (let i = 0; i < n; i++) {
        const [arrive, corner, out] = cuts[(i + 1) % n]!;
        const ax = f(arrive[0] + this.offsetOpt(jitter));
        const ay = f(arrive[1] + this.offsetOpt(jitter));
        this.bowedTo(path, x, y, ax, ay, pass === 1);
        const ox = f(out[0] + this.offsetOpt(jitter));
        const oy = f(out[1] + this.offsetOpt(jitter));
        path.cubicTo(
          f(ax + f(TWO_THIRDS * f(corner[0] - ax))),
          f(ay + f(TWO_THIRDS * f(corner[1] - ay))),
          f(ox + f(TWO_THIRDS * f(corner[0] - ox))),
          f(oy + f(TWO_THIRDS * f(corner[1] - oy))),
          ox,
          oy,
        );
        x = ox;
        y = oy;
      }
    }
  }

  /** A bowed edge from where the pen is to (`x2`, `y2`), its ends left where they are. */
  private bowedTo(path: SketchPath, x1: number, y1: number, x2: number, y2: number, overlay: boolean): void {
    const length = hypot(f(x2 - x1), f(y2 - y1));
    const gain = Pen.gain(length);
    let off = MAX_OFFSET;
    if (MAX_OFFSET * MAX_OFFSET * 100 > f(length * length)) off = f(length / 10);
    const reach = overlay ? f(off / 2) : off;
    const diverge = f(F_0_2 + f(this.random.next() * F_0_2));
    const midX = this.offsetOpt(f(f(BOWING * MAX_OFFSET * f(y2 - y1)) / 200), gain);
    const midY = this.offsetOpt(f(f(BOWING * MAX_OFFSET * f(x1 - x2)) / 200), gain);
    path.cubicTo(
      f(f(f(midX + x1) + f(f(x2 - x1) * diverge)) + this.offsetOpt(reach, gain)),
      f(f(f(midY + y1) + f(f(y2 - y1) * diverge)) + this.offsetOpt(reach, gain)),
      f(f(f(midX + x1) + f(f(2 * f(x2 - x1)) * diverge)) + this.offsetOpt(reach, gain)),
      f(f(f(midY + y1) + f(f(2 * f(y2 - y1)) * diverge)) + this.offsetOpt(reach, gain)),
      x2,
      y2,
    );
  }

  /** rough.js's ellipse: points round it, each a little off, joined in a curve, twice. */
  ellipse(path: SketchPath, cx: number, cy: number, width: number, height: number): void {
    if (this.roughness === 0) {
      // Four cubic quarters: exact to a fraction of a point.
      const rx = f(width / 2);
      const ry = f(height / 2);
      const k = KAPPA;
      path.moveTo(f(cx + rx), cy);
      path.cubicTo(f(cx + rx), f(cy + f(ry * k)), f(cx + f(rx * k)), f(cy + ry), cx, f(cy + ry));
      path.cubicTo(f(cx - f(rx * k)), f(cy + ry), f(cx - rx), f(cy + f(ry * k)), f(cx - rx), cy);
      path.cubicTo(f(cx - rx), f(cy - f(ry * k)), f(cx - f(rx * k)), f(cy - ry), cx, f(cy - ry));
      path.cubicTo(f(cx + f(rx * k)), f(cy - ry), f(cx + rx), f(cy - f(ry * k)), f(cx + rx), cy);
      path.close();
      return;
    }
    const hw = width / 2;
    const hh = height / 2;
    const psq = f(Math.sqrt(Math.PI * 2 * Math.sqrt((hw * hw + hh * hh) / 2)));
    const steps = Math.min(Math.ceil(Math.max(CURVE_STEPS, f(f(CURVE_STEPS / f(Math.sqrt(200))) * psq))), 96);
    const increment = f((2 * Math.PI) / steps);
    let rx = Math.abs(f(width / 2));
    let ry = Math.abs(f(height / 2));
    const fit = f(1 - CURVE_FITTING);
    rx = f(rx + this.offsetOpt(f(rx * fit)));
    ry = f(ry + this.offsetOpt(f(ry * fit)));
    const lead = this.offset(F_0_4, 1);
    const overlap = f(increment * this.offset(F_0_1, lead));
    catmull(path, this.ellipseRun(increment, cx, cy, rx, ry, 1, overlap));
    if (!this.single) catmull(path, this.ellipseRun(increment, cx, cy, rx, ry, 1.5, 0));
  }

  private ellipseRun(increment: number, cx: number, cy: number, rx: number, ry: number, off: number, overlap: number): Point[] {
    const points: Point[] = [];
    const start = f(this.offsetOpt(0.5) - HALF_PI_F);
    const before = f(start - increment);
    points.push([
      f(f(this.offsetOpt(off) + cx) + f(f(F_0_9 * rx) * f(Math.cos(before)))),
      f(f(this.offsetOpt(off) + cy) + f(f(F_0_9 * ry) * f(Math.sin(before)))),
    ]);
    const end = f(f(TWO_PI_F + start) - F_0_01);
    let angle = start;
    while (angle < end) {
      points.push([
        f(f(this.offsetOpt(off) + cx) + f(rx * f(Math.cos(angle)))),
        f(f(this.offsetOpt(off) + cy) + f(ry * f(Math.sin(angle)))),
      ]);
      angle = f(angle + increment);
    }
    const past = f(f(start + TWO_PI_F) + f(overlap * 0.5));
    points.push([
      f(f(this.offsetOpt(off) + cx) + f(rx * f(Math.cos(past)))),
      f(f(this.offsetOpt(off) + cy) + f(ry * f(Math.sin(past)))),
    ]);
    const over = f(start + overlap);
    points.push([
      f(f(this.offsetOpt(off) + cx) + f(f(F_0_98 * rx) * f(Math.cos(over)))),
      f(f(this.offsetOpt(off) + cy) + f(f(F_0_98 * ry) * f(Math.sin(over)))),
    ]);
    const half = f(start + f(overlap * 0.5));
    points.push([
      f(f(this.offsetOpt(off) + cx) + f(f(F_0_9 * rx) * f(Math.cos(half)))),
      f(f(this.offsetOpt(off) + cy) + f(f(F_0_9 * ry) * f(Math.sin(half)))),
    ]);
    return points;
  }

  /** A smooth curve through `points`, each a little off, twice. */
  curve(path: SketchPath, points: Point[]): void {
    if (this.roughness === 0) {
      catmull(path, [points[0]!, ...points, points[points.length - 1]!]);
      return;
    }
    catmull(path, this.shaken(points, f(1 + f(this.roughness * F_0_2))));
    if (!this.single) catmull(path, this.shaken(points, f(1.5 * f(1 + f(this.roughness * F_0_22)))));
  }

  private shaken(points: Point[], off: number): Point[] {
    const out: Point[] = [];
    const [x0, y0] = points[0]!;
    out.push([f(x0 + this.offsetOpt(off)), f(y0 + this.offsetOpt(off))]);
    out.push([f(x0 + this.offsetOpt(off)), f(y0 + this.offsetOpt(off))]);
    for (let i = 1; i < points.length; i++) {
      const [x, y] = points[i]!;
      out.push([f(x + this.offsetOpt(off)), f(y + this.offsetOpt(off))]);
      if (i === points.length - 1) out.push([f(x + this.offsetOpt(off)), f(y + this.offsetOpt(off))]);
    }
    return out;
  }
}

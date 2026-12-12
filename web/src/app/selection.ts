import { elementBounds, elementHit, type Box, type PageRoom } from "../ink/draw";
import { resizedTable } from "../ink/tables";
import { resizedWebCard } from "../ink/webCards";
import { isIdentity, type Affine, type PageElement, type StrokeElement, TEXT_MAX_FONT_SIZE, TEXT_MAX_SIDE, TEXT_MIN_FONT_SIZE, TEXT_MIN_SIDE } from "../model/pageFile";
import { MAX_SIDE, MIN_SIDE } from "../model/vector";

/** An element is taken by the lasso when at least this share of its ink lies inside the loop, as on Android. */
export const LASSO_THRESHOLD = 0.6;
const LASSO_MIN_EXTENT = 4;

/**
 * Freehand selection, as Android's `Lasso`: a closed loop in page points.
 * A stroke is taken when most of its length lies inside; anything else when
 * the loop goes round its middle.
 */
export class Lasso {
  readonly bounds: Box;

  constructor(private readonly points: readonly { x: number; y: number }[]) {
    let left = Infinity;
    let top = Infinity;
    let right = -Infinity;
    let bottom = -Infinity;
    for (const p of points) {
      left = Math.min(left, p.x);
      right = Math.max(right, p.x);
      top = Math.min(top, p.y);
      bottom = Math.max(bottom, p.y);
    }
    this.bounds = { left, top, right, bottom };
  }

  /** True when the loop is big enough to mean something, not a stray tap. */
  get isUsable(): boolean {
    const { left, top, right, bottom } = this.bounds;
    return this.points.length >= 3 && Math.max(right - left, bottom - top) >= LASSO_MIN_EXTENT;
  }

  /** Even-odd test: is the page point inside the closed loop? */
  contains(x: number, y: number): boolean {
    const { left, top, right, bottom } = this.bounds;
    if (x < left || x > right || y < top || y > bottom) return false;
    const pts = this.points;
    let inside = false;
    for (let i = 0, j = pts.length - 1; i < pts.length; j = i++) {
      const a = pts[i]!;
      const b = pts[j]!;
      if (a.y > y !== b.y > y) {
        const crossX = b.x + ((y - b.y) / (a.y - b.y)) * (a.x - b.x);
        if (x < crossX) inside = !inside;
      }
    }
    return inside;
  }

  /**
   * The share of a stroke's length inside the loop, 0 to 1. Length, not the
   * number of samples, so a slowly written part does not outvote the rest.
   */
  coverage(element: StrokeElement): number {
    const { x, y } = element.points;
    const n = x.length;
    if (n === 0) return 0;
    const map = (i: number): [number, number] => applyPoint(element.transform, x[i]!, y[i]!);
    let [px, py] = map(0);
    if (n === 1) return this.contains(px, py) ? 1 : 0;
    let total = 0;
    let inside = 0;
    for (let i = 1; i < n; i++) {
      const [qx, qy] = map(i);
      const length = Math.hypot(qx - px, qy - py);
      total += length;
      if (this.contains((px + qx) / 2, (py + qy) / 2)) inside += length;
      px = qx;
      py = qy;
    }
    if (total <= 0) return this.contains(px, py) ? 1 : 0;
    return inside / total;
  }

  /** Whether the loop takes an element. */
  takes(element: PageElement, room: PageRoom): boolean {
    const box = elementBounds(element, room);
    if (!box || box.right < this.bounds.left || box.left > this.bounds.right || box.bottom < this.bounds.top || box.top > this.bounds.bottom) {
      return false;
    }
    if (element.type === "stroke") return this.coverage(element) >= LASSO_THRESHOLD;
    return this.contains((box.left + box.right) / 2, (box.top + box.bottom) / 2);
  }
}

/** The topmost element under a tap, or null. */
export function elementAt(elements: readonly PageElement[], x: number, y: number, slop: number, room: PageRoom): PageElement | null {
  let best: PageElement | null = null;
  for (const element of elements) {
    if ((best === null || element.z >= best.z) && elementHit(element, x, y, slop, room)) best = element;
  }
  return best;
}

/** The box round everything selected, on the page; null when nothing selected shows. */
export function unionBounds(elements: readonly PageElement[], room: PageRoom): Box | null {
  let box: Box | null = null;
  for (const element of elements) {
    const b = elementBounds(element, room);
    if (!b) continue;
    box = box
      ? { left: Math.min(box.left, b.left), top: Math.min(box.top, b.top), right: Math.max(box.right, b.right), bottom: Math.max(box.bottom, b.bottom) }
      : b;
  }
  return box;
}

export function applyPoint([a, b, c, d, e, f]: Affine, x: number, y: number): [number, number] {
  return [a * x + c * y + e, b * x + d * y + f];
}

/** `outer` after `inner`: a point goes through `inner`, then `outer`. */
export function compose(outer: Affine, inner: Affine): Affine {
  const [ma, mb, mc, md, me, mf] = outer;
  const [ta, tb, tc, td, te, tf] = inner;
  return [
    ma * ta + mc * tb,
    mb * ta + md * tb,
    ma * tc + mc * td,
    mb * tc + md * td,
    ma * te + mc * tf + me,
    mb * te + md * tf + mf,
  ];
}

export function translation(dx: number, dy: number): Affine {
  return [1, 0, 0, 1, dx, dy];
}

/** Turning by `angle` radians and growing by `scale`, about a point that stays put. */
export function turnAndScaleAbout(cx: number, cy: number, angle: number, scale: number): Affine {
  const cos = Math.cos(angle) * scale;
  const sin = Math.sin(angle) * scale;
  return [cos, sin, -sin, cos, cx - cos * cx + sin * cy, cy - sin * cx - cos * cy];
}

/** Snaps an affine's numbers that are a hair from round, so a turn by a quarter stays exact. */
function tidy(affine: Affine): Affine {
  return affine.map((v) => (Math.abs(v - Math.round(v)) < 1e-9 ? Math.round(v) : v)) as unknown as Affine;
}

/**
 * Moves, turns or sizes an element by `m`, on the page. Ink, stickers,
 * pictures and kept elements take the change into their transform. A web
 * card's box grows and a table's columns widen, as Android's
 * `WebCards.resized` and `Tables.resized`. Shapes and boxes of words
 * are never enlarged by a transform, as Android keeps them: their box, their
 * points or their letters grow instead, so outlines keep their width and
 * words stay crisp, and only the move and the turn go into the transform.
 */
export function transformElement(element: PageElement, m: Affine): PageElement {
  const moved = compose(m, element.transform);
  if (element.type === "stroke" || element.type === "kept" || element.type === "sticker" || element.type === "image") {
    return { ...element, transform: tidy(moved) };
  }
  if (element.type === "web") return resizedWebCard(element, moved);
  if (element.type === "table") return resizedTable(element, moved);
  const grow = Math.sqrt(Math.abs(m[0] * m[3] - m[1] * m[2]));
  if (Math.abs(grow - 1) < 1e-9) return { ...element, transform: tidy(moved) };
  const rigid = tidy([moved[0] / grow, moved[1] / grow, moved[2] / grow, moved[3] / grow, moved[4], moved[5]]);
  if (element.type === "shape") {
    const { shape } = element;
    if (shape.kind === "line") {
      return { ...element, transform: rigid, shape: { ...shape, points: shape.points.map((v) => v * grow) } };
    }
    const side = (v: number) => Math.min(MAX_SIDE, Math.max(MIN_SIDE, v * grow));
    return { ...element, transform: rigid, shape: { ...shape, width: side(shape.width), height: side(shape.height) } };
  }
  const side = (v: number) => Math.min(TEXT_MAX_SIDE, Math.max(TEXT_MIN_SIDE, v * grow));
  return {
    ...element,
    transform: rigid,
    width: side(element.width),
    height: side(element.height),
    fontSize: Math.min(TEXT_MAX_FONT_SIZE, Math.max(TEXT_MIN_FONT_SIZE, element.fontSize * grow)),
  };
}

/** Whether an affine leaves everything where it was. */
export function isStill(m: Affine): boolean {
  return isIdentity(tidy(m));
}

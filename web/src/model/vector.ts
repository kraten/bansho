import type { Affine } from "./pageFile";

/**
 * Shapes and lines drawn with a style, as a whiteboard draws them: the web's
 * port of Android's `VectorElement.kt` (`docs/spec/shape-format.md`). The
 * names are the ones the linked-folder format writes
 * (`docs/spec/folder-format.md`, the `shape` element).
 */

/** What a drawn shape is. A `line` runs through its points, with or without heads: a line or an arrow. */
export type VectorKind = "rectangle" | "diamond" | "ellipse" | "triangle" | "line";

/** Every kind, in the order of the stored ids (1 to 5). */
export const VECTOR_KINDS: readonly VectorKind[] = ["rectangle", "diamond", "ellipse", "triangle", "line"];

/** How a line is drawn. */
export type StrokeStyle = "solid" | "dashed" | "dotted";

export const STROKE_STYLES: readonly StrokeStyle[] = ["solid", "dashed", "dotted"];

/**
 * How a shape's inside is filled, when it has a background colour: an even
 * colour, close parallel strokes as a pen would shade it, or hachure both ways.
 */
export type FillStyle = "solid" | "hachure" | "cross-hatch";

export const FILL_STYLES: readonly FillStyle[] = ["solid", "hachure", "cross-hatch"];

/**
 * How a line runs between its points: straight from point to point, in a
 * smooth curve through them, or in right angles, as a connector would.
 */
export type LineType = "straight" | "curved" | "elbow";

export const LINE_TYPES: readonly LineType[] = ["straight", "curved", "elbow"];

/**
 * What ends a line: nothing, two short strokes (an open arrowhead), a solid
 * triangle, a solid dot, or a short stroke across the line.
 */
export type LineHead = "none" | "arrow" | "triangle" | "dot" | "bar";

export const LINE_HEADS: readonly LineHead[] = ["none", "arrow", "triangle", "dot", "bar"];

/** True for the kinds drawn in a box, false for a line. */
export function isBox(kind: VectorKind): boolean {
  return kind !== "line";
}

/** How a shape or a line looks. */
export interface VectorStyle {
  /** ARGB of the outline, as an unsigned 32-bit number. */
  readonly strokeColor: number;
  /** ARGB of the inside, or fully transparent (alpha 0) for none. */
  readonly fillColor: number;
  readonly fillStyle: FillStyle;
  /** The outline's width, in page points. */
  readonly strokeWidth: number;
  readonly strokeStyle: StrokeStyle;
  /** How hand-drawn it looks: 0 drawn with a ruler, 1 by a steady hand, 2 by a quick one. */
  readonly roughness: number;
  /** Corners rounded, for shapes that have corners. */
  readonly roundEdges: boolean;
  /** 0 to 100, for the whole shape. */
  readonly opacity: number;
}

export const MIN_WIDTH = 0.3;
export const MAX_WIDTH = 40;
export const DEFAULT_WIDTH = 2;
export const MAX_ROUGHNESS = 2;

/** A style with Android's defaults for everything not given. */
export function vectorStyle(strokeColor: number, rest: Partial<Omit<VectorStyle, "strokeColor">> = {}): VectorStyle {
  return {
    strokeColor,
    fillColor: 0,
    fillStyle: "solid",
    strokeWidth: DEFAULT_WIDTH,
    strokeStyle: "solid",
    roughness: 1,
    roundEdges: false,
    opacity: 100,
    ...rest,
  };
}

/** True when the shape has a background colour. */
export function hasFill(style: VectorStyle): boolean {
  return style.fillColor >>> 24 !== 0;
}

/** The same style with every value kept within what can be stored and drawn. */
export function saneStyle(style: VectorStyle): VectorStyle {
  return {
    ...style,
    strokeWidth: Number.isFinite(style.strokeWidth) ? clamp(style.strokeWidth, MIN_WIDTH, MAX_WIDTH) : DEFAULT_WIDTH,
    roughness: clamp(Math.trunc(style.roughness) || 0, 0, MAX_ROUGHNESS),
    opacity: clamp(Math.trunc(style.opacity) || 0, 0, 100),
  };
}

/**
 * A shape or a line drawn with a style. Its own space has the box from (0, 0)
 * to (`width`, `height`), or the line's `points`; the element's transform
 * places it on the page, turned perhaps, but never enlarged: an enlargement is
 * made by changing the box or the points, so the outline keeps its width. The
 * page model keeps the id, the stacking order and the transform beside it.
 */
export interface VectorShape {
  readonly kind: VectorKind;
  readonly style: VectorStyle;
  /** Picks the wobble of a hand-drawn outline, so it is drawn the same every time and on every device. A 32-bit integer. */
  readonly seed: number;
  /** The box, for a shape; 0 for a line. */
  readonly width: number;
  readonly height: number;
  /** The line's points, x and y in turn, for a `line`; empty for a box. */
  readonly points: readonly number[];
  readonly lineType: LineType;
  readonly startHead: LineHead;
  readonly endHead: LineHead;
}

export const MIN_SIDE = 1;
export const MAX_SIDE = 14_400;
export const MAX_POINTS = 512;

/** How long an arrowhead is for an outline `strokeWidth` wide, in page points. It does not grow with the line. */
export function headLength(strokeWidth: number): number {
  return Math.fround(9 + Math.fround(3 * Math.fround(strokeWidth)));
}

/** An axis-aligned rectangle. Empty (encloses nothing) when left > right or top > bottom. */
export interface VectorBounds {
  readonly left: number;
  readonly top: number;
  readonly right: number;
  readonly bottom: number;
}

/** Encloses nothing: what a line with no points covers. */
export const EMPTY_BOUNDS: VectorBounds = { left: Infinity, top: Infinity, right: -Infinity, bottom: -Infinity };

/** The box or the line's extent in its own space, without the outline's width. */
export function localBounds(shape: VectorShape): VectorBounds {
  if (isBox(shape.kind)) return { left: 0, top: 0, right: shape.width, bottom: shape.height };
  const p = shape.points;
  const count = p.length >> 1;
  if (count === 0) return EMPTY_BOUNDS;
  let left = p[0]!;
  let right = left;
  let top = p[1]!;
  let bottom = top;
  for (let i = 1; i < count; i++) {
    const x = p[2 * i]!;
    const y = p[2 * i + 1]!;
    left = Math.min(left, x);
    right = Math.max(right, x);
    top = Math.min(top, y);
    bottom = Math.max(bottom, y);
  }
  return { left, top, right, bottom };
}

/**
 * The extent in its own space with room for the outline's width, its wobble
 * and an arrowhead past the last point: what it covers before its transform.
 */
export function paddedLocalBounds(shape: VectorShape): VectorBounds {
  const { style } = shape;
  const heads = shape.kind === "line" && (shape.startHead !== "none" || shape.endHead !== "none");
  const pad = style.strokeWidth / 2 + style.roughness * 3 + (heads ? headLength(style.strokeWidth) : 0);
  return inflate(localBounds(shape), pad);
}

/** What the shape covers on the page, once `transform` places it. */
export function pageBounds(shape: VectorShape, transform: Affine): VectorBounds {
  const box = paddedLocalBounds(shape);
  if (box.left > box.right || box.top > box.bottom) return box;
  const [a, b, c, d, e, f] = transform;
  const xs = [box.left, box.right, box.right, box.left];
  const ys = [box.top, box.top, box.bottom, box.bottom];
  let left = Infinity;
  let top = Infinity;
  let right = -Infinity;
  let bottom = -Infinity;
  for (let i = 0; i < 4; i++) {
    const x = a * xs[i]! + c * ys[i]! + e;
    const y = b * xs[i]! + d * ys[i]! + f;
    left = Math.min(left, x);
    right = Math.max(right, x);
    top = Math.min(top, y);
    bottom = Math.max(bottom, y);
  }
  return { left, top, right, bottom };
}

/** Grows every edge outward by `amount`; an empty box stays empty. */
export function inflate(box: VectorBounds, amount: number): VectorBounds {
  if (box.left > box.right || box.top > box.bottom) return box;
  return { left: box.left - amount, top: box.top - amount, right: box.right + amount, bottom: box.bottom + amount };
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max);
}

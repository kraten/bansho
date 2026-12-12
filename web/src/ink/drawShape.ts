import { isIdentity, type Affine } from "../model/pageFile";
import { sketch, type Sketch, type SketchPath } from "../model/sketcher";
import { headLength, inflate, localBounds, type StrokeStyle, type VectorShape, type VectorStyle } from "../model/vector";

type Context2D = CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D;

const sketches = new WeakMap<VectorShape, Sketch>();

/** The shape's hand-drawn sketch, worked out once per shape object: shapes are never changed in place. */
export function shapeSketch(shape: VectorShape): Sketch {
  let drawn = sketches.get(shape);
  if (!drawn) {
    drawn = sketch(shape);
    sketches.set(shape, drawn);
  }
  return drawn;
}

/**
 * Draws a shape or a line as Android's `VectorPainter` does, in page points:
 * the caller sets the page-to-screen transform, and `transform` places the
 * shape on the page. Its background first (a solid fill, or hachure strokes
 * in the fill colour), then the outline (dashed or dotted half a point
 * wider), then the heads, never dashed. The opacity applies to the shape as
 * a whole, so where its strokes cross it does not darken.
 */
export function drawShape(ctx: CanvasRenderingContext2D, shape: VectorShape, transform: Affine): void {
  const { style } = shape;
  if (!(style.opacity > 0)) return;
  const drawn = shapeSketch(shape);
  ctx.save();
  if (!isIdentity(transform)) ctx.transform(...transform);
  if (style.opacity >= 100) {
    paint(ctx, drawn, style);
  } else if (!paintFaded(ctx, shape, drawn)) {
    // No room to draw it aside: fade each part instead.
    ctx.globalAlpha *= style.opacity / 100;
    paint(ctx, drawn, style);
  }
  ctx.restore();
}

/** The paths, with the shape's own space already set on `ctx`. */
function paint(ctx: Context2D, drawn: Sketch, style: VectorStyle): void {
  ctx.lineCap = "round";
  ctx.lineJoin = "round";
  ctx.setLineDash([]);
  if (drawn.fill) {
    ctx.fillStyle = argbColor(style.fillColor);
    trace(ctx, drawn.fill);
    ctx.fill();
  }
  if (drawn.hatches) {
    ctx.strokeStyle = argbColor(style.fillColor);
    ctx.lineWidth = drawn.hatchWidth;
    trace(ctx, drawn.hatches);
    ctx.stroke();
  }
  const ink = argbColor(style.strokeColor);
  const width = style.strokeStyle === "solid" ? style.strokeWidth : style.strokeWidth + 0.5;
  ctx.strokeStyle = ink;
  ctx.lineWidth = width;
  ctx.setLineDash(dashes(style.strokeStyle, width));
  ctx.lineDashOffset = 0;
  trace(ctx, drawn.outline);
  ctx.stroke();
  ctx.setLineDash([]);
  if (drawn.solidHeads) {
    ctx.fillStyle = ink;
    trace(ctx, drawn.solidHeads);
    ctx.fill();
  }
  if (drawn.heads) {
    ctx.lineWidth = style.strokeWidth;
    trace(ctx, drawn.heads);
    ctx.stroke();
  }
}

/** Android's dash pattern for an outline `width` wide: a dotted one is near-empty dashes with round caps. */
function dashes(style: StrokeStyle, width: number): number[] {
  if (style === "dashed") return [8, 8 + width];
  if (style === "dotted") return [0.01, 5 + width * 1.5];
  return [];
}

function trace(ctx: Context2D, path: SketchPath): void {
  ctx.beginPath();
  path.forEach(
    (x, y) => ctx.moveTo(x, y),
    (x, y) => ctx.lineTo(x, y),
    (x1, y1, x2, y2, x, y) => ctx.bezierCurveTo(x1, y1, x2, y2, x, y),
    () => ctx.closePath(),
  );
}

/** `0xAARRGGBB` as CSS, its alpha kept: a shape's colours may be see-through. */
function argbColor(argb: number): string {
  const a = (argb >>> 24) / 255;
  return `rgb(${(argb >>> 16) & 0xff} ${(argb >>> 8) & 0xff} ${argb & 0xff} / ${a})`;
}

let layer: Context2D | null = null;

/** A scratch canvas at least `width` by `height` pixels, kept between shapes; null where none can be made. */
function layerContext(width: number, height: number): Context2D | null {
  if (layer && layer.canvas.width >= width && layer.canvas.height >= height) return layer;
  const w = Math.max(width, layer?.canvas.width ?? 0);
  const h = Math.max(height, layer?.canvas.height ?? 0);
  if (typeof OffscreenCanvas !== "undefined") {
    layer = new OffscreenCanvas(w, h).getContext("2d");
  } else if (typeof document !== "undefined") {
    const canvas = document.createElement("canvas");
    canvas.width = w;
    canvas.height = h;
    layer = canvas.getContext("2d");
  } else {
    layer = null;
  }
  return layer;
}

/**
 * Android's `saveLayerAlpha`: the shape is drawn whole on a scratch canvas,
 * in screen pixels, and laid on the page at its opacity. False when there is
 * no scratch canvas to draw on.
 */
function paintFaded(ctx: CanvasRenderingContext2D, shape: VectorShape, drawn: Sketch): boolean {
  if (typeof ctx.getTransform !== "function") return false;
  const { style } = shape;
  const box = inflate(localBounds(shape), style.strokeWidth + headLength(style.strokeWidth) + 8);
  if (box.left > box.right || box.top > box.bottom) return true;
  const m = ctx.getTransform();
  let minX = Infinity;
  let minY = Infinity;
  let maxX = -Infinity;
  let maxY = -Infinity;
  for (const [x, y] of [
    [box.left, box.top],
    [box.right, box.top],
    [box.right, box.bottom],
    [box.left, box.bottom],
  ] as const) {
    const sx = m.a * x + m.c * y + m.e;
    const sy = m.b * x + m.d * y + m.f;
    minX = Math.min(minX, sx);
    maxX = Math.max(maxX, sx);
    minY = Math.min(minY, sy);
    maxY = Math.max(maxY, sy);
  }
  // Only the part on the canvas is drawn.
  const left = Math.max(0, Math.floor(minX));
  const top = Math.max(0, Math.floor(minY));
  const right = Math.min(ctx.canvas.width, Math.ceil(maxX));
  const bottom = Math.min(ctx.canvas.height, Math.ceil(maxY));
  if (!(right > left && bottom > top)) return true;
  const width = right - left;
  const height = bottom - top;
  const aside = layerContext(width, height);
  if (!aside) return false;
  aside.setTransform(1, 0, 0, 1, 0, 0);
  aside.clearRect(0, 0, width, height);
  aside.setTransform(m.a, m.b, m.c, m.d, m.e - left, m.f - top);
  paint(aside, drawn, style);
  ctx.save();
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.globalAlpha *= style.opacity / 100;
  ctx.drawImage(aside.canvas, 0, 0, width, height, left, top, width, height);
  ctx.restore();
  return true;
}

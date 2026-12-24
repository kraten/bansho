/* Canvases on the homepage, kept sharp in their boxes, and when to draw on them. */

/** Device pixels per CSS pixel. Past two the eye gains nothing and the page only grows heavier. */
export function density(): number {
  return Math.min(window.devicePixelRatio || 1, 2);
}

/**
 * A canvas made as large as its box on the screen, cleared, with its context
 * set so that one unit is one CSS pixel. Null when there is nothing to draw on.
 */
export function fitCanvas(canvas: HTMLCanvasElement, cssWidth: number, cssHeight: number): CanvasRenderingContext2D | null {
  const ratio = density();
  const width = Math.max(1, Math.round(cssWidth * ratio));
  const height = Math.max(1, Math.round(cssHeight * ratio));
  if (canvas.width !== width || canvas.height !== height) {
    canvas.width = width;
    canvas.height = height;
  }
  const ctx = canvas.getContext("2d");
  if (!ctx) return null;
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.clearRect(0, 0, width, height);
  ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
  return ctx;
}

export const reducedMotion = (): boolean => window.matchMedia("(prefers-reduced-motion: reduce)").matches;

/** `0xAARRGGBB` as a CSS hex colour, its alpha dropped. */
export const css = (argb: number): string => `#${(argb & 0xffffff).toString(16).padStart(6, "0")}`;

/*
 * The head of the library, washed in the colours of what is on the shelf
 * (Android's `HeadArt.kt`): a soft field of each, hung from above the top
 * edge, laid round the colour wheel so neighbours blend cleanly, with a fine
 * grain so the falloff never bands. It changes as the shelf does. It belongs
 * to the page, so it slides away with the shelf at half the shelf's pace and
 * is gone well before the second row. The fields drift, slowly enough to be
 * felt more than watched, unless the person has asked for less motion.
 */

import { reducedMotion } from "./motion";
import { rgbOf } from "./state";

/** How far down the screen the colour reaches, from the very top. */
export const HEAD_WASH_HEIGHT = 300;
/** One full drift of the wash: long, so it is felt more than watched. */
const DRIFT_MILLIS = 32_000;

/** Where the fields hang across the width, for one to four colours. */
const SPREADS = [[0.64], [0.46, 0.82], [0.34, 0.62, 0.88], [0.2, 0.44, 0.68, 0.9]];

/** The fade to nothing at the foot of the wash, as stops of opacity. */
const FADE: readonly (readonly [number, number])[] = [
  [0, 1],
  [0.3, 1],
  [0.45, 0.86],
  [0.57, 0.64],
  [0.68, 0.4],
  [0.78, 0.2],
  [0.87, 0.07],
  [0.94, 0.015],
  [1, 0],
];

/** How a field fades from its middle out, as stops of its strength. */
const FALLOFF: readonly (readonly [number, number])[] = [
  [0, 1],
  [0.25, 0.86],
  [0.45, 0.6],
  [0.62, 0.34],
  [0.78, 0.13],
  [0.9, 0.035],
  [1, 0],
];

export class HeadArt {
  readonly element: HTMLCanvasElement;
  private colours: readonly string[] = [];
  private night = false;
  private gone = 0;
  private frame = 0;
  private grain: CanvasPattern | null = null;
  private width = 0;
  /** Where in its drift the wash is held, 0 to 1, for a picture of the screen; null lets it drift. */
  held: number | null = null;

  constructor() {
    this.element = document.createElement("canvas");
    this.element.className = "lib-head-art";
    this.element.setAttribute("aria-hidden", "true");
  }

  setColours(colours: readonly string[], night: boolean): void {
    if (night === this.night && colours.length === this.colours.length && colours.every((c, i) => c === this.colours[i])) return;
    this.colours = colours;
    this.night = night;
    this.draw();
  }

  /** How far the shelf has scrolled, in pixels; Infinity once its head is out of sight. */
  setScrolled(by: number): void {
    const gone = Math.min(1, Math.max(0, by / HEAD_WASH_HEIGHT));
    if (gone === this.gone) return;
    const wasGone = this.gone >= 1;
    this.gone = gone;
    this.element.style.transform = gone === 0 ? "" : `translateY(${-gone * HEAD_WASH_HEIGHT * 0.5}px)`;
    this.element.style.opacity = String(1 - gone);
    if (wasGone && gone < 1) this.draw();
  }

  /** Starts the drift; the wash is drawn whether or not it ever moves. */
  start(): void {
    this.draw();
    const loop = (): void => {
      this.frame = requestAnimationFrame(loop);
      if (this.gone < 1 && document.visibilityState === "visible") this.draw();
    };
    if (!reducedMotion()) this.frame = requestAnimationFrame(loop);
  }

  destroy(): void {
    cancelAnimationFrame(this.frame);
    this.frame = 0;
  }

  /** Draws the wash where the drift has carried it now. */
  draw(): void {
    const canvas = this.element;
    const width = canvas.clientWidth;
    const height = HEAD_WASH_HEIGHT;
    if (width <= 0) return;
    const scale = window.devicePixelRatio || 1;
    const pixelsWide = Math.round(width * scale);
    const pixelsHigh = Math.round(height * scale);
    if (canvas.width !== pixelsWide || canvas.height !== pixelsHigh) {
      canvas.width = pixelsWide;
      canvas.height = pixelsHigh;
    }
    this.width = width;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.globalCompositeOperation = "source-over";
    ctx.globalAlpha = 1;
    ctx.clearRect(0, 0, pixelsWide, pixelsHigh);
    ctx.setTransform(scale, 0, 0, scale, 0, 0);

    const drift = this.held ?? (reducedMotion() ? 0 : (performance.now() % DRIFT_MILLIS) / DRIFT_MILLIS);
    const turn = drift * 2 * Math.PI;
    const shown = this.colours.slice(0, SPREADS.length);
    const spread = SPREADS[shown.length - 1] ?? [];
    const strength = this.night ? 0.3 : 0.42;
    shown.forEach((colour, index) => {
      const centreX = width * spread[index]!;
      const centreY = -36;
      // Narrower when there are more, so each meets only its neighbours.
      const radiusX = width * (shown.length > 2 ? 0.28 : 0.34);
      const radiusY = 236;
      // Each field sways across and bobs on a beat of its own, and breathes a little.
      const step = index * 1.9;
      const across = Math.sin(turn + step) * width * 0.035;
      const down = Math.cos(turn * 2 + step) * 10;
      const breath = 0.9 + 0.1 * Math.sin(turn + step + 1.2);
      const [r, g, b] = this.night ? lifted(colour) : rgbOf(colour);
      ctx.save();
      ctx.translate(across, down);
      ctx.translate(centreX, centreY);
      ctx.scale(1, radiusY / radiusX);
      const gradient = ctx.createRadialGradient(0, 0, 0, 0, 0, radiusX);
      for (const [at, part] of FALLOFF) {
        gradient.addColorStop(at, `rgb(${Math.round(r * 255)} ${Math.round(g * 255)} ${Math.round(b * 255)} / ${strength * part})`);
      }
      ctx.globalAlpha = breath;
      ctx.fillStyle = gradient;
      ctx.beginPath();
      ctx.arc(0, 0, radiusX, 0, Math.PI * 2);
      ctx.fill();
      ctx.restore();
    });

    // A fine grain over the colour, in screen pixels, so its falloff never bands.
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.globalAlpha = this.night ? 0.035 : 0.045;
    ctx.fillStyle = this.grainPattern(ctx) ?? "transparent";
    ctx.fillRect(0, 0, pixelsWide, pixelsHigh);

    // The whole of it fades away toward the foot.
    ctx.globalAlpha = 1;
    ctx.globalCompositeOperation = "destination-in";
    const fade = ctx.createLinearGradient(0, 0, 0, pixelsHigh);
    for (const [at, alpha] of FADE) fade.addColorStop(at, `rgb(0 0 0 / ${alpha})`);
    ctx.fillStyle = fade;
    ctx.fillRect(0, 0, pixelsWide, pixelsHigh);
    ctx.globalCompositeOperation = "source-over";
  }

  /** How wide the wash was last drawn, in CSS pixels. */
  get drawnWidth(): number {
    return this.width;
  }

  /** A tile of fine grain, light and dark specks, repeated over the colour. */
  private grainPattern(ctx: CanvasRenderingContext2D): CanvasPattern | null {
    if (this.grain) return this.grain;
    const side = 128;
    const tile = document.createElement("canvas");
    tile.width = side;
    tile.height = side;
    const tileCtx = tile.getContext("2d");
    if (!tileCtx) return null;
    const pixels = tileCtx.createImageData(side, side);
    let seed = 7;
    const random = (): number => {
      // A small fixed-seed generator (mulberry32), so the grain is the same every time.
      seed = (seed + 0x6d2b79f5) | 0;
      let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
    for (let i = 0; i < side * side; i++) {
      const speck = random() < 0.5 ? 255 : 0;
      pixels.data[i * 4] = speck;
      pixels.data[i * 4 + 1] = speck;
      pixels.data[i * 4 + 2] = speck;
      pixels.data[i * 4 + 3] = Math.floor(random() * 256);
    }
    tileCtx.putImageData(pixels, 0, 0);
    this.grain = ctx.createPattern(tile, "repeat");
    return this.grain;
  }
}

/** By night a colour is lifted toward the ink, so it glows rather than muddies the dark. */
function lifted(colour: string): [number, number, number] {
  const [r, g, b] = rgbOf(colour);
  return [r + (1 - r) * 0.35, g + (1 - g) * 0.35, b + (1 - b) * 0.35];
}

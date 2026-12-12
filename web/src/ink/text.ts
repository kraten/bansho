import { cssColor } from "../model/brush";
import { isIdentity, type TextElement } from "../model/pageFile";

export type FontGroup = "sans" | "serif" | "mono" | "handwriting" | "display";

export interface TextFont {
  readonly id: string;
  readonly name: string;
  readonly group: FontGroup;
}

/**
 * The fonts typed words can be set in, as Android carries them
 * (`TextFonts.kt`), every one under the SIL Open Font License. The empty id
 * is the platform's own plain sans. The web serves the Android app's own
 * files, and loads one only when words on the page use it.
 */
export const TEXT_FONTS: readonly TextFont[] = [
  { id: "", name: "System sans", group: "sans" },
  { id: "open-sans", name: "Open Sans", group: "sans" },
  { id: "lato", name: "Lato", group: "sans" },
  { id: "montserrat", name: "Montserrat", group: "sans" },
  { id: "nunito", name: "Nunito", group: "sans" },
  { id: "poppins", name: "Poppins", group: "sans" },
  { id: "work-sans", name: "Work Sans", group: "sans" },
  { id: "source-sans-3", name: "Source Sans 3", group: "sans" },
  { id: "merriweather", name: "Merriweather", group: "serif" },
  { id: "lora", name: "Lora", group: "serif" },
  { id: "playfair-display", name: "Playfair Display", group: "serif" },
  { id: "eb-garamond", name: "EB Garamond", group: "serif" },
  { id: "libre-baskerville", name: "Libre Baskerville", group: "serif" },
  { id: "crimson-pro", name: "Crimson Pro", group: "serif" },
  { id: "roboto-mono", name: "Roboto Mono", group: "mono" },
  { id: "source-code-pro", name: "Source Code Pro", group: "mono" },
  { id: "ibm-plex-mono", name: "IBM Plex Mono", group: "mono" },
  { id: "courier-prime", name: "Courier Prime", group: "mono" },
  { id: "space-mono", name: "Space Mono", group: "mono" },
  { id: "caveat", name: "Caveat", group: "handwriting" },
  { id: "patrick-hand", name: "Patrick Hand", group: "handwriting" },
  { id: "indie-flower", name: "Indie Flower", group: "handwriting" },
  { id: "shadows-into-light", name: "Shadows Into Light", group: "handwriting" },
  { id: "kalam", name: "Kalam", group: "handwriting" },
  { id: "dancing-script", name: "Dancing Script", group: "handwriting" },
  { id: "gloria-hallelujah", name: "Gloria Hallelujah", group: "handwriting" },
  { id: "architects-daughter", name: "Architects Daughter", group: "handwriting" },
  { id: "lobster", name: "Lobster", group: "display" },
  { id: "bebas-neue", name: "Bebas Neue", group: "display" },
  { id: "pacifico", name: "Pacifico", group: "display" },
  { id: "abril-fatface", name: "Abril Fatface", group: "display" },
  { id: "righteous", name: "Righteous", group: "display" },
  { id: "fredoka", name: "Fredoka", group: "display" },
];

const FONTS_BY_ID = new Map(TEXT_FONTS.map((font) => [font.id, font] as const));

const PLAIN_SANS = `system-ui, -apple-system, "Segoe UI", Roboto, sans-serif`;
const FALLBACK: Record<FontGroup, string> = {
  sans: PLAIN_SANS,
  serif: "Georgia, serif",
  mono: "ui-monospace, Menlo, Consolas, monospace",
  handwriting: PLAIN_SANS,
  display: PLAIN_SANS,
};

/** Lines stand this many letter sizes apart. */
export const LINE_SPACING = 1.25;

/** How far from the page's right edge a box whose width follows its words stops and wraps. */
export const PAGE_MARGIN = 24;

/** The CSS family for a font id: the font itself, then its kind. An id this app does not carry is the plain sans. */
export function fontFamily(id: string): string {
  const font = FONTS_BY_ID.get(id);
  if (!font || font.id === "") return PLAIN_SANS;
  return `"Bansho ${font.name}", ${FALLBACK[font.group]}`;
}

/** A CSS font shorthand for words at `size` CSS pixels. */
export function fontShorthand(element: Pick<TextElement, "font" | "bold" | "italic">, size: number): string {
  return `${element.italic ? "italic " : ""}${element.bold ? "700 " : "400 "}${size}px ${fontFamily(element.font)}`;
}

const loading = new Map<string, Promise<void>>();
const fontListeners = new Set<() => void>();

/** Called whenever a font finishes loading, so the page can be drawn again in it. */
export function onFontLoaded(listener: () => void): () => void {
  fontListeners.add(listener);
  return () => fontListeners.delete(listener);
}

/**
 * Starts loading the file for a font, once, if the page carries it. Words
 * are drawn in the fallback until it arrives, then again in the font.
 */
export function ensureFont(id: string): void {
  const font = FONTS_BY_ID.get(id);
  if (!font || font.id === "" || loading.has(id) || typeof FontFace === "undefined") return;
  const url = `${import.meta.env.BASE_URL}fonts/${id}.ttf`;
  const face = new FontFace(`Bansho ${font.name}`, `url("${url}")`);
  const done = face
    .load()
    .then((loaded) => {
      document.fonts.add(loaded);
      for (const listener of fontListeners) listener();
    })
    .catch(() => {
      // Missing or blocked: the words stay in the fallback, which is still readable.
    });
  loading.set(id, done);
}

export interface TextLine {
  readonly text: string;
  readonly width: number;
}

export interface TextLayout {
  readonly lines: readonly TextLine[];
  /** The box the words take: as wide as the longest line for a box that follows its words. */
  readonly width: number;
  readonly height: number;
  readonly ascent: number;
  readonly descent: number;
}

/** Measures text, so layout can run without a canvas on screen. */
let measurer: CanvasRenderingContext2D | null = null;
function measureContext(): CanvasRenderingContext2D | null {
  if (measurer) return measurer;
  if (typeof document === "undefined") return null;
  measurer = document.createElement("canvas").getContext("2d");
  return measurer;
}

type Measure = (text: string) => number;

/**
 * Lays words out as every platform does: wrapped at word breaks within the
 * width (a word longer than a line is broken where it must be), lines
 * `LINE_SPACING` letter sizes apart, with no extra room above the first line
 * or below the last. `limit` is how wide a box that follows its words may grow.
 */
export function layoutWords(text: string, wrapWidth: number, measure: Measure, fontSize: number, ascent: number, descent: number): TextLayout {
  const lines: TextLine[] = [];
  for (const paragraph of text.split("\n")) {
    if (paragraph === "") {
      lines.push({ text: "", width: 0 });
      continue;
    }
    const words = paragraph.split(/(?<=\s)/);
    let line = "";
    for (const word of words) {
      const trial = line + word;
      if (line === "" || measure(trial.trimEnd()) <= wrapWidth) {
        line = trial;
        if (measure(line.trimEnd()) > wrapWidth) {
          // A single word wider than the box: break it between letters.
          let piece = "";
          for (const ch of Array.from(line)) {
            if (piece !== "" && measure(piece + ch) > wrapWidth) {
              lines.push({ text: piece, width: measure(piece) });
              piece = "";
            }
            piece += ch;
          }
          line = piece;
        }
        continue;
      }
      const done = line.trimEnd();
      lines.push({ text: done, width: measure(done) });
      line = word;
      if (measure(line.trimEnd()) > wrapWidth) {
        let piece = "";
        for (const ch of Array.from(line)) {
          if (piece !== "" && measure(piece + ch) > wrapWidth) {
            lines.push({ text: piece, width: measure(piece) });
            piece = "";
          }
          piece += ch;
        }
        line = piece;
      }
    }
    const last = line.trimEnd();
    lines.push({ text: last, width: measure(last) });
  }
  const step = fontSize * LINE_SPACING;
  const height = lines.length === 0 ? ascent + descent : (lines.length - 1) * step + ascent + descent;
  const width = lines.reduce((widest, l) => Math.max(widest, l.width), 0);
  return { lines, width, height, ascent, descent };
}

const layoutCache = new WeakMap<TextElement, { key: string; layout: TextLayout }>();

/**
 * The layout of a box of words, in its own space. A box whose width follows
 * its words wraps only at `growLimit`, the room left before the page's margin.
 */
export function textLayout(element: TextElement, growLimit?: number): TextLayout {
  const ctx = measureContext();
  const limit = element.autoWidth ? Math.max(element.width, growLimit ?? element.width) : element.width;
  const font = fontShorthand(element, element.fontSize);
  const key = `${font}|${limit}|${document.fonts?.status ?? ""}|${fontStamp}`;
  const cached = layoutCache.get(element);
  if (cached && cached.key === key) return cached.layout;
  let measure: Measure = (s) => s.length * element.fontSize * 0.5;
  let ascent = element.fontSize * 0.92;
  let descent = element.fontSize * 0.24;
  if (ctx) {
    ctx.font = font;
    measure = (s) => ctx.measureText(s).width;
    const metrics = ctx.measureText("Hg");
    if (metrics.fontBoundingBoxAscent > 0) {
      ascent = metrics.fontBoundingBoxAscent;
      descent = metrics.fontBoundingBoxDescent;
    }
  }
  const layout = layoutWords(element.text, limit, measure, element.fontSize, ascent, descent);
  layoutCache.set(element, { key, layout });
  return layout;
}

let fontStamp = 0;
onFontLoaded(() => {
  fontStamp++;
});

/** The box a box of words takes in its own space: its width, or its words' for one that follows them. */
export function textBox(element: TextElement, growLimit?: number): { width: number; height: number } {
  const layout = textLayout(element, growLimit);
  return { width: element.autoWidth ? Math.max(layout.width, 1) : element.width, height: Math.max(layout.height, 1) };
}

/** Draws a box of words in page points: the caller sets the page-to-screen transform. */
export function drawText(ctx: CanvasRenderingContext2D, element: TextElement, growLimit?: number): void {
  ensureFont(element.font);
  const layout = textLayout(element, growLimit);
  const box = textBox(element, growLimit);
  ctx.save();
  if (!isIdentity(element.transform)) ctx.transform(...element.transform);
  ctx.font = fontShorthand(element, element.fontSize);
  ctx.fillStyle = cssColor(element.color);
  ctx.strokeStyle = ctx.fillStyle;
  ctx.textBaseline = "alphabetic";
  const step = element.fontSize * LINE_SPACING;
  const thickness = Math.max(element.fontSize / 16, 0.5);
  ctx.lineWidth = thickness;
  ctx.lineCap = "round";
  // The middle of a lower case letter, for a strike that runs through the words, not above or below them.
  const middle = element.strike ? ctx.measureText("x").actualBoundingBoxAscent / 2 : 0;
  layout.lines.forEach((line, i) => {
    const x = element.align === "center" ? (box.width - line.width) / 2 : element.align === "end" ? box.width - line.width : 0;
    const baseline = i * step + layout.ascent;
    ctx.fillText(line.text, x, baseline);
    if (line.width > 0 && (element.underline || element.strike)) {
      ctx.beginPath();
      if (element.underline) {
        const y = baseline + Math.max(element.fontSize * 0.1, thickness * 1.5);
        ctx.moveTo(x, y);
        ctx.lineTo(x + line.width, y);
      }
      if (element.strike) {
        const y = baseline - (middle || element.fontSize * 0.26);
        ctx.moveTo(x, y);
        ctx.lineTo(x + line.width, y);
      }
      ctx.stroke();
    }
  });
  ctx.restore();
}

/*
 * The sheet under a page: its tone and the lines and dots of its template,
 * ported from Android's `Paper.kt` (`PaperTone`, `Ruling`) and painted as
 * Android's `PagePainter.drawBackground` paints it, so a page looks the same
 * on every platform.
 */

import type { PaperTemplate, PaperTone } from "../store/types";

/** What a tone looks like: the sheet, its ruling, its stronger structural lines, and whether it is dark. */
interface ToneColors {
  readonly sheet: number;
  readonly ruling: number;
  readonly accent: number;
  readonly dark: boolean;
}

/** `PaperTone`'s `argb`, `rulingArgb`, `accentRulingArgb` and `dark`, as on Android. */
const TONES: Record<PaperTone, ToneColors> = {
  white: { sheet: 0xffffffff, ruling: 0xffcbd3ce, accent: 0xff8fa39a, dark: false },
  ivory: { sheet: 0xfffbf5e4, ruling: 0xffd9cfb4, accent: 0xffb09f78, dark: false },
  mist: { sheet: 0xffe9efea, ruling: 0xffbcc8c0, accent: 0xff86988e, dark: false },
  night: { sheet: 0xff1b2421, ruling: 0xff3a4843, accent: 0xff5e736b, dark: true },
};

/** Distance between ruled lines: comfortable for tablet handwriting. */
export const RULE_SPACING = 24;
/** 5 mm, the standard square and dot pitch. */
export const GRID_SPACING = 14.173;
export const RULED_TOP_MARGIN = 72;
export const RULED_BOTTOM_MARGIN = 36;
/** Cornell notes: the cue column takes this share of the width. */
export const CORNELL_CUE_FRACTION = 0.3;
/** Cornell notes: the band across the top for the title and date, one inch. */
export const CORNELL_HEAD_HEIGHT = 72;
/** Cornell notes: the summary across the foot, two inches. */
export const CORNELL_SUMMARY_HEIGHT = 144;

/** Ruled line width on paper, in points, when not limited by the screen (`PagePainter.RULE_WIDTH`). */
export const RULE_WIDTH = 0.6;
const ACCENT_RULE_FACTOR = 1.6;
const DOT_RADIUS_FACTOR = 1.25;

/**
 * The lines and dots of a paper template for one page size, as plain
 * geometry (Android's `Ruling`).
 * `lines` and `accentLines` are packed as x0, y0, x1, y1 per line.
 */
export interface Ruling {
  readonly lines: Float32Array;
  readonly accentLines: Float32Array;
  /** Distance between dots, or 0 when the template has none. */
  readonly dotSpacing: number;
  readonly dotOriginX: number;
  readonly dotOriginY: number;
}

const NONE = new Float32Array(0);

/** The sheet's colour as CSS. */
export function toneColor(tone: PaperTone): string {
  return argbCss((TONES[tone] ?? TONES.white).sheet);
}

/** The colour of ordinary rules, grid lines on this tone. */
export function rulingColor(tone: PaperTone): string {
  return argbCss((TONES[tone] ?? TONES.white).ruling);
}

/** The colour of the stronger lines and of dots on this tone. */
export function accentRulingColor(tone: PaperTone): string {
  return argbCss((TONES[tone] ?? TONES.white).accent);
}

/** Whether ink on this tone is drawn for dark paper. */
export function isDarkTone(tone: PaperTone): boolean {
  return (TONES[tone] ?? TONES.white).dark;
}

/** Android's `Ruling.of(template, size)`, in 32-bit floats as there. */
export function ruling(template: PaperTemplate, pageWidth: number, pageHeight: number): Ruling {
  const width = f(pageWidth);
  const height = f(pageHeight);
  switch (template) {
    case "ruled":
      return plain(horizontalRules(0, width, RULED_TOP_MARGIN, f(height - RULED_BOTTOM_MARGIN)), NONE);
    case "grid":
      return grid(width, height);
    case "dots":
      return {
        lines: NONE,
        accentLines: NONE,
        dotSpacing: f(GRID_SPACING),
        dotOriginX: centredOrigin(width),
        dotOriginY: centredOrigin(height),
      };
    case "cornell":
      return cornell(width, height);
    case "blank":
    default:
      return plain(NONE, NONE);
  }
}

export function isBlank(rule: Ruling): boolean {
  return rule.lines.length === 0 && rule.accentLines.length === 0 && rule.dotSpacing === 0;
}

/**
 * Fills the sheet in its tone and draws its ruling, in page points: the
 * caller sets the page-to-screen transform. Lines are `RULE_WIDTH` points wide,
 * or one device pixel when that is wider, as on Android's screen.
 */
export function drawPaper(
  ctx: CanvasRenderingContext2D,
  page: { width: number; height: number; paper: PaperTemplate; tone: PaperTone },
): void {
  const { width, height } = page;
  const tone = TONES[page.tone] ?? TONES.white;
  ctx.save();
  ctx.fillStyle = argbCss(tone.sheet);
  ctx.fillRect(0, 0, width, height);

  const rule = ruling(page.paper, width, height);
  if (isBlank(rule)) {
    ctx.restore();
    return;
  }
  const screen = ctx.getTransform();
  const scale = Math.hypot(screen.a, screen.b) || 1;
  const ruleWidth = Math.max(RULE_WIDTH, 1 / scale);
  // Android's Paint draws lines with butt caps.
  ctx.lineCap = "butt";
  ctx.setLineDash([]);
  if (rule.lines.length > 0) {
    ctx.strokeStyle = argbCss(tone.ruling);
    ctx.lineWidth = ruleWidth;
    strokeLines(ctx, rule.lines);
  }
  if (rule.accentLines.length > 0) {
    ctx.strokeStyle = argbCss(tone.accent);
    ctx.lineWidth = ruleWidth * ACCENT_RULE_FACTOR;
    strokeLines(ctx, rule.accentLines);
  }
  if (rule.dotSpacing > 0) {
    ctx.fillStyle = argbCss(tone.accent);
    const radius = ruleWidth * DOT_RADIUS_FACTOR;
    ctx.beginPath();
    for (let y = rule.dotOriginY; y <= height; y = f(y + rule.dotSpacing)) {
      for (let x = rule.dotOriginX; x <= width; x = f(x + rule.dotSpacing)) {
        ctx.moveTo(x + radius, y);
        ctx.arc(x, y, radius, 0, Math.PI * 2);
      }
    }
    ctx.fill();
  }
  ctx.restore();
}

function strokeLines(ctx: CanvasRenderingContext2D, lines: Float32Array): void {
  ctx.beginPath();
  for (let i = 0; i + 3 < lines.length; i += 4) {
    ctx.moveTo(lines[i]!, lines[i + 1]!);
    ctx.lineTo(lines[i + 2]!, lines[i + 3]!);
  }
  ctx.stroke();
}

function plain(lines: Float32Array, accentLines: Float32Array): Ruling {
  return { lines, accentLines, dotSpacing: 0, dotOriginX: 0, dotOriginY: 0 };
}

/** Kotlin's Float arithmetic, so the lines land where Android's do. */
const f = Math.fround;

/** The first line's offset, so the leftover space is split evenly between both edges. */
function centredOrigin(extent: number): number {
  const cells = Math.floor(f(extent / f(GRID_SPACING)));
  return f(f(extent - f(cells * f(GRID_SPACING))) / 2);
}

function horizontalRules(x0: number, x1: number, top: number, bottom: number): Float32Array {
  if (bottom < top) return NONE;
  const count = Math.floor(f(f(bottom - top) / RULE_SPACING)) + 1;
  const out = new Float32Array(count * 4);
  for (let i = 0; i < count; i++) {
    const y = f(top + f(i * RULE_SPACING));
    out[i * 4] = x0;
    out[i * 4 + 1] = y;
    out[i * 4 + 2] = x1;
    out[i * 4 + 3] = y;
  }
  return out;
}

function grid(width: number, height: number): Ruling {
  const spacing = f(GRID_SPACING);
  const originX = centredOrigin(width);
  const originY = centredOrigin(height);
  const columns = Math.floor(f(f(width - originX) / spacing)) + 1;
  const rows = Math.floor(f(f(height - originY) / spacing)) + 1;
  const out = new Float32Array((columns + rows) * 4);
  let k = 0;
  for (let i = 0; i < columns; i++) {
    const x = f(originX + f(i * spacing));
    out[k++] = x;
    out[k++] = 0;
    out[k++] = x;
    out[k++] = height;
  }
  for (let i = 0; i < rows; i++) {
    const y = f(originY + f(i * spacing));
    out[k++] = 0;
    out[k++] = y;
    out[k++] = width;
    out[k++] = y;
  }
  return plain(out, NONE);
}

/**
 * Cornell notes: a band across the top closed by a strong line, the cue
 * column on the left parted from the notes by a strong line, and the summary
 * across the foot behind a strong line of its own; the columns and the
 * summary are ruled for writing.
 */
function cornell(width: number, height: number): Ruling {
  const head = Math.min(CORNELL_HEAD_HEIGHT, f(height / 4));
  const cueX = f(width * f(CORNELL_CUE_FRACTION));
  const summaryY = Math.max(f(height - CORNELL_SUMMARY_HEIGHT), f(head + RULE_SPACING * 2));
  const accents = Float32Array.of(0, head, width, head, cueX, head, cueX, summaryY, 0, summaryY, width, summaryY);
  // A rule never sits on a strong line: the first is a whole line below it, and the last stops half a line above the next.
  const notes = horizontalRules(0, width, f(head + RULE_SPACING), f(summaryY - RULE_SPACING / 2));
  const summary = horizontalRules(0, width, f(summaryY + RULE_SPACING), f(height - RULED_BOTTOM_MARGIN));
  const lines = new Float32Array(notes.length + summary.length);
  lines.set(notes, 0);
  lines.set(summary, notes.length);
  return plain(lines, accents);
}

function argbCss(argb: number): string {
  const a = (argb >>> 24) & 0xff;
  const r = (argb >>> 16) & 0xff;
  const g = (argb >>> 8) & 0xff;
  const b = argb & 0xff;
  return a === 0xff ? `rgb(${r}, ${g}, ${b})` : `rgba(${r}, ${g}, ${b}, ${a / 255})`;
}

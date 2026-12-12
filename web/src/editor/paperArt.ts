/*
 * The small pictures of paper the editor's cards and dialogs offer: a
 * ruling's marks drawn small, as the paper card's tiles show them (Android's
 * `drawPattern` in `TrayArt.kt`), and a sheet of paper as the page's paper
 * dialog shows it (`PaperChoice` in `LibraryDialogs.kt`). The colours are the
 * paper's own, from `ink/paper.ts`.
 */

import { accentRulingColor, rulingColor, toneColor } from "../ink/paper";
import type { PaperTemplate, PaperTone } from "../store/types";

export const TEMPLATE_NAMES: Record<PaperTemplate, string> = {
  blank: "Blank",
  ruled: "Ruled",
  grid: "Grid",
  dots: "Dots",
  cornell: "Cornell",
};

export const TONE_NAMES: Record<PaperTone, string> = {
  white: "White",
  ivory: "Ivory",
  mist: "Mist",
  night: "Night",
};

/** A canvas of the given size in CSS pixels, sharp on this screen, and its context scaled to CSS pixels. */
export function sharpCanvas(width: number, height: number): { canvas: HTMLCanvasElement; ctx: CanvasRenderingContext2D } {
  const canvas = document.createElement("canvas");
  const ratio = Math.max(1, Math.min(window.devicePixelRatio || 1, 3));
  canvas.width = Math.round(width * ratio);
  canvas.height = Math.round(height * ratio);
  canvas.style.width = `${width}px`;
  canvas.style.height = `${height}px`;
  const ctx = canvas.getContext("2d")!;
  ctx.scale(ratio, ratio);
  return { canvas, ctx };
}

function line(ctx: CanvasRenderingContext2D, x0: number, y0: number, x1: number, y1: number, round: boolean): void {
  ctx.lineCap = round ? "round" : "butt";
  ctx.beginPath();
  ctx.moveTo(x0, y0);
  ctx.lineTo(x1, y1);
  ctx.stroke();
}

/**
 * The marks of a page template, small, as the ruling tiles of the paper card
 * show them, filling the box of `width` by `height` from its top left corner.
 */
export function drawPattern(ctx: CanvasRenderingContext2D, template: PaperTemplate, width: number, height: number, tone: PaperTone): void {
  const rule = rulingColor(tone);
  const margin = accentRulingColor(tone);
  const inset = width * 0.14;
  const left = inset;
  const right = width - inset;
  const top = inset;
  const bottom = height - inset;
  const weight = Math.max(width / 34, 0.6);
  ctx.save();
  ctx.lineWidth = weight;
  ctx.strokeStyle = rule;
  switch (template) {
    case "blank":
      break;
    case "ruled": {
      const gap = (bottom - top) / 5;
      for (let n = 1; n <= 5; n++) {
        const y = top + gap * n - gap / 2;
        line(ctx, left, y, right, y, true);
      }
      break;
    }
    case "grid": {
      const columns = 4;
      const cell = (right - left) / columns;
      const rows = Math.trunc((bottom - top) / cell);
      const tall = rows * cell;
      const start = top + (bottom - top - tall) / 2;
      for (let column = 0; column <= columns; column++) {
        const x = left + cell * column;
        line(ctx, x, start, x, start + tall, false);
      }
      for (let row = 0; row <= rows; row++) {
        const y = start + cell * row;
        line(ctx, left, y, right, y, false);
      }
      break;
    }
    case "dots": {
      const columns = 4;
      const cell = (right - left) / (columns - 1);
      const rows = Math.trunc((bottom - top) / cell) + 1;
      const start = top + (bottom - top - (rows - 1) * cell) / 2;
      ctx.fillStyle = rule;
      ctx.beginPath();
      for (let row = 0; row < rows; row++) {
        for (let column = 0; column < columns; column++) {
          const x = left + cell * column;
          const y = start + cell * row;
          ctx.moveTo(x + weight * 1.1, y);
          ctx.arc(x, y, weight * 1.1, 0, Math.PI * 2);
        }
      }
      ctx.fill();
      break;
    }
    case "cornell": {
      // As the page itself has it: a title band, the cue column beside the notes, the summary at the foot.
      const head = top + (bottom - top) * 0.16;
      const foot = top + (bottom - top) * 0.76;
      const cue = left + (right - left) * 0.3;
      const gap = (foot - head) / 4;
      for (let n = 1; n <= 3; n++) line(ctx, left, head + gap * n, right, head + gap * n, true);
      line(ctx, left, foot + gap, right, foot + gap, true);
      ctx.strokeStyle = margin;
      line(ctx, left, head, right, head, true);
      line(ctx, cue, head, cue, foot, true);
      line(ctx, left, foot, right, foot, true);
      break;
    }
  }
  ctx.restore();
}

/** Calls `block` for evenly spaced positions across `extent`, centred, with at least half a step of margin at both ends. */
function forEachStep(extent: number, step: number, block: (position: number) => void): void {
  const count = Math.trunc((extent - step) / step) + 1;
  let position = (extent - (count - 1) * step) / 2;
  for (let i = 0; i < count; i++) {
    block(position);
    position += step;
  }
}

/** A small sheet of paper in its tone, ruled as the page would be, for the page's paper dialog (`PaperChoice`). */
export function drawSheet(ctx: CanvasRenderingContext2D, template: PaperTemplate, width: number, height: number, tone: PaperTone): void {
  const rule = rulingColor(tone);
  const accent = accentRulingColor(tone);
  const step = 8;
  const hair = 1;
  ctx.save();
  ctx.fillStyle = toneColor(tone);
  ctx.fillRect(0, 0, width, height);
  ctx.lineWidth = hair;
  ctx.strokeStyle = rule;
  switch (template) {
    case "blank":
      break;
    case "ruled":
      for (let y = step * 1.6; y < height - step * 0.6; y += step) line(ctx, 0, y, width, y, false);
      break;
    case "grid":
      forEachStep(height, step, (y) => line(ctx, 0, y, width, y, false));
      forEachStep(width, step, (x) => line(ctx, x, 0, x, height, false));
      break;
    case "dots":
      ctx.fillStyle = accent;
      ctx.beginPath();
      forEachStep(height, step, (y) =>
        forEachStep(width, step, (x) => {
          ctx.moveTo(x + hair * 0.9, y);
          ctx.arc(x, y, hair * 0.9, 0, Math.PI * 2);
        }),
      );
      ctx.fill();
      break;
    case "cornell": {
      const head = step * 1.4;
      const cue = width * 0.3;
      const summary = height * 0.78;
      for (let y = head + step; y < summary - step * 0.5; y += step) line(ctx, 0, y, width, y, false);
      for (let y = summary + step; y < height - step * 0.4; y += step) line(ctx, 0, y, width, y, false);
      ctx.strokeStyle = accent;
      ctx.lineWidth = hair * 1.5;
      line(ctx, 0, head, width, head, false);
      line(ctx, cue, head, cue, summary, false);
      line(ctx, 0, summary, width, summary, false);
      break;
    }
  }
  ctx.restore();
}

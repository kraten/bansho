/*
 * Handwriting as pen strokes. `hand.json` holds the letters of Kalam (one of
 * the typefaces the app carries, under the SIL Open Font License) as the line
 * down the middle of each stroke with its width, made by
 * `dev/handwriting.html`. Here they become a line of ink: strokes the app's own
 * pen draws and its own eraser takes away.
 */

import { brushSpec } from "../model/brush";
import type { StrokeElement } from "../model/pageFile";
import { strokePoints } from "../model/strokePoints";

export interface Letter {
  /** How far the pen moves on, in thousandths of the letter size. */
  readonly a: number;
  /** Each stroke as x, y and width in turn, in thousandths of the letter size, from the baseline's start. */
  readonly s: readonly (readonly number[])[];
}

export type Hand = Record<string, Letter>;

export interface LineStyle {
  /** Where the line starts, and the baseline it sits on. */
  readonly x: number;
  readonly y: number;
  /** The letter size, as a typeface's. */
  readonly size: number;
  readonly color: number;
  /** Two lines with the same words and different seeds are not letter for letter the same. */
  readonly seed?: number;
  /** How bold the pen is against the typeface's own weight. */
  readonly weight?: number;
}

/** A repeatable stream of numbers from 0 to 1, so a page is written the same way each time. */
export function steady(seed: number): () => number {
  let state = (seed * 2654435761) >>> 0 || 1;
  return () => {
    state = (Math.imul(state, 1664525) + 1013904223) >>> 0;
    return state / 4294967296;
  };
}

let serial = 0;

/** A pen stroke whose line is as wide as asked at each of its points: the pressure that makes the pen that wide is worked out for each. */
export function penStroke(points: readonly { x: number; y: number; width: number }[], color: number, z = 1): StrokeElement {
  const size = Math.max(0.4, ...points.map((point) => point.width));
  const samples = points.map(({ x, y, width }, i) => {
    // The pen's own rule, turned round: `widthFactor` is a quarter plus three quarters of the pressure's root.
    const root = Math.max(0, (width / size - 0.25) / 0.75);
    return { x, y, t: i * 8, pressure: Math.min(1, root * root) };
  });
  return {
    type: "stroke",
    id: `ink-${++serial}`,
    z,
    transform: [1, 0, 0, 1, 0, 0],
    brush: brushSpec("pen", color, size),
    points: strokePoints(samples, "stylus", { pressure: true, tilt: false, orientation: false }),
  };
}

/** The start of a stroke, as far as the pen has come. */
export function begun(stroke: StrokeElement, count: number): StrokeElement {
  const { x, y, t, pressure, tilt, orientation, tool } = stroke.points;
  return {
    ...stroke,
    points: {
      x: x.slice(0, count),
      y: y.slice(0, count),
      t: t.slice(0, count),
      pressure: pressure?.slice(0, count) ?? null,
      tilt: tilt?.slice(0, count) ?? null,
      orientation: orientation?.slice(0, count) ?? null,
      tool,
    },
  };
}

/** How wide a line of words is, before a hand's small unevenness. */
export function lineWidth(hand: Hand, text: string, size: number): number {
  return ([...text].reduce((sum, letter) => sum + (hand[letter]?.a ?? 300), 0) * size) / 1000;
}

/** A line of words in pen strokes, in the order a hand writes them. A letter the hand does not know leaves a gap. */
export function writeLine(hand: Hand, text: string, style: LineStyle): StrokeElement[] {
  const chance = steady(style.seed ?? text.length * 31 + (text.charCodeAt(0) || 7));
  const unit = style.size / 1000;
  const weight = style.weight ?? 1;
  const strokes: StrokeElement[] = [];
  let x = style.x;
  for (const letter of text) {
    const known = hand[letter];
    if (!known) {
      x += 300 * unit;
      continue;
    }
    // No two of the same letter are quite alike: each leans, stretches and sits a little differently.
    const lean = (chance() - 0.5) * 0.07;
    const tall = 1 + (chance() - 0.5) * 0.07;
    const drop = (chance() - 0.5) * 18;
    for (const stroke of known.s) {
      const points = [];
      for (let i = 0; i + 2 < stroke.length; i += 3) {
        const [px, py, width] = [stroke[i]!, stroke[i + 1]! * tall, stroke[i + 2]!];
        points.push({ x: x + (px - py * lean) * unit, y: style.y + (py + drop) * unit, width: width * unit * weight });
      }
      strokes.push(penStroke(points, style.color));
    }
    x += (known.a + (chance() - 0.5) * 14) * unit;
  }
  return strokes;
}

/**
 * A line given as x, y and width in turn, as points close enough together that
 * the pen's curve stays round at any size. `bend` is how freely it swings
 * through the points: half is a loose line, less keeps a letter's corners.
 */
export function rounded(drawn: readonly number[], spacing = 26, bend = 0.38): { x: number; y: number; width: number }[] {
  const at = (i: number): [number, number, number] => {
    const k = Math.min(Math.max(i, 0), drawn.length / 3 - 1) * 3;
    return [drawn[k]!, drawn[k + 1]!, drawn[k + 2]!];
  };
  const out: { x: number; y: number; width: number }[] = [];
  const count = drawn.length / 3;
  for (let i = 0; i < count - 1; i++) {
    const [a, b, c, d] = [at(i - 1), at(i), at(i + 1), at(i + 2)];
    const steps = Math.max(2, Math.round(Math.hypot(c[0] - b[0], c[1] - b[1]) / spacing));
    // A letter's corner is drawn close together: the curve is slackened there so it does not swing wide.
    const slack = bend < 0.5 && Math.hypot(c[0] - b[0], c[1] - b[1]) < 60 ? 0.2 : bend;
    for (let k = 0; k < steps; k++) {
      const t = k / steps;
      const spline = (n: 0 | 1 | 2): number => {
        const [m0, m1] = [slack * (c[n] - a[n]), slack * (d[n] - b[n])];
        const [t2, t3] = [t * t, t * t * t];
        return (2 * t3 - 3 * t2 + 1) * b[n] + (t3 - 2 * t2 + t) * m0 + (-2 * t3 + 3 * t2) * c[n] + (t3 - t2) * m1;
      };
      out.push({ x: spline(0), y: spline(1), width: Math.max(1, spline(2)) });
    }
  }
  const [x, y, width] = at(count - 1);
  out.push({ x, y, width });
  return out;
}

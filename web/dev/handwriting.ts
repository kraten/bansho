/*
 * Turns a handwriting typeface the app carries into pen strokes: the line down
 * the middle of every letter, with the width of the letter along it as the
 * pen's pressure. The homepage writes its notes with the result, so they are
 * ink like any other: the eraser takes them away stroke by stroke.
 *
 * Open /dev/handwriting.html?font=<id> while the dev server runs. The page
 * shows the letters drawn by the app's own pen, and `window.glyphs` holds the
 * text of `src/site/hand.json`.
 */

import { drawStroke } from "../src/ink/draw";
import { writeLine, type Hand } from "../src/site/hand";

const params = new URLSearchParams(location.search);
const font = params.get("font") ?? "kalam";
const LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789.,:;!?'()+-=/";

/** The size a letter is traced at, in pixels to the em. */
const EM = 360;
const BOX = EM * 2;

const face = new FontFace(`trace-${font}`, `url(/fonts/${font}.ttf)`);
await face.load();
document.fonts.add(face);

interface Glyph {
  /** How far the pen moves on, in thousandths of the em. */
  a: number;
  /** Each stroke as x, y and width in turn, in thousandths of the em from the baseline's start. */
  s: number[][];
}

function trace(letter: string): Glyph {
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = BOX;
  const ctx = canvas.getContext("2d", { willReadFrequently: true })!;
  ctx.font = `${EM}px "trace-${font}"`;
  const advance = ctx.measureText(letter).width;
  const left = EM / 2;
  const base = EM * 1.25;
  ctx.fillText(letter, left, base);
  const data = ctx.getImageData(0, 0, BOX, BOX).data;
  const W = BOX;
  const ink = new Uint8Array(W * W);
  for (let i = 0; i < ink.length; i++) ink[i] = data[i * 4 + 3]! > 127 ? 1 : 0;

  const far = distances(ink, W);
  const thin = thinned(ink, W);
  const lines = follow(thin, far, W);
  const strokes = lines.map((line) => {
    const smooth = smoothed(line, 7);
    const step = EM / 30;
    const points = resampled(smooth, step);
    const out: number[] = [];
    for (const [x, y] of points) {
      const width = 2 * (far[Math.round(y) * W + Math.round(x)] ?? 0);
      out.push(Math.round(((x - left) / EM) * 1000), Math.round(((y - base) / EM) * 1000), Math.round((width / EM) * 1000));
    }
    return out;
  });
  // A pen writes from the left, and the dot of an i after its stem.
  strokes.sort((one, other) => startX(one) - startX(other));
  return { a: Math.round((advance / EM) * 1000), s: strokes };
}

const startX = (stroke: number[]): number => Math.min(...stroke.filter((_, i) => i % 3 === 0)) + (stroke.length <= 6 ? 400 : 0);

/** How far each inked pixel is from the letter's edge (a chamfer distance, close enough at this size). */
function distances(ink: Uint8Array, W: number): Float32Array {
  const d = new Float32Array(ink.length);
  const D = Math.SQRT2;
  for (let i = 0; i < d.length; i++) d[i] = ink[i] ? 1e6 : 0;
  for (let y = 1; y < W - 1; y++) {
    for (let x = 1; x < W - 1; x++) {
      const i = y * W + x;
      if (d[i]) d[i] = Math.min(d[i]!, d[i - 1]! + 1, d[i - W]! + 1, d[i - W - 1]! + D, d[i - W + 1]! + D);
    }
  }
  for (let y = W - 2; y > 0; y--) {
    for (let x = W - 2; x > 0; x--) {
      const i = y * W + x;
      if (d[i]) d[i] = Math.min(d[i]!, d[i + 1]! + 1, d[i + W]! + 1, d[i + W + 1]! + D, d[i + W - 1]! + D);
    }
  }
  return d;
}

/** The letter worn down to a line one pixel wide (Zhang and Suen's thinning). */
function thinned(ink: Uint8Array, W: number): Uint8Array {
  const p = ink.slice();
  const around = (i: number): number[] => [p[i - W]!, p[i - W + 1]!, p[i + 1]!, p[i + W + 1]!, p[i + W]!, p[i + W - 1]!, p[i - 1]!, p[i - W - 1]!];
  let changed = true;
  while (changed) {
    changed = false;
    for (const pass of [0, 1]) {
      const gone: number[] = [];
      for (let y = 1; y < W - 1; y++) {
        for (let x = 1; x < W - 1; x++) {
          const i = y * W + x;
          if (!p[i]) continue;
          const n = around(i);
          const count = n.reduce((sum, v) => sum + v, 0);
          if (count < 2 || count > 6) continue;
          let turns = 0;
          for (let k = 0; k < 8; k++) if (!n[k] && n[(k + 1) % 8]) turns++;
          if (turns !== 1) continue;
          const [a, , b, , c, , e] = n as [number, number, number, number, number, number, number, number];
          if (pass === 0 ? a * b * c === 0 && b * c * e === 0 : a * b * e === 0 && a * c * e === 0) gone.push(i);
        }
      }
      for (const i of gone) p[i] = 0;
      if (gone.length > 0) changed = true;
    }
  }
  return p;
}

type Line = [number, number][];

/** Walks the thinned letter into lines, dropping the short spurs thinning leaves, and joins lines that run straight on through a crossing. */
function follow(thin: Uint8Array, far: Float32Array, W: number): Line[] {
  const STEPS = [-W, 1, W, -1, -W + 1, W + 1, W - 1, -W - 1];
  const near = (i: number): number[] => STEPS.map((s) => i + s).filter((j) => thin[j]);
  const point = (i: number): [number, number] => [i % W, Math.floor(i / W)];
  const cells: number[] = [];
  for (let i = 0; i < thin.length; i++) if (thin[i]) cells.push(i);

  // Crossings are clumps of pixels with three or more ways on; each clump is one node.
  const isNode = (i: number): boolean => {
    const n = [-W, -W + 1, 1, W + 1, W, W - 1, -1, -W - 1].map((s) => (thin[i + s] ? 1 : 0));
    let turns = 0;
    for (let k = 0; k < 8; k++) if (!n[k] && n[(k + 1) % 8]) turns++;
    return turns >= 3 || n.reduce<number>((a, b) => a + b, 0) >= 5;
  };
  const nodeOf = new Map<number, number>();
  const centres: [number, number][] = [];
  for (const i of cells) {
    if (!isNode(i) || nodeOf.has(i)) continue;
    const id = centres.length;
    const clump: number[] = [i];
    nodeOf.set(i, id);
    for (let k = 0; k < clump.length; k++) {
      for (const j of near(clump[k]!)) {
        if (!nodeOf.has(j) && isNode(j)) {
          nodeOf.set(j, id);
          clump.push(j);
        }
      }
    }
    const at = clump.map(point);
    centres.push([at.reduce((s, q) => s + q[0], 0) / at.length, at.reduce((s, q) => s + q[1], 0) / at.length]);
  }

  interface Edge {
    line: Line;
    from: number;
    to: number;
  }
  const edges: Edge[] = [];
  const used = new Set<number>();
  const walk = (start: number, from: number): void => {
    const line: Line = from >= 0 ? [centres[from]!, point(start)] : [point(start)];
    used.add(start);
    let here = start;
    for (;;) {
      const next = near(here).find((j) => !used.has(j) && !nodeOf.has(j));
      if (next === undefined) {
        const node = near(here).map((j) => nodeOf.get(j)).find((id) => id !== undefined && (id !== from || line.length > 6));
        if (node !== undefined) line.push(centres[node]!);
        edges.push({ line, from, to: node ?? -1 });
        return;
      }
      used.add(next);
      line.push(point(next));
      here = next;
    }
  };
  for (const [i, id] of nodeOf) for (const j of near(i)) if (!nodeOf.has(j) && !used.has(j)) walk(j, id);
  for (const i of cells) if (!nodeOf.has(i) && !used.has(i) && near(i).length <= 1) walk(i, -1);
  for (const i of cells) {
    if (nodeOf.has(i) || used.has(i)) continue;
    walk(i, -1);
    // A ring with no crossing closes on itself.
    const last = edges[edges.length - 1]!.line;
    last.push(last[0]!);
  }

  const long = (line: Line): number => line.reduce((sum, q, k) => (k ? sum + Math.hypot(q[0] - line[k - 1]![0], q[1] - line[k - 1]![1]) : 0), 0);
  // A spur is a dead end no longer than the letter is thick there.
  let kept = edges.filter((edge) => {
    const loose = (edge.from < 0) !== (edge.to < 0);
    if (!loose) return true;
    const node = centres[edge.from < 0 ? edge.to : edge.from]!;
    return long(edge.line) > 1.35 * (far[Math.round(node[1]) * W + Math.round(node[0])] ?? 0);
  });

  // At each crossing the two lines that run straightest into each other are one stroke.
  const heading = (line: Line, atEnd: boolean): [number, number] => {
    const q = atEnd ? [...line].reverse() : line;
    const a = q[0]!;
    const b = q[Math.min(q.length - 1, 26)]!;
    const length = Math.hypot(b[0] - a[0], b[1] - a[1]) || 1;
    return [(b[0] - a[0]) / length, (b[1] - a[1]) / length];
  };
  for (let node = 0; node < centres.length; node++) {
    for (;;) {
      const ends = kept.flatMap((edge) => [
        ...(edge.from === node ? [{ edge, atEnd: false }] : []),
        ...(edge.to === node ? [{ edge, atEnd: true }] : []),
      ]);
      let best: { one: (typeof ends)[number]; other: (typeof ends)[number]; straight: number } | null = null;
      for (let i = 0; i < ends.length; i++) {
        for (let j = i + 1; j < ends.length; j++) {
          const [one, other] = [ends[i]!, ends[j]!];
          if (one.edge === other.edge) continue;
          const [a, b] = [heading(one.edge.line, one.atEnd), heading(other.edge.line, other.atEnd)];
          const straight = -(a[0] * b[0] + a[1] * b[1]);
          if (!best || straight > best.straight) best = { one, other, straight };
        }
      }
      if (!best || best.straight < (ends.length === 2 ? -0.9 : 0.35)) break;
      const { one, other } = best;
      const first = one.atEnd ? one.edge.line : [...one.edge.line].reverse();
      const second = other.atEnd ? [...other.edge.line].reverse() : other.edge.line;
      const joined: Edge = {
        line: [...first, ...second.slice(1)],
        from: one.atEnd ? one.edge.from : one.edge.to,
        to: other.atEnd ? other.edge.from : other.edge.to,
      };
      kept = [...kept.filter((edge) => edge !== one.edge && edge !== other.edge), joined];
    }
  }
  // Written left to right, or from the top when it goes straight down.
  return kept.map(({ line }) => {
    const [a, b] = [line[0]!, line[line.length - 1]!];
    const backwards = Math.abs(a[0] - b[0]) > Math.abs(a[1] - b[1]) * 0.6 ? a[0] > b[0] : a[1] > b[1];
    return backwards ? [...line].reverse() : line;
  });
}

function smoothed(line: Line, reach: number): Line {
  if (line.length < 5) return line;
  return line.map((q, i) => {
    const r = Math.min(reach, i, line.length - 1 - i);
    if (r === 0) return q;
    let x = 0;
    let y = 0;
    let sum = 0;
    for (let k = -r; k <= r; k++) {
      const w = r + 1 - Math.abs(k);
      x += line[i + k]![0] * w;
      y += line[i + k]![1] * w;
      sum += w;
    }
    return [x / sum, y / sum];
  });
}

function resampled(line: Line, step: number): Line {
  const out: Line = [line[0]!];
  let since = 0;
  for (let i = 1; i < line.length; i++) {
    since += Math.hypot(line[i]![0] - line[i - 1]![0], line[i]![1] - line[i - 1]![1]);
    if (since >= step) {
      out.push(line[i]!);
      since = 0;
    }
  }
  if (line.length > 1) {
    if (since < step * 0.4 && out.length > 1) out.pop();
    out.push(line[line.length - 1]!);
  }
  return out;
}

const hand: Hand = {};
for (const letter of LETTERS) hand[letter] = trace(letter);
hand[" "] = { a: 260, s: [] };
// The typeface has no lambda, and a page about waves needs one: drawn here by hand, in the same weight.
hand["λ"] = {
  a: 560,
  s: [
    [90, -640, 66, 130, -685, 82, 180, -690, 88, 222, -650, 92, 250, -560, 92, 280, -460, 92, 315, -350, 92, 350, -240, 92, 385, -130, 90, 420, -50, 86, 460, -14, 78, 510, -34, 56],
    [262, -505, 78, 232, -400, 88, 196, -300, 90, 160, -200, 90, 122, -100, 86, 84, -6, 66],
  ],
};
Object.assign(window, { glyphs: JSON.stringify(hand) });

const canvas = document.querySelector<HTMLCanvasElement>("#sheet")!;
canvas.width = 2400;
canvas.height = 1300;
canvas.style.width = "1200px";
const ctx = canvas.getContext("2d")!;
ctx.fillStyle = "#fff";
ctx.fillRect(0, 0, 2400, 1300);
ctx.scale(2, 2);
const samples = [
  "Standing waves on a string",
  "The ends cannot move, so only whole loops fit.",
  "ABCDEFGHIJKLMNOPQRSTUVWXYZ",
  "abcdefghijklmnopqrstuvwxyz 0123456789",
  "pick a pen and write here (yes, on the page!) f = v / 2L + 3:4; it's?",
];
samples.forEach((text, i) => {
  const size = [54, 34, 40, 40, 30][i]!;
  for (const stroke of writeLine(hand, text, { x: 40, y: 80 + i * 90, size, color: 0xff1d3f94, seed: i + 1 })) drawStroke(ctx, stroke);
});
ctx.fillStyle = "#1d3f94";
ctx.font = `34px "trace-${font}"`;
ctx.fillText("The ends cannot move, so only whole loops fit.", 40, 560);
document.title = "ready";

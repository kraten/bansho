/**
 * What produced a stroke. Brushes may react differently to a stylus than to a
 * finger, so the tool is part of what must be stored to redraw a stroke the
 * same way. The same as Android's `InputTool`; the stored value is its place
 * in {@link INPUT_TOOLS}.
 */
export type InputTool = "unknown" | "mouse" | "touch" | "stylus";

/** Every tool, at the index the stroke format stores it under. */
export const INPUT_TOOLS: readonly InputTool[] = ["unknown", "mouse", "touch", "stylus"];

/**
 * The raw samples of one stroke, exactly as the pen produced them.
 *
 * Bansho never stores a finished outline. Every platform redraws the stroke
 * from these samples and its brush, which keeps a note editable, sharp at any
 * zoom, and the same on every device.
 *
 * The arrays are typed so every value is held as Android holds it: positions,
 * pressure and angles as 32-bit floats, times as 32-bit integers. Coordinates
 * are in the element's own space (page points, 1/72 inch). `t` is milliseconds
 * since the first sample and never decreases. An optional channel is null when
 * the device did not report it.
 */
export interface StrokePoints {
  readonly x: Float32Array;
  readonly y: Float32Array;
  readonly t: Int32Array;
  readonly pressure: Float32Array | null;
  readonly tilt: Float32Array | null;
  readonly orientation: Float32Array | null;
  readonly tool: InputTool;
}

/** One sample as a plain object, for building strokes by hand and in tests. */
export interface Sample {
  x: number;
  y: number;
  t: number;
  pressure?: number;
  tilt?: number;
  orientation?: number;
}

export interface Channels {
  pressure: boolean;
  tilt: boolean;
  orientation: boolean;
}

/**
 * Samples as {@link StrokePoints}. An optional channel is kept only when it is
 * asked for in `channels`; a sample missing a value in a kept channel reads 0.
 */
export function strokePoints(samples: readonly Sample[], tool: InputTool, channels: Channels): StrokePoints {
  const n = samples.length;
  const x = new Float32Array(n);
  const y = new Float32Array(n);
  const t = new Int32Array(n);
  const pressure = channels.pressure ? new Float32Array(n) : null;
  const tilt = channels.tilt ? new Float32Array(n) : null;
  const orientation = channels.orientation ? new Float32Array(n) : null;
  samples.forEach((sample, i) => {
    x[i] = sample.x;
    y[i] = sample.y;
    t[i] = sample.t;
    if (pressure) pressure[i] = sample.pressure ?? 0;
    if (tilt) tilt[i] = sample.tilt ?? 0;
    if (orientation) orientation[i] = sample.orientation ?? 0;
  });
  return { x, y, t, pressure, tilt, orientation, tool };
}

/** The box around the sample centres, or null for a stroke with no samples. Brush width is not included. */
export function sampleBounds(points: StrokePoints): { left: number; top: number; right: number; bottom: number } | null {
  const n = points.x.length;
  if (n === 0) return null;
  let left = Infinity;
  let top = Infinity;
  let right = -Infinity;
  let bottom = -Infinity;
  for (let i = 0; i < n; i++) {
    const px = points.x[i]!;
    const py = points.y[i]!;
    if (px < left) left = px;
    if (px > right) right = px;
    if (py < top) top = py;
    if (py > bottom) bottom = py;
  }
  return { left, top, right, bottom };
}

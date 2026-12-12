import { INPUT_TOOLS, type StrokePoints } from "./strokePoints";

/** The bytes are not a valid version 1 stroke: damaged, truncated, or from a newer app. */
export class MalformedStrokeError extends Error {
  override name = "MalformedStrokeError";
}

/** The samples cannot be stored: too many of them, a time that goes back, or a value that is not a number. */
export class UnwritableStrokeError extends Error {
  override name = "UnwritableStrokeError";
}

/** The stroke format's version this codec reads and writes. */
export const STROKE_VERSION = 1;

/** Quantisation steps per unit for each channel. Each is a whole number, so exact as a 32-bit float. */
export const POSITION_STEPS = 100;
export const PRESSURE_STEPS = 1023;
export const ANGLE_STEPS = 1000;

/** Upper bound on samples in one stroke. Reading refuses anything larger. */
export const MAX_POINTS = 1_000_000;

const FLAG_PRESSURE = 1;
const FLAG_TILT = 2;
const FLAG_ORIENTATION = 4;
const TOOL_SHIFT = 4;
const TOOL_MASK = 0x3;
const KNOWN_FLAGS = FLAG_PRESSURE | FLAG_TILT | FLAG_ORIENTATION | (TOOL_MASK << TOOL_SHIFT);

const INT32_MAX = 2_147_483_647;
const INT32_MIN = -2_147_483_648;

const f32 = Math.fround;

/**
 * Binary encoding of {@link StrokePoints}, version 1.
 *
 * The format is specified in `docs/spec/stroke-format.md`, and this must match
 * the reference implementation in `android/core/model` byte for byte. In short:
 *
 * ```
 * byte    version            always 1
 * byte    flags              bit0 pressure, bit1 tilt, bit2 orientation,
 *                            bits 4-5 input tool (0 unknown, 1 mouse, 2 touch, 3 stylus)
 * varint  count
 * count times:
 *   zigzag varint  x delta          1/100 of a point
 *   zigzag varint  y delta          1/100 of a point
 *   varint         time delta       milliseconds, never negative
 *   zigzag varint  pressure delta   1/1023 steps          (only if bit0)
 *   zigzag varint  tilt delta       1/1000 of a radian    (only if bit1)
 *   zigzag varint  orientation delta, 1/1000 of a radian  (only if bit2)
 * ```
 *
 * All arithmetic is 32-bit, as on Android: values are quantised as 32-bit
 * floats (`Math.fround`), and deltas wrap as a Kotlin `Int` does (`| 0`), so
 * every app writes the same bytes.
 */
export function encodeStroke(points: StrokePoints): Uint8Array {
  const count = points.x.length;
  if (points.y.length !== count || points.t.length !== count) {
    throw new UnwritableStrokeError("x, y and t must be the same length");
  }
  for (const channel of [points.pressure, points.tilt, points.orientation]) {
    if (channel && channel.length !== count) throw new UnwritableStrokeError("a channel's length does not match x");
  }
  if (count > MAX_POINTS) {
    throw new UnwritableStrokeError(`stroke has ${count} samples, the limit is ${MAX_POINTS}`);
  }
  const { pressure, tilt, orientation } = points;
  let flags = 0;
  if (pressure) flags |= FLAG_PRESSURE;
  if (tilt) flags |= FLAG_TILT;
  if (orientation) flags |= FLAG_ORIENTATION;
  flags |= (INPUT_TOOLS.indexOf(points.tool) & TOOL_MASK) << TOOL_SHIFT;

  const out = new ByteWriter(8 + count * 6);
  out.byte(STROKE_VERSION);
  out.byte(flags);
  out.varint(count);

  let prevX = 0;
  let prevY = 0;
  let prevT = 0;
  let prevP = 0;
  let prevTilt = 0;
  let prevOrientation = 0;
  for (let i = 0; i < count; i++) {
    const qx = quantise(points.x[i]!, POSITION_STEPS);
    const qy = quantise(points.y[i]!, POSITION_STEPS);
    const time = points.t[i]! | 0;
    if (time < prevT) throw new UnwritableStrokeError("sample times must never decrease");
    out.zigzag((qx - prevX) | 0);
    out.zigzag((qy - prevY) | 0);
    out.varint((time - prevT) | 0);
    prevX = qx;
    prevY = qy;
    prevT = time;
    if (pressure) {
      const q = quantise(Math.min(Math.max(pressure[i]!, 0), 1), PRESSURE_STEPS);
      out.zigzag((q - prevP) | 0);
      prevP = q;
    }
    if (tilt) {
      const q = quantise(tilt[i]!, ANGLE_STEPS);
      out.zigzag((q - prevTilt) | 0);
      prevTilt = q;
    }
    if (orientation) {
      const q = quantise(orientation[i]!, ANGLE_STEPS);
      out.zigzag((q - prevOrientation) | 0);
      prevOrientation = q;
    }
  }
  return out.bytes();
}

/**
 * Reads version 1 stroke bytes.
 * @throws MalformedStrokeError when `bytes` is not a valid stroke. Nothing else is ever thrown.
 */
export function decodeStroke(bytes: Uint8Array): StrokePoints {
  const input = new ByteReader(bytes);
  const version = input.byte();
  if (version !== STROKE_VERSION) throw new MalformedStrokeError(`unknown stroke version ${version}`);
  const flags = input.byte();
  if ((flags & ~KNOWN_FLAGS) !== 0) throw new MalformedStrokeError(`unknown stroke flags ${flags}`);
  const count = input.varint();
  if (count < 0 || count > MAX_POINTS) {
    throw new MalformedStrokeError(`sample count ${count} is out of range`);
  }
  // Each sample is at least three bytes, so a count larger than the remaining
  // bytes allow is corrupt. Checking first keeps a forged header from making
  // us allocate a huge array.
  if (count * 3 > input.remaining) {
    throw new MalformedStrokeError(`sample count ${count} exceeds the data present`);
  }

  const x = new Float32Array(count);
  const y = new Float32Array(count);
  const t = new Int32Array(count);
  const pressure = flags & FLAG_PRESSURE ? new Float32Array(count) : null;
  const tilt = flags & FLAG_TILT ? new Float32Array(count) : null;
  const orientation = flags & FLAG_ORIENTATION ? new Float32Array(count) : null;

  let qx = 0;
  let qy = 0;
  let time = 0;
  let qp = 0;
  let qTilt = 0;
  let qOrientation = 0;
  for (let i = 0; i < count; i++) {
    qx = (qx + input.zigzag()) | 0;
    qy = (qy + input.zigzag()) | 0;
    const delta = input.varint();
    if (delta < 0 || time + delta > INT32_MAX) throw new MalformedStrokeError("sample time overflow");
    time += delta;
    // Kotlin divides an Int by a Float as two floats: the integer is made a
    // float first, and the quotient is a float. Float32Array keeps it so.
    x[i] = f32(qx) / POSITION_STEPS;
    y[i] = f32(qy) / POSITION_STEPS;
    t[i] = time;
    if (pressure) {
      qp = (qp + input.zigzag()) | 0;
      pressure[i] = Math.min(Math.max(f32(f32(qp) / PRESSURE_STEPS), 0), 1);
    }
    if (tilt) {
      qTilt = (qTilt + input.zigzag()) | 0;
      tilt[i] = f32(qTilt) / ANGLE_STEPS;
    }
    if (orientation) {
      qOrientation = (qOrientation + input.zigzag()) | 0;
      orientation[i] = f32(qOrientation) / ANGLE_STEPS;
    }
  }
  if (input.remaining !== 0) {
    throw new MalformedStrokeError(`${input.remaining} unexpected trailing bytes`);
  }
  const tool = INPUT_TOOLS[(flags >> TOOL_SHIFT) & TOOL_MASK] ?? "unknown";
  return { x, y, t, pressure, tilt, orientation, tool };
}

/**
 * `value` in whole steps, rounded as Kotlin's `Float.roundToInt()` rounds:
 * the product is taken as a 32-bit float, then the nearest integer, exact
 * halves going up (`floor(product + 0.5)` with the half added exactly, which
 * a JavaScript double does for every 32-bit float). Values past the range of
 * a 32-bit integer are held at its ends, as there.
 * @throws UnwritableStrokeError for a value that is not a number.
 */
export function quantise(value: number, steps: number): number {
  const product = f32(f32(value) * f32(steps));
  if (Number.isNaN(product)) throw new UnwritableStrokeError("a sample value is not a number");
  const rounded = Math.floor(product + 0.5);
  if (rounded >= 2_147_483_648) return INT32_MAX;
  if (rounded <= INT32_MIN) return INT32_MIN;
  return rounded;
}

class ByteWriter {
  private buffer: Uint8Array;
  private length = 0;

  constructor(capacity: number) {
    this.buffer = new Uint8Array(capacity);
  }

  byte(value: number): void {
    if (this.length === this.buffer.length) {
      const grown = new Uint8Array(this.buffer.length * 2 + 8);
      grown.set(this.buffer);
      this.buffer = grown;
    }
    this.buffer[this.length++] = value & 0xff;
  }

  /** Unsigned LEB128. A negative 32-bit integer is written as its bit pattern. */
  varint(value: number): void {
    let v = value >>> 0;
    while (v > 0x7f) {
      this.byte((v & 0x7f) | 0x80);
      v >>>= 7;
    }
    this.byte(v);
  }

  zigzag(value: number): void {
    this.varint((value << 1) ^ (value >> 31));
  }

  bytes(): Uint8Array {
    return this.buffer.slice(0, this.length);
  }
}

class ByteReader {
  private position = 0;

  constructor(private readonly data: Uint8Array) {}

  get remaining(): number {
    return this.data.length - this.position;
  }

  byte(): number {
    if (this.position >= this.data.length) throw new MalformedStrokeError("unexpected end of stroke data");
    return this.data[this.position++]!;
  }

  /** A varint as a signed 32-bit integer, as Kotlin's `Int` holds it. */
  varint(): number {
    let result = 0;
    let shift = 0;
    for (;;) {
      const b = this.byte();
      // The fifth byte may only carry the top four bits of a 32-bit value.
      if (shift === 28 && (b & 0xf0) !== 0) throw new MalformedStrokeError("varint is longer than 32 bits");
      result |= (b & 0x7f) << shift;
      if ((b & 0x80) === 0) return result;
      shift += 7;
      if (shift > 28) throw new MalformedStrokeError("varint is longer than 32 bits");
    }
  }

  zigzag(): number {
    const v = this.varint();
    return (v >>> 1) ^ -(v & 1);
  }
}

/** Bytes as upper-case hex pairs separated by spaces, the way the spec and the shared vectors write them. */
export function toHex(bytes: Uint8Array): string {
  return Array.from(bytes, (b) => b.toString(16).toUpperCase().padStart(2, "0")).join(" ");
}

/** The reverse of {@link toHex}. */
export function fromHex(text: string): Uint8Array {
  const pairs = text.split(" ").filter((part) => part.length > 0);
  return Uint8Array.from(pairs, (pair) => {
    if (!/^[0-9A-Fa-f]{2}$/.test(pair)) throw new Error(`not a hex byte: ${pair}`);
    return parseInt(pair, 16);
  });
}

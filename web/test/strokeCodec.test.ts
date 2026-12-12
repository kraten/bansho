import { describe, expect, test } from "vitest";
import {
  MalformedStrokeError,
  UnwritableStrokeError,
  decodeStroke,
  encodeStroke,
  fromHex,
  quantise,
  toHex,
} from "../src/model/strokeCodec";
import { strokePoints, type StrokePoints } from "../src/model/strokePoints";

const none = { pressure: false, tilt: false, orientation: false };

describe("stroke codec", () => {
  // The three vectors written out in docs/spec/stroke-format.md itself.
  test("writes the spec's first vector", () => {
    const points = strokePoints(
      [
        { x: 0, y: 0, t: 0 },
        { x: 1.5, y: -0.25, t: 8 },
      ],
      "unknown",
      none,
    );
    expect(toHex(encodeStroke(points))).toBe("01 00 02 00 00 00 AC 02 31 08");
  });

  test("writes the spec's pressure vectors, with and without a stylus", () => {
    const sample = [{ x: 2, y: 3, t: 0, pressure: 1 }];
    const channels = { ...none, pressure: true };
    expect(toHex(encodeStroke(strokePoints(sample, "unknown", channels)))).toBe("01 01 01 90 03 D8 04 00 FE 0F");
    expect(toHex(encodeStroke(strokePoints(sample, "stylus", channels)))).toBe("01 31 01 90 03 D8 04 00 FE 0F");
  });

  test("reads back what it wrote, every channel kept", () => {
    const points = strokePoints(
      [
        { x: 10.25, y: 30, t: 0, pressure: 0.2, tilt: 0.4, orientation: 3.1 },
        { x: 12.5, y: 31.75, t: 8, pressure: 0.5, tilt: 0.45, orientation: 3.0 },
        { x: -20, y: 29.75, t: 16, pressure: 0.4, tilt: 0.5, orientation: 0.1 },
      ],
      "stylus",
      { pressure: true, tilt: true, orientation: true },
    );
    const read = decodeStroke(encodeStroke(points));
    expect(read.tool).toBe("stylus");
    expect(Array.from(read.x)).toEqual(Array.from(points.x));
    expect(Array.from(read.y)).toEqual(Array.from(points.y));
    expect(Array.from(read.t)).toEqual([0, 8, 16]);
    // Read once, a stroke's values are on the format's grid: a second pass changes nothing.
    expect(toHex(encodeStroke(read))).toBe(toHex(encodeStroke(points)));
    expect(decodeStroke(encodeStroke(read))).toEqual(read);
  });

  test("refuses samples whose time goes back", () => {
    const points = strokePoints(
      [
        { x: 0, y: 0, t: 5 },
        { x: 1, y: 1, t: 4 },
      ],
      "mouse",
      none,
    );
    expect(() => encodeStroke(points)).toThrow(UnwritableStrokeError);
  });

  test("refuses a value that is not a number", () => {
    const points = strokePoints([{ x: Number.NaN, y: 0, t: 0 }], "mouse", none);
    expect(() => encodeStroke(points)).toThrow(UnwritableStrokeError);
  });

  test("refuses mismatched channels", () => {
    const points: StrokePoints = { ...strokePoints([{ x: 0, y: 0, t: 0 }], "mouse", none), pressure: new Float32Array(2) };
    expect(() => encodeStroke(points)).toThrow(UnwritableStrokeError);
  });

  test("refuses a time that runs past a 32-bit integer", () => {
    // Two samples: the first at 2^31 - 1 ms, the second one millisecond later.
    expect(() => decodeStroke(fromHex("01 00 02 00 00 FF FF FF FF 07 00 00 01"))).toThrow(MalformedStrokeError);
  });
});

describe("quantising, as Kotlin's roundToInt does it", () => {
  test("exact halves go up", () => {
    expect(quantise(0.125, 100)).toBe(13);
    expect(quantise(-0.125, 100)).toBe(-12);
    // 0.005 as a float is a hair under it, but times 100 as floats it is exactly one half.
    expect(quantise(0.005, 100)).toBe(1);
  });

  test("the product is a 32-bit float, the half is added exactly", () => {
    // The largest float below one half rounds down. A float sum would make it 1.
    expect(quantise(0.49999997, 1)).toBe(0);
    // 2^23 + 1 is a whole float; a float sum with the half would round it to the even neighbour.
    expect(quantise(8388609, 1)).toBe(8388609);
    // 1.15 is stored as 1.14999998; times 100 as floats it is 115 exactly.
    expect(quantise(1.15, 100)).toBe(115);
  });

  test("values past a 32-bit integer are held at its ends", () => {
    expect(quantise(1e30, 100)).toBe(2_147_483_647);
    expect(quantise(-1e30, 100)).toBe(-2_147_483_648);
    expect(quantise(Number.POSITIVE_INFINITY, 1)).toBe(2_147_483_647);
  });

  test("a value that is not a number cannot be quantised", () => {
    expect(() => quantise(Number.NaN, 100)).toThrow(UnwritableStrokeError);
  });
});

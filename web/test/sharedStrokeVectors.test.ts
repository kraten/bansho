import { describe, expect, test } from "vitest";
import {
  ANGLE_STEPS,
  MalformedStrokeError,
  POSITION_STEPS,
  PRESSURE_STEPS,
  decodeStroke,
  encodeStroke,
  fromHex,
  quantise,
  toHex,
} from "../src/model/strokeCodec";
import { INPUT_TOOLS, strokePoints, type InputTool } from "../src/model/strokePoints";
import { strokeFixtures, type FixtureSample } from "./sharedFixtures";

/**
 * The stroke vectors in `docs/spec/fixtures/strokes.json`, which the Android
 * and the iPhone and iPad apps check too. Android is the reference: when a
 * case fails here, this codec is wrong, not the file.
 */
const vectors = strokeFixtures();

function tool(name: string): InputTool {
  const found = INPUT_TOOLS.find((candidate) => candidate === name);
  if (!found) throw new Error(`unknown tool in the fixtures: ${name}`);
  return found;
}

/** A value as the test compares it: in whole steps of its channel, as the fixtures ask. */
function steps(value: number, channelSteps: number): number {
  return quantise(value, channelSteps);
}

describe("shared stroke vectors", () => {
  test("the file is the stroke format, version 1", () => {
    expect(vectors.format).toBe("stroke");
    expect(vectors.version).toBe(1);
    expect(vectors.valid.length).toBeGreaterThan(0);
    expect(vectors.invalid.length).toBeGreaterThan(0);
  });

  test.each(vectors.valid)("reads $name to its samples", (vector) => {
    const read = decodeStroke(fromHex(vector.hex));
    expect(read.x.length).toBe(vector.samples.length);
    expect(read.tool).toBe(tool(vector.tool));
    vector.samples.forEach((sample, i) => {
      const at = `sample ${i}`;
      expect(steps(read.x[i]!, POSITION_STEPS), `${at} x`).toBe(steps(sample.x, POSITION_STEPS));
      expect(steps(read.y[i]!, POSITION_STEPS), `${at} y`).toBe(steps(sample.y, POSITION_STEPS));
      expect(read.t[i], `${at} t`).toBe(sample.t);
      if (sample.pressure !== undefined) {
        const clamped = Math.min(Math.max(sample.pressure, 0), 1);
        expect(steps(read.pressure![i]!, PRESSURE_STEPS), `${at} pressure`).toBe(steps(clamped, PRESSURE_STEPS));
      }
      if (sample.tilt !== undefined) {
        expect(steps(read.tilt![i]!, ANGLE_STEPS), `${at} tilt`).toBe(steps(sample.tilt, ANGLE_STEPS));
      }
      if (sample.orientation !== undefined) {
        expect(steps(read.orientation![i]!, ANGLE_STEPS), `${at} orientation`).toBe(
          steps(sample.orientation, ANGLE_STEPS),
        );
      }
    });
  });

  test.each(vectors.valid)("writes $name to exactly its bytes", (vector) => {
    const samples = vector.samples;
    const has = (key: keyof FixtureSample) => samples.length > 0 && samples.every((sample) => sample[key] !== undefined);
    const points = strokePoints(samples, tool(vector.tool), {
      pressure: has("pressure"),
      tilt: has("tilt"),
      orientation: has("orientation"),
    });
    expect(toHex(encodeStroke(points))).toBe(vector.hex);
  });

  test.each(vectors.invalid)("refuses $name ($why)", (vector) => {
    expect(() => decodeStroke(fromHex(vector.hex))).toThrow(MalformedStrokeError);
  });
});

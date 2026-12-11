import { existsSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

/** The shared vectors in `docs/spec/fixtures`, found by walking up from this file, as the Android and Swift tests find them. */
export function readSharedFixture(name: string): string {
  let directory = dirname(fileURLToPath(import.meta.url));
  for (;;) {
    const file = join(directory, "docs", "spec", "fixtures", name);
    if (existsSync(file)) return readFileSync(file, "utf8");
    const parent = dirname(directory);
    if (parent === directory) throw new Error(`docs/spec/fixtures/${name} was not found above this test`);
    directory = parent;
  }
}

export interface FixtureSample {
  x: number;
  y: number;
  t: number;
  pressure?: number;
  tilt?: number;
  orientation?: number;
}

export interface StrokeFixtures {
  format: string;
  version: number;
  valid: { name: string; tool: string; hex: string; samples: FixtureSample[] }[];
  invalid: { name: string; hex: string; why: string }[];
}

export function strokeFixtures(): StrokeFixtures {
  return JSON.parse(readSharedFixture("strokes.json")) as StrokeFixtures;
}

import { existsSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, test } from "vitest";
import { ICONS } from "../src/ui/icons";

const KOTLIN = join("android", "app", "src", "main", "kotlin", "app", "bansho", "ui", "icons", "BanshoIcons.kt");

/** Android's icon source, found by walking up from this file to the repository. */
function androidIcons(): string {
  let directory = dirname(fileURLToPath(import.meta.url));
  for (;;) {
    const file = join(directory, KOTLIN);
    if (existsSync(file)) return readFileSync(file, "utf8");
    const parent = dirname(directory);
    if (parent === directory) throw new Error(`${KOTLIN} was not found above this test`);
    directory = parent;
  }
}

const SOURCE = androidIcons();

/** The names Android gives its icons, as in `val Back = icon("Back")`. */
const NAMES = [...SOURCE.matchAll(/val (\w+) = icon\("\1"\)/g)].map(([, name = ""]) => name);

/** How many numbers each SVG path command takes. */
const ARGUMENTS: Record<string, number> = { M: 2, L: 2, H: 1, V: 1, C: 6, S: 4, Q: 4, T: 2, A: 7, Z: 0 };
const NUMBER = /^[\s,]*(-?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?)/;

/** What is wrong with a path's data, or nothing when every command and number is valid SVG. */
function pathErrors(d: string): string[] {
  const errors: string[] = [];
  if (!/^\s*[Mm]/.test(d)) errors.push("does not start with a move");
  const segments = [...d.matchAll(/([A-Za-z])([^A-Za-z]*)/g)];
  if (segments.map((segment) => segment[0]).join("") !== d.trimStart()) errors.push("has text outside its commands");
  for (const [, command = "", rest = ""] of segments) {
    const count = ARGUMENTS[command.toUpperCase()];
    if (count === undefined) {
      errors.push(`has an unknown command ${command}`);
      continue;
    }
    const numbers: string[] = [];
    let text = rest;
    for (let match = NUMBER.exec(text); match; match = NUMBER.exec(text)) {
      numbers.push(match[1] ?? "");
      text = text.slice(match[0].length);
    }
    if (text.trim() !== "") errors.push(`${command} is followed by ${JSON.stringify(text.trim())}, not a number`);
    if (count === 0 ? numbers.length > 0 : numbers.length === 0 || numbers.length % count !== 0) {
      errors.push(`${command} has ${numbers.length} numbers`);
    }
    if (command.toUpperCase() === "A") {
      for (let at = 0; at + 7 <= numbers.length; at += 7) {
        const [rx = "", ry = "", , large = "", sweep = ""] = numbers.slice(at, at + 7);
        if (Number(rx) < 0 || Number(ry) < 0) errors.push(`${command} has a negative radius`);
        if (!/^[01]$/.test(large) || !/^[01]$/.test(sweep)) errors.push(`${command} has flags ${large} ${sweep}`);
      }
    }
  }
  return errors;
}

describe("icons", () => {
  test("every Android icon is read, each named as its field is", () => {
    expect(NAMES.length).toBeGreaterThan(0);
    expect(NAMES).toHaveLength(SOURCE.match(/= icon\(/g)?.length ?? 0);
  });

  test.each(NAMES)("Android's %s has a web icon", (name) => {
    const key = name.charAt(0).toLowerCase() + name.slice(1);
    expect(Object.keys(ICONS)).toContain(key);
  });

  test.each(Object.entries(ICONS))("%s is a 24 unit SVG whose paths all parse", (_, svg) => {
    expect(svg).toMatch(/^<svg [^>]*viewBox="0 0 24 24"[^>]*>.*<\/svg>$/);
    const paths = [...svg.matchAll(/<path d="([^"]*)"/g)].map(([, d = ""]) => d);
    expect(paths.length).toBeGreaterThan(0);
    expect(svg.match(/<path /g)).toHaveLength(paths.length);
    for (const d of paths) expect(pathErrors(d), d).toEqual([]);
  });

  test("the path check refuses what is not path data", () => {
    expect(pathErrors("M1 2L3 4Z")).toEqual([]);
    expect(pathErrors("M1 2a1 1 0 1 1 2 0Z")).toEqual([]);
    expect(pathErrors("L1 2")).not.toEqual([]);
    expect(pathErrors("M1 2L3")).not.toEqual([]);
    expect(pathErrors("M1 2LNaN 4")).not.toEqual([]);
    expect(pathErrors("M1 2A1 1 0 2 1 3 4")).not.toEqual([]);
    expect(pathErrors("M1 2X3 4")).not.toEqual([]);
    expect(pathErrors("M1 2Z5")).not.toEqual([]);
  });
});

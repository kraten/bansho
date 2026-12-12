/*
 * The settings that sync, written as Android's `SettingsStore` writes them,
 * so a pen chosen on the web is the same pen on the tablet.
 */

import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { DEFAULTS, defaultTools, loadStoredTools } from "../src/app/tools";
import { loadPrefs } from "../src/library/prefs";
import { applySynced, decodeLook, decodePreset, encodeLook, encodePreset, kotlinFloat, seedValues, syncedValues } from "../src/sync/settings";

class MemoryStorage {
  private readonly items = new Map<string, string>();
  getItem(key: string): string | null {
    return this.items.get(key) ?? null;
  }
  setItem(key: string, value: string): void {
    this.items.set(key, value);
  }
  removeItem(key: string): void {
    this.items.delete(key);
  }
}

beforeEach(() => vi.stubGlobal("localStorage", new MemoryStorage()));
afterEach(() => vi.unstubAllGlobals());

/** The pen preset in Android's shared fixture store: its own defaults. */
const ANDROID_PEN = "ffc2382e,ffe2742b,fff2c94c,ff1f7a54,ff27479b,ff6e52df,ffcf4a8f,ff929292,ff1c2120,ffffffff|8|0.6,1.0,1.4,2.0,2.8,4.0|2";

describe("settings that sync", () => {
  test("numbers are written as Kotlin writes a Float", () => {
    expect([1, 1.4, 0.6, 12, 2.8, 0.3, 40].map(kotlinFloat)).toEqual(["1.0", "1.4", "0.6", "12.0", "2.8", "0.3", "40.0"]);
  });

  test("a preset is written as Android writes it, and read back", () => {
    expect(encodePreset(DEFAULTS.PEN)).toBe(ANDROID_PEN);
    expect(decodePreset(ANDROID_PEN, DEFAULTS.PEN)).toEqual({ ...DEFAULTS.PEN, colors: [...DEFAULTS.PEN.colors], sizes: [...DEFAULTS.PEN.sizes] });
    // Anything not as expected is not read: the wrong count, a size no brush has, words.
    expect(decodePreset("ff000000|0|1.0|0", DEFAULTS.PEN)).toBeNull();
    expect(decodePreset(ANDROID_PEN.replace("4.0|2", "99.0|2"), DEFAULTS.PEN)).toBeNull();
    expect(decodePreset("x|y|z|w", DEFAULTS.PEN)).toBeNull();
  });

  test("a shape's look is written as Android writes it", () => {
    expect(encodeLook(DEFAULTS.SHAPE_LOOK)).toBe("0|0|0|1|1|100");
    expect(decodeLook("ffffc9c9|1|2|2|0|80", DEFAULTS.SHAPE_LOOK)).toMatchObject({
      fillColor: 0xffffc9c9,
      fillStyle: "hachure",
      strokeStyle: "dotted",
      roughness: 2,
      roundEdges: false,
      opacity: 80,
    });
    expect(decodeLook("1|2|3", DEFAULTS.SHAPE_LOOK)).toBeNull();
  });

  test("a browser that chose nothing seeds nothing", () => {
    expect(seedValues().size).toBe(0);
    // The rectangle is Android's shape 3.
    expect(defaultTools().shapeKind).toBe("rectangle");
    expect(syncedValues().get("tools.shapeKind")).toBe("3");
  });

  test("settings from Android are put in force, and a deleted one goes back to its default", () => {
    applySynced(
      new Map<string, string | null>([
        ["tools.pen", ANDROID_PEN.replace("|8|", "|4|")],
        ["tools.shapeKind", "4"],
        ["tools.arrowKind", "2,3,2"],
        ["tools.eraserMode", "precise"],
        ["tools.fingers", "navigate"],
        ["library.sort", "name"],
        ["library.newPaper", "grid"],
        ["library.newLetter", "true"],
        ["library.newCover", "5"],
      ]),
    );
    const tools = loadStoredTools();
    expect(tools.pen.colorIndex).toBe(4);
    expect(tools.shapeKind).toBe("ellipse");
    expect([tools.arrowType, tools.arrowStart, tools.arrowEnd]).toEqual(["elbow", "dot", "triangle"]);
    expect(tools.eraserMode).toBe("precise");
    expect(tools.fingerMode).toBe("navigate");
    expect(loadPrefs()).toMatchObject({ sort: "name", paper: { template: "grid" }, letterSize: true, cover: 5 });

    applySynced(new Map([["tools.fingers", null], ["library.sort", null]]));
    expect(loadStoredTools().fingerMode).toBe("auto");
    expect(loadPrefs().sort).toBe("recent");
    expect(seedValues().get("tools.shapeKind")).toBe("4");
  });
});

import { describe, expect, test } from "vitest";
import { FIRST_KEY, isValidKey, keyAfter, keyBefore, keyBetween } from "../src/model/orderKey";

// Ported from Android's OrderKeyAndClockTest, the order key half.
describe("order keys", () => {
  test("appending keeps keys short and ascending", () => {
    let key = FIRST_KEY;
    const keys = [key];
    for (let i = 0; i < 2_000; i++) {
      key = keyAfter(key);
      keys.push(key);
    }
    expect(keys).toEqual([...keys].sort());
    expect(new Set(keys).size).toBe(keys.length);
    expect(Math.max(...keys.map((k) => k.length))).toBe(4);
  });

  test("prepending keeps keys short and descending", () => {
    let key = FIRST_KEY;
    const keys = [key];
    for (let i = 0; i < 2_000; i++) {
      key = keyBefore(key);
      keys.push(key);
    }
    const ascending = [...keys].reverse();
    expect(ascending).toEqual([...ascending].sort());
    expect(Math.max(...keys.map((k) => k.length))).toBe(4);
  });

  test("between produces a key strictly inside the two neighbours", () => {
    const a = FIRST_KEY;
    const b = keyAfter(a);
    const mid = keyBetween(a, b);
    expect(mid > a).toBe(true);
    expect(mid < b).toBe(true);
    expect(isValidKey(mid)).toBe(true);
  });

  test("repeated insertion at the same spot never runs out of room", () => {
    const low = FIRST_KEY;
    let high = keyAfter(low);
    for (let i = 0; i < 300; i++) {
      const mid = keyBetween(low, high);
      expect(mid > low).toBe(true);
      expect(mid < high).toBe(true);
      high = mid;
    }
    let floor = low;
    const ceiling = keyAfter(low);
    for (let i = 0; i < 300; i++) {
      const mid = keyBetween(floor, ceiling);
      expect(mid > floor).toBe(true);
      expect(mid < ceiling).toBe(true);
      floor = mid;
    }
  });

  test("appending after an inserted key steps the counter instead of growing", () => {
    const a = FIRST_KEY;
    const inserted = keyBetween(a, keyAfter(a));
    const next = keyAfter(inserted);
    expect(next > inserted).toBe(true);
    expect(next.length).toBe(4);
  });

  test("open ended bounds work on both sides", () => {
    const first = keyBetween(null, null);
    expect(keyBetween(null, first) < first).toBe(true);
    expect(keyBetween(first, null) > first).toBe(true);
    expect(keyAfter(null)).toBe(FIRST_KEY);
    expect(keyBefore(null)).toBe(FIRST_KEY);
  });

  test("between refuses bounds in the wrong order", () => {
    expect(() => keyBetween("b", "a")).toThrow(RangeError);
    expect(() => keyBetween("a", "a")).toThrow(RangeError);
  });

  test("validity only admits the key alphabet", () => {
    expect(isValidKey("V000")).toBe(true);
    expect(isValidKey("")).toBe(false);
    expect(isValidKey("V0-0")).toBe(false);
  });

  test("the first key is Android's", () => {
    // 62^4 / 2 = 7,388,168, which is "V000" in base 62.
    expect(FIRST_KEY).toBe("V000");
  });
});

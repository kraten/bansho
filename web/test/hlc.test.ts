import { describe, expect, test } from "vitest";
import { HlcClock, parseStamp, stampText } from "../src/model/hlc";

// Ported from Android's OrderKeyAndClockTest, the clock half.
describe("hybrid logical clock", () => {
  test("stamps always increase even when time stands still", () => {
    const clock = new HlcClock(0n, () => 1_000);
    const stamps = Array.from({ length: 1_000 }, () => clock.tick());
    for (let i = 1; i < stamps.length; i++) expect(stamps[i]! > stamps[i - 1]!).toBe(true);
    expect(HlcClock.millisOf(stamps[0]!)).toBe(1_000);
  });

  test("survives the wall clock going backwards", () => {
    let now = 5_000;
    const clock = new HlcClock(0n, () => now);
    const before = clock.tick();
    now = 1_000;
    const after = clock.tick();
    expect(after > before).toBe(true);
  });

  test("moves past a stamp observed from another device", () => {
    const clock = new HlcClock(0n, () => 1_000);
    const remote = HlcClock.pack(9_000, 7);
    clock.observe(remote);
    expect(clock.tick() > remote).toBe(true);
    expect(clock.latest > remote).toBe(true);
  });

  test("resumes from a kept stamp", () => {
    const kept = HlcClock.pack(50_000, 3);
    const clock = new HlcClock(kept, () => 10);
    expect(clock.tick() > kept).toBe(true);
  });

  test("packing round trips and a full counter carries into time", () => {
    const stamp = HlcClock.pack(123_456, 42);
    expect(HlcClock.millisOf(stamp)).toBe(123_456);
    expect(HlcClock.counterOf(stamp)).toBe(42);

    const clock = new HlcClock(HlcClock.pack(2_000, 0xffff), () => 0);
    const next = clock.tick();
    expect(HlcClock.millisOf(next)).toBe(2_001);
    expect(HlcClock.counterOf(next)).toBe(0);
  });

  test("today's stamps need all 64 bits, and survive their text", () => {
    const clock = new HlcClock(0n, () => Date.UTC(2026, 11, 12));
    const stamp = clock.tick();
    expect(stamp > BigInt(Number.MAX_SAFE_INTEGER)).toBe(true);
    expect(parseStamp(stampText(stamp))).toBe(stamp);
    expect(parseStamp("not a stamp")).toBe(0n);
  });
});

import { describe, expect, test } from "vitest";
import { Camera, PAGE_GAP, PageLayout } from "../src/app/layout";

const a4 = { width: 595, height: 842 };
const landscape = { width: 842, height: 595 };

describe("pages laid out down the screen", () => {
  const layout = new PageLayout([a4, landscape, a4]);

  test("stand one under the other, a gap between, centred on the middle", () => {
    expect(layout.top(0)).toBe(0);
    expect(layout.top(1)).toBe(842 + PAGE_GAP);
    expect(layout.top(2)).toBe(842 + PAGE_GAP + 595 + PAGE_GAP);
    expect(layout.left(0)).toBe(-595 / 2);
    expect(layout.left(1)).toBe(-842 / 2);
    expect(layout.bounds).toEqual({ left: -421, top: 0, right: 421, bottom: 842 * 2 + 595 + PAGE_GAP * 2 });
  });

  test("find the page under a point, and the nearest one beside the pages", () => {
    expect(layout.pageAt(0, 10)).toBe(0);
    expect(layout.pageAt(0, 842 + 5)).toBe(-1);
    expect(layout.pageAt(400, 10)).toBe(-1);
    expect(layout.pageAt(400, 900)).toBe(1);
    expect(layout.nearestPageAt(0, 842 + 4)).toBe(0);
    expect(layout.nearestPageAt(0, 842 + 12)).toBe(1);
    expect(layout.visiblePages(800, 900)).toEqual({ first: 0, last: 1 });
    expect(layout.visiblePages(-100, -10)).toBeNull();
  });
});

describe("pages laid out across", () => {
  const layout = new PageLayout([a4, landscape], true);

  test("stand side by side, each centred on the tallest", () => {
    expect(layout.left(0)).toBe(0);
    expect(layout.left(1)).toBe(595 + PAGE_GAP);
    expect(layout.top(0)).toBe(0);
    expect(layout.top(1)).toBe((842 - 595) / 2);
    expect(layout.nearestPageAt(600, 0)).toBe(0);
    expect(layout.nearestPageAt(605, 0)).toBe(1);
  });
});

describe("the view onto the pages", () => {
  test("fits a page's width between the edges", () => {
    expect(Camera.fitWidthScale(595, 1280, 16)).toBeCloseTo((1280 - 32) / 595);
  });

  test("zooms about a point that stays where it is", () => {
    const zoomed = new Camera(1, 10, 20).zoomedTo(2, 110, 120);
    expect(zoomed.toViewX(100)).toBeCloseTo(110);
    expect(zoomed.toViewY(100)).toBeCloseTo(120);
  });

  test("keeps the pages on screen: centred across, the first page resting under the bars", () => {
    const bounds = new PageLayout([a4]).bounds;
    const small = new Camera(0.5, 999, 999).clamped(bounds, 1280, 800, 84, 120, 16);
    expect(small.offsetX).toBe(640);
    expect(small.offsetY).toBe(84);
    const tall = new Camera(2, 0, 500).clamped(bounds, 1280, 800, 84, 120, 16);
    expect(tall.offsetY).toBe(84);
    const scrolled = new Camera(2, 0, -5000).clamped(bounds, 1280, 800, 84, 120, 16);
    expect(scrolled.offsetY).toBe(800 - 120 - 842 * 2);
  });
});

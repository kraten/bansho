import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { elementBounds } from "../src/ink/draw";
import { widthFactor } from "../src/model/brush";
import type { PageElement } from "../src/model/pageFile";
import { DONATE_AT, withDonations } from "../src/site/donate";
import { lineWidth, penStroke, writeLine } from "../src/site/hand";
import { merged } from "../src/site/library";
import { BLACK, BLUE, DAY, HAND, NIGHT, NOTES } from "../src/site/notes";
import { PLANT_PAGE } from "../src/site/pages";
import { A4 } from "../src/store/types";

/** The furthest anything reaches, to the left, to the right and downwards. */
function reach(elements: readonly PageElement[], width: number): { left: number; right: number; bottom: number } {
  const boxes = elements.map((element) => elementBounds(element, { pageWidth: width })).filter((box) => box !== null);
  expect(boxes.length).toBeGreaterThan(0);
  return {
    left: Math.min(...boxes.map((box) => box.left)),
    right: Math.max(...boxes.map((box) => box.right)),
    bottom: Math.max(...boxes.map((box) => box.bottom)),
  };
}

describe("the homepage's handwriting", () => {
  it("presses the pen just so hard that each point is as wide as asked", () => {
    const widths = [2, 3, 5, 8];
    const stroke = penStroke(
      widths.map((width, i) => ({ x: i * 20, y: 0, width })),
      BLUE,
    );
    const drawn = [...stroke.points.pressure!].map((pressure) => stroke.brush.size * widthFactor("pen", pressure));
    drawn.forEach((width, i) => expect(width).toBeCloseTo(widths[i]!, 1));
  });

  it("writes a line about as long as it was measured, the same way each time", () => {
    const style = { x: 100, y: 200, size: 40, color: BLACK, seed: 3 };
    const line = writeLine(HAND, "Sunday pancakes", style);
    const { left, right } = reach(line, 1000);
    expect(Math.abs(right - left - lineWidth(HAND, "Sunday pancakes", 40))).toBeLessThan(20);
    const again = writeLine(HAND, "Sunday pancakes", style);
    expect(again.map((stroke) => [...stroke.points.x])).toEqual(line.map((stroke) => [...stroke.points.x]));
  });
});

describe("the notes on the homepage", () => {
  it.each(Object.entries(NOTES))("%s stays on its sheet, by day and by night", (_name, { write }) => {
    for (const inks of [DAY, NIGHT]) {
      const { left, right, bottom } = reach(write(inks), A4.width);
      expect(left).toBeGreaterThan(0);
      expect(right).toBeLessThan(A4.width);
      expect(bottom).toBeLessThan(A4.height);
    }
  });
});

describe("the page in the homepage's notebook", () => {
  it("stays on its sheet, its last line too", () => {
    const { left, right, bottom } = reach([...PLANT_PAGE.drawn(), ...PLANT_PAGE.last()], A4.width);
    expect(left).toBeGreaterThan(0);
    expect(right).toBeLessThan(A4.width);
    expect(bottom).toBeLessThan(A4.height);
  });

  it("keeps the line Bansho writes while the visitor's own ink is being saved", () => {
    const [mine, taken, last] = ["mine", "taken", "last"].map((id) => ({ ...PLANT_PAGE.last()[0]!, id })) as [PageElement, PageElement, PageElement];
    const file = (elements: PageElement[]) => ({ ...A4, elements, unread: [] });
    const base = file([taken]);
    // The editor took one stroke away and added another, unaware of the last line.
    const kept = merged(file([taken, last]), file([mine]), base);
    expect(kept.elements.map(({ id }) => id)).toEqual(["last", "mine"]);
  });
});

describe("the parts of the site that ask for a donation", () => {
  const pages = ["index.html", "privacy/index.html"].map((name) => [name, readFileSync(new URL(`../${name}`, import.meta.url), "utf8")] as const);

  it.each(pages)("%s is whole without them while there is nowhere to donate", (_name, html) => {
    const without = withDonations(html, "");
    expect(without).not.toMatch(/donat|ko-fi/i);
    expect(without.match(/<(div|li|section|nav|dialog)\b/g)!.length).toBe(without.match(/<\/(div|li|section|nav|dialog)>/g)!.length);
    expect(without).toContain("Open Bansho");
  });

  it.each(pages)("%s leads each of them to the one address", (_name, html) => {
    const at = "https://ko-fi.com/someone";
    const asking = withDonations(html, at);
    expect(asking.split(`href="${at}"`).length - 1).toBe(html.split("%DONATE%").length - 1);
    expect(asking).not.toMatch(/%DONATE%|<!--/);
  });

  it("takes only a secure address, or none", () => {
    expect(() => withDonations("", "http://ko-fi.com/someone")).toThrow();
    expect(() => withDonations("", 'https://ko-fi.com/a" onclick="')).toThrow();
    expect(() => withDonations("", DONATE_AT)).not.toThrow();
  });
});

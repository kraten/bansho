/*
 * The same shopping list on a tablet and on a phone: what is ticked off on the
 * phone is, a moment later, ticked on the tablet. The screens are pictures of
 * the app; the ticks are its own ink, laid where the pictures have the list.
 */

import { drawStroke } from "../ink/draw";
import { whenCome } from "./arrive";
import { fitCanvas } from "./canvas";
import { begun } from "./hand";
import { DAY, tick } from "./notes";
import { during, ease, span } from "./turns";

/** The list on the page, in the page's points. `dev/pages.ts` writes it there, its boxes empty. */
export const SHOPPING = { x: 38, first: 84, apart: 25, size: 20, items: ["noodles, 2 nests", "chicken stock, 1 litre", "miso", "spring onions", "pork"] } as const;

/** How many of them turn out to be in the shop. */
const BOUGHT = 3;
const TICK_MILLIS = 340;
/** From the end of one tick to the next, and to the same one on the other screen. */
const APART_MILLIS = 700;
const LATER_MILLIS = 480;

/** Where a picture of the app has the page: its corner, and the size of a point, in the picture's own units. */
interface Place {
  readonly wide: number;
  readonly x: number;
  readonly y: number;
  readonly scale: number;
}
const TABLET: Place = { wide: 1120, x: 16, y: 84.3, scale: 1088 / 595 };
/** The phone has come closer, for the list to be read on it. */
const PHONE: Place = { wide: 412, x: 4.8, y: 133.6, scale: 1.352 };

/** Lays the ticks over a picture of the list, and gives back how to change how much of each is there. */
function ticks(screen: HTMLElement, { wide, x, y, scale }: Place): (row: number, much: number) => void {
  const canvas = document.createElement("canvas");
  canvas.setAttribute("aria-hidden", "true");
  screen.append(canvas);
  const strokes = Array.from({ length: BOUGHT }, (_, row) => tick(SHOPPING.x, SHOPPING.first + row * SHOPPING.apart, DAY, SHOPPING.size));
  const come = strokes.map(() => 1);
  const draw = (): void => {
    const width = canvas.clientWidth;
    const ctx = width > 0 ? fitCanvas(canvas, width, canvas.clientHeight) : null;
    if (!ctx) return;
    ctx.scale(width / wide, width / wide);
    ctx.translate(x, y);
    ctx.scale(scale, scale);
    strokes.forEach((stroke, row) => {
      const count = Math.round(stroke.points.x.length * come[row]!);
      if (count > 1) drawStroke(ctx, begun(stroke, count));
    });
  };
  new ResizeObserver(draw).observe(canvas);
  return (row, much) => {
    if (come[row] === much) return;
    come[row] = much;
    draw();
  };
}

export function mountSync(screens: HTMLElement): void {
  const tablet = ticks(screens.querySelector(".tablet:not(.tablet--phone)")!, TABLET);
  const phone = ticks(screens.querySelector(".tablet--phone")!, PHONE);
  const rows = Array.from({ length: BOUGHT }, (_, row) => row);
  const each = TICK_MILLIS + APART_MILLIS;
  const whole = each * BOUGHT + LATER_MILLIS;
  whenCome(
    screens,
    () => rows.forEach((row) => (tablet(row, 0), phone(row, 0))),
    () =>
      during(whole, (t) =>
        rows.forEach((row) => {
          const since = t * whole - row * each;
          phone(row, ease(span(since, 0, TICK_MILLIS)));
          // Ink from another device arrives whole.
          tablet(row, since >= TICK_MILLIS + LATER_MILLIS ? 1 : 0);
        }),
      ),
  );
}

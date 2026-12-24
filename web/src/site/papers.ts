/*
 * The card that shows the five papers: one sheet, drawn by the app's own
 * painters, and a choice of what is printed on it. A new sheet slides in over
 * the old one, and its note is written on it.
 */

import { drawElement } from "../ink/draw";
import { drawPaper } from "../ink/paper";
import { A4, type PaperTemplate } from "../store/types";
import { fitCanvas, reducedMotion } from "./canvas";
import { begun } from "./hand";
import { DAY, PAGES } from "./notes";
import { mountSegments } from "./segments";
import { during, ease, span, type Turn } from "./turns";

const PAPERS: readonly { paper: PaperTemplate; name: string }[] = [
  { paper: "ruled", name: "Lines" },
  { paper: "grid", name: "Squares" },
  { paper: "dots", name: "Dots" },
  { paper: "cornell", name: "Study" },
  { paper: "blank", name: "Blank" },
];

/** How long the new sheet slides, when the pen comes down on it, and when the last word is written. */
const SLIDE_MILLIS = 640;
const PEN_MILLIS = 420;
const WHOLE_MILLIS = 2300;

export function mountPapers(card: HTMLElement): Turn {
  const canvas = card.querySelector("canvas")!;
  /** The sheet that is leaving, and the one that comes, with what is written on it so far. */
  const [old, sheet] = [document.createElement("canvas"), document.createElement("canvas")];
  let chosen = 0;
  let taken = false;
  let moving: ReturnType<typeof during> | null = null;

  const blank = (on: HTMLCanvasElement): CanvasRenderingContext2D | null => {
    const width = canvas.clientWidth;
    const ctx = width > 0 ? fitCanvas(on, width, canvas.clientHeight) : null;
    ctx?.scale(width / A4.width, width / A4.width);
    return ctx;
  };

  /** The chosen sheet with all its words, at once. */
  const draw = (): void => {
    moving?.stop();
    moving = null;
    const ctx = blank(canvas);
    if (!ctx) return;
    const { paper } = PAPERS[chosen]!;
    drawPaper(ctx, { ...A4, paper, tone: "white" });
    for (const element of PAGES[paper](DAY)) drawElement(ctx, element, { pageWidth: A4.width });
  };

  const turn = (): Promise<void> => {
    moving?.stop();
    old.width = canvas.width;
    old.height = canvas.height;
    old.getContext("2d")?.drawImage(canvas, 0, 0);
    const [under, over] = [blank(sheet), blank(canvas)];
    if (!under || !over) return Promise.resolve();
    const { paper } = PAPERS[chosen]!;
    drawPaper(under, { ...A4, paper, tone: "white" });
    // Only what the sheet shows is written; the rest of the page lies below its edge.
    const elements = PAGES[paper](DAY);
    const lengths = elements.map((element) => (element.type === "stroke" ? element.points.x.length + 6 : 60));
    const whole = lengths.reduce((sum, length) => sum + length, 0);
    let done = 0;

    moving = during(WHOLE_MILLIS, (t) => {
      const now = t * WHOLE_MILLIS;
      let come = t === 1 ? whole : span(now, PEN_MILLIS, WHOLE_MILLIS) * whole;
      let at = 0;
      while (at < elements.length && come >= lengths[at]!) come -= lengths[at++]!;
      for (; done < at; done++) drawElement(under, elements[done]!, { pageWidth: A4.width });

      const slid = ease(span(now, 0, SLIDE_MILLIS));
      over.save();
      over.setTransform(1, 0, 0, 1, 0, 0);
      over.clearRect(0, 0, canvas.width, canvas.height);
      const left = Math.round((1 - slid) * canvas.width);
      if (left > 0) {
        over.drawImage(old, -Math.round(slid * canvas.width * 0.28), 0);
        // The new sheet's edge, a little shade on the one beneath.
        const deep = canvas.width * 0.035;
        const shade = over.createLinearGradient(left - deep, 0, left, 0);
        shade.addColorStop(0, "rgb(24 62 98 / 0)");
        shade.addColorStop(1, "rgb(24 62 98 / 0.16)");
        over.fillStyle = shade;
        over.fillRect(left - deep, 0, deep, canvas.height);
      }
      over.drawImage(sheet, left, 0);
      over.restore();
      const next = elements[at];
      if (next?.type === "stroke" && come > 1) {
        over.save();
        over.translate((left * A4.width) / canvas.width, 0);
        drawElement(over, begun(next, Math.min(Math.ceil(come), next.points.x.length)), { pageWidth: A4.width });
        over.restore();
      }
    });
    return moving.done;
  };

  const go = mountSegments(
    card.querySelector<HTMLElement>(".segments")!,
    "What is printed on the paper",
    PAPERS.map(({ name }) => name),
    chosen,
    (index, byHand) => {
      if (byHand) taken = true;
      if (index === chosen && byHand) return;
      chosen = index;
      if (byHand) void (reducedMotion() ? draw() : turn());
    },
  );
  new ResizeObserver(draw).observe(canvas);
  return {
    card,
    play: () => {
      if (taken) return null;
      go((chosen + 1) % PAPERS.length);
      return turn();
    },
  };
}

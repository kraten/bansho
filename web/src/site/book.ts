/*
 * The notebook the homepage hands its visitor: the app's own editor, whole
 * and working, on a page kept in memory. Loaded as the visitor comes near it,
 * over a picture of the same thing.
 */

import { EditorScreen, type EditorScreenActions } from "../app/editorScreen";
import { forgetSettings } from "../app/storage";
import { setBlobSource } from "../ink/pictures";
import { closeAllPopups } from "../tray";
import { pencilArt } from "../tray/art";
import { css, reducedMotion } from "./canvas";
import { begun } from "./hand";
import { HomeNotebook, NOTEBOOK_ID, PAGE_ID } from "./library";
import { PLANT_PAGE } from "./pages";

/** How long Bansho takes over the line it writes at the end of the page, and the pause before it begins. */
const WRITING_MILLIS = 2600;
const PAUSE_MILLIS = 900;
/** The time between two looks at the line: as often as a hand needs to look alive. */
const STEP_MILLIS = 30;

/** The pen that writes it: the tray's own, whole, with the end the tray never shows. */
function pen(ink: string): HTMLElement {
  const holder = document.createElement("div");
  holder.className = "live-pen";
  holder.setAttribute("aria-hidden", "true");
  holder.innerHTML = pencilArt(ink);
  const drawing = holder.querySelector("svg")!;
  drawing.setAttribute("viewBox", "0 0 36 150");
  drawing.removeAttribute("width");
  drawing.removeAttribute("height");
  const end = [
    `<path d="M8 106.4H27.03V128H8Z" fill="${ink}"/>`,
    `<path d="M17.52 106.4H22.75V128H17.52Z" fill-opacity=".1"/><path d="M22.75 106.4H27.03V128H22.75Z" fill-opacity=".2"/><path d="M8 106.4H12.28V128H8Z" fill="#fff" fill-opacity=".1"/>`,
    `<path d="M8 128H27.03V139Q27.03 146 17.52 146Q8 146 8 139Z" fill="#f1f1f1"/><path d="M22.75 128H27.03V139Q27.03 143.6 22.75 145.3Z" fill-opacity=".12"/>`,
  ].join("");
  drawing.insertAdjacentHTML("beforeend", end);
  return holder;
}

export class Book {
  private readonly store = new HomeNotebook();
  private readonly screen: EditorScreen;
  private written = false;
  private stop: (() => void) | null = null;
  private waiting = 0;

  /** `listening` says whether keys are the notebook's just now. */
  constructor(private readonly holder: HTMLElement, listening: () => boolean) {
    // The pens here are nobody's but this page's.
    forgetSettings();
    setBlobSource((hash) => this.store.blob(hash));
    if (reducedMotion()) {
      this.written = true;
      this.store.write(PAGE_ID, PLANT_PAGE.last());
    }
    // The homepage says to write on it, so the pen is in hand already.
    const actions: EditorScreenActions = { back: () => location.assign("/app/"), pageShown: () => undefined, listening, holding: "pen" };
    this.screen = new EditorScreen(holder, this.store, NOTEBOOK_ID, actions, 0, this.store.arrivals);
    // A wheel over the notebook moves the homepage on, as everywhere else on it; with Ctrl, or two fingers pinching, it is the notebook's.
    holder.addEventListener(
      "wheel",
      (event) => {
        if (!event.ctrlKey && !event.metaKey) event.stopPropagation();
      },
      { capture: true, passive: true },
    );
    // Whoever takes up the pen has the page to themself.
    holder.addEventListener("pointerdown", () => this.finish(), { capture: true });
    window.addEventListener("scroll", () => closeAllPopups(), { passive: true });
    new IntersectionObserver(
      ([entry]) => {
        window.clearTimeout(this.waiting);
        if (!entry?.isIntersecting || this.written) return;
        this.waiting = window.setTimeout(() => document.visibilityState === "visible" && this.write(), PAUSE_MILLIS);
      },
      { threshold: 0.6 },
    ).observe(holder);
  }

  /** The line being written, all at once. */
  private finish(): void {
    window.clearTimeout(this.waiting);
    this.stop?.();
  }

  private write(): void {
    if (this.written) return;
    this.written = true;
    const strokes = PLANT_PAGE.last();
    const lengths = strokes.map((stroke) => stroke.points.x.length + 5);
    const whole = lengths.reduce((sum, length) => sum + length, 0);
    const holding = pen(css(strokes[0]!.brush.colorArgb));
    this.holder.append(holding);

    let done = 0;
    let frame = 0;
    let last = 0;
    const start = performance.now();
    this.stop = () => {
      cancelAnimationFrame(frame);
      this.stop = null;
      this.store.write(PAGE_ID, strokes.slice(done));
      holding.dataset.lifted = "";
      window.setTimeout(() => holding.remove(), 420);
    };
    const step = (now: number): void => {
      frame = requestAnimationFrame(step);
      if (now - last < STEP_MILLIS) return;
      last = now;
      let come = ((now - start) / WRITING_MILLIS) * whole;
      if (come >= whole) {
        this.stop?.();
        return;
      }
      let at = 0;
      while (come > lengths[at]!) come -= lengths[at++]!;
      const stroke = strokes[at]!;
      const count = Math.max(1, Math.min(Math.ceil(come), stroke.points.x.length));
      this.store.write(PAGE_ID, [...strokes.slice(done, at), ...(count > 1 ? [begun(stroke, count)] : [])]);
      done = at;
      const place = this.screen.placeOf(PAGE_ID, stroke.points.x[count - 1]!, stroke.points.y[count - 1]!);
      if (!place) return;
      holding.style.translate = `${place.x}px ${place.y}px`;
      holding.style.setProperty("--pen", String(Math.max(0.75, Math.min(1.5, place.scale * 0.72))));
    };
    frame = requestAnimationFrame(step);
  }
}

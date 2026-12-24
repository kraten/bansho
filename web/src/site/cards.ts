/*
 * The cards that show what the notebook can do, each with the app's own
 * strokes, shapes and stickers: a week's plan with something circled and
 * moved, a page of stickers to push about, and a drawing as neat or as loose
 * as asked. Each gives back its turn (`turns.ts`).
 */

import { Animated, spring } from "../library/motion";
import { drawElement } from "../ink/draw";
import { drawPaper } from "../ink/paper";
import type { PageElement } from "../model/pageFile";
import { vectorStyle } from "../model/vector";
import { placedStickerSize, stickerUrl } from "../stickers/shelf";
import { fitCanvas, reducedMotion } from "./canvas";
import { arrow, BLACK, BLUE, DAY, GREEN, highlight, RED, say, shape, type Point } from "./notes";
import { mountSegments } from "./segments";
import { during, ease, span, type Turn } from "./turns";

// ---- Circled and moved ------------------------------------------------------------------------------

/** The app's own lasso, and the frame round what it has picked. */
const LASSO = "#2F6FED";
/** The planner's width, in page points. It is as long as its sheet shows. */
const PLAN = { width: 420 } as const;
/** A day has three of the paper's lines, and is written on the last of them. */
const ROW = 72;
const FIRST = 72 + 24 - 4;
const RIGHT = 132;

/** The loop round the words, a little open and uneven as a hand draws it. */
const LOOP: readonly Point[] = Array.from({ length: 60 }, (_, i) => {
  const turn = -2.3 + (i / 59) * 6.1;
  const wide = 1 + 0.04 * Math.sin(turn * 3);
  return [214 + 92 * wide * Math.cos(turn), FIRST + ROW - 8 + 33 * (1 + 0.05 * Math.sin(turn * 2 + 1)) * Math.sin(turn)];
});

/** One turn: circled, carried to the other day, and let go. */
const CARRY_MILLIS = 3400;

export function mountPlanner(card: HTMLElement): Turn {
  const canvas = card.querySelector("canvas")!;
  const y = (row: number): number => FIRST + row * ROW;
  const page: PageElement[] = [
    ...say("Mon", 34, y(0), 34, BLUE, 2),
    ...say("swim at 7", RIGHT, y(0), 34, BLACK, 3),
    ...say("Tue", 34, y(1), 34, BLUE, 4),
    ...say("Wed", 34, y(2), 34, BLUE, 5),
    ...say("Thu", 34, y(3), 34, BLUE, 6),
    ...say("call Grandma", RIGHT, y(3), 34, BLACK, 7),
  ];
  const moved: PageElement[] = [highlight(128, 304, y(1) - 9, 30, DAY.yellow), ...say("film night!", RIGHT, y(1), 34, RED, 8)];
  /** Whether it is on Wednesday already, and how far into the turn it is. */
  let back = false;
  // Still, it is shown circled: the picture says it without moving.
  let now = 1150;

  const draw = (): void => {
    const width = canvas.clientWidth;
    const ctx = width > 0 ? fitCanvas(canvas, width, canvas.clientHeight) : null;
    if (!ctx) return;
    ctx.scale(width / PLAN.width, width / PLAN.width);
    drawPaper(ctx, { width: PLAN.width, height: (canvas.clientHeight * PLAN.width) / width, paper: "ruled", tone: "white" });
    for (const element of page) drawElement(ctx, element, { pageWidth: PLAN.width });

    const loop = ease(span(now, 150, 1100));
    const held = now > 1200 && now < 2900;
    const carried = ease(span(now, 1450, 2450));
    const from = back ? ROW : 0;

    ctx.save();
    ctx.translate(0, ROW * (back ? 1 - carried : carried));
    for (const element of moved) drawElement(ctx, element, { pageWidth: PLAN.width });
    if (held) {
      ctx.strokeStyle = LASSO;
      ctx.fillStyle = "#fff";
      ctx.lineWidth = 1.6;
      const [left, top, right, bottom] = [118, FIRST + ROW - 40, 316, FIRST + ROW + 20];
      ctx.strokeRect(left, top, right - left, bottom - top);
      for (const [cx, cy] of [[left, top], [right, top], [left, bottom], [right, bottom]] as const) {
        ctx.beginPath();
        ctx.arc(cx, cy, 5, 0, 2 * Math.PI);
        ctx.fill();
        ctx.stroke();
      }
    }
    ctx.restore();
    if (loop > 0 && now <= 1200) {
      ctx.save();
      ctx.translate(0, from);
      ctx.beginPath();
      LOOP.slice(0, Math.max(2, Math.round(LOOP.length * loop))).forEach(([px, py], i) => (i === 0 ? ctx.moveTo(px, py) : ctx.lineTo(px, py)));
      ctx.lineWidth = 2;
      ctx.lineCap = "round";
      ctx.lineJoin = "round";
      ctx.setLineDash([7, 6]);
      ctx.strokeStyle = LASSO;
      ctx.stroke();
      ctx.restore();
    }
  };
  new ResizeObserver(draw).observe(canvas);
  return {
    card,
    play: async () => {
      await during(CARRY_MILLIS, (t) => {
        now = t * CARRY_MILLIS;
        draw();
      }).done;
      // It lies on the other day now, and the next turn takes it back.
      back = !back;
      now = 0;
      draw();
    },
  };
}

// ---- Stickers to push about ---------------------------------------------------------------------------

/** Thirty days at the piano, a sticker for each that mattered. `x` and `y` are where its middle lies, in hundredths of the sheet. */
const DAYS: readonly { key: string; day: string; x: number; y: number; tilt: number }[] = [
  { key: "cheeky-piggies/crybaby", day: "day 1", x: 19, y: 39, tilt: -4 },
  { key: "cheeky-piggies/fuming", day: "day 3", x: 50, y: 39, tilt: 3 },
  { key: "cheeky-piggies/sweatdrop", day: "day 7", x: 81, y: 39, tilt: -3 },
  { key: "cheeky-piggies/ok", day: "day 12", x: 19, y: 77, tilt: 4 },
  { key: "cheeky-piggies/thumbs-up", day: "day 20", x: 50, y: 77, tilt: -4 },
  { key: "cheeky-piggies/swag", day: "day 30!", x: 81, y: 77, tilt: 5 },
];

export function mountPile(card: HTMLElement): Turn {
  const pile = card.querySelector<HTMLElement>(".sheet")!;
  const canvas = pile.querySelector("canvas")!;
  let taken = false;

  const write = (): void => {
    const [width, height] = [canvas.clientWidth, canvas.clientHeight];
    const ctx = width > 0 ? fitCanvas(canvas, width, height) : null;
    if (!ctx) return;
    const scale = width / PLAN.width;
    ctx.scale(scale, scale);
    const page = { width: PLAN.width, height: height / scale };
    drawPaper(ctx, { ...page, paper: "dots", tone: "white" });
    const words = say("Learning piano", 34, 50, 34, BLUE, 3);
    for (const [i, { day, x, y }] of DAYS.entries()) {
      const last = i === DAYS.length - 1;
      words.push(...say(day, (x / 100) * page.width - day.length * 4.6, (y / 100) * page.height + 62, 21, last ? RED : BLACK, i + 4));
    }
    for (const word of words) drawElement(ctx, word, { pageWidth: page.width });
  };
  new ResizeObserver(write).observe(canvas);

  let top = DAYS.length;
  const stickers = DAYS.map(({ key, x, y, tilt }, index) => {
    const { width, height } = placedStickerSize(key) ?? { width: 1, height: 1 };
    const art = document.createElement("img");
    art.src = stickerUrl(key);
    art.alt = "";
    art.draggable = false;
    art.className = "sticker";
    art.style.left = `${x}%`;
    art.style.top = `${y}%`;
    art.style.zIndex = String(index + 1);
    art.style.aspectRatio = `${width} / ${height}`;
    art.style.setProperty("--tilt", `${tilt}deg`);
    pile.append(art);

    let place = { x: 0, y: 0 };
    let held: { id: number; x: number; y: number } | null = null;
    const put = (): void => void (art.style.translate = `calc(-50% + ${place.x}px) calc(-50% + ${place.y}px)`);
    const lean = new Animated(0, (angle) => art.style.setProperty("--lean", `${angle.toFixed(2)}deg`));
    art.addEventListener("pointerdown", (event) => {
      if (event.button !== 0) return;
      event.preventDefault();
      taken = true;
      held = { id: event.pointerId, x: event.clientX - place.x, y: event.clientY - place.y };
      art.setPointerCapture(event.pointerId);
      art.style.zIndex = String(++top);
      art.dataset.held = "";
    });
    art.addEventListener("pointermove", (event) => {
      if (held?.id !== event.pointerId) return;
      // Its middle stays on the card.
      const [w, h] = [pile.clientWidth, pile.clientHeight];
      const next = {
        x: Math.min(w * (1 - x / 100), Math.max(-w * (x / 100), event.clientX - held.x)),
        y: Math.min(h * (1 - y / 100), Math.max(-h * (y / 100), event.clientY - held.y)),
      };
      // It hangs back from the hand that carries it.
      if (!reducedMotion()) lean.snapTo(Math.max(-16, Math.min(16, lean.value * 0.8 + (next.x - place.x) * 0.5)));
      place = next;
      put();
    });
    const drop = (event: PointerEvent): void => {
      if (held?.id !== event.pointerId) return;
      held = null;
      delete art.dataset.held;
      void lean.animateTo(0, spring(0.35, 260));
    };
    art.addEventListener("pointerup", drop);
    art.addEventListener("pointercancel", drop);
    return art;
  });

  return {
    card,
    // From the first day to the last, each is lifted off the page and stuck back on.
    play: () => {
      if (taken) return null;
      const lifted = stickers.map(
        (art, i) =>
          art.animate(
            [
              { transform: "none", easing: "cubic-bezier(0.3, 0, 0.2, 1)" },
              { transform: `translateY(-13%) rotate(${i % 2 ? 9 : -9}deg) scale(1.13)`, offset: 0.4, easing: "cubic-bezier(0.5, 0, 0.7, 0.4)" },
              { transform: `rotate(${i % 2 ? -3 : 3}deg) scale(0.96)`, offset: 0.74, easing: "ease-out" },
              { transform: "none" },
            ],
            { duration: 760, delay: i * 240 },
          ).finished,
      );
      return Promise.all(lifted).then(() => undefined);
    },
  };
}

// ---- As neat or as loose as asked ------------------------------------------------------------------------

const CHART = { width: 640, height: 430 } as const;
const LOOKS = ["Neat", "Relaxed", "Wobbly"] as const;
const LOOSEN_MILLIS = 900;
/** The looks it goes through by itself: looser, back, neater, back. */
const ROUND = [2, 1, 0, 1] as const;

/** The drawing at any looseness from 0, neat, to 2, wobbly, so it can go from one to the other. */
function chart(loose: number): PageElement[] {
  /** The shapes' insides go from a flat colour to one laid on in strokes. */
  const strokes = Math.min(1, loose);
  const box = (kind: "ellipse" | "rectangle", x: number, y: number, width: number, height: number, seed: number, fillColor: number): PageElement[] => {
    const look = { strokeWidth: 3, roughness: loose, roundEdges: true };
    const inside = (fillStyle: "solid" | "hachure", opacity: number): PageElement[] =>
      opacity > 0 ? [shape(kind, x, y, { width, height, seed, look: vectorStyle(0, { ...look, fillColor, fillStyle, opacity: opacity * 100 }) })] : [];
    return [...inside("solid", 1 - strokes), ...inside("hachure", strokes), shape(kind, x, y, { width, height, seed, look: vectorStyle(BLACK, look) })];
  };
  return [
    ...box("ellipse", 212, 40, 216, 118, 4, DAY.sky),
    ...box("rectangle", 62, 270, 214, 110, 8, DAY.orange),
    ...box("rectangle", 364, 270, 214, 110, 11, DAY.leaf),
    arrow([[250, 160], [196, 200], [172, 254]], BLACK, 3.4, 6, loose),
    arrow([[390, 160], [444, 200], [468, 254]], BLACK, 3.4, 9, loose),
  ];
}

const WORDS: readonly PageElement[] = [
  ...say("Rain?", 272, 113, 44, BLACK, 3),
  ...say("a film", 122, 340, 44, BLACK, 4),
  ...say("the lake!", 392, 340, 44, BLACK, 5),
  ...say("yes", 138, 208, 34, GREEN, 6),
  ...say("no", 462, 208, 34, RED, 7),
];

export function mountChart(card: HTMLElement): Turn {
  const canvas = card.querySelector("canvas")!;
  let loose = 1;
  let taken = false;
  let step = 0;
  let moving: ReturnType<typeof during> | null = null;
  const draw = (): void => {
    const width = canvas.clientWidth;
    const height = canvas.clientHeight;
    const ctx = width > 0 ? fitCanvas(canvas, width, height) : null;
    if (!ctx) return;
    const scale = Math.min(width / CHART.width, height / CHART.height);
    ctx.translate((width - CHART.width * scale) / 2, (height - CHART.height * scale) / 2);
    ctx.scale(scale, scale);
    for (const element of [...chart(loose), ...WORDS]) drawElement(ctx, element, { pageWidth: CHART.width });
  };
  const loosen = (to: number): Promise<void> => {
    moving?.stop();
    const from = loose;
    moving = during(LOOSEN_MILLIS, (t) => {
      loose = from + (to - from) * ease(t);
      draw();
    });
    return moving.done;
  };
  const go = mountSegments(card.querySelector<HTMLElement>(".segments")!, "How the shapes are drawn", LOOKS, loose, (index, byHand) => {
    if (!byHand) return;
    taken = true;
    if (!reducedMotion()) return void loosen(index);
    loose = index;
    draw();
  });
  new ResizeObserver(draw).observe(canvas);
  return {
    card,
    play: () => {
      if (taken) return null;
      const next = ROUND[step++ % ROUND.length]!;
      go(next);
      return loosen(next);
    },
  };
}

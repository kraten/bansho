/*
 * The four cards move one after the other, never two at once: a card in view
 * shows what it does, rests, and hands on to the next. A card the visitor has
 * taken hold of is theirs, and is passed over from then on.
 */

import { reducedMotion } from "./canvas";

export interface Turn {
  readonly card: HTMLElement;
  /** Shows the card's movement once, and says when it is over. Null once the visitor has taken the card over. */
  readonly play: () => Promise<void> | null;
}

/** The pause between one card and the next. */
const REST_MILLIS = 700;

export function takeTurns(turns: readonly Turn[]): void {
  if (reducedMotion()) return;
  const seen = new Set<Turn>();
  let running = false;
  let last = -1;

  const run = async (): Promise<void> => {
    if (running) return;
    running = true;
    let passed = 0;
    while (seen.size > 0 && passed < turns.length) {
      last = (last + 1) % turns.length;
      const turn = turns[last]!;
      const playing = seen.has(turn) ? turn.play() : null;
      if (!playing) {
        passed++;
        continue;
      }
      passed = 0;
      await playing;
      await new Promise((resolve) => window.setTimeout(resolve, REST_MILLIS));
    }
    running = false;
  };

  // One observer for them all: it tells of every card that came into view before the first is played.
  const watch = new IntersectionObserver(
    (entries) => {
      for (const { target, isIntersecting } of entries) {
        const turn = turns.find(({ card }) => card === target)!;
        if (isIntersecting) seen.add(turn);
        else seen.delete(turn);
      }
      void run();
    },
    { threshold: 0.55 },
  );
  for (const { card } of turns) watch.observe(card);
}

/** Calls `draw` with how far along it is, 0 to 1, for so many milliseconds. `stop` ends it where it is. */
export function during(millis: number, draw: (t: number) => void): { done: Promise<void>; stop: () => void } {
  let frame = 0;
  let end = (): void => undefined;
  const done = new Promise<void>((resolve) => (end = resolve));
  let start = -1;
  const step = (now: number): void => {
    if (start < 0) start = now;
    const t = Math.min(1, (now - start) / millis);
    draw(t);
    if (t < 1) frame = requestAnimationFrame(step);
    else end();
  };
  frame = requestAnimationFrame(step);
  return {
    done,
    stop: () => {
      cancelAnimationFrame(frame);
      end();
    },
  };
}

export const ease = (t: number): number => (t < 0.5 ? 4 * t * t * t : 1 - (-2 * t + 2) ** 3 / 2);
/** Where `now` lies between `from` and `to`, 0 to 1. */
export const span = (now: number, from: number, to: number): number => Math.min(1, Math.max(0, (now - from) / (to - from)));

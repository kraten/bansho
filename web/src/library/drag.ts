/*
 * Carrying notebooks and folders into folders, as Android's `LibraryDrag.kt`.
 *
 * A card is picked up by holding it. It lifts off the shelf, a little larger,
 * tilted, with a shadow under it, and leaves a dashed outline where it stood.
 * It follows the pointer and leans the way it is moved. Over a folder that can
 * take it, the folder opens its mouth and the card draws in; let go there and
 * the card dives into the folder, which gulps it, and the shelf closes up
 * behind it. Let go anywhere else and it flies back to its place. Held and let
 * go without moving, the card's menu opens instead.
 *
 * Every folder card on the shelf takes things, and so does every folder named
 * in the trail at the head of the shelf, the top of the library included.
 */

import { Animated, FAST_OUT_SLOW_IN, spring, tween } from "./motion";

/** What can be carried: a notebook or a folder, as it was when it was picked up. */
export interface Carried {
  readonly kind: "notebook" | "folder";
  readonly id: string;
  /** Its key on the shelf. */
  readonly key: string;
  /** The folder it is in now, or null at the top of the library. */
  readonly from: string | null;
  readonly name: string;
}

/** A place a carried card can be dropped: a folder, or with a null folder the top of the library. */
export interface DropPlace {
  readonly key: string;
  readonly folderId: string | null;
  readonly element: HTMLElement;
}

type Phase = { readonly name: "idle" } | { readonly name: "carrying" } | { readonly name: "landing"; readonly target: string } | { readonly name: "returning" };

interface Point {
  x: number;
  y: number;
}

/** How the card in flight stands at any moment. */
interface Pose {
  readonly x: number;
  readonly y: number;
  readonly scale: number;
  readonly tilt: number;
  readonly shadow: number;
  readonly alpha: number;
}

/** How long a card is held before it lifts, and how far a pointer may stray before it is a scroll instead. */
const LONG_PRESS_MILLIS = 400;
const TOUCH_SLOP = 8;

export function folderTargetKey(folderId: string): string {
  return `folder:${folderId}`;
}

export function trailTargetKey(folderId: string | null): string {
  return `trail:${folderId ?? "top"}`;
}

export class LibraryDrag {
  carried: Carried | null = null;
  private phase: Phase = { name: "idle" };
  private finger: Point = { x: 0, y: 0 };
  private start: Point = { x: 0, y: 0 };
  private travelled = 0;
  private grip: Point = { x: 0, y: 0 };
  private size = { width: 0, height: 0 };
  private home: Point = { x: 0, y: 0 };
  private over: string | null = null;
  private excluded = new Set<string>();
  private targets: DropPlace[] = [];
  private card: HTMLElement | null = null;
  private clone: HTMLElement | null = null;
  private from: Pose | null = null;
  private moves = 0;
  private frame = 0;
  private readonly lift = new Animated(0);
  private readonly aim = new Animated(0);
  private readonly fly = new Animated(0);
  private readonly lean = new Animated(0);

  constructor(
    private readonly options: {
      /** The layer the card in flight is drawn in, over everything. */
      readonly layer: HTMLElement;
      /** The scrolling shelf: what can be seen of it, and what scrolls while a card is carried near its ends. */
      readonly shelf: HTMLElement;
      /** Called the moment a carried thing is let go over a place that takes it. */
      readonly onDrop: (carried: Carried, folderId: string | null) => void;
      /** The place under the pointer that would take what is carried, by its key, or null. */
      readonly onOver: (key: string | null) => void;
      /** Something has landed in a place. */
      readonly onLanded: (key: string) => void;
    },
  ) {}

  /** A card may be picked up only while nothing else is carried or still in flight. */
  get free(): boolean {
    return this.phase.name === "idle";
  }

  /** The places that take carried things, in the order they are looked at. */
  setTargets(places: DropPlace[]): void {
    this.targets = places;
    if (this.phase.name === "carrying") this.refreshOver();
  }

  /**
   * Lets a card be carried: hold it to pick it up, move, let go. Lifted
   * without having moved, `onHeldStill` is called instead.
   */
  attach(
    card: HTMLElement,
    options: { what: () => Carried; inside: () => Set<string>; onHeldStill: () => void; ignore?: string },
  ): void {
    let swallowClick = false;
    card.addEventListener(
      "click",
      (event) => {
        if (!swallowClick) return;
        swallowClick = false;
        event.preventDefault();
        event.stopImmediatePropagation();
      },
      true,
    );
    // A long touch is for carrying, not for the browser's own menu.
    card.addEventListener("contextmenu", (event) => event.preventDefault());
    card.addEventListener("pointerdown", (down) => {
      if (down.button !== 0 || !this.free) return;
      if (options.ignore && (down.target as Element | null)?.closest(options.ignore)) return;
      const id = down.pointerId;
      const startAt = { x: down.clientX, y: down.clientY };
      let carrying = false;
      let farthest = 0;
      const timer = window.setTimeout(() => {
        if (!this.free || !card.isConnected) return finish();
        carrying = true;
        swallowClick = true;
        try {
          card.setPointerCapture(id);
        } catch {
          // The pointer has gone; the release below will settle the card.
        }
        this.pickUp(options.what(), card, startAt, options.inside());
      }, LONG_PRESS_MILLIS);
      const onMove = (event: PointerEvent) => {
        if (event.pointerId !== id) return;
        const at = { x: event.clientX, y: event.clientY };
        const distance = Math.hypot(at.x - startAt.x, at.y - startAt.y);
        if (!carrying) {
          if (distance > TOUCH_SLOP) finish();
          return;
        }
        farthest = Math.max(farthest, distance);
        this.moveTo(at);
      };
      const onUp = (event: PointerEvent) => {
        if (event.pointerId !== id) return;
        if (carrying) {
          const moved = farthest > TOUCH_SLOP;
          this.release(true, moved);
          if (!moved) options.onHeldStill();
        }
        finish();
      };
      const onCancel = (event: PointerEvent) => {
        if (event.pointerId !== id) return;
        if (carrying) this.release(false, false);
        swallowClick = false;
        finish();
      };
      // While a card is carried, a finger moves it and not the shelf.
      const holdStill = (event: TouchEvent) => {
        if (carrying) event.preventDefault();
      };
      const finish = () => {
        window.clearTimeout(timer);
        window.removeEventListener("pointermove", onMove, true);
        window.removeEventListener("pointerup", onUp, true);
        window.removeEventListener("pointercancel", onCancel, true);
        document.removeEventListener("touchmove", holdStill);
        // A click only follows a pointer let go over the card; nothing else must keep waiting for it.
        if (swallowClick) window.setTimeout(() => (swallowClick = false), 0);
      };
      window.addEventListener("pointermove", onMove, true);
      window.addEventListener("pointerup", onUp, true);
      window.addEventListener("pointercancel", onCancel, true);
      document.addEventListener("touchmove", holdStill, { passive: false });
    });
  }

  /** Puts everything down at once, for a screen going away. */
  destroy(): void {
    cancelAnimationFrame(this.frame);
    this.clone?.remove();
    this.card?.classList.remove("lib-card--left");
  }

  private pickUp(what: Carried, card: HTMLElement, finger: Point, inside: Set<string>): void {
    const bounds = card.getBoundingClientRect();
    this.carried = what;
    this.card = card;
    this.excluded = inside;
    this.size = { width: bounds.width, height: bounds.height };
    this.home = { x: bounds.left, y: bounds.top };
    this.grip = { x: finger.x - bounds.left, y: finger.y - bounds.top };
    this.finger = finger;
    this.start = finger;
    this.travelled = 0;
    this.over = null;
    this.phase = { name: "carrying" };
    this.clone = pictureOf(card, bounds);
    this.options.layer.append(this.clone);
    card.classList.add("lib-card--left");
    buzz(12);
    this.fly.snapTo(0);
    this.lean.snapTo(0);
    this.aim.snapTo(0);
    this.lift.snapTo(0);
    this.from = null;
    void this.lift.animateTo(1, spring(0.55, 420));
    this.run();
  }

  private moveTo(finger: Point): void {
    if (this.phase.name !== "carrying") return;
    const leanTarget = Math.max(-9, Math.min(9, (finger.x - this.finger.x) * 0.5));
    this.finger = finger;
    this.travelled = Math.max(this.travelled, Math.hypot(finger.x - this.start.x, finger.y - this.start.y));
    // The card leans the way it is moved, and comes upright again soon after the pointer rests.
    const move = ++this.moves;
    void this.lean.animateTo(leanTarget, spring(0.8, 600)).then(() => {
      if (move !== this.moves) return;
      window.setTimeout(() => {
        if (move === this.moves && this.phase.name === "carrying") void this.lean.animateTo(0, spring(0.55, 220));
      }, 70);
    });
    this.refreshOver();
  }

  /** Looks again at what lies under the pointer: the shelf may have moved under one held still. */
  private refreshOver(): void {
    if (this.phase.name !== "carrying") return;
    const view = this.options.shelf.getBoundingClientRect();
    const now =
      this.targets.find((place) => {
        if (!place.element.isConnected || !this.takes(place.folderId)) return false;
        const box = place.element.getBoundingClientRect();
        // Only what can be seen of it, inside the shelf.
        const left = Math.max(box.left, view.left);
        const right = Math.min(box.right, view.right);
        const top = Math.max(box.top, view.top);
        const bottom = Math.min(box.bottom, view.bottom);
        return this.finger.x >= left && this.finger.x <= right && this.finger.y >= top && this.finger.y <= bottom;
      })?.key ?? null;
    if (now !== this.over) {
      if (now !== null) buzz(5);
      const aiming = now !== null;
      if (aiming !== (this.over !== null)) void this.aim.animateTo(aiming ? 1 : 0, spring(0.7, 500));
      this.over = now;
      this.options.onOver(now);
    }
  }

  /** Whether the thing carried can go into a place. */
  private takes(folderId: string | null): boolean {
    const what = this.carried;
    if (!what) return false;
    return folderId !== what.from && (folderId === null || !this.excluded.has(folderId));
  }

  /**
   * Lets go of the card. `dropped` is true when the pointer was lifted, false
   * when the touch was taken away, which never drops anything anywhere.
   */
  private release(dropped: boolean, moved: boolean): void {
    const what = this.carried;
    if (!what || this.phase.name !== "carrying") return;
    const key = this.over;
    const place = key === null ? undefined : this.targets.find((it) => it.key === key);
    this.from = this.carryingPose();
    if (dropped && moved && key !== null && place && this.takes(place.folderId)) {
      this.phase = { name: "landing", target: key };
      buzz(18);
      this.options.onDrop(what, place.folderId);
      this.fly.snapTo(0);
      void this.fly.animateTo(1, tween(360, FAST_OUT_SLOW_IN)).then(() => this.finish());
    } else {
      this.phase = { name: "returning" };
      this.fly.snapTo(0);
      void this.fly.animateTo(1, spring(0.78, 380)).then(() => this.finish());
    }
    this.over = null;
    this.options.onOver(null);
    void this.lean.animateTo(0, spring(0.7, 300));
  }

  /** The card in flight has arrived: in its folder, or back in its place. */
  private finish(): void {
    const phase = this.phase;
    if (phase.name === "landing") this.options.onLanded(phase.target);
    this.carried = null;
    this.phase = { name: "idle" };
    this.over = null;
    this.excluded = new Set();
    this.clone?.remove();
    this.clone = null;
    this.card?.classList.remove("lib-card--left");
    this.card = null;
    cancelAnimationFrame(this.frame);
    this.frame = 0;
  }

  private carryingPose(): Pose {
    return {
      x: this.finger.x - this.grip.x,
      y: this.finger.y - this.grip.y,
      scale: 1 + 0.05 * this.lift.value - 0.13 * this.aim.value,
      tilt: -1.6 * this.lift.value + this.lean.value,
      shadow: this.lift.value,
      alpha: 1,
    };
  }

  /** Draws the card in flight every frame, and scrolls the shelf while it is carried near an end. */
  private run(): void {
    const step = () => {
      this.frame = requestAnimationFrame(step);
      this.autoScroll();
      const pose = this.pose();
      if (pose && this.clone) drawCarried(this.clone, pose);
    };
    cancelAnimationFrame(this.frame);
    this.frame = requestAnimationFrame(step);
  }

  private pose(): Pose | null {
    const phase = this.phase;
    const t = this.fly.value;
    switch (phase.name) {
      case "idle":
        return null;
      case "carrying":
        return this.carryingPose();
      case "landing": {
        const start = this.from ?? this.carryingPose();
        const target = this.targets.find((it) => it.key === phase.target)?.element;
        const box = target?.isConnected ? target.getBoundingClientRect() : null;
        // Into the folder's mouth: a little below the middle of its card.
        const mouth = box
          ? { x: box.left + box.width / 2, y: box.top + box.height * 0.62 }
          : { x: start.x + this.size.width / 2, y: start.y + this.size.height / 2 };
        const endX = mouth.x - this.size.width / 2;
        const endY = mouth.y - this.size.height / 2;
        return {
          x: start.x + (endX - start.x) * t,
          y: start.y + (endY - start.y) * t,
          scale: start.scale + (0.16 - start.scale) * t,
          tilt: start.tilt * (1 - t),
          shadow: start.shadow * (1 - t),
          alpha: 1 - Math.pow(Math.max(0, t), 2.2),
        };
      }
      case "returning": {
        const start = this.from ?? this.carryingPose();
        // Its place moves if the shelf scrolls while it flies home.
        if (this.card?.isConnected) {
          const box = this.card.getBoundingClientRect();
          this.home = { x: box.left, y: box.top };
        }
        return {
          x: start.x + (this.home.x - start.x) * t,
          y: start.y + (this.home.y - start.y) * t,
          scale: start.scale + (1 - start.scale) * t,
          tilt: start.tilt * (1 - t),
          shadow: Math.max(0, start.shadow * (1 - t)),
          alpha: 1,
        };
      }
    }
  }

  /**
   * While a card is carried near the top or the foot of the shelf, the shelf
   * scrolls that way, faster the nearer the edge. A card picked up near an
   * edge has to be carried a little way first, so the shelf never runs off on
   * its own at the first touch.
   */
  private autoScroll(): void {
    if (this.phase.name !== "carrying") return;
    const view = this.options.shelf.getBoundingClientRect();
    const edge = 96;
    const fastest = 18;
    const y = this.finger.y;
    let speed = 0;
    if (this.travelled >= 24) {
      if (y < view.top + edge) speed = -fastest * clamp01((view.top + edge - y) / edge);
      else if (y > view.bottom - edge) speed = fastest * clamp01((y - (view.bottom - edge)) / edge);
    }
    if (speed === 0) return;
    const shelf = this.options.shelf;
    const before = shelf.scrollTop;
    shelf.scrollTop = before + speed;
    if (shelf.scrollTop !== before) this.refreshOver();
  }
}

function clamp01(value: number): number {
  return Math.min(1, Math.max(0, value));
}

/** A copy of a card to carry, its pictures included, standing where the card stands. */
function pictureOf(card: HTMLElement, bounds: DOMRect): HTMLElement {
  const clone = card.cloneNode(true) as HTMLElement;
  const from = card.querySelectorAll("canvas");
  clone.querySelectorAll("canvas").forEach((canvas, index) => {
    const source = from[index];
    if (!source || source.width === 0 || source.height === 0) return;
    canvas.width = source.width;
    canvas.height = source.height;
    canvas.getContext("2d")?.drawImage(source, 0, 0);
  });
  clone.classList.add("lib-card--carried");
  clone.classList.remove("lib-card--left", "lib-card--awaited");
  clone.setAttribute("aria-hidden", "true");
  clone.inert = true;
  clone.style.width = `${bounds.width}px`;
  clone.style.height = `${bounds.height}px`;
  clone.style.transform = `translate(${bounds.left}px, ${bounds.top}px)`;
  return clone;
}

/** One shadow, cast straight down and tight, deeper the higher the card is lifted. */
function drawCarried(clone: HTMLElement, pose: Pose): void {
  clone.style.transform = `translate(${pose.x}px, ${pose.y}px) rotate(${pose.tilt}deg) scale(${pose.scale})`;
  clone.style.opacity = String(pose.alpha);
  if (pose.shadow > 0.01) {
    const radius = 8 + 10 * pose.shadow;
    // Android's blur radius as CSS's: twice the Gaussian's spread.
    const blur = 2 * (radius * 0.57735 + 0.5);
    const drop = 3 + 9 * pose.shadow;
    clone.style.boxShadow = `0 ${drop}px ${blur}px -4px rgb(16 24 40 / ${Math.min(1, 0.22 * pose.shadow)})`;
  } else {
    clone.style.boxShadow = "none";
  }
}

/** A short buzz where the device has one, as Android's haptics on picking up, aiming and dropping. */
function buzz(millis: number): void {
  try {
    navigator.vibrate?.(millis);
  } catch {
    // No motor, or not allowed: the card says it all.
  }
}

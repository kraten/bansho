import { ICONS } from "../ui/icons";

/*
 * The small machinery the tray is built from: elements, a scope that keeps
 * every part showing the tools as they are now, the layer the cards open
 * in, where each card stands (Android's popup position providers), and
 * Compose's springs as CSS easings.
 */

export type IconName = keyof typeof ICONS;
type Child = Node | string | null | undefined | false;

/** An element with a class and children. */
export function el<K extends keyof HTMLElementTagNameMap>(tag: K, className = "", ...children: Child[]): HTMLElementTagNameMap[K] {
  const element = document.createElement(tag);
  if (className) element.className = className;
  for (const child of children) if (child) element.append(child);
  return element;
}

/** Sets attributes; `null` or `false` removes one. */
export function attrs<E extends Element>(element: E, values: Record<string, string | number | boolean | null>): E {
  for (const [name, value] of Object.entries(values)) {
    if (value === null || value === false) element.removeAttribute(name);
    else element.setAttribute(name, value === true ? "" : String(value));
  }
  return element;
}

/** Markup written in this app, never text from outside, as one element. */
export function markup(html: string): Element {
  const template = document.createElement("template");
  template.innerHTML = html.trim();
  return template.content.firstElementChild!;
}

/**
 * Replaces an element's markup only when the drawing changed, so one that
 * stays the same is left alone, and a press on it is not lost. The ids made
 * fresh for each drawing's gradients and shadows do not count as a change.
 */
export function setMarkup(element: Element, html: string): void {
  const drawing = html.replace(/bt-[a-z-]+-\d+/g, "bt-id");
  if (element.getAttribute("data-drawing") === drawing) return;
  element.setAttribute("data-drawing", drawing);
  element.innerHTML = html;
}

/** One of Bansho's icons, sized by the class given. */
export function icon(name: IconName, className = ""): Element {
  const node = markup(ICONS[name]);
  if (className) node.classList.add(...className.split(" "));
  return node;
}

/** `0xAARRGGBB` as a CSS colour, its alpha dropped: stored colours are opaque. */
export function css(argb: number): string {
  return `#${(argb & 0xffffff).toString(16).padStart(6, "0")}`;
}

/** A button that does not submit anything and has a name to be read by. */
export function button(className: string, label: string | null, ...children: Child[]): HTMLButtonElement {
  const node = el("button", className, ...children);
  node.type = "button";
  if (label !== null) node.setAttribute("aria-label", label);
  return node;
}

// ---- Keeping parts up to date --------------------------------------------------------------

/**
 * A part of the tray that is showing: what to run to bring it up to date
 * with the tools, and what to undo when it goes. Parts nest, so closing a
 * card takes everything in it along.
 */
export class Scope {
  private readonly updates: (() => void)[] = [];
  private readonly cleanups: (() => void)[] = [];
  private readonly children = new Set<Scope>();
  private disposed = false;

  constructor(private readonly parent: Scope | null = null) {
    parent?.children.add(this);
  }

  /** Runs `update` now and every time the tools change. */
  watch(update: () => void): void {
    this.updates.push(update);
    update();
  }

  /** Runs `cleanup` when this part goes. */
  onDispose(cleanup: () => void): void {
    this.cleanups.push(cleanup);
  }

  child(): Scope {
    return new Scope(this);
  }

  refresh(): void {
    if (this.disposed) return;
    for (const update of [...this.updates]) update();
    for (const child of [...this.children]) child.refresh();
  }

  dispose(): void {
    if (this.disposed) return;
    this.disposed = true;
    for (const child of [...this.children]) child.dispose();
    for (const cleanup of this.cleanups.splice(0)) cleanup();
    this.parent?.children.delete(this);
  }
}

/**
 * A part shown only while `when` holds: built afresh each time it appears,
 * taken down when it goes.
 */
export function shown(scope: Scope, when: () => boolean, build: (scope: Scope) => Node): HTMLElement {
  // Its holder takes no room of its own: what it holds lays out as if it stood in its place.
  const holder = el("div", "bt-contents");
  let part: Scope | null = null;
  scope.watch(() => {
    const wanted = when();
    if (wanted && !part) {
      part = scope.child();
      holder.replaceChildren(build(part));
    } else if (!wanted && part) {
      part.dispose();
      part = null;
      holder.replaceChildren();
    }
  });
  return holder;
}

/** A part built afresh whenever `key` changes. */
export function keyed(scope: Scope, key: () => string, build: (scope: Scope) => Node): HTMLElement {
  const holder = el("div", "bt-contents");
  let current: { key: string; scope: Scope } | null = null;
  scope.watch(() => {
    const now = key();
    if (current?.key === now) return;
    current?.scope.dispose();
    const inner = scope.child();
    holder.replaceChildren(build(inner));
    current = { key: now, scope: inner };
  });
  return holder;
}

// ---- Springs and easings -----------------------------------------------------------------

/** Compose's `CubicBezierEasing(0.25, 0.1, 0.25, 1)`, the tray's own: CSS `ease`. */
export const TRAY_EASE = "cubic-bezier(0.25, 0.1, 0.25, 1)";
/** Compose's `EaseInOut`. */
export const EASE_IN_OUT = "cubic-bezier(0.42, 0, 0.58, 1)";
/** Compose's `FastOutSlowInEasing`, the default of a `tween`. */
export const FAST_OUT_SLOW_IN = "cubic-bezier(0.4, 0, 0.2, 1)";

/**
 * A Compose `spring(dampingRatio, stiffness)` from 0 to 1, as a CSS
 * `linear()` easing and the time it takes to settle.
 */
export function springEasing(damping: number, stiffness: number): { easing: string; duration: number } {
  const omega = Math.sqrt(stiffness);
  const position = (t: number) => {
    if (damping < 1) {
      const wd = omega * Math.sqrt(1 - damping * damping);
      return 1 - Math.exp(-damping * omega * t) * (Math.cos(wd * t) + ((damping * omega) / wd) * Math.sin(wd * t));
    }
    return 1 - Math.exp(-omega * t) * (1 + omega * t);
  };
  // Settled once it stays within a thousandth of where it is going.
  let settle = 0.05;
  while (settle < 3 && Math.exp(-Math.min(damping, 1) * omega * settle) * 2 > 0.001) settle += 0.01;
  const steps = 40;
  const points: string[] = [];
  for (let i = 0; i <= steps; i++) points.push((i === steps ? 1 : position((settle * i) / steps)).toFixed(4));
  return { easing: `linear(${points.join(", ")})`, duration: Math.round(settle * 1000) };
}

/** How a card opening over the tray comes into place: `spring(dampingRatio = 0.82, stiffness = 520)`. */
export const CARD_RISE = springEasing(0.82, 520);
/** How a sticker turns when pointed at: `spring(dampingRatio = 0.55, stiffness = 520)`. */
export const STICKER_TILT = springEasing(0.55, 520);

/** Runs an animation if the browser can, with a plainer easing if it cannot read `linear()`. */
export function animate(element: Element, frames: Keyframe[], duration: number, easing: string): void {
  if (typeof element.animate !== "function") return;
  if (matchMedia?.("(prefers-reduced-motion: reduce)").matches) return;
  try {
    element.animate(frames, { duration, easing });
  } catch {
    element.animate(frames, { duration, easing: FAST_OUT_SLOW_IN });
  }
}

/**
 * Stands a card part of the way into place as it opens: a little low and a
 * little small, as if grown out of the tool under it. Only where it stands
 * changes; it is never faded, so it can be read from its first frame.
 */
export function riseCard(card: HTMLElement): void {
  animate(card, [{ transform: "translateY(18px) scale(0.95)" }, { transform: "none" }], CARD_RISE.duration, CARD_RISE.easing);
}

// ---- Where cards stand -------------------------------------------------------------------

export interface Box {
  readonly left: number;
  readonly top: number;
  readonly right: number;
  readonly bottom: number;
}
export interface Size {
  readonly width: number;
  readonly height: number;
}
export interface Spot {
  readonly left: number;
  readonly top: number;
}

const clamp = (value: number, min: number, max: number) => Math.min(Math.max(value, min), Math.max(min, max));

/**
 * A card standing over the tool that opened it, centred on the tool as far
 * as the window allows, `gap` above it: Android's `AboveToolAnchor`, which
 * keeps half its 22 points of shadow room from the window's sides.
 */
export function aboveTool(anchor: Box, card: Size, window: Size, gap = 20, edge = 11): Spot {
  const middle = (anchor.left + anchor.right) / 2;
  return {
    left: clamp(middle - card.width / 2, edge, window.width - card.width - edge),
    top: Math.max(0, anchor.top - gap - card.height),
  };
}

/**
 * A tool's settings card above the tray, its right edge past the middle of
 * the button that opened it by half the button, inside the window: Android's
 * `AbovePanelAnchor`, with its 22 points of shadow room.
 */
export function abovePanel(anchor: Box, card: Size, window: Size, gap = 20, room = 22): Spot {
  const width = anchor.right - anchor.left;
  return {
    left: clamp(anchor.right + width / 2 - card.width, 12, window.width - card.width - 12),
    top: Math.max(room, anchor.top - gap - card.height),
  };
}

/** A small panel centred above what it belongs to, kept inside the window: Android's `AboveAnchor`. */
export function aboveAnchor(anchor: Box, card: Size, window: Size, gap = 14, room = 20): Spot {
  const middle = (anchor.left + anchor.right) / 2;
  return {
    left: clamp(middle - card.width / 2, 0, window.width - card.width),
    top: Math.max(room, anchor.top - gap - card.height),
  };
}

/**
 * A drop-down menu at the left edge of what opened it: under it if it fits,
 * else over it, else as tall as the window lets it be. The menu is told how
 * tall it may be.
 */
export function dropDown(anchor: Box, card: Size, window: Size, gap = 6): Spot & { maxHeight: number } {
  const left = clamp(anchor.left, 0, window.width - card.width);
  if (anchor.bottom + gap + card.height <= window.height) return { left, top: anchor.bottom + gap, maxHeight: window.height };
  if (anchor.top - gap - card.height >= 0) return { left, top: anchor.top - gap - card.height, maxHeight: window.height };
  return { left, top: 0, maxHeight: window.height };
}

// ---- The layer cards open in -------------------------------------------------------------

export interface PopupOptions {
  /** What the card stands by; its place is worked out from where that is now. */
  anchor: Element;
  /** Where the card goes, given where the anchor is, the card's size and the window's. */
  place: (anchor: Box, card: Size, window: Size) => Spot & { maxHeight?: number };
  /** Called when something outside the card is touched, or Escape is pressed. */
  onDismiss: () => void;
  /** Whether the card rises into place as it opens. */
  rise?: boolean;
}

const open: Popup[] = [];
let layerElement: HTMLElement | null = null;

function layer(): HTMLElement {
  if (!layerElement || !layerElement.isConnected) {
    layerElement = el("div", "bt-layer");
    document.body.append(layerElement);
    window.addEventListener("resize", () => {
      for (const popup of open) popup.reposition();
    });
    document.addEventListener(
      "keydown",
      (event) => {
        if (event.key !== "Escape" || open.length === 0) return;
        event.preventDefault();
        event.stopPropagation();
        open[open.length - 1]!.dismiss();
      },
      true,
    );
  }
  return layerElement;
}

/**
 * A card over everything else, as Android's focusable `Popup`: a touch
 * anywhere outside it shuts it and goes no further, so the page under it
 * takes no stroke and the tray no tap.
 */
export class Popup {
  readonly element: HTMLElement;
  private readonly scrim: HTMLElement;
  private readonly watcher: ResizeObserver | null;
  private closed = false;
  private holdScrim = false;

  constructor(
    content: HTMLElement,
    private readonly options: PopupOptions,
  ) {
    this.scrim = el("div", "bt-scrim");
    this.element = el("div", "bt-popup", content);
    this.scrim.addEventListener("pointerdown", (event) => {
      event.preventDefault();
      event.stopPropagation();
      // The scrim stays until the touch lifts, so the lift lands on nothing.
      this.holdScrim = true;
      this.dismiss();
    });
    const release = () => setTimeout(() => this.scrim.remove(), 0);
    for (const type of ["pointerup", "pointercancel", "click"]) this.scrim.addEventListener(type, release);
    this.scrim.addEventListener("contextmenu", (event) => event.preventDefault());
    layer().append(this.scrim, this.element);
    open.push(this);
    this.reposition();
    this.watcher = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(() => this.reposition());
    this.watcher?.observe(this.element);
    if (options.rise) riseCard(content);
  }

  get isOpen(): boolean {
    return !this.closed;
  }

  /** Puts the card where it belongs now: its anchor or its own size may have changed. */
  reposition(): void {
    if (this.closed) return;
    const rect = this.options.anchor.getBoundingClientRect();
    const window = { width: document.documentElement.clientWidth, height: innerHeight };
    const card = { width: this.element.offsetWidth, height: this.element.offsetHeight };
    const spot = this.options.place(rect, card, window);
    this.element.style.left = `${Math.round(spot.left)}px`;
    this.element.style.top = `${Math.round(spot.top)}px`;
    if (spot.maxHeight !== undefined) this.element.style.setProperty("--bt-room", `${spot.maxHeight}px`);
  }

  dismiss(): void {
    if (this.closed) return;
    this.close();
    this.options.onDismiss();
  }

  close(): void {
    if (this.closed) return;
    this.closed = true;
    this.watcher?.disconnect();
    this.element.remove();
    if (!this.holdScrim) this.scrim.remove();
    const at = open.indexOf(this);
    if (at >= 0) open.splice(at, 1);
  }
}

/** Shuts every card that is open, innermost first. */
export function closeAllPopups(): void {
  for (const popup of [...open].reverse()) popup.dismiss();
}

/** Brings every open card to where its anchor is now. */
export function repositionPopups(): void {
  for (const popup of open) popup.reposition();
}

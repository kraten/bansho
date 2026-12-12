/*
 * The editor's small parts, ported from Android's `ui/components/Controls.kt`:
 * the icon that acts as a button, the white floating bar, the menu and its
 * options, the dialog, the buttons, the field, the colour swatch, the choice
 * row and the tip. Each is a plain element; the classes that build screens out
 * of them keep their own state and call these to draw it.
 */

import "./editor.css";
import { h, svg } from "../ui/dom";
import { ICONS } from "../ui/icons";
import { menuMaxHeight, menuSpot, type Rect, type Size, type Spot } from "./placement";

export type IconName = keyof typeof ICONS;

/** One of Bansho's icons as an element, drawn in the current text colour. */
export function icon(name: IconName, size = 24): SVGSVGElement {
  const node = svg(ICONS[name]).firstElementChild as SVGSVGElement;
  node.setAttribute("width", String(size));
  node.setAttribute("height", String(size));
  node.classList.add("ed-icon");
  node.style.width = `${size}px`;
  node.style.height = `${size}px`;
  return node;
}

/** The box an element takes in the window. */
export function rectOf(element: Element): Rect {
  const box = element.getBoundingClientRect();
  return { left: box.left, top: box.top, right: box.right, bottom: box.bottom };
}

export function windowSize(): Size {
  return { width: window.innerWidth, height: window.innerHeight };
}

// ---- The icon that acts as a button ---------------------------------------------------------

export interface IconActionOptions {
  readonly icon: IconName;
  readonly label: string;
  readonly onClick: () => void;
  /** Drawn in a quieter colour than ink, as the pages overview's menu buttons are. */
  readonly tint?: "ink" | "quiet";
}

/**
 * An icon that acts as a button (`IconAction`). The icon is bare; only one that
 * is switched on, or under a finger or the pointer, sits on a round patch of tone.
 * 48 pixels square, the patch 44 across.
 */
export class IconAction {
  readonly element: HTMLButtonElement;
  private glyph: IconName;

  constructor(options: IconActionOptions) {
    this.glyph = options.icon;
    this.element = h("button", { type: "button", class: "ed-icon-action", "aria-label": options.label });
    if (options.tint === "quiet") this.element.classList.add("ed-quiet");
    this.element.append(icon(options.icon));
    this.element.addEventListener("click", () => options.onClick());
  }

  /** Switched on: the accent, on its tint. Read out as pressed. */
  set active(on: boolean) {
    this.element.classList.toggle("ed-active", on);
    this.element.setAttribute("aria-pressed", String(on));
  }

  set enabled(on: boolean) {
    this.element.disabled = !on;
  }

  set label(text: string) {
    this.element.setAttribute("aria-label", text);
  }

  set icon(name: IconName) {
    if (name === this.glyph) return;
    this.glyph = name;
    this.element.replaceChildren(icon(name));
  }
}

/** A white bar that floats over a page: round ends, a hairline, a soft shadow (`FloatingBar`). */
export function floatingBar(...children: Node[]): HTMLElement {
  return h("div", { class: "ed-floating-bar ed-edge" }, ...children);
}

/** A short rule with round ends between two groups of a bar (`BarRule`). */
export function barRule(): HTMLElement {
  return h("span", { class: "ed-bar-rule", "aria-hidden": "true" });
}

/** A small heading inside a menu or panel, set apart by weight alone (`SectionLabel`). */
export function sectionLabel(text: string, className = ""): HTMLElement {
  return h("p", { class: `ed-section-label ${className}`.trim() }, text);
}

// ---- Popups: menus, cards and dialogs ------------------------------------------------------

export interface PopupOptions {
  /** What floats. Placed by `place`, which is called again when the window changes size. */
  readonly content: HTMLElement;
  /** Puts the content where it belongs, by its `left` and `top`. Not called for a dialog, which stands in the middle. */
  readonly place?: (content: HTMLElement) => void;
  /** Called when a touch outside it or the Escape key asks it to go. The owner then closes it. */
  readonly onDismiss: () => void;
  /** A dialog: the window behind is dimmed and the content stands in its middle. */
  readonly dialog?: boolean;
  /** A popup that does not take the touch outside it: it is not dismissed by one either. */
  readonly passThrough?: boolean;
  /** Where the popup goes; the page's body by default. */
  readonly layer?: HTMLElement;
}

export interface PopupHandle {
  readonly content: HTMLElement;
  readonly isOpen: boolean;
  close(): void;
  /** Places it again, after what it holds or what it hangs from has changed. */
  reposition(): void;
}

const openPopups: PopupHandle[] = [];

/**
 * Something that floats over the editor until it is dismissed: a menu, a card
 * or a dialog. Like Android's focusable popups, a touch outside it is taken by
 * it and only dismisses it, so a page is never written on by the touch that
 * shut a menu. Escape dismisses the topmost.
 */
export function showPopup(options: PopupOptions): PopupHandle {
  const layer = options.layer ?? document.body;
  const root = h("div", { class: options.dialog ? "ed-popup ed-popup-dialog" : "ed-popup" });
  if (options.passThrough) root.classList.add("ed-pass");
  const catcher = h("div", { class: "ed-catcher" });
  root.append(catcher, options.content);
  const before = document.activeElement instanceof HTMLElement ? document.activeElement : null;
  let open = true;
  const place = (): void => {
    if (open && options.place) options.place(options.content);
  };
  const handle: PopupHandle = {
    content: options.content,
    get isOpen() {
      return open;
    },
    close() {
      if (!open) return;
      open = false;
      window.removeEventListener("resize", place);
      root.remove();
      const index = openPopups.indexOf(handle);
      if (index >= 0) openPopups.splice(index, 1);
      // Focus goes back where it was, unless it has gone somewhere else meanwhile.
      if (before?.isConnected && (document.activeElement === document.body || root.contains(document.activeElement))) {
        before.focus({ preventScroll: true });
      }
    },
    reposition: place,
  };
  if (!options.passThrough) {
    catcher.addEventListener("pointerdown", (event) => {
      event.preventDefault();
      event.stopPropagation();
      options.onDismiss();
    });
  }
  root.addEventListener("keydown", (event) => {
    if (event.key === "Escape" && openPopups[openPopups.length - 1] === handle) {
      event.preventDefault();
      event.stopPropagation();
      options.onDismiss();
    } else if (event.key === "Tab" && options.dialog) {
      // The keyboard stays inside a dialog, going round from its last control to its first.
      const controls = [...options.content.querySelectorAll<HTMLElement>("button:not(:disabled), input:not(:disabled), [tabindex]:not([tabindex='-1'])")].filter(
        (control) => control.getClientRects().length > 0,
      );
      const first = controls[0];
      const last = controls[controls.length - 1];
      if (!first || !last) return;
      if (event.shiftKey && (document.activeElement === first || document.activeElement === options.content)) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    }
  });
  layer.append(root);
  openPopups.push(handle);
  place();
  window.addEventListener("resize", place);
  if (!options.content.hasAttribute("tabindex")) options.content.tabIndex = -1;
  options.content.focus({ preventScroll: true });
  return handle;
}

// Escape reaches the topmost popup even when focus has wandered back to the page.
document.addEventListener("keydown", (event) => {
  if (event.key !== "Escape" || event.defaultPrevented) return;
  const top = openPopups[openPopups.length - 1];
  if (top && !top.content.contains(event.target as Node)) {
    // Escape shuts the popup and nothing else: the page's own Escape, which lets the selection go, does not hear it.
    event.preventDefault();
    event.stopPropagation();
    top.content.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
  }
});

/** Places a popup's content at a spot in the window. */
export function placeAt(content: HTMLElement, spot: Spot): void {
  content.style.left = `${Math.round(spot.x)}px`;
  content.style.top = `${Math.round(spot.y)}px`;
}

/** The content's own size, as laid out. */
export function sizeOf(content: HTMLElement): Size {
  return { width: content.offsetWidth, height: content.offsetHeight };
}

// ---- Menus ---------------------------------------------------------------------------------

export interface MenuItemOptions {
  readonly icon: IconName;
  readonly label: string;
  readonly onClick: () => void;
  readonly danger?: boolean;
  readonly enabled?: boolean;
  /** The option in force: drawn in the accent, a little bolder, and ticked. */
  readonly checked?: boolean;
  /** Words at the far end, in place of the tick. */
  readonly trailing?: string;
}

/**
 * One option in a menu (`BanshoMenuItem`). Every option has an icon before its
 * words, so a menu can be read at a glance; the option in force is drawn in
 * the accent and ticked.
 */
export function menuItem(options: MenuItemOptions): HTMLButtonElement {
  const item = h("button", { type: "button", class: "ed-menu-item", role: "menuitem" });
  if (options.danger) item.classList.add("ed-danger");
  if (options.checked) {
    item.classList.add("ed-checked");
    item.setAttribute("role", "menuitemradio");
    item.setAttribute("aria-checked", "true");
  }
  item.disabled = options.enabled === false;
  item.append(h("span", { class: "ed-menu-lead" }, icon(options.icon, 20)), h("span", { class: "ed-menu-text" }, options.label));
  if (options.trailing !== undefined) {
    item.append(h("span", { class: "ed-menu-trail ed-menu-trail-text" }, options.trailing));
  } else if (options.checked) {
    item.append(h("span", { class: "ed-menu-trail" }, icon("check", 18)));
  }
  item.addEventListener("click", () => options.onClick());
  return item;
}

/** A hairline across a menu, between what it is about and what it offers. */
export function menuDivider(): HTMLElement {
  return h("div", { class: "ed-menu-divider", role: "separator" });
}

/** Moves focus between a menu's options with the arrow keys, Home and End. */
export function arrowKeys(container: HTMLElement, selector = ".ed-menu-item:not(:disabled)"): void {
  container.addEventListener("keydown", (event) => {
    if (!["ArrowDown", "ArrowUp", "Home", "End"].includes(event.key)) return;
    const items = [...container.querySelectorAll<HTMLElement>(selector)];
    if (items.length === 0) return;
    event.preventDefault();
    const at = items.indexOf(document.activeElement as HTMLElement);
    let next = 0;
    if (event.key === "ArrowDown") next = at < 0 ? 0 : (at + 1) % items.length;
    else if (event.key === "ArrowUp") next = at < 0 ? items.length - 1 : (at - 1 + items.length) % items.length;
    else if (event.key === "End") next = items.length - 1;
    items[next]!.focus();
  });
}

/**
 * A drop-down menu (`BanshoMenu`): a white card with a hairline edge and a soft
 * shadow, under the button that opened it as Material places one. `build`
 * makes what it holds and is given the way to shut it.
 */
export function openMenu(anchor: HTMLElement, build: (close: () => void) => Node[], onClosed?: () => void): PopupHandle {
  const scroll = h("div", { class: "ed-menu-scroll" });
  const menu = h("div", { class: "ed-menu ed-edge ed-grow-down", role: "menu" }, scroll);
  let handle: PopupHandle | null = null;
  const close = (): void => {
    if (!handle?.isOpen) return;
    handle.close();
    onClosed?.();
  };
  scroll.append(...build(close));
  arrowKeys(menu);
  handle = showPopup({
    content: menu,
    onDismiss: close,
    place(content) {
      content.style.maxHeight = `${menuMaxHeight(window.innerHeight)}px`;
      const spot = menuSpot(rectOf(anchor), sizeOf(content), windowSize());
      placeAt(content, spot);
      // It grows out of the corner nearest the button.
      const anchorBox = rectOf(anchor);
      const fromRight = spot.x + content.offsetWidth / 2 < (anchorBox.left + anchorBox.right) / 2;
      content.style.transformOrigin = `${fromRight ? "right" : "left"} ${spot.y >= anchorBox.bottom ? "top" : "bottom"}`;
    },
  });
  return handle;
}

// ---- Buttons and fields --------------------------------------------------------------------

export type ButtonWeight = "primary" | "plain" | "danger";

/** A button (`BanshoButton`). It answers a press by changing tone, never by moving. */
export function button(text: string, onClick: () => void, weight: ButtonWeight = "plain", leading?: IconName): HTMLButtonElement {
  const element = h("button", { type: "button", class: `ed-button ed-button-${weight}` });
  if (leading) element.append(icon(leading, 20));
  element.append(h("span", { class: "ed-button-text" }, text));
  element.addEventListener("click", () => onClick());
  return element;
}

/** A quiet action written straight on the surface, for "Cancel" and the like (`TextAction`). */
export function textAction(text: string, onClick: () => void, color: "body" | "ink" | "accent" = "body", leading?: IconName): HTMLButtonElement {
  const element = h("button", { type: "button", class: `ed-text-action ed-ink-${color}` });
  if (leading) element.append(icon(leading, 18));
  element.append(h("span", {}, text));
  element.addEventListener("click", () => onClick());
  return element;
}

export interface FieldOptions {
  readonly value?: string;
  readonly placeholder: string;
  readonly maxLength?: number;
  readonly leading?: IconName;
  readonly onDone?: () => void;
  readonly onInput?: (value: string) => void;
  readonly label?: string;
}

/** A single-line text field (`BanshoField`): a quiet filled shape that takes a blue edge while it has the cursor. */
export function field(options: FieldOptions): { element: HTMLElement; input: HTMLInputElement } {
  const input = h("input", {
    type: "text",
    class: "ed-field-input",
    placeholder: options.placeholder,
    maxlength: String(options.maxLength ?? 120),
    autocapitalize: "sentences",
    spellcheck: "false",
    "aria-label": options.label ?? options.placeholder,
  });
  input.value = options.value ?? "";
  const element = h("label", { class: "ed-field" });
  if (options.leading) element.append(icon(options.leading, 18));
  element.append(input);
  input.addEventListener("input", () => options.onInput?.(input.value));
  input.addEventListener("keydown", (event) => {
    if (event.key === "Enter" && options.onDone) {
      event.preventDefault();
      options.onDone();
    }
  });
  return { element, input };
}

// ---- Colours and choices -------------------------------------------------------------------

/** An ARGB number as CSS. */
export function cssColor(argb: number): string {
  const a = (argb >>> 24) & 0xff;
  const r = (argb >>> 16) & 0xff;
  const g = (argb >>> 8) & 0xff;
  const b = argb & 0xff;
  return a === 0xff ? `rgb(${r} ${g} ${b})` : `rgb(${r} ${g} ${b} / ${Math.round((a / 255) * 1000) / 1000})`;
}

export interface SwatchOptions {
  /** A CSS colour. */
  readonly color: string;
  readonly selected: boolean;
  readonly label: string;
  readonly onClick: () => void;
  /** The coloured dot's diameter; the swatch itself is always 40 across. */
  readonly diameter?: number;
  /** Drawn crossed through, standing for no colour at all. */
  readonly crossed?: boolean;
}

/**
 * A colour to pick (`Swatch`). The chosen one wears a blue ring set off by a
 * gap, so the mark reads on any colour, including white and black.
 */
export function swatch(options: SwatchOptions): HTMLButtonElement {
  const diameter = options.diameter ?? 24;
  const element = h("button", {
    type: "button",
    class: "ed-swatch",
    role: "radio",
    "aria-label": options.label,
    "aria-checked": String(options.selected),
  });
  element.style.setProperty("--dot", `${diameter}px`);
  const dot = h("span", { class: "ed-swatch-dot" });
  dot.style.background = options.color;
  if (options.crossed) dot.append(h("span", { class: "ed-swatch-cross" }));
  if (options.selected) element.append(h("span", { class: "ed-swatch-ring" }));
  element.append(dot);
  element.addEventListener("click", () => options.onClick());
  return element;
}

/**
 * A choice between a few named options, side by side in one quiet well
 * (`ChoiceRow`). The chosen option is a white tab lifted out of it.
 */
export function choiceRow(options: readonly string[], selected: number, onSelect: (index: number) => void): HTMLElement {
  const row = h("div", { class: "ed-choice-row", role: "radiogroup" });
  const tabs = options.map((text, index) => {
    const tab = h("button", { type: "button", class: "ed-choice", role: "radio" }, h("span", {}, text));
    tab.addEventListener("click", () => {
      mark(index);
      onSelect(index);
    });
    return tab;
  });
  const mark = (chosen: number): void => {
    tabs.forEach((tab, index) => tab.setAttribute("aria-checked", String(index === chosen)));
  };
  mark(selected);
  row.append(...tabs);
  return row;
}

// ---- Dialogs -------------------------------------------------------------------------------

export interface DialogOptions {
  readonly title: string;
  readonly body: Node[];
  readonly actions: Node[];
  readonly onDismiss: () => void;
  readonly maxWidth?: number;
  readonly layer?: HTMLElement;
}

/** A dialog (`BanshoDialog`): a white sheet with round corners, floating over a veil. */
export function openDialog(options: DialogOptions): PopupHandle {
  const title = h("h2", { class: "ed-dialog-title" }, options.title);
  const sheet = h(
    "div",
    { class: "ed-dialog ed-pop-in", role: "dialog", "aria-modal": "true" },
    title,
    h("div", { class: "ed-dialog-body" }, ...options.body),
    h("div", { class: "ed-dialog-actions" }, ...options.actions),
  );
  const id = `ed-dialog-${Math.random().toString(36).slice(2, 9)}`;
  title.id = id;
  sheet.setAttribute("aria-labelledby", id);
  sheet.style.setProperty("--dialog-width", `${options.maxWidth ?? 440}px`);
  return showPopup({
    content: sheet,
    dialog: true,
    onDismiss: options.onDismiss,
    ...(options.layer ? { layer: options.layer } : {}),
  });
}

/** A dialog that says one thing and has only a way to close it (`Notice`). */
export function openNotice(title: string, body: string, onClose: () => void, layer?: HTMLElement): PopupHandle {
  return openDialog({
    title,
    body: [h("p", { class: "ed-dialog-text" }, body)],
    actions: [textAction("Close", onClose, "ink")],
    onDismiss: onClose,
    ...(layer ? { layer } : {}),
  });
}

// ---- Tips ----------------------------------------------------------------------------------

let tip: HTMLElement | null = null;
let tipTimer = 0;

/** Takes down the tip showing, if any: its control has gone or changed. */
export function hideTip(): void {
  window.clearTimeout(tipTimer);
  tip?.remove();
  tip = null;
}

/**
 * A plain tip above a control, shown while the pointer rests on it, as
 * Material's `PlainTooltip` above the selection bar's buttons.
 */
export function withTip(control: HTMLElement, text: string): void {
  const show = (): void => {
    hideTip();
    if (!control.isConnected) return;
    tip = h("div", { class: "ed-tip", role: "tooltip" }, text);
    document.body.append(tip);
    const box = rectOf(control);
    const left = Math.min(
      Math.max((box.left + box.right) / 2 - tip.offsetWidth / 2, 4),
      window.innerWidth - tip.offsetWidth - 4,
    );
    placeAt(tip, { x: left, y: Math.max(box.top - 4 - tip.offsetHeight, 4) });
  };
  control.addEventListener("pointerenter", (event) => {
    if (event.pointerType === "touch") return;
    window.clearTimeout(tipTimer);
    tipTimer = window.setTimeout(show, 450);
  });
  control.addEventListener("pointerleave", hideTip);
  control.addEventListener("pointerdown", hideTip);
  control.addEventListener("blur", hideTip);
}

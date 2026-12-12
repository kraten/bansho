import { attrs, button, el, icon, markup, setMarkup, type IconName, type Scope } from "./kit";

/*
 * The controls the cards are made of, each as Android draws its own:
 * `ui/components/Controls.kt` (buttons, fields, swatches), Material 3's
 * slider and switch as the app colours them, and the tiles of
 * `VectorOptions.kt`.
 */

/** A small round button at one end of a card's head: Android's `HeadButton`. */
export function headButton(name: IconName, label: string, onClick: () => void): HTMLButtonElement {
  const node = button("bt-head-button", label, icon(name, "bt-icon-16"));
  node.addEventListener("click", onClick);
  return node;
}

/** A card's head: its name in the middle, a way out at the end. */
export function cardHead(title: string, onClose: () => void, start: Node | null = null, tall = false): HTMLElement {
  return el(
    "div",
    tall ? "bt-card-head bt-card-head-tall" : "bt-card-head",
    start,
    el("div", "bt-card-title", title),
    headButton("close", "Close", onClose),
  );
}

/**
 * An icon that acts as a button, bare until a finger is on it: Android's
 * `IconAction`, 44 across with a 24 point icon.
 */
export function iconAction(name: IconName, label: string, onClick: () => void): HTMLButtonElement {
  const node = button("bt-icon-action", label, icon(name, "bt-icon-24"));
  node.addEventListener("click", onClick);
  return node;
}

/** A button. It answers a press by changing tone, never by moving: Android's `BanshoButton`. */
export function textButton(text: string, onClick: () => void, primary = false): HTMLButtonElement {
  const node = button(primary ? "bt-button bt-button-primary" : "bt-button", null, el("span", "", text));
  node.addEventListener("click", onClick);
  return node;
}

/** A quiet action written straight on the surface: Android's `TextAction`. */
export function textAction(text: string, onClick: () => void, accent = false): HTMLButtonElement {
  const node = button(accent ? "bt-text-action bt-text-action-accent" : "bt-text-action", null, text);
  node.addEventListener("click", onClick);
  return node;
}

/** A single-line field: a quiet filled shape that takes a blue edge while it has the cursor. Android's `BanshoField`. */
export function field(options: {
  placeholder: string;
  leading?: IconName;
  maxLength?: number;
  pill?: boolean;
  onInput?: (text: string) => void;
  onDone?: () => void;
}): { element: HTMLElement; input: HTMLInputElement } {
  const input = el("input", "bt-field-input");
  attrs(input, {
    type: "text",
    placeholder: options.placeholder,
    maxlength: options.maxLength ?? 120,
    autocomplete: "off",
    spellcheck: "false",
    "aria-label": options.placeholder,
  });
  input.addEventListener("input", () => options.onInput?.(input.value));
  input.addEventListener("keydown", (event) => {
    if (event.key === "Enter" && options.onDone) {
      event.preventDefault();
      options.onDone();
    }
  });
  const element = el("label", options.pill ? "bt-field bt-field-pill" : "bt-field", options.leading ? icon(options.leading, "bt-icon-18 bt-field-leading") : null, input);
  return { element, input };
}

/**
 * Material 3's switch, as the app colours it: the accent when on, a quiet
 * ringed track when off.
 */
export function toggle(scope: Scope, label: string, checked: () => boolean, onChange: (on: boolean) => void, disabled = () => false): HTMLButtonElement {
  const node = button("bt-switch", label, el("span", "bt-switch-thumb"));
  attrs(node, { role: "switch" });
  node.addEventListener("click", () => {
    if (!disabled()) onChange(!checked());
  });
  scope.watch(() => {
    attrs(node, { "aria-checked": String(checked()), disabled: disabled() });
  });
  return node;
}

/** A label with a switch at the end of its row: Android's `SwitchRow`. */
export function switchRow(scope: Scope, label: string, checked: () => boolean, onChange: (on: boolean) => void): HTMLElement {
  return el("div", "bt-row", el("div", "bt-label bt-grow", label), toggle(scope, label, checked, onChange));
}

/**
 * Material 3's slider, as the app colours it: an accent track up to a tall
 * thin thumb, a pale one after it ending in a dot. A drag or a tap anywhere
 * on it moves the value; arrow keys step it.
 */
export function slider(
  scope: Scope,
  options: { label: string; min: number; max: number; value: () => number; onChange: (value: number) => void; whole?: boolean },
): HTMLElement {
  const node = el("div", "bt-slider", el("div", "bt-slider-active"), el("div", "bt-slider-thumb"), el("div", "bt-slider-inactive"), el("div", "bt-slider-stop"));
  attrs(node, { role: "slider", tabindex: 0, "aria-label": options.label, "aria-valuemin": options.min, "aria-valuemax": options.max });
  const span = options.max - options.min;
  const fromX = (clientX: number) => {
    const rect = node.getBoundingClientRect();
    // The track runs two points in from either end: half the thumb.
    const share = (clientX - rect.left - 2) / Math.max(1, rect.width - 4);
    const value = options.min + Math.min(Math.max(share, 0), 1) * span;
    return options.whole ? Math.round(value) : value;
  };
  let dragging: number | null = null;
  node.addEventListener("pointerdown", (event) => {
    if (event.button !== 0) return;
    event.preventDefault();
    node.focus();
    dragging = event.pointerId;
    node.setPointerCapture(event.pointerId);
    node.classList.add("bt-pressed");
    options.onChange(fromX(event.clientX));
  });
  node.addEventListener("pointermove", (event) => {
    if (dragging === event.pointerId) options.onChange(fromX(event.clientX));
  });
  const stop = (event: PointerEvent) => {
    if (dragging !== event.pointerId) return;
    dragging = null;
    node.classList.remove("bt-pressed");
  };
  node.addEventListener("pointerup", stop);
  node.addEventListener("pointercancel", stop);
  node.addEventListener("keydown", (event) => {
    const step = options.whole ? 1 : span / 40;
    const now = options.value();
    const next =
      event.key === "ArrowRight" || event.key === "ArrowUp"
        ? now + step
        : event.key === "ArrowLeft" || event.key === "ArrowDown"
          ? now - step
          : event.key === "Home"
            ? options.min
            : event.key === "End"
              ? options.max
              : null;
    if (next === null) return;
    event.preventDefault();
    options.onChange(Math.min(Math.max(next, options.min), options.max));
  });
  scope.watch(() => {
    const value = Math.min(Math.max(options.value(), options.min), options.max);
    node.style.setProperty("--bt-share", String(span > 0 ? (value - options.min) / span : 0));
    attrs(node, { "aria-valuenow": Math.round(value * 10) / 10 });
  });
  return node;
}

/** Choices as small tiles in a row, each a drawing of itself; the chosen one sits on the accent's tint. */
export function tiles<T>(
  scope: Scope,
  options: {
    choices: readonly T[];
    picked: () => T | null;
    label: (choice: T) => string;
    glyph: (choice: T) => string;
    width?: number;
    onPick: (choice: T) => void;
  },
): HTMLElement {
  const row = el("div", "bt-tiles");
  attrs(row, { role: "radiogroup" });
  const items = options.choices.map((choice) => {
    const art = el("span", "bt-tile-art");
    const tile = button("bt-tile", options.label(choice), art);
    attrs(tile, { role: "radio" });
    if (options.width !== undefined) tile.style.width = `${options.width}px`;
    tile.addEventListener("click", () => options.onPick(choice));
    row.append(tile);
    return { choice, tile, art };
  });
  scope.watch(() => {
    const picked = options.picked();
    for (const item of items) {
      attrs(item.tile, { "aria-checked": String(item.choice === picked) });
      setMarkup(item.art, options.glyph(item.choice));
    }
  });
  return row;
}

/** A section of a card: its name, then what belongs to it. */
export function section(title: string, ...content: Node[]): HTMLElement {
  return el("div", "bt-section", el("div", "bt-label", title), ...content);
}

/** A hairline across a card. */
export function rule(): HTMLElement {
  return el("div", "bt-rule");
}

/** A value in a quiet pill, as the figure beside a setting. */
export function valuePill(scope: Scope, text: () => string): HTMLElement {
  const pill = el("div", "bt-value-pill");
  scope.watch(() => {
    pill.textContent = text();
  });
  return pill;
}

/**
 * A colour to pick from a card or the selection bar. The chosen one wears a
 * blue ring set off by a gap, so the mark reads on any colour, including
 * white and black: Android's `Swatch`.
 */
export function swatch(color: string, selected: () => boolean, label: string, onClick: () => void, scope: Scope, diameter = 24, crossed = false): HTMLButtonElement {
  const dot = el("span", crossed ? "bt-swatch-dot bt-swatch-crossed" : "bt-swatch-dot");
  dot.style.setProperty("--bt-dot", `${diameter}px`);
  dot.style.background = color;
  const node = button("bt-swatch", label, el("span", "bt-swatch-ring"), dot);
  node.style.setProperty("--bt-dot", `${diameter}px`);
  attrs(node, { role: "radio" });
  node.addEventListener("click", onClick);
  scope.watch(() => {
    attrs(node, { "aria-checked": String(selected()) });
  });
  return node;
}

/** A plain drawing used as is. */
export function art(html: string, className = ""): Element {
  const node = markup(html);
  if (className) node.classList.add(...className.split(" "));
  return node;
}

/**
 * A stepped slider: a row of points on a hairline with a knob on the one
 * chosen. A tap on a point picks it; the knob can also be dragged along.
 * Android's `StepSlider`, sixteen points to a step.
 */
export function stepSlider(scope: Scope, names: readonly string[], picked: () => number, onPick: (index: number) => void): HTMLElement {
  const count = names.length;
  const reached = el("span", "bt-steps-reached");
  const knob = el("span", "bt-steps-knob");
  const dots = names.map(() => el("span", "bt-steps-dot"));
  const points = names.map((name, index) => {
    const point = button("bt-steps-point", name);
    attrs(point, { role: "radio" });
    // A key's press picks it; a pointer is followed by the slider itself.
    point.addEventListener("click", () => onPick(index));
    return point;
  });
  const node = el("div", "bt-steps", el("span", "bt-steps-line"), reached, ...dots, knob, ...points);
  attrs(node, { role: "radiogroup" });
  node.style.width = `${16 * count}px`;
  dots.forEach((dot, index) => (dot.style.left = `${8 + index * 16}px`));
  points.forEach((point, index) => (point.style.left = `${index * 16}px`));
  let pointer: number | null = null;
  const at = (clientX: number) => {
    const rect = node.getBoundingClientRect();
    const scale = rect.width / (16 * count) || 1;
    return Math.min(Math.max(Math.floor((clientX - rect.left) / scale / 16), 0), count - 1);
  };
  node.addEventListener("pointerdown", (event) => {
    if (event.button !== 0) return;
    event.preventDefault();
    pointer = event.pointerId;
    node.setPointerCapture(event.pointerId);
    const index = at(event.clientX);
    if (index !== picked()) onPick(index);
  });
  node.addEventListener("pointermove", (event) => {
    if (pointer !== event.pointerId) return;
    const index = at(event.clientX);
    if (index !== picked()) onPick(index);
  });
  const lift = (event: PointerEvent) => {
    if (pointer === event.pointerId) pointer = null;
  };
  node.addEventListener("pointerup", lift);
  node.addEventListener("pointercancel", lift);
  scope.watch(() => {
    const chosen = Math.min(Math.max(picked(), 0), count - 1);
    node.style.setProperty("--bt-knob", `${8 + chosen * 16}px`);
    dots.forEach((dot, index) => dot.classList.toggle("bt-reached", index <= chosen));
    points.forEach((point, index) => attrs(point, { "aria-checked": String(index === chosen) }));
  });
  return node;
}

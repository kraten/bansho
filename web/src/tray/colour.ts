import { attrs, button, css, el, type Scope } from "./kit";

/*
 * Colours: the dots a tool keeps at hand, the palette to swap them from, and
 * the way to any colour at all, as Android draws them in `ToolTray.kt`
 * (`ColourDot`), `ToolPanel.kt` (`Colours`, `SwapPalette`, `AnyColour`) and
 * `ColourPicker.kt`.
 */

/**
 * A colour to pick: a dot with a hair of edge, ringed in blue when it is the
 * one in use. The button is four points wider than the dot; the ring
 * reaches past it.
 */
export function colourDot(scope: Scope, color: () => number, picked: () => boolean, label: string, onClick: () => void, dot = 16): HTMLButtonElement {
  const fill = el("span", "bt-dot-fill");
  const node = button("bt-dot", label, fill, el("span", "bt-dot-ring"));
  node.style.setProperty("--bt-dot", `${dot}px`);
  attrs(node, { role: "radio" });
  node.addEventListener("click", onClick);
  scope.watch(() => {
    fill.style.background = css(color());
    attrs(node, { "aria-checked": String(picked()) });
  });
  return node;
}

/**
 * The way to any colour, at the end of a row of colours: a dot ringed in
 * every hue. When the colour in use is not one of the row's, it is that
 * colour, ringed, and it counts as the one picked.
 */
export function anyColourDot(scope: Scope, current: () => number, offered: () => boolean, open: () => boolean, onClick: () => void, dot = 24): HTMLButtonElement {
  const inner = el("span", "bt-any-inner");
  const node = button("bt-dot bt-any", "Any colour", el("span", "bt-any-band"), inner, el("span", "bt-dot-ring"));
  node.style.setProperty("--bt-dot", `${dot}px`);
  // The band of hues is three tenths of the dot's radius, never under two points.
  node.style.setProperty("--bt-band", `${Math.max((dot / 2) * 0.3, 2)}px`);
  node.addEventListener("click", onClick);
  scope.watch(() => {
    const custom = !offered();
    inner.style.background = custom ? css(current()) : "";
    attrs(node, { "aria-checked": String(custom), "aria-label": open() ? "Close the colour picker" : "Any colour", "aria-expanded": String(open()) });
  });
  return node;
}

/**
 * The way to any colour, under a palette: the hue-ringed dot and its name,
 * and, once it is opened, the picker, whose colour goes where the palette's would.
 */
export function anyColour(scope: Scope, current: () => number, offered: () => boolean, onPick: (argb: number) => void, dot: number): HTMLElement {
  let open = false;
  const box = el("div", "bt-any-colour");
  const row = el(
    "div",
    "bt-any-row",
    anyColourDot(scope, current, offered, () => open, () => {
      open = !open;
      scope.refresh();
    }, dot),
    el("span", "bt-value-text", "Any colour"),
  );
  const pickerHolder = el("div", "bt-contents");
  let picker: Scope | null = null;
  scope.watch(() => {
    if (open && !picker) {
      picker = scope.child();
      pickerHolder.replaceChildren(colourPicker(picker, current, onPick));
    } else if (!open && picker) {
      picker.dispose();
      picker = null;
      pickerHolder.replaceChildren();
    }
  });
  box.append(row, pickerHolder);
  return box;
}

// ---- Any colour at all ------------------------------------------------------------------------

/** `hsv` to opaque ARGB, as Compose's `Color.hsv`. */
export function hsvToArgb(hue: number, saturation: number, value: number): number {
  const f = (k: number) => {
    const at = (k + hue / 60) % 6;
    return value - value * saturation * Math.max(0, Math.min(at, 4 - at, 1));
  };
  const channel = (k: number) => Math.round(f(k) * 255);
  return ((0xff << 24) | (channel(5) << 16) | (channel(3) << 8) | channel(1)) >>> 0;
}

/** Opaque ARGB as hue (0 to 360), saturation and value, as Android's `Color.colorToHSV`. */
export function argbToHsv(argb: number): [number, number, number] {
  const r = ((argb >>> 16) & 0xff) / 255;
  const g = ((argb >>> 8) & 0xff) / 255;
  const b = (argb & 0xff) / 255;
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  const delta = max - min;
  let hue = 0;
  if (delta > 0) {
    if (max === r) hue = 60 * (((g - b) / delta) % 6);
    else if (max === g) hue = 60 * ((b - r) / delta + 2);
    else hue = 60 * ((r - g) / delta + 4);
  }
  if (hue < 0) hue += 360;
  return [hue, max === 0 ? 0 : delta / max, max];
}

/** `#RRGGBB`, as the picker writes a colour's code. */
export function hexCode(argb: number): string {
  return `#${(argb & 0xffffff).toString(16).toUpperCase().padStart(6, "0")}`;
}

/**
 * Any colour at all, for when a palette has not got it: a field of the
 * shades of one hue, light to the left, dark below, the hues beneath it, and
 * the colour so far beside its code. The colour is given to `onPick` when
 * the pen or finger lifts, so a drag across the field is one change, not dozens.
 */
export function colourPicker(scope: Scope, initial: () => number, onPick: (argb: number) => void): HTMLElement {
  let [hue, saturation, value] = [0, 0, 0];
  const chosen = () => hsvToArgb(hue, saturation, value);
  const fieldThumb = el("span", "bt-picker-thumb");
  const field = el("div", "bt-picker-field", fieldThumb);
  const hueThumb = el("span", "bt-picker-thumb");
  const hueBar = el("div", "bt-picker-hue", el("span", "bt-picker-hue-bar"), hueThumb);
  const sample = el("span", "bt-picker-sample");
  const code = el("span", "bt-picker-code");
  attrs(field, { role: "slider", "aria-label": "Shade", tabindex: 0 });
  attrs(hueBar, { role: "slider", "aria-label": "Hue", tabindex: 0, "aria-valuemin": 0, "aria-valuemax": 360 });

  const show = () => {
    const color = css(chosen());
    field.style.setProperty("--bt-hue", css(hsvToArgb(hue, 1, 1)));
    fieldThumb.style.left = `${saturation * 100}%`;
    fieldThumb.style.top = `${(1 - value) * 100}%`;
    fieldThumb.style.background = color;
    hueThumb.style.left = `${(hue / 360) * 100}%`;
    hueThumb.style.background = css(hsvToArgb(hue, 1, 1));
    sample.style.background = color;
    code.textContent = hexCode(chosen());
    attrs(field, { "aria-valuetext": hexCode(chosen()) });
    attrs(hueBar, { "aria-valuenow": Math.round(hue), "aria-valuetext": `${Math.round(hue)}°` });
  };

  // Taken from outside only when it differs from what is shown, so a grey keeps the hue it was made from.
  scope.watch(() => {
    const now = initial() >>> 0;
    if (chosen() !== now) [hue, saturation, value] = argbToHsv(now);
    show();
  });

  track(field, (x, y) => {
    saturation = x;
    value = 1 - y;
    show();
  }, () => onPick(chosen()));
  track(hueBar, (x) => {
    hue = x * 359.9;
    show();
  }, () => onPick(chosen()));
  field.addEventListener("keydown", (event) => {
    const step = 0.02;
    const moves: Record<string, () => void> = {
      ArrowRight: () => (saturation = Math.min(1, saturation + step)),
      ArrowLeft: () => (saturation = Math.max(0, saturation - step)),
      ArrowUp: () => (value = Math.min(1, value + step)),
      ArrowDown: () => (value = Math.max(0, value - step)),
    };
    const move = moves[event.key];
    if (!move) return;
    event.preventDefault();
    move();
    show();
    onPick(chosen());
  });
  hueBar.addEventListener("keydown", (event) => {
    if (event.key !== "ArrowRight" && event.key !== "ArrowLeft") return;
    event.preventDefault();
    hue = Math.min(359.9, Math.max(0, hue + (event.key === "ArrowRight" ? 3 : -3)));
    show();
    onPick(chosen());
  });

  return el("div", "bt-picker", field, hueBar, el("div", "bt-picker-row", sample, code));
}

/** Follows one finger or pen from down to lift, reporting where it is as shares of the area, 0 to 1. */
function track(area: HTMLElement, onMove: (x: number, y: number) => void, onLift: () => void): void {
  let pointer: number | null = null;
  const move = (event: PointerEvent) => {
    const rect = area.getBoundingClientRect();
    onMove(
      Math.min(Math.max((event.clientX - rect.left) / Math.max(1, rect.width), 0), 1),
      Math.min(Math.max((event.clientY - rect.top) / Math.max(1, rect.height), 0), 1),
    );
  };
  area.addEventListener("pointerdown", (event) => {
    if (event.button !== 0) return;
    event.preventDefault();
    pointer = event.pointerId;
    area.setPointerCapture(event.pointerId);
    move(event);
  });
  area.addEventListener("pointermove", (event) => {
    if (pointer === event.pointerId) move(event);
  });
  const lift = (event: PointerEvent) => {
    if (pointer !== event.pointerId) return;
    pointer = null;
    onLift();
  };
  area.addEventListener("pointerup", lift);
  area.addEventListener("pointercancel", lift);
}

// ---- The colours a tool keeps, on its card ---------------------------------------------------

const PANEL_COLUMNS = 5;

/** Rows of five, each spread across the card. */
function rowsOfFive(items: HTMLElement[], className: string): HTMLElement {
  const rows = el("div", className);
  for (let at = 0; at < items.length; at += PANEL_COLUMNS) rows.append(el("div", "bt-dot-row", ...items.slice(at, at + PANEL_COLUMNS)));
  return rows;
}

/**
 * The colours a tool keeps at hand, and under them the whole palette: a tap
 * there swaps the colour in use for another. Android's `Colours`.
 */
export function colours(
  scope: Scope,
  options: {
    label: string;
    colors: () => readonly number[];
    picked: () => number;
    palette: () => readonly number[];
    onPick: (index: number) => void;
    onSwap: (argb: number) => void;
    withPalette: boolean;
  },
): HTMLElement {
  const count = options.colors().length;
  const dots = Array.from({ length: count }, (_, index) =>
    colourDot(scope, () => options.colors()[index] ?? 0, () => index === options.picked(), `Colour ${index + 1}`, () => options.onPick(index), 30),
  );
  const rows = rowsOfFive(dots, "bt-dot-rows");
  attrs(rows, { role: "radiogroup" });
  const box = el("div", "bt-colours", el("div", "bt-label", options.label), rows);
  if (options.withPalette) box.append(swapPalette(scope, () => options.colors()[options.picked()] ?? 0, options.palette(), options.onSwap));
  return box;
}

/** The whole palette, a tap on which swaps the colour in use for another. Android's `SwapPalette`. */
export function swapPalette(scope: Scope, current: () => number, palette: readonly number[], onSwap: (argb: number) => void): HTMLElement {
  const dots = palette.map((argb, index) => colourDot(scope, () => argb, () => argb === current(), `Palette colour ${index + 1}`, () => onSwap(argb), 24));
  return el(
    "div",
    "bt-swap",
    el("div", "bt-value-text bt-quiet bt-swap-label", "Swap the chosen colour for"),
    rowsOfFive(dots, "bt-dot-rows bt-dot-rows-tight"),
    anyColour(scope, current, () => palette.includes(current()), onSwap, 24),
  );
}

/**
 * The wider palette, in a small light panel that opens above the colour it
 * will replace: Android's `PalettePopup`. As wide as the palette's rows, so
 * the colour picker under them matches.
 */
export function palettePanel(scope: Scope, palette: readonly number[], current: () => number, onChoose: (argb: number) => void): HTMLElement {
  const rows = el("div", "bt-palette-rows");
  for (let at = 0; at < palette.length; at += PANEL_COLUMNS) {
    rows.append(
      el(
        "div",
        "bt-palette-row",
        ...palette.slice(at, at + PANEL_COLUMNS).map((argb, column) =>
          colourDot(scope, () => argb, () => argb === current(), `Palette colour ${at + column + 1}`, () => onChoose(argb), 22),
        ),
      ),
    );
  }
  return el(
    "div",
    "bt-palette",
    el("div", "bt-palette-title", "Choose a colour"),
    rows,
    anyColour(scope, current, () => palette.includes(current()), onChoose, 22),
  );
}

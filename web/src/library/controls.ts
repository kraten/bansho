/*
 * The library's controls, as Android's `ui/components/Controls.kt` draws
 * them: bare icons that act as buttons, quiet text actions, filled buttons,
 * colour swatches, filter chips, fields and segmented choices. Every one
 * answers a press by changing tone, never by moving.
 */

import { ICONS } from "../ui/icons";
import { h, svg } from "../ui/dom";

export type IconName = keyof typeof ICONS;

/** An icon from Bansho's own set, drawn in the current text colour at `size` pixels. */
export function glyph(name: IconName, size: number, className = ""): HTMLSpanElement {
  const span = h("span", { class: `lib-glyph ${className}`.trim(), "aria-hidden": "true" });
  span.style.setProperty("--glyph", `${size}px`);
  span.append(svg(ICONS[name]));
  return span;
}

/**
 * An icon that acts as a button (`IconAction`): 48 pixels to touch, a 44
 * pixel round patch of tone under a finger, a 24 pixel icon.
 */
export function iconAction(options: {
  icon: IconName;
  label: string;
  onClick: (event: MouseEvent) => void;
  /** A CSS colour for the icon; ink unless given. */
  tint?: string;
  className?: string;
}): HTMLButtonElement {
  const button = h("button", {
    type: "button",
    class: `lib-icon-action ${options.className ?? ""}`.trim(),
    "aria-label": options.label,
    title: options.label,
  });
  if (options.tint) button.style.setProperty("--tint", options.tint);
  button.append(glyph(options.icon, 24));
  button.addEventListener("click", options.onClick);
  return button;
}

export type TextActionColor = "body" | "ink" | "accent" | "danger";

/** A quiet action written straight on the surface, for "Cancel" and the like (`TextAction`). */
export function textAction(text: string, onClick: () => void, color: TextActionColor = "body"): HTMLButtonElement {
  const button = h("button", { type: "button", class: `lib-text-action lib-text-action--${color}` }, text);
  button.addEventListener("click", onClick);
  return button;
}

export type ButtonWeight = "primary" | "plain" | "danger";

/** A filled button (`BanshoButton`). */
export function filledButton(text: string, onClick: () => void, weight: ButtonWeight = "plain"): HTMLButtonElement {
  const button = h("button", { type: "button", class: `lib-button lib-button--${weight}` }, text);
  button.addEventListener("click", onClick);
  return button;
}

/**
 * A colour to pick (`Swatch`). The chosen one wears a blue ring set off by a
 * gap, so the mark reads on any colour, white and black included.
 */
export function swatch(options: {
  color: string;
  selected: boolean;
  label: string;
  onClick: () => void;
  diameter?: number;
}): HTMLButtonElement {
  const button = h("button", {
    type: "button",
    class: "lib-swatch",
    role: "radio",
    "aria-checked": String(options.selected),
    "aria-label": options.label,
    title: options.label,
  });
  button.style.setProperty("--diameter", `${options.diameter ?? 24}px`);
  button.style.setProperty("--swatch", options.color);
  button.append(h("span", { class: "lib-swatch-ring" }), h("span", { class: "lib-swatch-dot" }));
  button.addEventListener("click", options.onClick);
  return button;
}

/** Marks one swatch in a row as chosen, at once, before the change it asks for comes back. */
export function chooseSwatch(row: HTMLElement, chosen: HTMLElement): void {
  for (const swatchButton of row.querySelectorAll<HTMLElement>(".lib-swatch")) {
    swatchButton.setAttribute("aria-checked", String(swatchButton === chosen));
  }
}

/**
 * A chip that filters a list (`FilterChip`). The one in force is a tinted
 * pill; with `nameOnlyWhenChosen`, a chip with an icon shows the icon alone
 * while it waits and opens out to show its name once it is chosen.
 */
export function filterChip(options: {
  text: string;
  selected: boolean;
  onClick: () => void;
  icon?: IconName;
  nameOnlyWhenChosen?: boolean;
}): HTMLButtonElement {
  const named = !options.icon || options.selected || !options.nameOnlyWhenChosen;
  const button = h("button", {
    type: "button",
    role: "tab",
    class: `lib-chip${options.selected ? " lib-chip--selected" : ""}${named ? " lib-chip--named" : ""}`,
    "aria-selected": String(options.selected),
  });
  if (!named) {
    button.setAttribute("aria-label", options.text);
    button.title = options.text;
  }
  if (options.icon) button.append(glyph(options.icon, 20));
  if (named) button.append(h("span", { class: "lib-chip-text" }, options.text));
  button.addEventListener("click", options.onClick);
  return button;
}

/** A small heading inside a menu or panel, set apart by colour alone (`SectionLabel`). */
export function sectionLabel(text: string, className = ""): HTMLDivElement {
  return h("div", { class: `lib-section-label ${className}`.trim() }, text);
}

/**
 * A single-line text field (`BanshoField`): a quiet filled shape that takes a
 * blue edge while it has the cursor. Enter does `onDone`.
 */
export function textField(options: { value: string; placeholder: string; label: string; onDone?: () => void }): {
  element: HTMLLabelElement;
  input: HTMLInputElement;
} {
  const input = h("input", {
    class: "lib-field-input",
    type: "text",
    maxlength: "120",
    autocomplete: "off",
    autocapitalize: "sentences",
    spellcheck: "false",
    placeholder: options.placeholder,
    "aria-label": options.label,
  });
  input.value = options.value;
  input.addEventListener("keydown", (event) => {
    if (event.key === "Enter" && options.onDone) {
      event.preventDefault();
      options.onDone();
    }
  });
  const element = h("label", { class: "lib-field" }, input);
  return { element, input };
}

/**
 * A choice between a few named options in one quiet well (`ChoiceRow`). The
 * chosen option is a white tab lifted out of it.
 */
export function choiceRow(options: readonly string[], selected: number, onSelect: (index: number) => void): HTMLDivElement {
  const row = h("div", { class: "lib-choice-row", role: "radiogroup" });
  const buttons = options.map((text, index) => {
    const button = h("button", {
      type: "button",
      class: "lib-choice",
      role: "radio",
      "aria-checked": String(index === selected),
    }, text);
    button.addEventListener("click", () => {
      buttons.forEach((b, i) => b.setAttribute("aria-checked", String(i === index)));
      onSelect(index);
    });
    return button;
  });
  row.append(...buttons);
  return row;
}

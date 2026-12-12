import { TEXT_FONTS, ensureFont, fontFamily, type FontGroup } from "../ink/text";
import { attrs, button, dropDown, el, icon, Popup, type Scope } from "./kit";

/*
 * The fonts typed words can be set in, as Android offers them in
 * `FontPicker.kt`: grouped by kind, each named in its own face.
 */

const GROUP_NAMES: Record<FontGroup, string> = {
  sans: "Sans serif",
  serif: "Serif",
  mono: "Monospace",
  handwriting: "Handwriting",
  display: "Display",
};
const GROUPS: readonly FontGroup[] = ["sans", "serif", "mono", "handwriting", "display"];

function fontOf(id: string) {
  return TEXT_FONTS.find((font) => font.id === id) ?? TEXT_FONTS[0]!;
}

/**
 * Every font typed words can be set in, under the name of its group. Each is
 * shown in its own face, after a sample of its letters where an icon would
 * stand, and the one in use is ticked: none, when `current` is null.
 */
export function fontChoices(current: string | null, onPick: (id: string) => void): HTMLElement {
  const list = el("div", "bt-font-list");
  attrs(list, { role: "listbox", "aria-label": "Font" });
  for (const group of GROUPS) {
    list.append(el("div", "bt-font-group", GROUP_NAMES[group]));
    for (const font of TEXT_FONTS.filter((each) => each.group === group)) {
      // Fetched now, so every name can be read in its own face.
      ensureFont(font.id);
      const chosen = font.id === current;
      const sample = el("span", "bt-font-sample", "Aa");
      const name = el("span", "bt-font-name", font.name);
      sample.style.fontFamily = fontFamily(font.id);
      name.style.fontFamily = fontFamily(font.id);
      const row = button("bt-font-row", font.name, sample, name, chosen ? icon("check", "bt-icon-18 bt-font-check") : null);
      attrs(row, { role: "option", "aria-selected": String(chosen) });
      row.addEventListener("click", () => onPick(font.id));
      list.append(row);
    }
  }
  return list;
}

/**
 * The font in use, named in its own face, that opens the list of fonts to
 * choose from. `quiet` draws it as the tray's menu draws its words;
 * otherwise it is a field on a card.
 */
export function fontButton(scope: Scope, current: () => string, onPick: (id: string) => void, quiet: boolean): HTMLButtonElement {
  const name = el("span", "bt-font-button-name");
  const node = button(quiet ? "bt-font-button bt-font-button-quiet" : "bt-font-button", null, name, icon("chevronDown", "bt-icon-16"));
  let menu: Popup | null = null;
  node.addEventListener("click", () => {
    if (menu?.isOpen) return;
    const list = fontChoices(current(), (id) => {
      menu?.close();
      onPick(id);
    });
    const card = el("div", "bt-menu bt-font-menu", list);
    menu = new Popup(card, {
      anchor: node,
      place: (anchor, size, window) => dropDown(anchor, size, window),
      onDismiss: () => scope.refresh(),
    });
    scope.refresh();
    // The font in use is in view when the list opens.
    list.querySelector<HTMLElement>("[aria-selected='true']")?.scrollIntoView({ block: "nearest" });
  });
  scope.onDispose(() => menu?.close());
  scope.watch(() => {
    const font = fontOf(current());
    ensureFont(font.id);
    name.textContent = font.name;
    name.style.fontFamily = fontFamily(font.id);
    attrs(node, { "aria-label": `Font: ${font.name}`, "aria-expanded": String(menu?.isOpen === true) });
  });
  return node;
}

/*
 * The cards that open from the selection bar and are the editor's own
 * (Android's `SelectionCards.kt` and the arrange card inside `SelectionBar`):
 * where the selection leads, its rows and columns, and where it stands in the
 * stack. The colour, fill, style and font cards are the tray's
 * (`web/src/tray`), so they look as the tray's own cards do.
 */

import { h } from "../ui/dom";
import { button, choiceRow, field, menuItem, type IconName } from "./controls";
import { LINK_MAX_LENGTH, cleanWeb, isWeb, linkedPage, pageLink, type Arrange, type PageInfo, type SelectionTable } from "./model";

const ARRANGE: readonly { move: Arrange; label: string; icon: IconName }[] = [
  { move: "toFront", label: "Bring to front", icon: "toFront" },
  { move: "forward", label: "Bring forward", icon: "forward" },
  { move: "backward", label: "Send backward", icon: "backward" },
  { move: "toBack", label: "Send to back", icon: "toBack" },
];

/** Where the selection stands in the stack. The card stays open, so a selection can be stepped back or forth more than once. */
export function arrangeCard(onArrange: (move: Arrange) => void): HTMLElement {
  return h("div", { class: "ed-arrange-card", role: "menu" }, ...ARRANGE.map((choice) => menuItem({ icon: choice.icon, label: choice.label, onClick: () => onArrange(choice.move) })));
}

/** A change to a table selected alone. */
export type TableEdit = "addRow" | "addColumn" | "removeRow" | "removeColumn" | "toggleHeader";

/** A table's most rows and columns (Android's `TableElement.MAX_ROWS`, `MAX_COLUMNS`). */
export const TABLE_MAX_ROWS = 60;
export const TABLE_MAX_COLUMNS = 20;

/** The rows, columns and heading of a table selected alone (`TableCard`). The card stays open, so a table can grow a step at a time. */
export function tableCard(table: SelectionTable, onEdit: (edit: TableEdit) => void): HTMLElement {
  return h(
    "div",
    { class: "ed-arrange-card", role: "menu" },
    menuItem({ icon: "rowAdd", label: "Add a row", enabled: table.rows < TABLE_MAX_ROWS, onClick: () => onEdit("addRow") }),
    menuItem({ icon: "columnAdd", label: "Add a column", enabled: table.columns < TABLE_MAX_COLUMNS, onClick: () => onEdit("addColumn") }),
    menuItem({ icon: "rowRemove", label: "Remove the last row", enabled: table.rows > 1, onClick: () => onEdit("removeRow") }),
    menuItem({ icon: "columnRemove", label: "Remove the last column", enabled: table.columns > 1, onClick: () => onEdit("removeColumn") }),
    menuItem({ icon: "heading", label: "Heading row", checked: table.header, onClick: () => onEdit("toggleHeader") }),
  );
}

/**
 * Where the selection leads (`LinkCard`): a page of this notebook, or a web
 * address. A tap on its chain mark, or on it while the notebook is locked for
 * reading, then goes there. Null takes the link off.
 */
export function linkCard(current: string | null, pages: readonly PageInfo[], onLink: (link: string | null) => void, relayout: () => void): HTMLElement {
  const card = h("div", { class: "ed-link-card" });
  const linked = linkedPage(current);
  let web = isWeb(current) ? 1 : 0;
  const body = h("div", {});
  const render = (chosen = false): void => {
    if (web === 0) {
      const list = h("div", { class: "ed-link-pages", role: "menu" });
      for (const page of pages) {
        list.append(menuItem({ icon: "page", label: `Page ${page.number}`, checked: page.id === linked, onClick: () => onLink(pageLink(page.id)) }));
      }
      body.replaceChildren(list);
    } else {
      let url = cleanWeb(isWeb(current) ? (current ?? "") : "");
      const apply = button("Link", () => {
        if (url) onLink(url);
      }, "primary");
      const address = field({
        value: isWeb(current) ? (current ?? "") : "",
        placeholder: "Paste a link or a YouTube address",
        maxLength: LINK_MAX_LENGTH,
        leading: "link",
        label: "Web address",
        onDone: () => {
          if (url) onLink(url);
        },
        onInput: (value) => {
          url = cleanWeb(value);
          apply.disabled = url === null || url === current;
        },
      });
      apply.disabled = url === null || url === current;
      body.replaceChildren(h("div", { class: "ed-link-web" }, address.element, apply));
      // Chosen just now, the address is the next thing to give.
      if (chosen) requestAnimationFrame(() => address.input.focus());
    }
    relayout();
  };
  card.append(
    h("p", { class: "ed-link-title" }, "Link to"),
    choiceRow(["Page", "Web address"], web, (index) => {
      web = index;
      render(true);
    }),
    body,
  );
  if (current !== null) {
    card.append(h("div", { class: "ed-link-remove" }, menuItem({ icon: "unlink", label: "Remove link", danger: true, onClick: () => onLink(null) })));
  }
  render();
  return card;
}

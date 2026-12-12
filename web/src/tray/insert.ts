import { isValidLink, isWebLink } from "../model/pageFile";
import { youTubeId } from "../ink/place";
import { cardHead, field, textAction, textButton, toggle } from "./controls";
import { attrs, button, el, type Scope } from "./kit";

/*
 * The cards of the link card and the table card in the tray: Android's
 * `InsertPanel.kt`. A YouTube address becomes a video whose title and
 * picture are fetched as it is added, as on Android. A browser may not read
 * other sites' pages, so any other address is added without the preview
 * Android fetches for it, and the card says so.
 */

/** The longest web address a link may hold, as Android's `Links.MAX_LENGTH`. */
const LINK_MAX_LENGTH = 2048;

/**
 * A web address as typed or pasted, made whole: trimmed, and given
 * `https://` when it has no scheme. Null when it is not one. Android's `Links.cleanWeb`.
 */
export function cleanWeb(text: string): string | null {
  let trimmed = text.trim();
  if (trimmed.startsWith("<") && trimmed.endsWith(">")) trimmed = trimmed.slice(1, -1);
  if (trimmed === "") return null;
  const whole = trimmed.includes("://") ? trimmed : `https://${trimmed}`;
  return isWebLink(whole) && isValidLink(whole) ? whole : null;
}

/**
 * What can be added from the web: the card of the tray's link card. A web
 * address becomes a link, and a YouTube address a video. `onWeb` is told
 * the address, and that no page preview was asked for.
 */
export function insertPanel(scope: Scope, onWeb: (url: string, preview: boolean) => void, onDismiss: () => void): HTMLElement {
  let url: string | null = null;
  const add = textButton("Add link", () => {
    if (url) onWeb(url, false);
  }, true);
  const address = field({
    placeholder: "Paste a link or a YouTube address",
    leading: "link",
    maxLength: LINK_MAX_LENGTH,
    onInput: (text) => {
      url = cleanWeb(text);
      add.disabled = url === null;
      // A YouTube address becomes a video, as on Android: it has no preview to ask for.
      const video = url !== null && youTubeId(url) !== null;
      const words = add.querySelector("span") ?? add;
      words.textContent = video ? "Add video" : "Add link";
      previewRow.hidden = video;
      offline.hidden = video;
    },
    onDone: () => {
      if (url) onWeb(url, false);
    },
  });
  add.disabled = true;
  const paste = textAction("Paste", () => {
    const clipboard = navigator.clipboard;
    if (!clipboard?.readText) {
      address.input.focus();
      return;
    }
    clipboard
      .readText()
      .then((text) => {
        if (text.trim() === "") return;
        address.input.value = text.trim();
        address.input.dispatchEvent(new Event("input"));
      })
      .catch(() => {
        // The browser keeps its clipboard to itself until asked by a key: the field is ready for one.
        address.input.focus();
      });
  }, true);
  const previewRow = el(
    "div",
    "bt-row bt-preview-row",
    el("div", "bt-note bt-body bt-grow", "Show a preview of the page"),
    toggle(scope, "Show a preview of the page", () => false, () => {}, () => true),
  );
  const offline = el("div", "bt-note bt-quiet bt-offline-note", "A browser may not read other sites' pages, so the web fetches no preview: the link is added as a link.");
  const card = el(
    "div",
    "bt-sheet bt-picker-card bt-insert-card",
    cardHead("Add a link", onDismiss),
    el("div", "bt-label bt-field-label", "Web address"),
    el("div", "bt-row", el("div", "bt-grow", address.element), paste),
    previewRow,
    offline,
    el("div", "bt-wide", add),
  );
  attrs(card, { role: "dialog", "aria-label": "Add a link" });
  queueMicrotask(() => address.input.focus({ preventScroll: true }));
  return card;
}

/** The most rows and columns the table grid offers at a glance. */
const GRID_ROWS = 6;
const GRID_COLUMNS = 8;

/**
 * The card of the tray's table: a grid of small squares. The one a pen
 * points at, or a finger presses, fills with all those above and left of
 * it, and the size is named. Lifting there adds a table of that many rows and columns.
 */
export function tablePanel(onTable: (rows: number, columns: number) => void, onDismiss: () => void): HTMLElement {
  let rows = 0;
  let columns = 0;
  const size = el("div", "bt-note bt-quiet", "Point at a size");
  const cells: HTMLButtonElement[] = [];
  const grid = el("div", "bt-table-grid");
  const show = () => {
    size.textContent = rows > 0 ? `${rows} by ${columns}` : "Point at a size";
    for (const cell of cells) {
      const r = Number(cell.dataset.row);
      const c = Number(cell.dataset.column);
      cell.classList.toggle("bt-filled", r <= rows && c <= columns);
    }
  };
  for (let r = 1; r <= GRID_ROWS; r++) {
    for (let c = 1; c <= GRID_COLUMNS; c++) {
      const cell = button("bt-table-cell", `${r} by ${c}`);
      cell.dataset.row = String(r);
      cell.dataset.column = String(c);
      const point = () => {
        rows = r;
        columns = c;
        show();
      };
      cell.addEventListener("pointerenter", point);
      cell.addEventListener("pointerdown", point);
      cell.addEventListener("focus", point);
      cell.addEventListener("click", () => onTable(r, c));
      cells.push(cell);
      grid.append(cell);
    }
  }
  const card = el(
    "div",
    "bt-sheet bt-picker-card bt-table-card",
    cardHead("Add a table", onDismiss),
    el("div", "bt-row bt-table-size", el("div", "bt-label bt-grow", "Size"), size),
    grid,
  );
  attrs(card, { role: "dialog", "aria-label": "Add a table" });
  return card;
}

/*
 * Actions for what is selected (Android's `SelectionBar` in `EditorScreen.kt`),
 * as icons, placed beside the selection without covering it, and between the
 * bars at the top and the tray at the foot. Boxes of words add their own:
 * font, letter size, bold, italic, underline, strike-through and alignment.
 * Each card opens beside the selection, never over it.
 */

import { h } from "../ui/dom";
import { hideTip, icon, placeAt, rectOf, showPopup, sizeOf, windowSize, withTip, type IconName, type PopupHandle } from "./controls";
import {
  nextAlign,
  selectionButtons,
  sizeSteps,
  type Arrange,
  type PageInfo,
  type SelectionButton,
  type SelectionInfo,
  type SelectionLook,
  type StyleEdit,
  type WordsEdit,
} from "./model";
import { besideSelection, selectionBarSpot, type Size } from "./placement";
import { arrangeCard, linkCard, tableCard, type TableEdit } from "./selectionCards";
import { colourCard, fillCard, fontChoices, selectionStyleCard } from "../tray";

export interface SelectionBarState {
  readonly selection: SelectionInfo;
  /** The canvas the selection is on: the bar stands inside it. */
  readonly canvas: Size;
  /** How far down the bars at the top reach. */
  readonly topReserve: number;
  /** How far up the tray reaches. */
  readonly bottomReserve: number;
  /** The notebook's pages, for the link card. */
  readonly pages: readonly PageInfo[];
}

export interface SelectionBarCallbacks {
  deleteSelection(): void;
  duplicateSelection(): void;
  /** Recolours the ink and line art selected. */
  recolorSelection(argb: number): void;
  /** Changes how the boxes of words selected are set. */
  restyleWords(edit: WordsEdit): void;
  /** Done: the selection is let go. */
  clearSelection(): void;
  /** Moves the selection back or forth in the stack of what is on its page. */
  arrangeSelection(move: Arrange): void;
  /** Changes the look of the shapes and lines selected. */
  restyleSelection(edit: StyleEdit): void;
  /** Makes what is selected lead to a page or a web address, or to nowhere when null. */
  linkSelection(link: string | null): void;
  /** Changes the table selected alone. */
  editTable(edit: TableEdit): void;
  /** Takes the background out of the picture selected alone. */
  removeBackground(): void;
}

type Card = "style" | "colour" | "fill" | "arrange" | "link" | "table" | "font";

/** A card open beside the selection: what it is, its popup, and how to show it a changed selection or take it down. */
interface OpenCard {
  readonly kind: Card;
  readonly popup: PopupHandle;
  readonly body: HTMLElement;
  update: ((selection: SelectionInfo) => void) | null;
  dispose: (() => void) | null;
}

/** The bar's buttons: the icon, what it is called, and the card it opens or the thing it does. */
const BUTTONS: Record<Exclude<SelectionButton, "rule" | "size">, { icon: IconName; label: string }> = {
  font: { icon: "font", label: "Font" },
  bold: { icon: "bold", label: "Bold" },
  italic: { icon: "italic", label: "Italic" },
  underline: { icon: "underline", label: "Underline" },
  strike: { icon: "strike", label: "Strike through" },
  align: { icon: "alignStart", label: "Lines start at the left" },
  style: { icon: "tune", label: "Style" },
  fill: { icon: "fill", label: "Fill" },
  colour: { icon: "colour", label: "Colour" },
  table: { icon: "table", label: "Rows and columns" },
  cutout: { icon: "cutout", label: "Remove background" },
  link: { icon: "link", label: "Link" },
  arrange: { icon: "toFront", label: "Arrange" },
  duplicate: { icon: "copy", label: "Duplicate" },
  delete: { icon: "trash", label: "Delete" },
  done: { icon: "check", label: "Done" },
};

const ALIGN_LOOK = {
  start: { icon: "alignStart", label: "Lines start at the left" },
  center: { icon: "alignCenter", label: "Lines centred" },
  end: { icon: "alignEnd", label: "Lines end at the right" },
} as const satisfies Record<string, { icon: IconName; label: string }>;

/** Room between the bar and the selection, and between the bar and the window's edges. */
const MARGIN = 10;
/** Room between a card and the selection. */
const CARD_GAP = 14;
/** Room round a card, for its shadow. */
const CARD_ROOM = 12;

export class SelectionBar {
  /** The bar. Put it in an element that covers the canvas and is positioned, so the bar can stand on it. */
  readonly element: HTMLElement;
  private state: SelectionBarState | null = null;
  private shape = "";
  private card: OpenCard | null = null;

  constructor(private readonly on: SelectionBarCallbacks) {
    this.element = h("div", { class: "ed-selection-bar ed-edge", role: "toolbar", "aria-label": "Selection" });
    this.element.hidden = true;
  }

  /** Shows the bar for this selection, or puts it away when there is none. */
  update(state: SelectionBarState | null): void {
    const before = this.state;
    this.state = state;
    if (!state) {
      if (!this.element.hidden) hideTip();
      this.element.hidden = true;
      this.closeCard();
      return;
    }
    this.element.hidden = false;
    // The buttons are built again only when what they show has changed.
    const shape = JSON.stringify({ buttons: selectionButtons(state.selection), words: state.selection.words, link: state.selection.link ?? null });
    if (shape !== this.shape) {
      this.shape = shape;
      this.render(state.selection);
    }
    this.place();
    // A card open on the selection follows it, and shows what has changed.
    if (this.card) {
      const kind = this.card.kind;
      const selection = state.selection;
      const gone =
        (kind === "style" && !selection.look) ||
        (kind === "fill" && !selection.look?.boxes) ||
        (kind === "table" && !selection.table) ||
        (kind === "font" && !selection.words) ||
        (kind === "colour" && selection.canRecolour === false);
      if (gone) this.closeCard();
      else if (before && JSON.stringify(before.selection) !== JSON.stringify(selection)) {
        // The tray's cards show a change in place; the editor's own are built again.
        if (this.card.update) this.card.update(selection);
        else if (kind === "table") this.fillCard(kind);
        this.card.popup.reposition();
      } else this.card.popup.reposition();
    }
  }

  /** Shuts the card the bar has open, if any. */
  closeCard(): void {
    this.card?.dispose?.();
    this.card?.popup.close();
    this.card = null;
    for (const button of this.element.querySelectorAll(".ed-bar-button[aria-expanded]")) button.setAttribute("aria-expanded", "false");
  }

  /** Where the bar stands, now its size is known. */
  private place(): void {
    const state = this.state;
    if (!state) return;
    const { selection, canvas } = state;
    const spot = selectionBarSpot(
      { left: Math.round(selection.left), top: Math.round(selection.top), right: Math.round(selection.right), bottom: Math.round(selection.bottom) },
      { width: this.element.offsetWidth, height: this.element.offsetHeight },
      canvas,
      state.topReserve + MARGIN,
      canvas.height - state.bottomReserve - MARGIN,
      MARGIN,
    );
    this.element.style.left = `${spot.x}px`;
    this.element.style.top = `${spot.y}px`;
  }

  private render(selection: SelectionInfo): void {
    hideTip();
    const words = selection.words ?? null;
    const items: Node[] = [];
    for (const kind of selectionButtons(selection)) {
      switch (kind) {
        case "rule":
          items.push(h("span", { class: "ed-bar-rule", "aria-hidden": "true" }));
          break;
        case "size": {
          if (!words) break;
          const steps = sizeSteps(words.fontSize);
          items.push(
            this.button("minus", "Smaller letters", () => this.on.restyleWords({ kind: "size", points: steps.smaller })),
            h("span", { class: "ed-bar-size", "aria-label": `${steps.whole} pt` }, String(steps.whole)),
            this.button("plus", "Larger letters", () => this.on.restyleWords({ kind: "size", points: steps.larger })),
          );
          break;
        }
        case "bold":
        case "italic":
        case "underline":
        case "strike": {
          if (!words) break;
          const on = words[kind];
          const toggle = this.button(BUTTONS[kind].icon, BUTTONS[kind].label, () => this.on.restyleWords({ kind, on: !on }), { active: on });
          items.push(toggle);
          break;
        }
        case "align": {
          if (!words) break;
          const look = ALIGN_LOOK[words.align];
          items.push(this.button(look.icon, look.label, () => this.on.restyleWords({ kind: "align", align: nextAlign(words.align) })));
          break;
        }
        case "font":
        case "style":
        case "fill":
        case "colour":
        case "table":
        case "link":
        case "arrange": {
          const card: Card = kind;
          const button = this.button(BUTTONS[kind].icon, BUTTONS[kind].label, () => this.openCard(card, button), {
            active: kind === "link" && selection.link != null,
            popup: true,
          });
          items.push(button);
          break;
        }
        case "cutout":
          items.push(this.button("cutout", "Remove background", () => this.on.removeBackground()));
          break;
        case "duplicate":
          items.push(this.button("copy", "Duplicate", () => this.on.duplicateSelection()));
          break;
        case "delete":
          items.push(this.button("trash", "Delete", () => this.on.deleteSelection(), { tint: "danger" }));
          break;
        case "done":
          items.push(this.button("check", "Done", () => this.on.clearSelection(), { tint: "accent" }));
          break;
      }
    }
    this.element.replaceChildren(...items);
  }

  /**
   * A button of the bar (`BarButton`): an icon alone, named for a screen
   * reader and in a tip shown while the pointer rests on it. A toggle that is
   * on sits on a patch of the accent's tint.
   */
  private button(
    name: IconName,
    label: string,
    onClick: () => void,
    options: { active?: boolean; tint?: "danger" | "accent"; popup?: boolean } = {},
  ): HTMLButtonElement {
    const button = h("button", { type: "button", class: "ed-bar-button", "aria-label": label }, icon(name, 22));
    if (options.tint) button.classList.add(`ed-${options.tint}`);
    if (options.active !== undefined) {
      button.classList.toggle("ed-active", options.active);
      button.setAttribute("aria-pressed", String(options.active));
    }
    if (options.popup) {
      button.setAttribute("aria-haspopup", "dialog");
      button.setAttribute("aria-expanded", "false");
    }
    button.addEventListener("click", onClick);
    withTip(button, label);
    return button;
  }

  private openCard(kind: Card, button: HTMLElement): void {
    this.closeCard();
    if (!this.state) return;
    const body = h("div", { class: "ed-selection-card-scroll" });
    const card = h("div", { class: "ed-selection-card ed-edge", role: "dialog", "aria-label": button.getAttribute("aria-label") ?? "" }, body);
    const popup = showPopup({
      content: card,
      onDismiss: () => this.closeCard(),
      place: (content) => this.placeCard(content),
    });
    button.setAttribute("aria-expanded", "true");
    this.card = { kind, popup, body, update: null, dispose: null };
    this.fillCard(kind);
  }

  /** What the open card holds, built for the selection as it now is. */
  private fillCard(kind: Card): void {
    const state = this.state;
    const open = this.card;
    if (!state || !open) return;
    const selection = state.selection;
    const closeThen = (run: () => void) => (): void => {
      this.closeCard();
      run();
    };
    let content: HTMLElement | null = null;
    open.dispose?.();
    open.update = null;
    open.dispose = null;
    switch (kind) {
      case "colour": {
        const card = colourCard((argb) => closeThen(() => this.on.recolorSelection(argb))());
        content = card.element;
        open.dispose = () => card.dispose();
        break;
      }
      case "fill": {
        const card = fillCard(selection.look?.style ?? null, (argb) => closeThen(() => this.on.restyleSelection({ kind: "background", argb }))());
        content = card.element;
        open.update = (changed) => card.update(changed.look?.style ?? null);
        open.dispose = () => card.dispose();
        break;
      }
      case "style": {
        if (!selection.look) break;
        const card = selectionStyleCard(selection.look, (edit) => this.on.restyleSelection(edit));
        content = card.element;
        open.update = (changed) => {
          if (changed.look) card.update(changed.look);
        };
        open.dispose = () => card.dispose();
        break;
      }
      case "font":
        if (!selection.words) break;
        // As wide as Android's, 280 across.
        content = h("div", { class: "ed-font-card" }, fontChoices(selection.words.font, (id) => closeThen(() => this.on.restyleWords({ kind: "font", id }))()));
        break;
      case "arrange":
        content = arrangeCard((move) => this.on.arrangeSelection(move));
        break;
      case "table":
        if (selection.table) content = tableCard(selection.table, (edit) => this.on.editTable(edit));
        break;
      case "link":
        content = linkCard(selection.link ?? null, state.pages, (link) => closeThen(() => this.on.linkSelection(link))(), () => open.popup.reposition());
        break;
    }
    if (!content) {
      this.closeCard();
      return;
    }
    const scroll = open.body.scrollTop;
    open.body.replaceChildren(content);
    open.body.scrollTop = scroll;
    open.popup.reposition();
  }

  /** Beside the selection, never over it: to its right when the card fits there, else to its left. */
  private placeCard(content: HTMLElement): void {
    const state = this.state;
    const host = this.element.offsetParent;
    if (!state || !host) return;
    const origin = rectOf(host);
    const { selection } = state;
    const window = windowSize();
    const body = content.firstElementChild as HTMLElement | null;
    if (body) body.style.maxHeight = `${window.height - 40}px`;
    const card = sizeOf(content);
    const spot = besideSelection(
      window,
      {
        left: Math.round(origin.left + selection.left),
        top: Math.round(origin.top + selection.top),
        right: Math.round(origin.left + selection.right),
        bottom: Math.round(origin.top + selection.bottom),
      },
      { width: card.width + CARD_ROOM * 2, height: card.height + CARD_ROOM * 2 },
      MARGIN,
      CARD_GAP,
    );
    placeAt(content, { x: spot.x + CARD_ROOM, y: spot.y + CARD_ROOM });
  }
}

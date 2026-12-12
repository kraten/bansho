/*
 * The paper card (Android's `PaperPanel` in `TemplatePanel.kt`): the colour of
 * the page in view, then its ruling, each a tile to choose. It hangs from the
 * paper button in the bar at the top, is only as tall as what it holds, and
 * stays open while papers are tried, so one can be laid over another. A touch
 * outside it, Escape, or its own close button shuts it.
 */

import { h } from "../ui/dom";
import { PAPER_TEMPLATES, PAPER_TONES, type Paper, type PaperTemplate, type PaperTone } from "../store/types";
import { toneColor } from "../ink/paper";
import { icon, placeAt, rectOf, showPopup, sizeOf, swatch, windowSize, type PopupHandle } from "./controls";
import { TEMPLATE_NAMES, TONE_NAMES, drawPattern, sharpCanvas } from "./paperArt";
import { hangBelow } from "./placement";

/** The card's width, and the room kept round it for its shadow (`PaperCardWidth`, `CardShadowRoom`). */
const PAPER_CARD_WIDTH = 372;
const CARD_SHADOW_ROOM = 22;

export interface PaperCardOptions {
  /** The button it hangs from. */
  readonly anchor: HTMLElement;
  readonly paper: Paper;
  /** A paper was chosen: the page's paper with its tone or its ruling changed. */
  readonly onPaper: (paper: Paper) => void;
  /** It was shut, by its button, a touch outside it or Escape. */
  readonly onClose: () => void;
}

/** The paper card, open under its button until `close()`. `update()` shows a new paper in place. */
export class PaperCard {
  private readonly popup: PopupHandle;
  private readonly body: HTMLElement;
  private paper: Paper;

  constructor(private readonly options: PaperCardOptions) {
    this.paper = options.paper;
    const close = h("button", { type: "button", class: "ed-head-button", "aria-label": "Close" }, icon("close", 16));
    close.addEventListener("click", () => this.dismiss());
    this.body = h("div", { class: "ed-paper-body" });
    const card = h(
      "div",
      { class: "ed-card ed-paper-card ed-edge ed-hang-in", role: "dialog", "aria-label": "Paper" },
      h("div", { class: "ed-card-head" }, h("p", { class: "ed-card-title" }, "Paper"), close),
      this.body,
    );
    this.render();
    this.popup = showPopup({
      content: card,
      onDismiss: () => this.dismiss(),
      place: (content) => {
        const width = Math.min(PAPER_CARD_WIDTH, window.innerWidth - CARD_SHADOW_ROOM * 2);
        content.style.setProperty("--card-width", `${width}px`);
        placeAt(content, hangBelow(rectOf(options.anchor), sizeOf(content), windowSize(), 10, CARD_SHADOW_ROOM / 2));
      },
    });
  }

  get isOpen(): boolean {
    return this.popup.isOpen;
  }

  /** Shows the page's paper as it now is, keeping the card where it stands. */
  update(paper: Paper): void {
    if (paper.template === this.paper.template && paper.tone === this.paper.tone) return;
    this.paper = paper;
    this.render();
  }

  close(): void {
    this.popup.close();
  }

  /** Hangs it under its button again, after the button has moved. */
  reposition(): void {
    this.popup.reposition();
  }

  private dismiss(): void {
    if (!this.popup.isOpen) return;
    this.popup.close();
    this.options.onClose();
  }

  private render(): void {
    const paper = this.paper;
    const tones = h("div", { class: "ed-swatches", role: "radiogroup", "aria-label": "Colour" });
    for (const tone of PAPER_TONES) {
      tones.append(
        swatch({
          color: toneColor(tone),
          selected: tone === paper.tone,
          label: TONE_NAMES[tone],
          onClick: () => this.options.onPaper({ ...this.paper, tone }),
        }),
      );
    }
    const tiles = h("div", { class: "ed-ruling-tiles", role: "radiogroup", "aria-label": "Ruling" });
    for (const template of PAPER_TEMPLATES) {
      tiles.append(rulingTile(template, paper.tone, template === paper.template, () => this.options.onPaper({ ...this.paper, template })));
    }
    this.body.replaceChildren(
      h("div", { class: "ed-card-row" }, h("p", { class: "ed-card-label" }, "Colour"), tones),
      h("p", { class: "ed-card-label ed-card-label-alone" }, "Ruling"),
      tiles,
    );
    // Focus stays in the card after a choice redraws it.
    if (this.popup?.isOpen && !this.popup.content.contains(document.activeElement)) this.popup.content.focus({ preventScroll: true });
  }
}

/** A ruling to choose: a small sheet in the page's own colour, ruled that way, with its name under it (`RulingTile`). */
function rulingTile(template: PaperTemplate, tone: PaperTone, chosen: boolean, onClick: () => void): HTMLButtonElement {
  const { canvas, ctx } = sharpCanvas(36, 46);
  ctx.fillStyle = toneColor(tone);
  ctx.beginPath();
  ctx.roundRect(0, 0, 36, 46, 4);
  ctx.fill();
  drawPattern(ctx, template, 36, 46, tone);
  const tile = h(
    "button",
    { type: "button", class: "ed-ruling-tile ed-edge", role: "radio", "aria-checked": String(chosen), "aria-label": TEMPLATE_NAMES[template] },
    h("span", { class: "ed-ruling-sheet ed-edge" }, canvas),
    h("span", { class: "ed-ruling-name", "aria-hidden": "true" }, TEMPLATE_NAMES[template]),
  );
  tile.addEventListener("click", onClick);
  return tile;
}

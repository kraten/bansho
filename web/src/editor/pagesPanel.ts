/*
 * Every page of the notebook at once, on a sheet over the editor (Android's
 * `PagesOverview` in `PagesPanel.kt`). Tapping a page goes to it and puts the
 * sheet away; each page has a menu for adding, copying, moving, re-papering
 * and deleting. A locked notebook's pages can be looked at and opened, but
 * not changed.
 */

import { h } from "../ui/dom";
import { toneColor } from "../ink/paper";
import type { Paper } from "../store/types";
import { IconAction, menuItem, openMenu, showPopup, type PopupHandle } from "./controls";
import { openPaperDialog } from "./dialogs";
import type { PageInfo } from "./model";

export interface PagesPanelCallbacks {
  /** Goes to the page at this index. The panel puts itself away after. */
  goToPage(index: number): void;
  /** Adds a page after the one at this index. */
  addPage(afterIndex: number): void;
  duplicatePage(index: number): void;
  deletePage(index: number): void;
  movePage(from: number, to: number): void;
  setPaper(index: number, paper: Paper): void;
  /** The panel was put away. */
  closed(): void;
}

export interface PagesPanelState {
  readonly pages: readonly PageInfo[];
  /** The page in view, from 0. */
  readonly current: number;
  readonly locked: boolean;
}

/**
 * Draws a page small into a canvas already sized for it: the canvas's own
 * width and height are in device pixels. Called again when the page's
 * version changes. May draw later, when the page has been read.
 */
export type ThumbnailPainter = (page: PageInfo, canvas: HTMLCanvasElement) => void;

/** The pages overview. Opened by `open`, kept in step by `update`, put away by its close button, a touch outside or Escape. */
export class PagesPanel {
  private popup: PopupHandle | null = null;
  private grid: HTMLElement | null = null;
  private addButton: IconAction | null = null;
  private state: PagesPanelState | null = null;
  private readonly thumbs = new Map<string, { element: HTMLElement; canvas: HTMLCanvasElement; drawn: string }>();
  private menu: PopupHandle | null = null;
  private paperDialog: PopupHandle | null = null;

  constructor(
    private readonly on: PagesPanelCallbacks,
    private readonly paint: ThumbnailPainter,
  ) {}

  get isOpen(): boolean {
    return this.popup?.isOpen ?? false;
  }

  open(state: PagesPanelState): void {
    if (this.isOpen) {
      this.update(state);
      return;
    }
    this.state = state;
    this.addButton = new IconAction({ icon: "plus", label: "Add a page at the end", onClick: () => this.on.addPage(this.pageCount() - 1) });
    const close = new IconAction({ icon: "close", label: "Close pages", onClick: () => this.close() });
    this.grid = h("div", { class: "ed-pages-grid", role: "list" });
    const sheet = h(
      "div",
      { class: "ed-pages ed-pop-in", role: "dialog", "aria-modal": "true", "aria-label": "Pages" },
      h("div", { class: "ed-pages-head" }, h("h2", { class: "ed-pages-title" }, "Pages"), this.addButton.element, close.element),
      h("div", { class: "ed-pages-rule" }),
      this.grid,
    );
    this.popup = showPopup({ content: sheet, dialog: true, onDismiss: () => this.close() });
    this.thumbs.clear();
    this.render();
    // The page in view is in sight, three rows of pages above it at most.
    const current = this.grid.children[Math.max(state.current - 3, 0)];
    if (current instanceof HTMLElement) this.grid.scrollTop = current.offsetTop - this.grid.offsetTop - 20;
  }

  update(state: PagesPanelState): void {
    this.state = state;
    if (this.isOpen) this.render();
  }

  /** Puts the panel away, and anything it has open. */
  close(): void {
    if (!this.popup?.isOpen) return;
    this.menu?.close();
    this.paperDialog?.close();
    this.popup.close();
    this.popup = null;
    this.on.closed();
  }

  private pageCount(): number {
    return this.state?.pages.length ?? 0;
  }

  private render(): void {
    const state = this.state;
    const grid = this.grid;
    if (!state || !grid) return;
    if (this.addButton) this.addButton.element.hidden = state.locked;
    const seen = new Set<string>();
    const items = state.pages.map((page, index) => {
      seen.add(page.id);
      return this.thumb(page, index, index === state.current, state);
    });
    for (const id of [...this.thumbs.keys()]) if (!seen.has(id)) this.thumbs.delete(id);
    grid.replaceChildren(...items);
  }

  /** One page: the page drawn small, its number, and its menu. */
  private thumb(page: PageInfo, index: number, current: boolean, state: PagesPanelState): HTMLElement {
    const label = current ? `Page ${page.number}, current page` : `Page ${page.number}`;
    const ratio = Math.min(Math.max(page.width / page.height, 0.4), 2.5);
    let kept = this.thumbs.get(page.id);
    if (!kept) {
      const canvas = h("canvas", {});
      const element = h("button", { type: "button", class: "ed-thumb-sheet ed-edge" }, canvas);
      kept = { element, canvas, drawn: "" };
      this.thumbs.set(page.id, kept);
    }
    const sheet = kept.element;
    sheet.setAttribute("aria-label", label);
    sheet.style.aspectRatio = String(ratio);
    sheet.style.background = toneColor(page.paper.tone);
    if (current) sheet.setAttribute("aria-current", "page");
    else sheet.removeAttribute("aria-current");
    sheet.onclick = () => {
      this.on.goToPage(index);
      this.close();
    };
    const number = h("span", { class: current ? "ed-thumb-number ed-current" : "ed-thumb-number" }, String(page.number));
    const foot = h("div", { class: "ed-thumb-foot" }, number);
    if (!state.locked) {
      const more = new IconAction({
        icon: "more",
        label: `Options for page ${page.number}`,
        tint: "quiet",
        onClick: () => this.openPageMenu(more.element, page, index),
      });
      more.element.setAttribute("aria-haspopup", "menu");
      foot.append(more.element);
    }
    const item = h("div", { class: "ed-thumb", role: "listitem" }, sheet, foot);
    // Drawn once laid out, at the size it is shown, and again whenever the page changes.
    const thumb = kept;
    const key = `${page.version}:${page.paper.template}:${page.paper.tone}`;
    requestAnimationFrame(() => {
      const width = Math.round(sheet.clientWidth * (window.devicePixelRatio || 1));
      const height = Math.round(sheet.clientHeight * (window.devicePixelRatio || 1));
      if (width === 0 || height === 0) return;
      const size = `${key}:${width}x${height}`;
      if (thumb.drawn === size) return;
      thumb.drawn = size;
      thumb.canvas.width = width;
      thumb.canvas.height = height;
      this.paint(page, thumb.canvas);
    });
    return item;
  }

  private openPageMenu(anchor: HTMLElement, page: PageInfo, index: number): void {
    const count = this.pageCount();
    anchor.setAttribute("aria-expanded", "true");
    this.menu = openMenu(
      anchor,
      (close) => {
        const act = (run: () => void) => () => {
          close();
          run();
        };
        return [
          menuItem({ icon: "addPage", label: "Add page after", onClick: act(() => this.on.addPage(index)) }),
          menuItem({ icon: "copy", label: "Duplicate page", onClick: act(() => this.on.duplicatePage(index)) }),
          menuItem({ icon: "arrowUp", label: "Move up", enabled: index > 0, onClick: act(() => this.on.movePage(index, index - 1)) }),
          menuItem({ icon: "arrowDown", label: "Move down", enabled: index < count - 1, onClick: act(() => this.on.movePage(index, index + 1)) }),
          menuItem({
            icon: "paper",
            label: "Change paper",
            onClick: act(() => {
              this.paperDialog = openPaperDialog(page.paper, (paper) => this.on.setPaper(page.number - 1, paper));
            }),
          }),
          menuItem({ icon: "trash", label: "Delete page", danger: true, enabled: count > 1, onClick: act(() => this.on.deletePage(index)) }),
        ];
      },
      () => anchor.setAttribute("aria-expanded", "false"),
    );
  }
}

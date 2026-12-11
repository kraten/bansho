import { h, svg } from "./dom";
import { ICONS } from "./icons";

export interface BarActions {
  undo(): void;
  redo(): void;
  open(): void;
  saveCopy(): void;
  clear(): void;
}

/**
 * The small bars that float over the page's upper corners: the page's name
 * and one fact about it on one side; undo, redo and the page's menu on the
 * other. The menu's last line says where the page is kept.
 */
export class Bars {
  readonly title: HTMLElement;
  readonly actions: HTMLElement;
  private readonly fact: HTMLElement;
  private readonly undoButton: HTMLButtonElement;
  private readonly redoButton: HTMLButtonElement;
  private readonly menuButton: HTMLButtonElement;
  private readonly menu: HTMLElement;
  private readonly clearItem: HTMLButtonElement;

  constructor(private readonly act: BarActions) {
    this.fact = h("span", { class: "fact" });
    this.title = h("header", { class: "bar bar-title" }, h("h1", {}, "Scratch page"), this.fact);

    this.undoButton = this.iconButton("Undo", ICONS.undo, "Undo (Ctrl+Z)", () => act.undo());
    this.redoButton = this.iconButton("Redo", ICONS.redo, "Redo (Ctrl+Shift+Z)", () => act.redo());
    this.menuButton = this.iconButton("Page menu", ICONS.more, "Page menu", () => this.toggleMenu());
    this.menuButton.setAttribute("aria-haspopup", "menu");
    this.menuButton.setAttribute("aria-expanded", "false");
    this.menuButton.id = "page-menu-button";

    this.clearItem = this.item(ICONS.trash, "Clear the page", () => act.clear(), "danger");
    this.menu = h(
      "div",
      { class: "menu", role: "menu", "aria-labelledby": "page-menu-button", hidden: "" },
      this.item(ICONS.import, "Open a page file", () => act.open()),
      this.item(ICONS.share, "Save a copy", () => act.saveCopy()),
      this.clearItem,
      h("p", { class: "menu-note" }, "Kept only in this browser. Nothing is sent anywhere."),
    );
    this.actions = h(
      "nav",
      { class: "bar bar-actions", "aria-label": "Page" },
      this.undoButton,
      this.redoButton,
      this.menuButton,
      this.menu,
    );

    document.addEventListener("pointerdown", (e) => {
      if (!this.menu.hidden && !this.actions.contains(e.target as Node)) this.closeMenu();
    });
    document.addEventListener("keydown", (e) => {
      if (e.key === "Escape" && !this.menu.hidden) {
        this.closeMenu();
        this.menuButton.focus();
      }
    });
  }

  update(state: { strokes: number; canUndo: boolean; canRedo: boolean }): void {
    this.fact.textContent =
      state.strokes === 0 ? "Nothing written yet" : state.strokes === 1 ? "1 stroke" : `${state.strokes} strokes`;
    this.undoButton.disabled = !state.canUndo;
    this.redoButton.disabled = !state.canRedo;
    this.clearItem.disabled = state.strokes === 0;
  }

  private iconButton(label: string, icon: string, title: string, onClick: () => void): HTMLButtonElement {
    const button = h("button", { class: "icon-button", type: "button", "aria-label": label, title }, svg(icon));
    button.addEventListener("click", onClick);
    return button;
  }

  private item(icon: string, label: string, onClick: () => void, tone = ""): HTMLButtonElement {
    const button = h("button", { class: `menu-item ${tone}`.trim(), type: "button", role: "menuitem" }, svg(icon), h("span", {}, label));
    button.addEventListener("click", () => {
      this.closeMenu();
      onClick();
    });
    return button;
  }

  private toggleMenu(): void {
    if (this.menu.hidden) {
      this.menu.hidden = false;
      this.menuButton.setAttribute("aria-expanded", "true");
      this.menu.querySelector<HTMLButtonElement>(".menu-item:not(:disabled)")?.focus();
    } else {
      this.closeMenu();
    }
  }

  private closeMenu(): void {
    this.menu.hidden = true;
    this.menuButton.setAttribute("aria-expanded", "false");
  }
}

/** A white pill at the foot that says what just happened, with Undo where it can be undone. */
export class Toast {
  readonly element: HTMLElement;
  private readonly text: HTMLElement;
  private readonly action: HTMLButtonElement;
  private timer: ReturnType<typeof setTimeout> | null = null;
  private onAction: (() => void) | null = null;

  constructor() {
    this.text = h("span", {});
    this.action = h("button", { class: "toast-action", type: "button" }, "Undo");
    this.action.addEventListener("click", () => {
      const run = this.onAction;
      this.hide();
      run?.();
    });
    this.element = h("div", { class: "toast", role: "status", "aria-live": "polite", hidden: "" }, this.text, this.action);
  }

  show(message: string, undo?: () => void): void {
    this.text.textContent = message;
    this.onAction = undo ?? null;
    this.action.hidden = !undo;
    this.element.hidden = false;
    this.element.classList.remove("rising");
    void this.element.offsetWidth;
    this.element.classList.add("rising");
    if (this.timer !== null) clearTimeout(this.timer);
    this.timer = setTimeout(() => this.hide(), undo ? 5000 : 6000);
  }

  private hide(): void {
    this.element.hidden = true;
    this.onAction = null;
  }
}

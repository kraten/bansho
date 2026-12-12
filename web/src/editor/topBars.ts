/*
 * The small bars that float over the top of the page (Android's `EditorBars`
 * in `EditorScreen.kt`): the way back, the pages and where one is among them,
 * and on the far side the lasso, undo and redo, a quiet rule, then the page's
 * paper, the lock and everything else. Settings for the page sit up here;
 * what goes on the page is in the tray at the foot. Narrower than 560 the
 * lasso, undo and redo take a line of their own, under the rest at the right.
 */

import { h } from "../ui/dom";
import type { FingerMode } from "../app/tools";
import type { Paper } from "../store/types";
import { IconAction, barRule, floatingBar, menuDivider, menuItem, openMenu, sectionLabel, type IconName, type PopupHandle } from "./controls";
import type { PageFlow } from "./model";
import { PaperCard } from "./paperCard";
import { barsOnOneLine, pageCountText, pageIndicator } from "./placement";

export interface TopBarsState {
  /** The notebook has opened. Until then only the way back shows. */
  readonly ready: boolean;
  /** The page in view, from 0. */
  readonly pageIndex: number;
  readonly pageCount: number;
  readonly canUndo: boolean;
  readonly canRedo: boolean;
  /** The lasso is in hand. */
  readonly lasso: boolean;
  /** Locked for reading: pages turn and zoom, but nothing on them can change. */
  readonly locked: boolean;
  /** The paper of the page in view, or null when there is no page. */
  readonly paper: Paper | null;
  /** The notebook's name, at the head of the more menu. */
  readonly title: string;
  readonly pageFlow: PageFlow;
  readonly fingerMode: FingerMode;
  /** Everything but the pages is put away: the bars rise out of sight. */
  readonly focused: boolean;
}

export interface TopBarsCallbacks {
  back(): void;
  /** Opens the pages overview. */
  pages(): void;
  /** Adds a page after the page in view. */
  addPage(): void;
  /** Picks the lasso up, or puts it down and takes back the tool held before. */
  lasso(): void;
  undo(): void;
  redo(): void;
  /** The page in view takes this paper; the paper card stays open. */
  setPaper(paper: Paper): void;
  setLocked(locked: boolean): void;
  /** Opens the rename dialog. */
  rename(): void;
  exportPdf(): void;
  fitWidth(): void;
  /** Opens the page's paper dialog. */
  changePaper(): void;
  setPageFlow(flow: PageFlow): void;
  setFingerMode(mode: FingerMode): void;
}

const FLOWS: readonly { flow: PageFlow; label: string; icon: IconName }[] = [
  { flow: "vertical", label: "Vertical view", icon: "viewVertical" },
  { flow: "horizontal", label: "Horizontal view", icon: "viewHorizontal" },
];

const FINGERS: readonly { mode: FingerMode; label: string; icon: IconName }[] = [
  { mode: "auto", label: "Draw until a pen is used", icon: "stylus" },
  { mode: "draw", label: "Always draw", icon: "scribble" },
  { mode: "navigate", label: "Only move the page", icon: "pan" },
];

export class TopBars {
  /** The bars, across the top of whatever they are put in. */
  readonly element: HTMLElement;
  private readonly firstLine: HTMLElement;
  private readonly secondLine: HTMLElement;
  private readonly back: IconAction;
  private readonly pagesBar: HTMLElement;
  private readonly addPage: IconAction;
  private readonly where: HTMLElement;
  private readonly rightBar: HTMLElement;
  private readonly editBar: HTMLElement;
  private readonly lasso: IconAction;
  private readonly undo: IconAction;
  private readonly redo: IconAction;
  private readonly rule: HTMLElement;
  private readonly paper: IconAction;
  private readonly lock: IconAction;
  private readonly more: IconAction;
  private paperCard: PaperCard | null = null;
  private menu: PopupHandle | null = null;
  private state: TopBarsState | null = null;
  private oneLine = true;

  constructor(private readonly on: TopBarsCallbacks) {
    this.back = new IconAction({ icon: "back", label: "Back to library", onClick: () => on.back() });
    const pages = new IconAction({ icon: "grid", label: "Pages", onClick: () => on.pages() });
    this.addPage = new IconAction({ icon: "addPage", label: "Add page", onClick: () => on.addPage() });
    this.where = h("span", { class: "ed-page-where" });
    this.pagesBar = floatingBar(pages.element, this.addPage.element, this.where);

    this.lasso = new IconAction({ icon: "lasso", label: "Lasso select", onClick: () => on.lasso() });
    this.undo = new IconAction({ icon: "undo", label: "Undo", onClick: () => on.undo() });
    this.redo = new IconAction({ icon: "redo", label: "Redo", onClick: () => on.redo() });
    this.rule = barRule();
    this.paper = new IconAction({ icon: "paper", label: "Paper", onClick: () => this.togglePaper() });
    this.paper.element.setAttribute("aria-haspopup", "dialog");
    this.lock = new IconAction({ icon: "lockOpen", label: "Lock editing", onClick: () => on.setLocked(!this.state?.locked) });
    this.more = new IconAction({ icon: "more", label: "Notebook options", onClick: () => this.openMore() });
    this.more.element.setAttribute("aria-haspopup", "menu");
    this.more.element.setAttribute("aria-expanded", "false");
    this.rightBar = floatingBar();
    this.editBar = floatingBar();

    this.firstLine = h("div", { class: "ed-bars-line" }, floatingBar(this.back.element), this.pagesBar, h("span", { class: "ed-bars-gap" }), this.rightBar);
    this.secondLine = h("div", { class: "ed-bars-line ed-bars-second" }, this.editBar);
    this.element = h("div", { class: "ed-bars", role: "toolbar", "aria-label": "Notebook" }, this.firstLine, this.secondLine);

    new ResizeObserver(() => {
      const oneLine = barsOnOneLine(this.element.clientWidth);
      if (oneLine !== this.oneLine) {
        this.oneLine = oneLine;
        this.layout();
      }
    }).observe(this.element);
  }

  update(state: TopBarsState): void {
    const before = this.state;
    this.state = state;
    this.where.textContent = pageIndicator(state.pageIndex, state.pageCount);
    this.lasso.active = state.lasso;
    this.undo.enabled = state.canUndo;
    this.redo.enabled = state.canRedo;
    this.lock.icon = state.locked ? "lock" : "lockOpen";
    this.lock.label = state.locked ? "Unlock editing" : "Lock editing";
    this.lock.active = state.locked;
    this.element.classList.toggle("ed-away", state.focused);
    this.element.inert = state.focused;
    if (state.paper && this.paperCard?.isOpen) this.paperCard.update(state.paper);
    // Locking, losing the page or putting the bars away shuts the paper card and the menu.
    if ((state.locked || !state.paper || state.focused || !state.ready) && this.paperCard?.isOpen) this.closePaper();
    if ((state.focused || !state.ready) && this.menu?.isOpen) this.menu.close();
    if (
      !before ||
      before.ready !== state.ready ||
      before.locked !== state.locked ||
      (before.paper === null) !== (state.paper === null)
    ) {
      this.layout();
    }
  }

  /** Shuts whatever the bars have open: the paper card and the more menu. */
  closeAll(): void {
    this.closePaper();
    this.menu?.close();
  }

  /** Puts each button where the state and the width say it goes. */
  private layout(): void {
    const state = this.state;
    if (!state) return;
    const editing = state.ready && !state.locked;
    this.pagesBar.hidden = !state.ready;
    this.addPage.element.hidden = state.locked;
    this.rightBar.hidden = !state.ready;
    const right: Node[] = [];
    // Selecting and taking back first, then what is set for the page and the notebook.
    if (editing && this.oneLine) right.push(this.lasso.element, this.undo.element, this.redo.element, this.rule);
    if (!state.locked && state.paper) right.push(this.paper.element);
    right.push(this.lock.element, this.more.element);
    this.rightBar.replaceChildren(...right);
    if (editing && !this.oneLine) this.editBar.replaceChildren(this.lasso.element, this.undo.element, this.redo.element);
    else this.editBar.replaceChildren();
    this.secondLine.hidden = !(editing && !this.oneLine);
    // The card follows its button if the button moved.
    if (this.paperCard?.isOpen) this.paperCard.reposition();
  }

  private togglePaper(): void {
    if (this.paperCard?.isOpen) {
      this.closePaper();
      return;
    }
    const paper = this.state?.paper;
    if (!paper) return;
    this.paper.active = true;
    this.paperCard = new PaperCard({
      anchor: this.paper.element,
      paper,
      onPaper: (chosen) => this.on.setPaper(chosen),
      onClose: () => {
        this.paper.active = false;
      },
    });
  }

  private closePaper(): void {
    if (this.paperCard?.isOpen) this.paperCard.close();
    this.paperCard = null;
    this.paper.active = false;
  }

  /** The notebook's menu: what it is, then what can be done with it, then the view and the fingers. */
  private openMore(): void {
    const state = this.state;
    if (!state) return;
    this.more.element.setAttribute("aria-expanded", "true");
    this.menu = openMenu(
      this.more.element,
      (close) => {
        const act = (run: () => void) => () => {
          close();
          run();
        };
        return [
          h(
            "div",
            { class: "ed-menu-head" },
            h("p", { class: "ed-menu-head-name" }, state.title),
            h("p", { class: "ed-menu-head-count" }, pageCountText(state.pageCount)),
          ),
          menuDivider(),
          menuItem({ icon: "edit", label: "Rename", onClick: act(() => this.on.rename()) }),
          menuItem({ icon: "share", label: "Share as PDF", onClick: act(() => this.on.exportPdf()) }),
          menuItem({ icon: "fitWidth", label: "Fit page to width", onClick: act(() => this.on.fitWidth()) }),
          menuItem({ icon: "paper", label: "Change paper", enabled: !state.locked, onClick: act(() => this.on.changePaper()) }),
          sectionLabel("View", "ed-menu-group"),
          ...FLOWS.map((choice) =>
            menuItem({
              icon: choice.icon,
              label: choice.label,
              checked: state.pageFlow === choice.flow,
              onClick: act(() => this.on.setPageFlow(choice.flow)),
            }),
          ),
          sectionLabel("Fingers", "ed-menu-group"),
          ...FINGERS.map((choice) =>
            menuItem({
              icon: choice.icon,
              label: choice.label,
              checked: state.fingerMode === choice.mode,
              onClick: act(() => this.on.setFingerMode(choice.mode)),
            }),
          ),
        ];
      },
      () => this.more.element.setAttribute("aria-expanded", "false"),
    );
  }
}

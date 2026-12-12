/*
 * The editor's chrome, whole (Android's `EditorScreen`): everything on the
 * editor screen but the page canvas and the tool tray. The bars over the top,
 * the selection bar beside a selection, the notes over the canvas (saving
 * failed, a preview being fetched, the zoom, the lock), the pages overview,
 * and the dialogs. It stands over the canvas, in the same box, and lets every
 * touch it does not use fall through to the page.
 *
 * Give it the whole state each time anything changes; it changes only what
 * differs.
 */

import { h } from "../ui/dom";
import type { FingerMode } from "../app/tools";
import type { Paper } from "../store/types";
import { button, icon, textAction, type PopupHandle } from "./controls";
import {
  ExportDialogs,
  openCutoutFailure,
  openPaperDialog,
  openPictureFailure,
  openRenameDialog,
  type CutoutFailure,
  type ExportState,
  type PictureFailure,
} from "./dialogs";
import type { Arrange, PageFlow, PageInfo, SelectionInfo, StyleEdit, WordsEdit } from "./model";
import { PagesPanel, type ThumbnailPainter } from "./pagesPanel";
import { TRAY_REACH_WITH_MENU, editorBarReach, zoomNoteLift } from "./placement";
import { SelectionBar } from "./selectionBar";
import type { TableEdit } from "./selectionCards";
import { TopBars } from "./topBars";

export type EditorStatus = "loading" | "ready" | "missing";

/** Everything the chrome shows (Android's `EditorUiState`, less the tools, which are the tray's). */
export interface EditorChromeState {
  readonly status: EditorStatus;
  readonly title: string;
  readonly pages: readonly PageInfo[];
  /** The page in view, from 0. */
  readonly currentPage: number;
  readonly zoomPercent: number;
  readonly canUndo: boolean;
  readonly canRedo: boolean;
  /** The lasso is in hand. */
  readonly lasso: boolean;
  readonly fingerMode: FingerMode;
  readonly selection: SelectionInfo | null;
  readonly saveFailed: boolean;
  readonly export: ExportState;
  /** Locked for reading: pages turn and zoom, but nothing on them can change. */
  readonly locked: boolean;
  readonly pageFlow: PageFlow;
  /** Words are being typed: the tray steps aside for the keyboard. */
  readonly typing: boolean;
  /** Everything but the pages is put away. */
  readonly focused: boolean;
  /** A web address's preview is being fetched. */
  readonly fetchingPreview: boolean;
  /** A picture's background is being taken out. */
  readonly cuttingOut: boolean;
  /** Why the last picture asked for did not come in, until that has been read. */
  readonly pictureFailure: PictureFailure | null;
  /** Why the last background could not be taken out, until that has been read. */
  readonly cutoutFailure: CutoutFailure | null;
}

/** Everything the chrome can ask for (Android's `EditorCallbacks`). */
export interface EditorChromeCallbacks {
  back(): void;
  rename(name: string): void;
  /** Picks the lasso up, or puts it down and takes back the tool held before. */
  lasso(): void;
  setFingerMode(mode: FingerMode): void;
  undo(): void;
  redo(): void;
  goToPage(index: number): void;
  addPage(afterIndex: number): void;
  duplicatePage(index: number): void;
  deletePage(index: number): void;
  movePage(from: number, to: number): void;
  setPaper(index: number, paper: Paper): void;
  fitWidth(): void;
  exportPdf(): void;
  dismissExport(): void;
  deleteSelection(): void;
  duplicateSelection(): void;
  recolorSelection(argb: number): void;
  restyleWords(edit: WordsEdit): void;
  clearSelection(): void;
  arrangeSelection(move: Arrange): void;
  restyleSelection(edit: StyleEdit): void;
  setLocked(locked: boolean): void;
  setPageFlow(flow: PageFlow): void;
  dismissPictureFailure(): void;
  removeBackground(): void;
  dismissCutoutFailure(): void;
  linkSelection(link: string | null): void;
  editTable(edit: TableEdit): void;
}

/** Whether the tray is out: the notebook is open, unlocked, nothing is typed and the controls are not put away. */
export function trayShown(state: Pick<EditorChromeState, "status" | "locked" | "typing" | "focused">): boolean {
  return state.status === "ready" && !state.locked && !state.typing && !state.focused;
}

export interface EditorChromeOptions {
  /** Draws a page small, for the pages overview. */
  readonly thumbnail: ThumbnailPainter;
}

export class EditorChrome {
  /** The chrome. Put it over the canvas, in a positioned box the canvas fills. */
  readonly element: HTMLElement;
  readonly bars: TopBars;
  readonly selectionBar: SelectionBar;
  private readonly pagesPanel: PagesPanel;
  private readonly exportDialogs: ExportDialogs;
  private readonly layer: HTMLElement;
  private readonly saveFailed: HTMLElement;
  private readonly fetching: HTMLElement;
  private readonly zoom: HTMLButtonElement;
  private readonly lockedNote: HTMLElement;
  private readonly missing: HTMLElement;
  private state: EditorChromeState | null = null;
  private size = { width: 0, height: 0 };
  private renaming: PopupHandle | null = null;
  private paperDialog: PopupHandle | null = null;
  private pictureNotice: { reason: PictureFailure; popup: PopupHandle } | null = null;
  private cutoutNotice: { reason: CutoutFailure; popup: PopupHandle } | null = null;

  constructor(
    private readonly on: EditorChromeCallbacks,
    options: EditorChromeOptions,
  ) {
    const current = (): number => this.state?.currentPage ?? 0;
    this.bars = new TopBars({
      back: () => on.back(),
      pages: () => this.openPages(),
      addPage: () => on.addPage(current()),
      lasso: () => on.lasso(),
      undo: () => on.undo(),
      redo: () => on.redo(),
      setPaper: (paper) => on.setPaper(current(), paper),
      setLocked: (locked) => on.setLocked(locked),
      rename: () => this.openRename(),
      exportPdf: () => on.exportPdf(),
      fitWidth: () => on.fitWidth(),
      changePaper: () => this.openPaper(),
      setPageFlow: (flow) => on.setPageFlow(flow),
      setFingerMode: (mode) => on.setFingerMode(mode),
    });
    this.selectionBar = new SelectionBar({
        deleteSelection: () => on.deleteSelection(),
        duplicateSelection: () => on.duplicateSelection(),
        recolorSelection: (argb) => on.recolorSelection(argb),
        restyleWords: (edit) => on.restyleWords(edit),
        clearSelection: () => on.clearSelection(),
        arrangeSelection: (move) => on.arrangeSelection(move),
        restyleSelection: (edit) => on.restyleSelection(edit),
        linkSelection: (link) => on.linkSelection(link),
        editTable: (edit) => on.editTable(edit),
        removeBackground: () => on.removeBackground(),
      });
    this.pagesPanel = new PagesPanel(
      {
        goToPage: (index) => on.goToPage(index),
        addPage: (after) => on.addPage(after),
        duplicatePage: (index) => on.duplicatePage(index),
        deletePage: (index) => on.deletePage(index),
        movePage: (from, to) => on.movePage(from, to),
        setPaper: (index, paper) => on.setPaper(index, paper),
        closed: () => {},
      },
      options.thumbnail,
    );
    this.exportDialogs = new ExportDialogs(() => on.dismissExport());

    this.saveFailed = h("div", { class: "ed-top-note ed-save-failed", role: "alert" }, "Your last changes could not be saved. Free up some storage, then keep writing.");
    this.fetching = h("div", { class: "ed-top-note ed-fetching", role: "status" });
    this.zoom = h("button", { type: "button", class: "ed-zoom-note" });
    this.zoom.addEventListener("click", () => on.fitWidth());
    this.lockedNote = h(
      "div",
      { class: "ed-locked-note ed-edge ed-away", role: "status" },
      icon("lock", 18),
      h("span", { class: "ed-locked-words" }, "View only"),
      textAction("Unlock", () => on.setLocked(false), "accent"),
    );
    this.missing = h(
      "div",
      { class: "ed-missing" },
      h("p", { class: "ed-missing-title" }, "This notebook is no longer here."),
      button("Back to library", () => on.back(), "primary"),
    );
    this.layer = h("div", { class: "ed-canvas-layer" }, this.saveFailed, this.fetching, this.zoom, this.selectionBar.element, this.lockedNote);
    this.element = h("div", { class: "ed-root" }, this.layer, this.missing, this.bars.element);
    for (const node of [this.saveFailed, this.fetching, this.zoom, this.missing]) node.hidden = true;

    new ResizeObserver(() => {
      const width = this.element.clientWidth;
      const height = this.element.clientHeight;
      if (width === this.size.width && height === this.size.height) return;
      this.size = { width, height };
      if (this.state) this.update(this.state);
    }).observe(this.element);
  }

  update(state: EditorChromeState): void {
    const before = this.state;
    this.state = state;
    const ready = state.status === "ready";
    const width = this.size.width || this.element.clientWidth;
    const height = this.size.height || this.element.clientHeight;
    const reach = editorBarReach(width);
    const page = state.pages[state.currentPage] ?? null;

    this.bars.update({
      ready,
      pageIndex: state.currentPage,
      pageCount: state.pages.length,
      canUndo: state.canUndo,
      canRedo: state.canRedo,
      lasso: state.lasso,
      locked: state.locked,
      paper: page?.paper ?? null,
      title: state.title,
      pageFlow: state.pageFlow,
      fingerMode: state.fingerMode,
      focused: state.focused,
    });

    this.missing.hidden = state.status !== "missing";
    this.layer.hidden = state.status === "missing";

    // One note at a time under the bars: saving failed comes first.
    this.saveFailed.hidden = !state.saveFailed;
    const fetchingWords = state.fetchingPreview ? "Getting the preview…" : state.cuttingOut ? "Removing the background" : null;
    this.fetching.hidden = state.saveFailed || fetchingWords === null;
    if (fetchingWords) this.fetching.textContent = fetchingWords;
    for (const note of [this.saveFailed, this.fetching]) note.style.top = `${reach + 12}px`;

    // Shown while zoomed. Tapping it returns to the natural page width.
    this.zoom.hidden = state.zoomPercent === 100 || state.focused;
    this.zoom.textContent = `${state.zoomPercent}%`;
    this.zoom.setAttribute("aria-label", `Zoom ${state.zoomPercent}%. Tap to fit the page to the width.`);
    this.zoom.style.bottom = `calc(${zoomNoteLift(width, state.locked) + 12}px + env(safe-area-inset-bottom))`;

    // Locked, the tray goes down out of sight and a note says why the pen no longer writes.
    const lockedShown = ready && state.locked && !state.focused;
    this.lockedNote.classList.toggle("ed-away", !lockedShown);
    this.lockedNote.inert = !lockedShown;

    // The selection bar, between the bars at the top and the tray at the foot.
    const selection = !state.locked && !state.focused && ready ? state.selection : null;
    this.selectionBar.update(
      selection
        ? { selection, canvas: { width, height }, topReserve: reach, bottomReserve: TRAY_REACH_WITH_MENU, pages: state.pages }
        : null,
    );

    if (this.pagesPanel.isOpen) {
      if (!ready) this.pagesPanel.close();
      else this.pagesPanel.update({ pages: state.pages, current: state.currentPage, locked: state.locked });
    }
    if (state.locked && this.paperDialog?.isOpen) this.paperDialog.close();
    this.exportDialogs.update(state.export);
    this.notices(state, before);
  }

  /** The notices of a picture that did not come in and a background that stayed, once each. */
  private notices(state: EditorChromeState, before: EditorChromeState | null): void {
    if (state.pictureFailure !== (before?.pictureFailure ?? null)) {
      this.pictureNotice?.popup.close();
      this.pictureNotice = null;
      if (state.pictureFailure) {
        this.pictureNotice = { reason: state.pictureFailure, popup: openPictureFailure(state.pictureFailure, () => this.on.dismissPictureFailure()) };
      }
    }
    if (state.cutoutFailure !== (before?.cutoutFailure ?? null)) {
      this.cutoutNotice?.popup.close();
      this.cutoutNotice = null;
      if (state.cutoutFailure) {
        this.cutoutNotice = { reason: state.cutoutFailure, popup: openCutoutFailure(state.cutoutFailure, () => this.on.dismissCutoutFailure()) };
      }
    }
  }

  /** The pages overview, opened from the bar. */
  openPages(): void {
    const state = this.state;
    if (!state || state.status !== "ready") return;
    this.pagesPanel.open({ pages: state.pages, current: state.currentPage, locked: state.locked });
  }

  private openRename(): void {
    const state = this.state;
    if (!state) return;
    this.renaming?.close();
    this.renaming = openRenameDialog(state.title, (name) => this.on.rename(name));
  }

  private openPaper(): void {
    const state = this.state;
    const page = state?.pages[state.currentPage];
    if (!state || !page || state.locked) return;
    this.paperDialog?.close();
    const index = state.currentPage;
    this.paperDialog = openPaperDialog(page.paper, (paper) => this.on.setPaper(index, paper));
  }
}

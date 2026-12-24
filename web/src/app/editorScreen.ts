/*
 * The editor screen for one notebook (Android's `EditorRoute` and
 * `EditorViewModel`): the notebook read from the store, its pages on the
 * surface, the chrome round them, and the tray at the foot, all kept in step.
 * Mounted by the app shell when a notebook is opened, and destroyed, with
 * everything written, when it is left.
 */

import "./stage.css";
import { EditorChrome, editorBarReach, hideTip, trayShown, type EditorChromeState, type ExportState, type PageFlow, type PageInfo, type PictureFailure } from "../editor";
import { drawElement } from "../ink/draw";
import { drawPaper, isDarkTone } from "../ink/paper";
import { newImage, newSticker, newTable, newWebCard, youTubeId } from "../ink/place";
import { fetchVideoPreview } from "../ink/previews";
import { closeAllPopups, mountTray, TOOL_KEYS, type Tray } from "../tray";
import type { NotebookStore } from "../store/types";
import { h } from "../ui/dom";
import { NotebookSession, type PageEntry } from "./notebook";
import { exportPdf } from "./pdf";
import { Surface, pageOfLink } from "./surface";
import { TOOLS, colorOf, loadStoredTools, sizeOf, storeTools, type Tool, type ToolState } from "./tools";
import { loadFlow, loadLocked, saveFlow, setLocked } from "./notebookPrefs";
import type { Incoming } from "../store/types";
import { changingSettings, onSettingsArrived } from "../sync/settings";

/** The largest picture brought in, as on Android. */
const PICTURE_MAX_BYTES = 40 * 1024 * 1024;

export interface EditorScreenActions {
  /** The way back to the library. */
  back(): void;
  /** The page in view changed, counted from one, so the address can keep it. */
  pageShown(page: number): void;
  /** Whether keys are meant for the notebook just now. Always, unless it shares its window with a page of other things. */
  listening?(): boolean;
  /** The tool the notebook opens with. Nothing, unless it is there to be written on at once. */
  readonly holding?: Tool;
}

/** Whether the app is drawn dark just now: by its own choice, or the system's. */
function appIsDark(): boolean {
  const theme = document.documentElement.dataset.theme;
  if (theme === "dark") return true;
  if (theme === "light") return false;
  return window.matchMedia("(prefers-color-scheme: dark)").matches;
}

export class EditorScreen {
  readonly element: HTMLElement;
  private readonly stage: HTMLElement;
  private readonly session: NotebookSession;
  private readonly tools: ToolState;
  private readonly surface: Surface;
  private readonly chrome: EditorChrome;
  private readonly tray: Tray;
  private readonly fileInput: HTMLInputElement;
  private readonly cleanups: (() => void)[] = [];
  private currentPage = 0;
  private zoomPercent = 100;
  private locked = false;
  private focused = false;
  private typing = false;
  private flow: PageFlow = loadFlow();
  private exportState: ExportState = { kind: "idle" };
  private pictureFailure: PictureFailure | null = null;
  /** True while a video's title and picture are fetched. */
  private fetchingPreview = false;
  /** The tool held before the lasso was picked up from the bar, to go back to when it is put down. */
  private beforeLasso: Tool = "hand";
  private destroyed = false;
  private scheduled = 0;

  constructor(
    root: HTMLElement,
    store: NotebookStore,
    notebookId: string,
    private readonly actions: EditorScreenActions,
    private readonly startPage = 0,
    /** What arrives from other devices, when the library syncs. */
    arrivals?: (listener: (incoming: Incoming) => void) => () => void,
  ) {
    this.tools = loadStoredTools();
    if (actions.holding) this.tools.tool = actions.holding;
    this.locked = loadLocked().has(notebookId);
    this.session = new NotebookSession(notebookId, store);
    this.stage = h("main", { class: "stage", "aria-label": "Pages. Write with a pen, a mouse or a finger." });
    this.element = h("div", { class: "editor-screen" }, this.stage);
    root.append(this.element);

    this.surface = new Surface(this.stage, {
      pages: () => this.session.pages,
      tools: () => this.tools,
      locked: () => this.locked,
      focused: () => this.focused,
      horizontal: () => this.flow === "horizontal",
      listening: () => this.actions.listening?.() ?? true,
      topReserve: () => editorBarReach(this.element.clientWidth),
      bottomReserve: () => this.tray.reach,
      dark: appIsDark,
      viewport: (page, zoom) => {
        const moved = page !== this.currentPage;
        this.currentPage = page;
        this.zoomPercent = zoom;
        if (moved) this.actions.pageShown(page + 1);
        this.refresh();
      },
      selection: () => this.refresh(),
      typing: (on) => {
        this.typing = on;
        this.refresh();
      },
      stylus: () => {
        if (this.tools.stylusSeen) return;
        this.tools.stylusSeen = true;
        changingSettings(() => storeTools(this.tools));
      },
      openLink: (link) => this.openLink(link),
      playVideo: (card) => {
        const id = youTubeId(card.url);
        window.open(id ? `https://www.youtube.com/watch?v=${id}` : card.url, "_blank", "noopener,noreferrer");
      },
      tapped: (onPage) => {
        // A tap beside the pages puts everything but the pages away; any tap brings it back.
        if (this.focused) this.focused = false;
        else if (!onPage) this.focused = true;
        else return;
        this.closeTrayMenus();
        this.refresh();
      },
      undoGesture: () => this.undo(),
      redoGesture: () => this.redo(),
    });

    this.chrome = new EditorChrome(
      {
        back: () => this.actions.back(),
        rename: (name) => void this.session.rename(name),
        lasso: () => this.toggleLasso(),
        setFingerMode: (mode) => {
          this.tools.fingerMode = mode;
          this.toolsChanged();
        },
        undo: () => this.undo(),
        redo: () => this.redo(),
        goToPage: (index) => this.surface.scrollToPage(index),
        addPage: (after) => this.addPage(after),
        duplicatePage: (index) => {
          this.surface.finishTyping();
          this.session.duplicatePage(index);
        },
        deletePage: (index) => {
          this.surface.finishTyping();
          this.session.deletePage(index);
        },
        movePage: (from, to) => this.session.movePage(from, to),
        setPaper: (index, paper) => this.session.setPaper(index, paper),
        fitWidth: () => this.surface.fitWidth(),
        exportPdf: () => void this.exportPdf(),
        dismissExport: () => {
          this.exportState = { kind: "idle" };
          this.refresh();
        },
        deleteSelection: () => this.surface.deleteSelection(),
        duplicateSelection: () => this.surface.duplicateSelection(),
        recolorSelection: (argb) => this.surface.recolorSelection(argb),
        restyleWords: (edit) => this.surface.restyleWords(edit),
        clearSelection: () => this.surface.clearSelection(),
        arrangeSelection: (move) => this.surface.arrangeSelection(move),
        restyleSelection: (edit) => this.surface.restyleSelection(edit),
        setLocked: (locked) => {
          this.locked = locked;
          changingSettings(() => setLocked(notebookId, locked));
          if (locked) this.closeTrayMenus();
          this.surface.viewChanged();
          this.refresh();
        },
        setPageFlow: (flow) => {
          if (flow === this.flow) return;
          this.flow = flow;
          changingSettings(() => saveFlow(flow));
          this.surface.flowChanged();
          this.refresh();
        },
        dismissPictureFailure: () => {
          this.pictureFailure = null;
          this.refresh();
        },
        removeBackground: () => undefined,
        dismissCutoutFailure: () => undefined,
        linkSelection: (link) => this.surface.linkSelection(link),
        editTable: (edit) => this.surface.editTable(edit),
      },
      { thumbnail: (page, canvas) => this.paintThumbnail(page, canvas) },
    );
    this.element.append(this.chrome.element);

    this.tray = mountTray(this.element, this.tools, {
      changed: () => this.toolsChanged(false),
      picture: () => this.fileInput.click(),
      web: (url, preview) => this.placeWeb(url, preview),
      table: (rows, columns) => this.placeTable(rows, columns),
      sticker: (key, tint) => this.placeSticker(key, tint),
      clearPage: () => {
        this.surface.finishTyping();
        this.session.clearPage(this.currentPage);
      },
    });

    this.fileInput = h("input", { type: "file", accept: "image/*", hidden: "" });
    this.fileInput.addEventListener("change", () => {
      const file = this.fileInput.files?.[0];
      this.fileInput.value = "";
      if (file) void this.placePicture(file);
    });
    this.element.append(this.fileInput);

    this.cleanups.push(
      this.session.listen({
        pages: () => {
          this.surface.pagesChanged();
          this.refresh();
        },
        ink: (entry) => {
          this.surface.inkChanged(entry);
          this.refresh();
        },
        state: () => this.refresh(),
      }),
    );
    // What another device changes in this notebook shows here; its settings come into force.
    if (arrivals) {
      this.cleanups.push(
        arrivals((incoming) => {
          if (!incoming.notebooks.has(notebookId)) return;
          this.session.bringIn(incoming.pages, incoming.pageLists.has(notebookId), () => this.typing || this.surface.selectionInfo() !== null);
        }),
      );
    }
    this.cleanups.push(onSettingsArrived(() => this.takeInSettings()));
    this.listenKeys();
    const flush = (): void => void this.session.flush();
    const hidden = (): void => {
      if (document.visibilityState === "hidden") flush();
    };
    document.addEventListener("visibilitychange", hidden);
    window.addEventListener("pagehide", flush);
    // The keyboard on a phone or tablet: the tray steps aside for it, as on Android.
    const viewport = window.visualViewport;
    const resized = (): void => this.refresh();
    viewport?.addEventListener("resize", resized);
    const scheme = window.matchMedia("(prefers-color-scheme: dark)");
    const recolour = (): void => this.surface.redraw();
    scheme.addEventListener("change", recolour);
    this.cleanups.push(() => {
      document.removeEventListener("visibilitychange", hidden);
      window.removeEventListener("pagehide", flush);
      viewport?.removeEventListener("resize", resized);
      scheme.removeEventListener("change", recolour);
    });

    this.refresh();
    void this.session.open().then(() => {
      if (this.destroyed) return;
      this.surface.pagesChanged();
      const start = Math.min(Math.max(this.startPage, 0), Math.max(this.session.pages.length - 1, 0));
      if (start > 0) this.surface.scrollToPage(start, false);
      this.refresh();
    });
  }

  /** Writes everything and takes the screen down. */
  async destroy(): Promise<void> {
    if (this.destroyed) return;
    this.destroyed = true;
    this.surface.finishTyping();
    closeAllPopups();
    this.chrome.bars.closeAll();
    this.chrome.selectionBar.closeCard();
    for (const cleanup of this.cleanups) cleanup();
    cancelAnimationFrame(this.scheduled);
    this.surface.destroy();
    this.tray.destroy();
    this.element.remove();
    for (const popup of document.querySelectorAll(".ed-popup")) popup.remove();
    hideTip();
    await this.session.close();
  }

  /** Turns to a page, counted from nought. */
  showPage(index: number, animated = true): void {
    this.surface.finishTyping();
    this.surface.scrollToPage(index, animated);
  }

  /** Where a point of a page lies on the screen's own ground just now, and how large a page point is there. */
  placeOf(pageId: string, x: number, y: number): { x: number; y: number; scale: number } | null {
    return this.surface.placeOf(pageId, x, y);
  }

  /** Writes what is waiting, now. */
  flush(): Promise<void> {
    return this.session.flush();
  }

  // ---- Keeping the chrome in step ---------------------------------------------------------

  /** Shows the state as it now is, on the next frame. */
  private refresh(): void {
    if (this.scheduled || this.destroyed) return;
    this.scheduled = requestAnimationFrame(() => {
      this.scheduled = 0;
      if (!this.destroyed) this.render();
    });
  }

  private render(): void {
    const session = this.session;
    const pages: PageInfo[] = session.pages.map((entry, index) => ({
      id: entry.id,
      number: index + 1,
      paper: { template: entry.record.paper, tone: entry.record.tone },
      width: entry.record.width,
      height: entry.record.height,
      version: entry.version,
    }));
    const viewport = window.visualViewport;
    // Words typed with a keyboard on the screen: the tray steps aside for it. With a keyboard of keys, it stays.
    const keyboardUp = this.typing && !!viewport && viewport.height < window.innerHeight - 120;
    const state: EditorChromeState = {
      status: session.status,
      title: session.title,
      pages,
      currentPage: Math.min(this.currentPage, Math.max(pages.length - 1, 0)),
      zoomPercent: this.zoomPercent,
      canUndo: session.canUndo,
      canRedo: session.canRedo,
      lasso: this.tools.tool === "lasso",
      fingerMode: this.tools.fingerMode,
      selection: this.surface.selectionInfo(),
      saveFailed: session.saveFailed,
      export: this.exportState,
      locked: this.locked,
      pageFlow: this.flow,
      typing: keyboardUp,
      focused: this.focused,
      fetchingPreview: this.fetchingPreview,
      cuttingOut: false,
      pictureFailure: this.pictureFailure,
      cutoutFailure: null,
    };
    this.chrome.update(state);
    const shown = trayShown(state);
    if (!shown && this.tray.menuOpen) this.tray.closeMenus();
    this.tray.element.classList.toggle("tray-away", !shown);
    this.tray.element.inert = !shown;
  }

  // ---- Tools, undo, pages ---------------------------------------------------------------------

  /** Settings changed on another device: the pens, the page flow and this notebook's lock follow. The tool in hand stays. */
  private takeInSettings(): void {
    if (this.destroyed) return;
    const fresh = loadStoredTools();
    Object.assign(this.tools, { ...fresh, tool: this.tools.tool, stylusSeen: this.tools.stylusSeen || fresh.stylusSeen });
    const flow = loadFlow();
    if (flow !== this.flow) {
      this.flow = flow;
      this.surface.flowChanged();
    }
    const locked = loadLocked().has(this.session.notebookId);
    if (locked !== this.locked) {
      this.locked = locked;
      if (locked) this.closeTrayMenus();
      this.surface.viewChanged();
    }
    this.surface.toolChanged();
    this.tray.refresh();
    this.refresh();
  }

  private toolsChanged(refreshTray = true): void {
    changingSettings(() => storeTools(this.tools));
    this.surface.toolChanged();
    if (refreshTray) this.tray.refresh();
    this.refresh();
  }

  /** The lasso in the bar: picked up like a pen, and put down again for the tool held before. */
  private toggleLasso(): void {
    if (this.tools.tool === "lasso") {
      this.tray.pick(this.beforeLasso);
    } else {
      this.beforeLasso = this.tools.tool;
      this.tray.pick("lasso");
    }
  }

  private undo(): void {
    if (this.locked) return;
    this.surface.finishTyping();
    this.surface.clearSelection();
    this.session.undo();
  }

  private redo(): void {
    if (this.locked) return;
    this.surface.finishTyping();
    this.surface.clearSelection();
    this.session.redo();
  }

  private addPage(after: number): void {
    this.surface.finishTyping();
    const at = this.session.addPage(after);
    if (at >= 0) requestAnimationFrame(() => this.surface.scrollToPage(at));
  }

  private openLink(link: string): void {
    const pageId = pageOfLink(link);
    if (pageId !== null) {
      const index = this.session.indexOf(pageId);
      if (index >= 0) this.surface.scrollToPage(index);
      return;
    }
    window.open(link, "_blank", "noopener,noreferrer");
  }

  private closeTrayMenus(): void {
    if (this.tray.menuOpen) this.tray.closeMenus();
    closeAllPopups();
  }

  // ---- Bringing things in --------------------------------------------------------------------

  private placeSticker(key: string, tint: number): void {
    const spot = this.surface.placeAt();
    const page = spot ? this.session.pages[spot.page] : null;
    if (!spot || !page) return;
    const sticker = newSticker(key, tint, spot, page.record);
    if (sticker) this.surface.place(spot.page, sticker);
  }

  /**
   * Puts a web address on the page, as Android's `addWeb` does. A YouTube
   * address is a video: its title, channel and picture are fetched once, now
   * (the note "Getting the preview" shows meanwhile), and the picture is kept
   * with the notebook. Any other address is a link: a browser may not read
   * other sites' pages, so the web fetches no preview for them.
   */
  private placeWeb(url: string, preview: boolean): void {
    const video = youTubeId(url);
    if (!video) {
      const spot = this.surface.placeAt();
      const page = spot ? this.session.pages[spot.page] : null;
      if (!spot || !page) return;
      const card = newWebCard(url, "", spot, page.record, { kind: preview ? "card" : "link" });
      if (card) this.surface.place(spot.page, card);
      return;
    }
    if (this.fetchingPreview) return;
    this.fetchingPreview = true;
    this.refresh();
    void (async () => {
      try {
        const found = await fetchVideoPreview(video);
        let image: string | null = null;
        if (found.picture) {
          try {
            image = await this.session.store.putBlob(found.picture, "image/jpeg");
          } catch {
            // The card still plays without its picture.
          }
        }
        const spot = this.surface.placeAt();
        const page = spot ? this.session.pages[spot.page] : null;
        if (!spot || !page) return;
        const card = newWebCard(url, found.title, spot, page.record, {
          kind: "video",
          description: found.channel,
          site: "youtube.com",
          image,
        });
        if (card) this.surface.place(spot.page, card);
      } finally {
        this.fetchingPreview = false;
        this.refresh();
      }
    })();
  }

  private placeTable(rows: number, columns: number): void {
    const spot = this.surface.placeAt();
    const page = spot ? this.session.pages[spot.page] : null;
    if (!spot || !page) return;
    const table = newTable(rows, columns, spot, page.record, { fontSize: sizeOf(this.tools.text), color: colorOf(this.tools.text) });
    this.surface.place(spot.page, table);
  }

  private async placePicture(file: File): Promise<void> {
    if (file.size > PICTURE_MAX_BYTES) {
      this.pictureFailure = "tooLarge";
      this.refresh();
      return;
    }
    let bytes: Uint8Array;
    try {
      bytes = new Uint8Array(await file.arrayBuffer());
    } catch {
      this.pictureFailure = "unreadable";
      this.refresh();
      return;
    }
    let width = 0;
    let height = 0;
    try {
      const bitmap = await createImageBitmap(new Blob([bytes as BlobPart], { type: file.type }));
      width = bitmap.width;
      height = bitmap.height;
      bitmap.close();
    } catch {
      this.pictureFailure = "notAPicture";
      this.refresh();
      return;
    }
    const hash = await this.session.store.putBlob(bytes, file.type || "image/png");
    const spot = this.surface.placeAt();
    const page = spot ? this.session.pages[spot.page] : null;
    if (!spot || !page || this.destroyed) return;
    const picture = newImage(hash, width, height, spot, page.record);
    if (picture) this.surface.place(spot.page, picture);
  }

  // ---- Sharing as a PDF -------------------------------------------------------------------

  private async exportPdf(): Promise<void> {
    this.surface.finishTyping();
    await this.session.flush();
    const pages = this.session.pages;
    const total = pages.length;
    this.exportState = { kind: "working", done: 0, total };
    this.refresh();
    try {
      const bytes = await exportPdf(pages, (done) => {
        this.exportState = { kind: "working", done, total };
        this.refresh();
      });
      const url = URL.createObjectURL(new Blob([bytes as BlobPart], { type: "application/pdf" }));
      const link = h("a", { href: url, download: `${this.session.title.replace(/[\\/:*?"<>|]+/g, " ").trim() || "Notebook"}.pdf` });
      link.click();
      setTimeout(() => URL.revokeObjectURL(url), 10_000);
      this.exportState = { kind: "ready", reducedQuality: false };
      this.refresh();
      this.exportState = { kind: "idle" };
      this.refresh();
    } catch {
      this.exportState = { kind: "failed" };
      this.refresh();
    }
  }

  // ---- Pictures of pages ---------------------------------------------------------------------

  /** A page drawn small, for the pages overview: its paper and everything on it. */
  private paintThumbnail(info: PageInfo, canvas: HTMLCanvasElement): void {
    const entry: PageEntry | undefined = this.session.pages.find((p) => p.id === info.id);
    const ctx = canvas.getContext("2d");
    if (!entry || !ctx) return;
    const { width, height } = entry.record;
    const scale = Math.min(canvas.width / width, canvas.height / height);
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    ctx.setTransform(scale, 0, 0, scale, 0, 0);
    drawPaper(ctx, { width, height, paper: entry.record.paper, tone: entry.record.tone });
    const room = { pageWidth: width, dark: isDarkTone(entry.record.tone) };
    for (const element of [...entry.editor.page.elements].sort((a, b) => a.z - b.z)) {
      ctx.save();
      try {
        drawElement(ctx, element, room);
      } catch {
        // One thing this version cannot draw leaves the rest of the picture whole.
      }
      ctx.restore();
    }
  }

  // ---- Keys --------------------------------------------------------------------------------

  private listenKeys(): void {
    const keyTools = new Map<string, Tool>(TOOLS.map((tool) => [TOOL_KEYS[tool].toLowerCase(), tool] as const));
    const handler = (e: KeyboardEvent): void => {
      if (e.defaultPrevented || this.destroyed || this.actions.listening?.() === false) return;
      const target = e.target as HTMLElement | null;
      if (target && (target.tagName === "INPUT" || target.tagName === "TEXTAREA" || target.tagName === "SELECT" || target.isContentEditable)) return;
      if (document.querySelector(".ed-popup-dialog")) return;
      const key = e.key.toLowerCase();
      if (key === "escape") {
        // Escape closes what is open first: the tray's menu, then the selection, then the controls put away.
        if (this.tray.menuOpen) this.tray.closeMenus();
        else if (this.surface.hasSelection) this.surface.clearSelection();
        else if (this.focused) {
          this.focused = false;
          this.refresh();
        }
        return;
      }
      if (this.locked || this.session.status !== "ready") return;
      if (this.surface.hasSelection && !e.ctrlKey && !e.metaKey && !e.altKey && (key === "delete" || key === "backspace")) {
        e.preventDefault();
        this.surface.deleteSelection();
        return;
      }
      if ((e.ctrlKey || e.metaKey) && !e.altKey) {
        if (key === "a") {
          e.preventDefault();
          if (this.tools.tool !== "lasso") {
            this.beforeLasso = this.tools.tool;
            this.tray.pick("lasso");
          }
          this.surface.selectAll();
        } else if (key === "d") {
          e.preventDefault();
          this.surface.duplicateSelection();
        } else if (key === "z") {
          e.preventDefault();
          if (e.shiftKey) this.redo();
          else this.undo();
        } else if (key === "y") {
          e.preventDefault();
          this.redo();
        }
        return;
      }
      const tool = keyTools.get(key);
      if (!e.altKey && !e.shiftKey && tool) this.tray.pick(tool);
    };
    window.addEventListener("keydown", handler);
    this.cleanups.push(() => window.removeEventListener("keydown", handler));
  }
}

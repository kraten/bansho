/*
 * The library: Bansho's home, as Android's `LibraryScreen.kt` lays it out and
 * its `LibraryViewModel` runs it. A greeting in large type over a wash of the
 * shelf's own colours, a line about what is on show, the chips that choose it
 * (or the trail out of a folder), then the shelf of folders and notebooks.
 * Search floats at the top, the round create button at the foot.
 */

import type { LibrarySnapshot, LibraryStore } from "../store/types";
import { A4, LETTER } from "../store/types";
import { onPictureArrived } from "../ink/pictures";
import { onFontLoaded } from "../ink/text";
import { onStickerArt } from "../stickers/shelf";
import { h } from "../ui/dom";
import { filterChip, glyph, iconAction, swatch, chooseSwatch, textAction, type IconName } from "./controls";
import type { DialogHandle } from "./dialog";
import { confirmDialog, licencesDialog, moveDialog, nameDialog, newNotebookDialog } from "./dialogs";
import { LibraryDrag, folderTargetKey, trailTargetKey, type Carried, type DropPlace } from "./drag";
import { greetingFor } from "./format";
import { HeadArt } from "./headArt";
import { closeMenus, menuDivider, menuItem, menuLabel, openMenu } from "./menu";
import { Animated, spring } from "./motion";
import { applyAppearance, dismissSyncOffer, isDark, loadAppearance, loadPrefs, savePrefs, syncOfferDismissed, type Appearance, type LibraryPrefs } from "./prefs";
import type { CloudSync, SyncView } from "../sync/cloud";
import { changingSettings, onSettingsArrived } from "../sync/settings";
import { SUGGEST_SYNC_AFTER, SYNC, stopSyncDialog, syncDialog, syncMark, syncOfferCard, type SyncOfferKind } from "./sync";
import {
  COVER_COLOURS,
  FOLDER_COLOUR_ORDER,
  FOLDER_TINTS,
  LOADING_STATE,
  buildLibraryState,
  canCreate,
  currentFolder,
  folderAndInside,
  folderTintIndex,
  headColours,
  isSearching,
  subline,
  type FolderItem,
  type LibrarySection,
  type LibrarySort,
  type LibraryState,
  type LibraryView,
  type NotebookItem,
} from "./state";
import { S } from "./strings";
import { Thumbnails } from "./thumbs";
import {
  fitName,
  folderCard,
  folderSignature,
  notebookCard,
  notebookSignature,
  startCard,
  type FolderCardView,
  type NotebookCardView,
} from "./tiles";

export interface LibraryActions {
  openNotebook(id: string): void;
}

/** The offer card on show, by the moment it is for. */
interface ShownOffer {
  readonly kind: SyncOfferKind;
  readonly card: ReturnType<typeof syncOfferCard>;
}

/** The search pill's height: the greeting sits level with it, and clear of it by 12. */
const PILL_HEIGHT = 48;
/** How long the notice of a move stays, unless it is undone. */
const NOTICE_MILLIS = 5_000;
/** How far the notice keeps from the offer to sync, and the least width it needs beside it. */
const NOTICE_GAP = 12;
const NOTICE_ROOM = 280;
/** Notebooks in the trash are deleted for good after this long. */
const TRASH_RETENTION_MILLIS = 30 * 24 * 60 * 60 * 1000;

type ShelfCard = (NotebookCardView | FolderCardView) & { mode: string };

export class LibraryScreen {
  readonly root: HTMLElement;
  private snapshot: LibrarySnapshot | null = null;
  private state: LibraryState = LOADING_STATE;
  private view: LibraryView = { section: "notebooks", folderId: null, query: "" };
  private prefs: LibraryPrefs = loadPrefs();
  private appearance: Appearance = loadAppearance();
  private searchOpen = false;
  private dialog: DialogHandle | null = null;
  private cards = new Map<string, ShelfCard>();
  private crumbs = new Map<string, { element: HTMLElement; lit: Animated }>();
  private start: HTMLElement | null = null;
  private loading: Promise<void> | null = null;
  private stale = false;
  private destroyed = false;
  private readonly cleanups: (() => void)[] = [];
  private readonly settles = new WeakMap<HTMLElement, Animated>();
  private readonly views = new WeakMap<Element, ShelfCard>();

  private readonly art = new HeadArt();
  private readonly shelf = h("div", { class: "lib-shelf" });
  private readonly inner = h("div", { class: "lib-shelf-inner" });
  private readonly greeting = h("h1", { class: "lib-greeting" });
  private readonly greetingLine = h("div", { class: "lib-greeting-line" }, this.greeting);
  private readonly subline = h("p", { class: "lib-subline" });
  private readonly headRow = h("div", { class: "lib-head-row" });
  private readonly grid = h("div", { class: "lib-grid" });
  private readonly searchInput = h("input", {
    class: "lib-search-input",
    type: "search",
    placeholder: S.searchHint,
    "aria-label": S.searchHint,
    autocomplete: "off",
    spellcheck: "false",
    enterkeyhint: "search",
  });
  private readonly searchPill = h("div", { class: "lib-search", role: "search" });
  private readonly topButtons = h("div", { class: "lib-top-buttons" }, this.searchPill);
  private readonly mark = syncMark(() => this.openSync());
  private offer: ShownOffer | null = null;
  private syncShown: (DialogHandle & { update(view: SyncView): void }) | null = null;
  private readonly fab = h("button", { type: "button", class: "lib-fab", "aria-label": S.createLabel, title: S.createLabel });
  private readonly layer = h("div", { class: "lib-carry-layer", "aria-hidden": "true" });
  private notice: HTMLElement | null = null;
  private readonly drag: LibraryDrag;
  private readonly thumbs: Thumbnails;
  private readonly pictures: ResizeObserver;
  private readonly nearby: IntersectionObserver;
  /** Pictures on or near the screen: only these are drawn. */
  private readonly seen = new WeakSet<Element>();
  private readonly sizes: ResizeObserver;

  constructor(
    host: HTMLElement,
    private readonly store: LibraryStore,
    private readonly actions: LibraryActions,
    /** Sync with Google Drive, when this copy of Bansho has it. */
    private readonly cloud: CloudSync | null = null,
  ) {
    this.thumbs = new Thumbnails(store);
    this.root = h("div", { class: "lib" });
    this.inner.append(h("header", { class: "lib-head" }, this.greetingLine, this.subline, this.headRow), this.grid);
    this.shelf.append(this.inner);
    this.fab.append(glyph("plus", 26));
    this.fab.addEventListener("click", () => this.openCreateMenu());
    this.root.append(this.art.element, this.shelf, this.topButtons, this.fab, this.layer);
    host.append(this.root);
    this.buildSearch();

    this.drag = new LibraryDrag({
      layer: this.layer,
      shelf: this.shelf,
      onDrop: (carried, folderId) => this.dropped(carried, folderId),
      onOver: (key) => this.aimedAt(key),
      onLanded: (key) => {
        for (const card of this.cards.values()) {
          if (card.kind === "folder" && folderTargetKey(card.item.folder.id) === key) card.gulp();
        }
      },
    });

    this.pictures = new ResizeObserver((entries) => {
      for (const entry of entries) {
        const view = this.views.get(entry.target);
        if (!view) continue;
        fitName(view.element);
        if (this.seen.has(entry.target)) this.paintPicture(view);
      }
    });
    // A notebook's first page is read and drawn only once its card comes near the screen.
    this.nearby = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (!entry.isIntersecting) continue;
          const view = this.views.get(entry.target);
          if (!view || this.seen.has(entry.target)) continue;
          this.seen.add(entry.target);
          this.paintPicture(view);
        }
      },
      { root: this.shelf, rootMargin: "400px 0px" },
    );
    this.sizes = new ResizeObserver(() => this.layoutHead());
    this.sizes.observe(this.root);

    const onScroll = () => this.scrolled();
    this.shelf.addEventListener("scroll", onScroll, { passive: true });
    const onKey = (event: KeyboardEvent) => this.keyDown(event);
    document.addEventListener("keydown", onKey);
    const onVisible = () => {
      if (document.visibilityState === "visible") this.render();
    };
    document.addEventListener("visibilitychange", onVisible);
    const scheme = matchMedia("(prefers-color-scheme: dark)");
    const onScheme = () => this.render();
    scheme.addEventListener("change", onScheme);
    // The dates on the cards and the greeting are looked at again each minute.
    const minute = window.setInterval(() => this.render(), 60_000);
    const stop = this.store.onChange(() => this.refresh());
    // How sync stands shows at once, in the mark, the offer and an open Sync dialog.
    if (this.cloud) this.cleanups.push(this.cloud.onChange(() => this.render()));
    // Settings from another device: the sort and what a new notebook is made with.
    this.cleanups.push(
      onSettingsArrived(() => {
        this.prefs = loadPrefs();
        this.render();
      }),
    );
    this.cleanups.push(
      () => document.removeEventListener("keydown", onKey),
      () => document.removeEventListener("visibilitychange", onVisible),
      () => scheme.removeEventListener("change", onScheme),
      () => window.clearInterval(minute),
      stop,
    );
    // Words wait for their font, pictures for their files and stickers for their drawings;
    // a card's first page is drawn again once any of them comes.
    const repaint = (): void => {
      if (this.destroyed) return;
      for (const card of this.cards.values()) {
        if (card.kind === "notebook" && this.seen.has(card.picture)) this.paintPicture(card);
      }
    };
    this.cleanups.push(onFontLoaded(repaint), onPictureArrived(repaint), onStickerArt(repaint));
    applyAppearance(this.appearance, false);
    this.render();
    this.art.start();
    void this.refresh().then(() => this.expireTrash());
  }

  destroy(): void {
    this.destroyed = true;
    for (const cleanup of this.cleanups) cleanup();
    this.offer?.card.destroy();
    this.syncShown?.close();
    this.dialog?.close();
    closeMenus();
    this.art.destroy();
    this.drag.destroy();
    this.pictures.disconnect();
    this.nearby.disconnect();
    this.sizes.disconnect();
    this.root.remove();
  }

  // ---- Data ------------------------------------------------------------------------------

  /** Reads the library again; changes that come while it reads are read once more after. */
  private async refresh(): Promise<void> {
    if (this.loading) {
      this.stale = true;
      return this.loading;
    }
    this.loading = (async () => {
      do {
        this.stale = false;
        try {
          this.snapshot = await this.store.snapshot();
        } catch {
          // Kept as it was: the next change reads it again.
        }
      } while (this.stale && !this.destroyed);
      this.loading = null;
      this.render();
    })();
    return this.loading;
  }

  /** Deletes notebooks that have sat in the trash longer than 30 days. */
  private async expireTrash(): Promise<void> {
    const cutoff = Date.now() - TRASH_RETENTION_MILLIS;
    for (const notebook of this.snapshot?.notebooks ?? []) {
      if (notebook.trashed !== null && notebook.trashed < cutoff) {
        this.thumbs.forget(notebook.id);
        await this.store.deleteNotebook(notebook.id).catch(() => undefined);
      }
    }
  }

  private setView(change: Partial<LibraryView>): void {
    this.view = { ...this.view, ...change };
    this.render();
  }

  private showSection(section: LibrarySection): void {
    this.setView({ section, query: "" });
  }

  private openFolder(folderId: string | null): void {
    this.setView({ folderId, section: "notebooks", query: "" });
  }

  /** Steps out of what is open: a search, then a section, then a folder. False when already at the top. */
  private goUp(): boolean {
    const state = this.state;
    if (isSearching(state)) {
      this.setView({ query: "" });
      return true;
    }
    if (state.section !== "notebooks") {
      this.setView({ section: "notebooks" });
      return true;
    }
    const folder = currentFolder(state);
    if (folder) {
      this.setView({ folderId: folder.parent });
      return true;
    }
    return false;
  }

  private setSort(sort: LibrarySort): void {
    this.prefs = { ...this.prefs, sort };
    const prefs = this.prefs;
    changingSettings(() => savePrefs(prefs));
    this.render();
  }

  private setAppearance(look: Appearance): void {
    this.appearance = look;
    applyAppearance(look);
    this.render();
  }

  private open(id: string): void {
    void this.store
      .touchNotebook(id)
      .catch(() => undefined)
      .then(() => this.actions.openNotebook(id));
  }

  // ---- Drawing ---------------------------------------------------------------------------

  private render(): void {
    if (this.destroyed) return;
    if (this.snapshot) this.state = buildLibraryState(this.snapshot, this.prefs.sort, this.view);
    const state = this.state;
    // Leaving search from elsewhere (a chip, the Escape key) clears the field and folds it away.
    if (state.query === "" && this.searchInput.value !== "") {
      this.searchInput.value = "";
      this.setSearchOpen(false);
    }
    this.renderHead(state);
    this.renderShelf(state);
    this.renderSync(state);
    // The offer to sync takes the button's place at the foot until it is put away.
    this.fab.hidden = !canCreate(state) || this.offer !== null;
    this.art.setColours(headColours(state), isDark());
    this.drag.setTargets(this.dropPlaces());
    this.layoutHead();
  }

  private renderHead(state: LibraryState): void {
    this.greeting.textContent = greetingFor(new Date().getHours());
    this.subline.textContent = subline(state);

    // The chips keep their width a moment as they change, then open out or fold to the new one.
    const before = new Map<string, number>();
    for (const chip of this.headRow.querySelectorAll<HTMLElement>(".lib-chip")) before.set(chip.dataset.section ?? "", chip.offsetWidth);

    const parts: Node[] = [];
    if (state.path.length === 0) parts.push(this.sectionChips(state));
    else parts.push(this.trail(state));
    if (state.section === "trash" && state.trashCount > 0) {
      parts.push(textAction(S.emptyTrashAction, () => this.confirmEmptyTrash(), "danger"));
    }
    const more = iconAction({ icon: "more", label: S.options, onClick: () => this.openOptionsMenu(more) });
    more.classList.add("lib-options");
    parts.push(more);
    this.headRow.replaceChildren(...parts);

    for (const chip of this.headRow.querySelectorAll<HTMLElement>(".lib-chip")) {
      const was = before.get(chip.dataset.section ?? "");
      const now = chip.offsetWidth;
      if (was !== undefined && Math.abs(was - now) > 0.5) {
        chip.animate?.([{ width: `${was}px` }, { width: `${now}px` }], { duration: 180, easing: "cubic-bezier(0.4, 0, 0.2, 1)" });
      }
    }
  }

  /** The three views of the library: the one in force a tinted pill with its name, the others bare icons. */
  private sectionChips(state: LibraryState): HTMLElement {
    const row = h("div", { class: "lib-chips", role: "tablist" });
    const chips: [LibrarySection, string, IconName | undefined][] = [
      ["notebooks", S.tabNotebooks, undefined],
      ["favourites", S.tabFavourites, "star"],
      ["trash", S.tabTrash, "trash"],
    ];
    for (const [section, text, icon] of chips) {
      const chip = filterChip({
        text,
        selected: state.section === section && !isSearching(state),
        onClick: () => this.showSection(section),
        ...(icon ? { icon } : {}),
        nameOnlyWhenChosen: true,
      });
      chip.dataset.section = section;
      row.append(chip);
    }
    return row;
  }

  /**
   * The way out of a folder: home, then every folder down to the open one,
   * which is named in blue. Home and the folders above can take a carried card.
   */
  private trail(state: LibraryState): HTMLElement {
    const row = h("nav", { class: "lib-trail", "aria-label": S.home });
    const crumbs = new Map<string, { element: HTMLElement; lit: Animated }>();
    const crumb = (folderId: string | null, content: HTMLElement): HTMLElement => {
      const element = h("span", { class: "lib-crumb" }, content);
      const key = trailTargetKey(folderId);
      const lit = new Animated(0, (value) => {
        element.style.transform = value === 0 ? "" : `scale(${1 + 0.1 * value})`;
        element.style.backgroundColor = `color-mix(in srgb, var(--tone-accent-soft) ${Math.max(0, Math.min(1, value)) * 100}%, transparent)`;
      });
      crumbs.set(key, { element, lit });
      return element;
    };
    row.append(crumb(null, iconAction({ icon: "home", label: S.home, onClick: () => this.openFolder(null), tint: "var(--tone-body)" })));
    state.path.forEach((folder, index) => {
      row.append(glyph("chevronRight", 18, "lib-trail-chevron"));
      if (index === state.path.length - 1) {
        row.append(h("span", { class: "lib-trail-here", "aria-current": "page" }, folder.name));
      } else {
        row.append(crumb(folder.id, textAction(folder.name, () => this.openFolder(folder.id))));
      }
    });
    this.crumbs = crumbs;
    return row;
  }

  private renderShelf(state: LibraryState): void {
    const inTrash = state.section === "trash";
    // Cards are carried only where folders are on show: among the notebooks, not in a search.
    const carrying = state.section === "notebooks" && !isSearching(state);
    const mode = `${inTrash ? "trash" : "shelf"}|${carrying ? "carry" : "still"}`;
    const now = Date.now();

    const before = new Map<string, DOMRect>();
    for (const [key, card] of this.cards) {
      const wrapper = card.element.parentElement;
      if (wrapper?.isConnected) before.set(key, wrapper.getBoundingClientRect());
    }

    const next = new Map<string, ShelfCard>();
    const place = (key: string, signature: string, fresh: () => NotebookCardView | FolderCardView): ShelfCard => {
      const old = this.cards.get(key);
      // The card being carried is kept as it is until it lands.
      if (old && ((old.signature === signature && old.mode === mode) || this.drag.carried?.key === key)) return old;
      const view = Object.assign(fresh(), { mode }) as ShelfCard;
      this.wire(view, inTrash, carrying);
      return view;
    };
    for (const item of state.folders) {
      const key = `f-${item.folder.id}`;
      next.set(key, place(key, folderSignature(item, now), () => folderCard(item, now)));
    }
    for (const item of state.notebooks) {
      const key = `n-${item.notebook.id}`;
      next.set(key, place(key, notebookSignature(item, inTrash, now), () => notebookCard(item, inTrash, now)));
    }

    const wrappers: HTMLElement[] = [];
    for (const [key, card] of next) {
      let wrapper = card.element.parentElement;
      if (!wrapper || !wrapper.classList.contains("lib-item")) {
        wrapper = h("div", { class: "lib-item" }, card.element);
        wrapper.dataset.key = key;
      }
      wrappers.push(wrapper);
    }
    // An empty library, or an empty folder, shows where its first notebook will stand.
    const empty = !state.loading && state.notebooks.length === 0 && state.folders.length === 0 && canCreate(state);
    if (empty) {
      this.start ??= h("div", { class: "lib-item" }, startCard("plus", S.newNotebook, () => this.newNotebook()));
      wrappers.push(this.start);
    }

    // Cards no longer on the shelf fade where they stood.
    for (const [key, card] of this.cards) {
      if (next.has(key)) continue;
      const rect = before.get(key);
      if (rect) this.fadeAway(card.element, rect);
      this.pictures.unobserve(card.picture);
      this.nearby.unobserve(card.picture);
    }
    this.grid.replaceChildren(...wrappers);
    for (const card of next.values()) {
      if (!this.views.has(card.picture)) {
        this.views.set(card.picture, card);
        this.pictures.observe(card.picture);
        this.nearby.observe(card.picture);
      }
    }
    this.cards = next;

    // The cards left close up behind any that went, and make room for any that came.
    for (const [key, card] of next) {
      const was = before.get(key);
      const wrapper = card.element.parentElement;
      if (!was || !wrapper) continue;
      const settle = this.settles.get(wrapper);
      settle?.stop();
      wrapper.style.transform = "";
      const now = wrapper.getBoundingClientRect();
      const dx = was.left - now.left;
      const dy = was.top - now.top;
      if (Math.abs(dx) < 0.5 && Math.abs(dy) < 0.5) continue;
      const motion = new Animated(1, (left) => {
        wrapper.style.transform = left === 0 ? "" : `translate(${dx * left}px, ${dy * left}px)`;
      });
      this.settles.set(wrapper, motion);
      motion.snapTo(1);
      void motion.animateTo(0, spring(0.86, 380, 0.002));
    }
  }

  /** A copy of a card that went, fading out where it stood. */
  private fadeAway(card: HTMLElement, rect: DOMRect): void {
    const box = this.inner.getBoundingClientRect();
    const ghost = card.cloneNode(true) as HTMLElement;
    ghost.inert = true;
    ghost.classList.add("lib-ghost");
    ghost.style.left = `${rect.left - box.left}px`;
    ghost.style.top = `${rect.top - box.top}px`;
    ghost.style.width = `${rect.width}px`;
    ghost.style.height = `${rect.height}px`;
    const sources = card.querySelectorAll("canvas");
    ghost.querySelectorAll("canvas").forEach((canvas, index) => {
      const source = sources[index];
      if (!source || source.width === 0) return;
      canvas.width = source.width;
      canvas.height = source.height;
      canvas.getContext("2d")?.drawImage(source, 0, 0);
    });
    this.inner.append(ghost);
    const fade = ghost.animate?.([{ opacity: 1 }, { opacity: 0 }], { duration: 170, easing: "linear", fill: "forwards" });
    if (fade) fade.onfinish = () => ghost.remove();
    else ghost.remove();
  }

  /** What a card does when it is touched, held, or its menu is asked for. */
  private wire(view: ShelfCard, inTrash: boolean, carrying: boolean): void {
    if (view.kind === "folder") {
      const item = view.item;
      view.open.addEventListener("click", () => this.openFolder(item.folder.id));
      const menu = () => this.openCardMenu(view.more, S.folderMenu(item.folder.name), (close) => this.folderMenu(item, close));
      view.more.addEventListener("click", menu);
      if (carrying) {
        this.drag.attach(view.element, {
          what: () => ({ kind: "folder", id: item.folder.id, key: view.key, from: item.folder.parent, name: item.folder.name }),
          inside: () => folderAndInside(this.state.allFolders, item.folder.id),
          onHeldStill: menu,
          ignore: ".lib-card-more",
        });
      }
    } else {
      const item = view.item;
      const notebook = item.notebook;
      view.open.addEventListener("click", () => {
        if (inTrash) void this.store.restoreNotebook(notebook.id);
        else this.open(notebook.id);
      });
      const menu = () =>
        this.openCardMenu(view.more, S.notebookMenu(notebook.title), (close) =>
          inTrash ? this.trashedMenu(item, close) : this.notebookMenu(item, close),
        );
      view.more.addEventListener("click", menu);
      if (carrying) {
        this.drag.attach(view.element, {
          what: () => ({ kind: "notebook", id: notebook.id, key: view.key, from: notebook.folder, name: notebook.title }),
          inside: () => new Set(),
          onHeldStill: menu,
          ignore: ".lib-card-more",
        });
      }
    }
  }

  private paintPicture(view: ShelfCard): void {
    if (view.kind === "folder") view.paint();
    else void this.thumbs.paint(view.canvas, view.item.notebook);
  }

  /** Places the greeting level with the search button when it fits beside it; below it whole when not. */
  private layoutHead(): void {
    const width = this.root.clientWidth;
    this.root.classList.toggle("lib--compact", width < 640);
    const inner = this.inner.clientWidth - parseFloat(getComputedStyle(this.inner).paddingLeft) * 2;
    const headRoom = Math.max(PILL_HEIGHT, this.topButtons.offsetWidth);
    const beside = this.greeting.scrollWidth <= inner - (headRoom + 12);
    this.greetingLine.classList.toggle("lib-greeting-line--below", !beside);
    const gutter = width < 640 ? 16 : 24;
    this.searchPill.style.setProperty("--open-width", `${Math.max(PILL_HEIGHT, Math.min(width - gutter * 2, 380))}px`);
    if (this.art.drawnWidth !== width) this.art.draw();
  }

  private scrolled(): void {
    const head = this.inner.querySelector<HTMLElement>(".lib-head");
    const top = this.shelf.scrollTop;
    // Once the head of the shelf is out of sight, so is the wash.
    this.art.setScrolled(head && top >= head.offsetHeight ? Infinity : top);
  }

  // ---- Search ----------------------------------------------------------------------------

  /** Search: a round button that opens out into a field when asked for, and folds away when closed. */
  private buildSearch(): void {
    const button = iconAction({ icon: "search", label: S.searchOpen, onClick: () => this.setSearchOpen(true), className: "lib-search-button" });
    const lens = glyph("search", 24, "lib-search-lens");
    const close = iconAction({
      icon: "close",
      label: S.searchClose,
      tint: "var(--tone-quiet)",
      className: "lib-search-close",
      onClick: () => {
        this.searchInput.value = "";
        this.setSearchOpen(false);
        this.setView({ query: "" });
      },
    });
    this.searchInput.addEventListener("input", () => this.setView({ query: this.searchInput.value }));
    this.searchInput.addEventListener("keydown", (event) => {
      if (event.key === "Enter") {
        event.preventDefault();
        this.searchInput.blur();
      } else if (event.key === "Escape") {
        event.preventDefault();
        event.stopPropagation();
        this.searchInput.value = "";
        this.setSearchOpen(false);
        this.setView({ query: "" });
      }
    });
    this.searchPill.append(button, lens, this.searchInput, close);
  }

  private setSearchOpen(open: boolean): void {
    if (this.searchOpen === open) return;
    this.searchOpen = open;
    this.searchPill.classList.toggle("lib-search--open", open);
    // The sync mark steps aside while searching.
    this.topButtons.classList.toggle("lib-top-buttons--searching", open);
    // Opening the pill is asking to type: the cursor goes to the field.
    if (open) this.searchInput.focus({ preventScroll: true });
    else if (this.searchPill.contains(document.activeElement)) this.searchPill.querySelector<HTMLElement>(".lib-search-button")?.focus();
  }

  private keyDown(event: KeyboardEvent): void {
    if (event.key !== "Escape" || event.defaultPrevented || this.dialog || this.syncShown) return;
    if (this.searchOpen && this.searchInput.value === "") {
      this.setSearchOpen(false);
      event.preventDefault();
    } else if (this.goUp()) {
      event.preventDefault();
    }
  }

  // ---- Menus -----------------------------------------------------------------------------

  private openCardMenu(anchor: HTMLElement, label: string, build: (close: () => void) => Node[]): void {
    if (!anchor.isConnected) return;
    openMenu(this.root, anchor, build, { label });
  }

  private openOptionsMenu(anchor: HTMLElement): void {
    const state = this.state;
    openMenu(
      this.root,
      anchor,
      (close) => {
        const items: Node[] = [];
        if (canCreate(state)) {
          items.push(menuItem({ text: S.newFolder, icon: "folderAdd", onClick: () => (close(), this.newFolder()) }));
        }
        items.push(menuLabel(S.sort, "lib-menu-label--options"));
        const sorts: [LibrarySort, string, IconName][] = [
          ["recent", S.sortRecent, "clock"],
          ["name", S.sortName, "sortName"],
          ["created", S.sortCreated, "calendar"],
        ];
        for (const [sort, text, icon] of sorts) {
          items.push(menuItem({ text, icon, checked: this.prefs.sort === sort, onClick: () => (close(), this.setSort(sort)) }));
        }
        items.push(menuLabel(S.appearance, "lib-menu-label--options"));
        const looks: [Appearance, string, IconName][] = [
          ["system", S.appearanceSystem, "themeSystem"],
          ["light", S.appearanceLight, "themeLight"],
          ["dark", S.appearanceDark, "themeDark"],
        ];
        for (const [look, text, icon] of looks) {
          items.push(menuItem({ text, icon, checked: this.appearance === look, onClick: () => (close(), this.setAppearance(look)) }));
        }
        items.push(menuDivider());
        items.push(menuItem({ text: SYNC.menu, icon: "sync", onClick: () => (close(), this.openSync()) }));
        items.push(menuItem({ text: S.licences, icon: "licence", onClick: () => (close(), this.showDialog(licencesDialog(this.root, () => this.closeDialog()))) }));
        return items;
      },
      { label: S.options },
    );
  }

  /** The round button at the foot of the library that starts something new. */
  private openCreateMenu(): void {
    openMenu(
      this.root,
      this.fab,
      (close) => [
        menuItem({ text: S.newNotebook, icon: "notebook", onClick: () => (close(), this.newNotebook()) }),
        menuItem({ text: S.newFolder, icon: "folderAdd", onClick: () => (close(), this.newFolder()) }),
      ],
      { label: S.createLabel },
    );
  }

  private notebookMenu(item: NotebookItem, close: () => void): Node[] {
    const notebook = item.notebook;
    const covers = h("div", { class: "lib-menu-swatches", role: "radiogroup", "aria-label": S.coverColour });
    COVER_COLOURS.forEach((color, index) => {
      const button = swatch({
        color,
        selected: index === ((notebook.cover % COVER_COLOURS.length) + COVER_COLOURS.length) % COVER_COLOURS.length,
        label: S.coverColourLabel(index + 1),
        diameter: 20,
        onClick: () => {
          chooseSwatch(covers, button);
          void this.store.updateNotebook(notebook.id, { cover: index });
        },
      });
      covers.append(button);
    });
    return [
      menuItem({ text: S.rename, icon: "edit", onClick: () => (close(), this.renameNotebook(item)) }),
      menuItem({
        text: notebook.favorite ? S.favouriteRemove : S.favouriteAdd,
        // The star as the notebook has it now: an outline to make it a favourite, filled to take that away.
        icon: notebook.favorite ? "starFilled" : "star",
        onClick: () => (close(), void this.store.updateNotebook(notebook.id, { favorite: !notebook.favorite })),
      }),
      menuItem({ text: S.duplicate, icon: "copy", onClick: () => (close(), void this.store.duplicateNotebook(notebook.id)) }),
      menuItem({ text: S.moveToFolder, icon: "moveToFolder", onClick: () => (close(), this.moveNotebook(item)) }),
      menuLabel(S.coverColour, "lib-menu-label--card"),
      covers,
      menuItem({ text: S.moveToTrash, icon: "trash", danger: true, onClick: () => (close(), void this.store.trashNotebook(notebook.id)) }),
    ];
  }

  private trashedMenu(item: NotebookItem, close: () => void): Node[] {
    const notebook = item.notebook;
    return [
      menuItem({ text: S.restore, icon: "restore", onClick: () => (close(), void this.store.restoreNotebook(notebook.id)) }),
      menuItem({
        text: S.deleteForever,
        icon: "deleteForever",
        danger: true,
        onClick: () => {
          close();
          this.showDialog(
            confirmDialog(this.root, {
              title: S.deleteForeverTitle,
              body: S.deleteForeverBody(notebook.title),
              confirm: S.deleteForever,
              onConfirm: () => {
                this.closeDialog();
                this.thumbs.forget(notebook.id);
                void this.store.deleteNotebook(notebook.id);
              },
              onDismiss: () => this.closeDialog(),
            }),
          );
        },
      }),
    ];
  }

  /** A folder's menu: its name, where it lives, its colour, and the way to be rid of it. */
  private folderMenu(item: FolderItem, close: () => void): Node[] {
    const folder = item.folder;
    const current = folderTintIndex(folder);
    const colours = h("div", { class: "lib-menu-swatches", role: "radiogroup", "aria-label": S.folderColour });
    FOLDER_COLOUR_ORDER.forEach((index, placeAt) => {
      const button = swatch({
        color: FOLDER_TINTS[index]!.card,
        selected: index === current,
        label: S.folderColourLabel(placeAt + 1),
        diameter: 20,
        onClick: () => {
          chooseSwatch(colours, button);
          void this.store.updateFolder(folder.id, { colour: index });
        },
      });
      colours.append(button);
    });
    return [
      menuItem({
        text: S.renameFolder,
        icon: "edit",
        onClick: () => {
          close();
          this.showDialog(
            nameDialog(this.root, {
              title: S.renameFolderTitle,
              initial: folder.name,
              placeholder: S.folderDefaultName,
              confirm: S.save,
              onConfirm: (name) => {
                this.closeDialog();
                void this.store.updateFolder(folder.id, { name });
              },
              onDismiss: () => this.closeDialog(),
            }),
          );
        },
      }),
      menuItem({
        text: S.moveToFolder,
        icon: "moveToFolder",
        onClick: () => {
          close();
          this.showDialog(
            moveDialog(this.root, {
              folders: this.state.allFolders,
              current: folder.parent,
              excluded: folderAndInside(this.state.allFolders, folder.id),
              onMove: (parent) => {
                this.closeDialog();
                void this.store.updateFolder(folder.id, { parent });
              },
              onDismiss: () => this.closeDialog(),
            }),
          );
        },
      }),
      menuLabel(S.folderColour, "lib-menu-label--card"),
      colours,
      menuItem({
        text: S.deleteFolder,
        icon: "trash",
        danger: true,
        onClick: () => {
          close();
          this.showDialog(
            confirmDialog(this.root, {
              title: S.deleteFolderTitle,
              body: S.deleteFolderBody,
              confirm: S.deleteFolder,
              onConfirm: () => {
                this.closeDialog();
                void this.store.deleteFolder(folder.id);
              },
              onDismiss: () => this.closeDialog(),
            }),
          );
        },
      }),
    ];
  }

  // ---- Sync ------------------------------------------------------------------------------

  /** The mark at the head once an account is connected, the offer at the foot, and an open Sync dialog, kept in step. */
  private renderSync(state: LibraryState): void {
    const cloud = this.cloud;
    const view = cloud?.state ?? null;
    const connected = view?.status.account != null;
    if (view && connected) {
      this.mark.update(view.status);
      if (!this.mark.element.isConnected) this.topButtons.prepend(this.mark.element);
    } else {
      this.mark.element.remove();
    }
    const kind = view ? this.offerKind(state, view) : null;
    if (this.offer && this.offer.kind !== kind) {
      this.offer.card.destroy();
      this.offer.card.element.remove();
      this.offer = null;
    }
    if (kind && !this.offer && cloud) {
      const card = syncOfferCard(kind, {
        connect: () => void cloud.connect(),
        dismiss: () => {
          dismissSyncOffer(kind);
          cloud.dismissFailure();
          this.render();
        },
      });
      this.offer = { kind, card };
      this.root.append(card.element);
    }
    if (view) {
      this.offer?.card.update(view);
      this.syncShown?.update(view);
    }
  }

  /**
   * Which offer to sync shows at the foot, if any: on an empty library, for
   * someone who already uses Bansho elsewhere; once a few notebooks are
   * written; never once connected, never on a copy that cannot sync, and
   * never again once put away.
   */
  private offerKind(state: LibraryState, view: SyncView): SyncOfferKind | null {
    if (!view.configured || view.status.account !== null || !canCreate(state) || state.path.length > 0 || state.loading) return null;
    if (state.libraryEmpty && !syncOfferDismissed("bring-over")) return "bring-over";
    const live = (this.snapshot?.notebooks ?? []).filter((n) => n.trashed === null).length;
    if (live >= SUGGEST_SYNC_AFTER && !syncOfferDismissed("keep-everywhere")) return "keep-everywhere";
    return null;
  }

  private openSync(): void {
    const cloud = this.cloud;
    if (!cloud) return;
    closeMenus();
    this.dialog?.close();
    this.dialog = null;
    this.syncShown?.close();
    const dismiss = () => {
      this.syncShown?.close();
      this.syncShown = null;
      cloud.dismissFailure();
    };
    this.syncShown = syncDialog(this.root, cloud.state, {
      connect: () => void cloud.connect(),
      syncNow: () => void cloud.syncNow(),
      dismiss,
      disconnect: () => {
        this.syncShown?.close();
        this.syncShown = null;
        const back = () => {
          this.closeDialog();
          this.openSync();
        };
        this.showDialog(
          stopSyncDialog(
            this.root,
            () => {
              this.closeDialog();
              void cloud.disconnect();
            },
            back,
          ),
        );
      },
    });
  }

  // ---- Dialogs ---------------------------------------------------------------------------

  private showDialog(handle: DialogHandle): void {
    this.dialog?.close();
    this.dialog = handle;
  }

  private closeDialog(): void {
    this.dialog?.close();
    this.dialog = null;
  }

  private newNotebook(): void {
    this.showDialog(
      newNotebookDialog(
        this.root,
        this.prefs,
        (title, made) => {
          this.closeDialog();
          const base = made.letterSize ? LETTER : A4;
          const size = made.landscape ? { width: base.height, height: base.width } : base;
          const folder = currentFolder(this.state)?.id ?? null;
          this.prefs = { ...this.prefs, ...made };
          const prefs = this.prefs;
          changingSettings(() => savePrefs(prefs));
          void this.store
            .createNotebook({ title, folder, cover: made.cover, paper: made.paper, width: size.width, height: size.height })
            .then((notebook) => this.actions.openNotebook(notebook.id));
        },
        () => this.closeDialog(),
      ),
    );
  }

  private newFolder(): void {
    const parent = currentFolder(this.state)?.id ?? null;
    this.showDialog(
      nameDialog(this.root, {
        title: S.newFolder,
        initial: "",
        placeholder: S.folderDefaultName,
        confirm: S.create,
        onConfirm: (name) => {
          this.closeDialog();
          void this.store.createFolder(name, parent, -1);
        },
        onDismiss: () => this.closeDialog(),
      }),
    );
  }

  private renameNotebook(item: NotebookItem): void {
    this.showDialog(
      nameDialog(this.root, {
        title: S.renameNotebookTitle,
        initial: item.notebook.title,
        placeholder: S.untitled,
        confirm: S.save,
        onConfirm: (title) => {
          this.closeDialog();
          void this.store.updateNotebook(item.notebook.id, { title });
        },
        onDismiss: () => this.closeDialog(),
      }),
    );
  }

  private moveNotebook(item: NotebookItem): void {
    this.showDialog(
      moveDialog(this.root, {
        folders: this.state.allFolders,
        current: item.notebook.folder,
        excluded: new Set(),
        onMove: (folder) => {
          this.closeDialog();
          void this.store.updateNotebook(item.notebook.id, { folder });
        },
        onDismiss: () => this.closeDialog(),
      }),
    );
  }

  private confirmEmptyTrash(): void {
    const count = this.state.trashCount;
    this.showDialog(
      confirmDialog(this.root, {
        title: S.emptyTrashTitle,
        body: S.emptyTrashBody(count),
        confirm: S.emptyTrashAction,
        onConfirm: () => {
          this.closeDialog();
          const trashed = (this.snapshot?.notebooks ?? []).filter((n) => n.trashed !== null);
          void (async () => {
            for (const notebook of trashed) {
              this.thumbs.forget(notebook.id);
              await this.store.deleteNotebook(notebook.id);
            }
          })();
        },
        onDismiss: () => this.closeDialog(),
      }),
    );
  }

  // ---- Carrying --------------------------------------------------------------------------

  private dropPlaces(): DropPlace[] {
    const places: DropPlace[] = [];
    for (const [key, crumb] of this.crumbs) {
      if (!crumb.element.isConnected) continue;
      places.push({ key, folderId: key === trailTargetKey(null) ? null : key.slice("trail:".length), element: crumb.element });
    }
    for (const card of this.cards.values()) {
      if (card.kind === "folder") places.push({ key: folderTargetKey(card.item.folder.id), folderId: card.item.folder.id, element: card.element });
    }
    return places;
  }

  private aimedAt(key: string | null): void {
    for (const card of this.cards.values()) {
      if (card.kind === "folder") card.setAwaited(key === folderTargetKey(card.item.folder.id));
    }
    for (const [crumbKey, crumb] of this.crumbs) void crumb.lit.animateTo(crumbKey === key ? 1 : 0, spring(0.6, 480));
  }

  private dropped(carried: Carried, folderId: string | null): void {
    const move = (to: string | null) =>
      carried.kind === "notebook"
        ? this.store.updateNotebook(carried.id, { folder: to })
        : this.store.updateFolder(carried.id, { parent: to });
    void move(folderId);
    const place = folderId === null ? null : (this.state.allFolders.find((f) => f.id === folderId)?.name ?? null);
    this.showNotice(S.movedTo(place ?? S.home), () => void move(carried.from));
  }

  /**
   * Says where a dropped card went, with a way to put it back. It rises into
   * place, never hidden on the way, and goes by itself after a few seconds.
   */
  private showNotice(text: string, undo: () => void): void {
    this.notice?.remove();
    const pill = h("div", { class: "lib-notice", role: "status" });
    const slot = h("div", { class: "lib-notice-slot" }, pill);
    let timer = 0;
    const done = () => {
      window.clearTimeout(timer);
      slot.remove();
      if (this.notice === slot) this.notice = null;
    };
    pill.append(
      glyph("moveToFolder", 20, "lib-notice-icon"),
      h("span", { class: "lib-notice-text" }, text),
      textAction(S.undo, () => (undo(), done()), "accent"),
    );
    this.root.append(slot);
    this.notice = slot;
    this.placeNotice(slot);
    const rise = new Animated(1, (value) => (pill.style.transform = value === 0 ? "" : `translateY(${value * 36}px)`));
    rise.snapTo(1);
    void rise.animateTo(0, spring(0.7, 420)).then(() => {
      if (slot.isConnected) timer = window.setTimeout(done, NOTICE_MILLIS);
    });
  }

  /**
   * The notice stands beside the create button. While the offer to sync is in
   * that place it stands beside the offer, and above it where there is no room.
   */
  private placeNotice(slot: HTMLElement): void {
    const card = this.offer?.card.element;
    if (!card) return;
    const right = this.root.clientWidth - card.offsetLeft + NOTICE_GAP;
    if (this.root.clientWidth - right - slot.offsetLeft >= NOTICE_ROOM) {
      slot.style.right = `${right}px`;
    } else {
      slot.style.right = "var(--gutter)";
      slot.style.bottom = `${this.root.clientHeight - card.offsetTop + NOTICE_GAP}px`;
    }
  }
}

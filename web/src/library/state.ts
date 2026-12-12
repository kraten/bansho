/*
 * What the library shows, worked out from everything stored and the view the
 * person has open: Android's `LibraryState.kt` (`buildLibraryState`,
 * `folderTree`, `folderAndInside`), the folder colours of `LibraryTiles.kt`
 * and the wash colours of `HeadArt.kt`. Pure functions, so every rule is
 * unit tested.
 */

import { HlcClock, parseStamp } from "../model/hlc";
import type { FolderRecord, LibrarySnapshot, NotebookRecord } from "../store/types";
import { S } from "./strings";

export type LibrarySection = "notebooks" | "favourites" | "trash";
export type LibrarySort = "recent" | "name" | "created";
export const LIBRARY_SORTS: readonly LibrarySort[] = ["recent", "name", "created"];

/** A notebook as the library lists it. `contentAt` is when ink or pages last changed. */
export interface NotebookItem {
  readonly notebook: NotebookRecord;
  readonly pageCount: number;
  readonly contentAt: number;
}

/**
 * A folder on the shelf: how many notebooks and folders stand directly in it,
 * and when a notebook in it was last written in (or, for a folder that holds
 * none, when the folder itself last changed).
 */
export interface FolderItem {
  readonly folder: FolderRecord;
  readonly notebookCount: number;
  readonly changedAt: number;
  readonly folderCount: number;
}

/** One folder in the tree of every folder, and how deep it lies: 0 at the top of the library. */
export interface FolderNode {
  readonly folder: FolderRecord;
  readonly depth: number;
}

export interface LibraryView {
  readonly section: LibrarySection;
  readonly folderId: string | null;
  readonly query: string;
}

export interface LibraryState {
  readonly loading: boolean;
  readonly section: LibrarySection;
  /** Folders from the top of the library down to the open one. Empty at the top. */
  readonly path: readonly FolderRecord[];
  readonly folders: readonly FolderItem[];
  readonly notebooks: readonly NotebookItem[];
  /** Every folder, by name, for the move dialog. */
  readonly allFolders: readonly FolderRecord[];
  readonly query: string;
  readonly sort: LibrarySort;
  readonly trashCount: number;
  /** True when the whole library holds no notebook and no folder at all. */
  readonly libraryEmpty: boolean;
}

export const LOADING_STATE: LibraryState = {
  loading: true,
  section: "notebooks",
  path: [],
  folders: [],
  notebooks: [],
  allFolders: [],
  query: "",
  sort: "recent",
  trashCount: 0,
  libraryEmpty: false,
};

export function currentFolder(state: LibraryState): FolderRecord | null {
  return state.path[state.path.length - 1] ?? null;
}

export function isSearching(state: LibraryState): boolean {
  return state.query.trim() !== "";
}

/** True when "new notebook" makes sense here. */
export function canCreate(state: LibraryState): boolean {
  return state.section === "notebooks" && !isSearching(state);
}

/**
 * The line under the greeting. At the top of the library it is a word of
 * welcome; anywhere else it is a fact about what is on show. When there is
 * nothing to show it says so, and it is the only place that does.
 */
export function subline(state: LibraryState): string {
  const count = state.notebooks.length;
  const nothing = !state.loading && count === 0 && state.folders.length === 0;
  if (isSearching(state)) return nothing ? S.emptySearch : S.foundCount(count);
  if (state.section === "trash") return nothing ? S.emptyTrash : S.trashNote;
  if (state.section === "favourites") return nothing ? S.emptyFavourites : S.notebookCount(count);
  if (nothing) return state.libraryEmpty ? S.emptyFirst : S.emptyFolder;
  // A folder says how many notebooks it holds, unless all it holds is other folders.
  if (currentFolder(state) && count > 0) return S.notebookCount(count);
  return S.greetingSub;
}

/** When a folder last changed: the time in its stamp, as Android's `Folder.updatedAt`. */
export function folderUpdatedAt(folder: FolderRecord): number {
  return HlcClock.millisOf(parseStamp(folder.stamp)) || folder.created;
}

export function buildLibraryState(snapshot: LibrarySnapshot, sort: LibrarySort, view: LibraryView): LibraryState {
  const items: NotebookItem[] = snapshot.notebooks.map((notebook) => ({
    notebook,
    pageCount: snapshot.pageCounts.get(notebook.id) ?? 0,
    contentAt: notebook.changed,
  }));
  const trashed = items.filter((it) => it.notebook.trashed !== null);
  const live = items.filter((it) => it.notebook.trashed === null);
  const folders = snapshot.folders;
  const byId = new Map(folders.map((f) => [f.id, f]));

  // Walk up from the open folder. A folder that has vanished (deleted in
  // another tab) simply drops the view back to the top.
  const path: FolderRecord[] = [];
  const seen = new Set<string>();
  let cursor = view.folderId === null ? undefined : byId.get(view.folderId);
  while (cursor && !seen.has(cursor.id)) {
    seen.add(cursor.id);
    path.unshift(cursor);
    cursor = cursor.parent === null ? undefined : byId.get(cursor.parent);
  }
  const current = path[path.length - 1]?.id ?? null;

  const trimmed = view.query.trim();
  let shown: NotebookItem[];
  let shownFolders: FolderItem[];
  if (view.section === "trash") {
    shown = [...trashed].sort((a, b) => (b.notebook.trashed ?? 0) - (a.notebook.trashed ?? 0));
    shownFolders = [];
  } else if (trimmed !== "") {
    // Search looks through the whole library, not just the open folder.
    const needle = trimmed.toLowerCase();
    shown = sortItems(live.filter((it) => it.notebook.title.toLowerCase().includes(needle)), sort);
    shownFolders = [];
  } else if (view.section === "favourites") {
    shown = sortItems(live.filter((it) => it.notebook.favorite), sort);
    shownFolders = [];
  } else {
    shown = sortItems(live.filter((it) => orTopLevel(it.notebook.folder, byId) === current), sort);
    shownFolders = byName(folders.filter((f) => orTopLevel(f.parent, byId) === current)).map((folder) => {
      const inside = live.filter((it) => it.notebook.folder === folder.id);
      return {
        folder,
        notebookCount: inside.length,
        changedAt: inside.length > 0 ? Math.max(...inside.map((it) => it.contentAt)) : folderUpdatedAt(folder),
        folderCount: folders.filter((f) => f.parent === folder.id).length,
      };
    });
  }
  return {
    loading: false,
    section: view.section,
    path: view.section === "notebooks" ? path : [],
    folders: shownFolders,
    notebooks: shown,
    allFolders: byName(folders),
    query: view.query,
    sort,
    trashCount: trashed.length,
    libraryEmpty: live.length === 0 && folders.length === 0,
  };
}

/**
 * Every folder in the order a tree is read: each folder, then the folders
 * inside it, by name. A folder whose parent has gone stands at the top, and so
 * does one caught in a loop of folders inside each other, which only a
 * damaged copy of the library could hold.
 */
export function folderTree(folders: readonly FolderRecord[]): FolderNode[] {
  const byId = new Map(folders.map((f) => [f.id, f]));
  const inside = new Map<string | null, FolderRecord[]>();
  for (const folder of folders) {
    const parent = orTopLevel(folder.parent, byId);
    inside.set(parent, [...(inside.get(parent) ?? []), folder]);
  }
  const out: FolderNode[] = [];
  const seen = new Set<string>();
  const walk = (parent: string | null, depth: number): void => {
    for (const folder of byName(inside.get(parent) ?? [])) {
      if (seen.has(folder.id)) continue;
      seen.add(folder.id);
      out.push({ folder, depth });
      walk(folder.id, depth + 1);
    }
  };
  walk(null, 0);
  for (const folder of byName(folders)) {
    if (seen.has(folder.id)) continue;
    seen.add(folder.id);
    out.push({ folder, depth: 0 });
    walk(folder.id, 1);
  }
  return out;
}

/** A folder and every folder inside it, however deep: the places that folder can never be moved into. */
export function folderAndInside(folders: readonly FolderRecord[], id: string): Set<string> {
  const inside = new Map<string | null, string[]>();
  for (const folder of folders) inside.set(folder.parent, [...(inside.get(folder.parent) ?? []), folder.id]);
  const out = new Set<string>();
  const waiting = [id];
  while (waiting.length > 0) {
    const next = waiting.pop()!;
    if (out.has(next)) continue;
    out.add(next);
    waiting.push(...(inside.get(next) ?? []));
  }
  return out;
}

/** A reference to a folder that no longer exists counts as the top level. */
function orTopLevel(id: string | null, folders: ReadonlyMap<string, FolderRecord>): string | null {
  return id !== null && folders.has(id) ? id : null;
}

function byName(folders: readonly FolderRecord[]): FolderRecord[] {
  return [...folders].sort((a, b) => compareText(a.name.toLowerCase(), b.name.toLowerCase()));
}

function compareText(a: string, b: string): number {
  return a < b ? -1 : a > b ? 1 : 0;
}

function sortItems(items: NotebookItem[], sort: LibrarySort): NotebookItem[] {
  const out = [...items];
  switch (sort) {
    case "recent":
      return out.sort((a, b) => b.contentAt - a.contentAt);
    case "name":
      return out.sort((a, b) => compareText(a.notebook.title.toLowerCase(), b.notebook.title.toLowerCase()));
    case "created":
      return out.sort((a, b) => b.notebook.created - a.notebook.created);
  }
}

// ---- Colours ------------------------------------------------------------------------------

/** Colours a notebook can be marked with (Android's `CoverColors`). Stored by index, so only ever appended to. */
export const COVER_COLOURS: readonly string[] = [
  "#b4533c", // brick
  "#c89b3c", // mustard
  "#6e8f6b", // moss
  "#4e7a8c", // slate blue
  "#8a4b57", // rosewood
  "#39444c", // graphite
];

export function coverColour(cover: number): string {
  return COVER_COLOURS[mod(cover, COVER_COLOURS.length)]!;
}

/**
 * A folder's colours: the card, the board at the folder's back, its front from
 * top to foot, and an ink of the same hue dark enough to read on all of them.
 */
export interface FolderTint {
  readonly card: string;
  readonly back: string;
  readonly front: string;
  readonly frontFoot: string;
  readonly ink: string;
}

/**
 * The folder colours. A folder stores its colour as a place in this list, so a
 * colour is never moved or taken out, only added at the end.
 */
export const FOLDER_TINTS: readonly FolderTint[] = [
  // Sky, leaf, amber, coral, lagoon: the five a folder nobody has painted can get.
  { card: "#7aaeff", back: "#5f96f2", front: "#a9caff", frontFoot: "#9bc0ff", ink: "#0a2a66" },
  { card: "#7fd28b", back: "#62bd70", front: "#a8e5b0", frontFoot: "#9adda3", ink: "#0d3a18" },
  { card: "#ffc35f", back: "#f3ab3c", front: "#ffd98f", frontFoot: "#ffd07c", ink: "#472c00" },
  { card: "#ff9e8c", back: "#f28571", front: "#ffbdb0", frontFoot: "#ffb1a2", ink: "#5a1507" },
  { card: "#61d0c3", back: "#45bbad", front: "#92e2d8", frontFoot: "#83dbd0", ink: "#053f39" },
  // Rose, plum and graphite, for painting by hand.
  { card: "#f59ac0", back: "#e77fac", front: "#fac1da", frontFoot: "#f7b3d0", ink: "#5c0f33" },
  { card: "#b9a3f2", back: "#a088e8", front: "#d5c8f8", frontFoot: "#cbbdf6", ink: "#2d1763" },
  { card: "#b6bcc6", back: "#9ca3af", front: "#d4d8de", frontFoot: "#c8cdd5", ink: "#1e232b" },
];

/** How many of the colours a folder nobody has painted can get: the five there were before painting. */
const UNPAINTED_TINTS = 5;

/** The order the folder colours are offered in: once round the colour wheel, then grey. */
export const FOLDER_COLOUR_ORDER: readonly number[] = [3, 2, 1, 4, 0, 6, 5, 7];

/** The place in `FOLDER_TINTS` of the colour a folder is drawn in. */
export function folderTintIndex(folder: Pick<FolderRecord, "id" | "colour">): number {
  if (folder.colour >= 0 && folder.colour < FOLDER_TINTS.length) return folder.colour;
  return mod(javaHash(folder.id), UNPAINTED_TINTS);
}

export function folderTint(folder: Pick<FolderRecord, "id" | "colour">): FolderTint {
  return FOLDER_TINTS[folderTintIndex(folder)]!;
}

/** Kotlin's `String.hashCode`, so a folder gets the same colour here as on Android. */
export function javaHash(text: string): number {
  let hash = 0;
  for (let i = 0; i < text.length; i++) hash = (Math.imul(31, hash) + text.charCodeAt(i)) | 0;
  return hash;
}

function mod(value: number, by: number): number {
  return ((value % by) + by) % by;
}

/** At most this many colours wash the head, so each keeps a field of its own. */
const MOST_COLOURS = 4;

/**
 * The colours the head is washed with: those of the notebooks and folders
 * first on the shelf, taken in turn from each so neither takes every place,
 * each once, at most four, in order round the colour wheel. An empty shelf
 * has two of the cover colours, so a new library is not bare.
 */
export function headColours(state: Pick<LibraryState, "notebooks" | "folders">): string[] {
  const picked: string[] = [];
  const notebooks = state.notebooks.map((it) => coverColour(it.notebook.cover));
  const folders = state.folders.map((it) => folderTint(it.folder).back);
  const add = (colour: string | undefined) => {
    if (colour !== undefined && !picked.includes(colour)) picked.push(colour);
  };
  for (let index = 0; index < Math.max(notebooks.length, folders.length); index++) {
    add(notebooks[index]);
    add(folders[index]);
    if (picked.length >= MOST_COLOURS) break;
  }
  if (picked.length === 0) picked.push(COVER_COLOURS[2]!, COVER_COLOURS[3]!);
  return picked
    .slice(0, MOST_COLOURS)
    .map((colour, index) => ({ colour, index, hue: hueOf(colour) }))
    .sort((a, b) => a.hue - b.hue || a.index - b.index)
    .map((it) => it.colour);
}

/** Where a colour sits round the wheel, 0 to 360, red first. */
export function hueOf(colour: string): number {
  const [r, g, b] = rgbOf(colour);
  const high = Math.max(r, g, b);
  const low = Math.min(r, g, b);
  const span = high - low;
  if (span === 0) return 0;
  let hue: number;
  if (high === r) hue = mod((g - b) / span, 6);
  else if (high === g) hue = (b - r) / span + 2;
  else hue = (r - g) / span + 4;
  return hue * 60;
}

/** A `#rrggbb` colour as red, green and blue from 0 to 1. */
export function rgbOf(colour: string): [number, number, number] {
  const value = parseInt(colour.slice(1, 7), 16);
  return [((value >> 16) & 255) / 255, ((value >> 8) & 255) / 255, (value & 255) / 255];
}

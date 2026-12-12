/*
 * The library's small preferences, kept in this browser as Android keeps them
 * in its `SettingsStore`: how the shelf is sorted, what a new notebook was
 * last made with, and whether the app is light or dark. Anything read back
 * that is not understood falls back to the default.
 */

import { PAPER_TEMPLATES, PAPER_TONES, DEFAULT_PAPER } from "../store/types";
import type { NewNotebookPrefs } from "./dialogs";
import { LIBRARY_SORTS, type LibrarySort } from "./state";

const LIBRARY_KEY = "bansho.library";
export const THEME_KEY = "bansho.theme";

export interface LibraryPrefs extends NewNotebookPrefs {
  readonly sort: LibrarySort;
}

export const DEFAULT_PREFS: LibraryPrefs = { sort: "recent", paper: DEFAULT_PAPER, landscape: false, letterSize: false, cover: 0 };

export function loadPrefs(): LibraryPrefs {
  try {
    const kept = JSON.parse(localStorage.getItem(LIBRARY_KEY) ?? "null") as Partial<Record<keyof LibraryPrefs, unknown>> | null;
    if (!kept || typeof kept !== "object") return DEFAULT_PREFS;
    const paper = (kept.paper ?? {}) as { template?: unknown; tone?: unknown };
    return {
      sort: LIBRARY_SORTS.includes(kept.sort as LibrarySort) ? (kept.sort as LibrarySort) : DEFAULT_PREFS.sort,
      paper: {
        template: PAPER_TEMPLATES.find((t) => t === paper.template) ?? DEFAULT_PAPER.template,
        tone: PAPER_TONES.find((t) => t === paper.tone) ?? DEFAULT_PAPER.tone,
      },
      landscape: kept.landscape === true,
      letterSize: kept.letterSize === true,
      cover: typeof kept.cover === "number" && Number.isInteger(kept.cover) && kept.cover >= 0 ? kept.cover : 0,
    };
  } catch {
    return DEFAULT_PREFS;
  }
}

export function savePrefs(prefs: LibraryPrefs): void {
  try {
    localStorage.setItem(LIBRARY_KEY, JSON.stringify(prefs));
  } catch {
    // A preference not kept loses nothing written.
  }
}

/** Whether the app is light or dark, as chosen in the library's menu. */
export type Appearance = "system" | "light" | "dark";

export function loadAppearance(): Appearance {
  try {
    const kept = localStorage.getItem(THEME_KEY);
    return kept === "light" || kept === "dark" ? kept : "system";
  } catch {
    return "system";
  }
}

/** Puts an appearance in force, on the whole page, and remembers it. */
export function applyAppearance(look: Appearance, remember = true): void {
  const root = document.documentElement;
  if (look === "system") delete root.dataset.theme;
  else root.dataset.theme = look;
  if (!remember) return;
  try {
    localStorage.setItem(THEME_KEY, look);
  } catch {
    // Not kept: it still holds until the page is closed.
  }
}

/** True while the dark palette is in force. */
export function isDark(): boolean {
  const chosen = document.documentElement.dataset.theme;
  if (chosen === "dark") return true;
  if (chosen === "light") return false;
  return typeof matchMedia === "function" && matchMedia("(prefers-color-scheme: dark)").matches;
}

/** Which offers to sync the person has put away, in this browser. Never synced. */
const OFFER_KEYS = { "bring-over": "bansho.syncOffer.bringOver", "keep-everywhere": "bansho.syncOffer.keepEverywhere" } as const;

export function syncOfferDismissed(kind: keyof typeof OFFER_KEYS): boolean {
  try {
    return localStorage.getItem(OFFER_KEYS[kind]) === "true";
  } catch {
    return false;
  }
}

export function dismissSyncOffer(kind: keyof typeof OFFER_KEYS): void {
  try {
    localStorage.setItem(OFFER_KEYS[kind], "true");
  } catch {
    // Offered again next time.
  }
}

/*
 * Bringing the web's old single page into the library, so nothing written on
 * it before the library existed is lost.
 */

import { decodePage, encodePage } from "../model/pageFile";
import type { LibraryStore } from "../store/types";
import { S } from "./strings";

/** Where the web kept its one page before it had a library. */
export const SCRATCH_KEY = "bansho.scratch-page";
/** The notebook the scratch page is being moved into, kept until the move is done. */
const SCRATCH_MOVING_KEY = "bansho.scratch-page.notebook";

/**
 * Makes the web's old single page a notebook called "Scratch page", so
 * nothing written on it is lost. The page is taken out of its old place only
 * once it is safely stored and read back the same. A move cut short is
 * finished next time, in the same notebook, never in a second one.
 */
export async function moveScratchPage(store: LibraryStore, storage: Storage = localStorage): Promise<string | null> {
  const text = storage.getItem(SCRATCH_KEY);
  if (text === null) return null;
  // A page this version cannot read stays where it is, untouched.
  const page = decodePage(text);
  const moving = storage.getItem(SCRATCH_MOVING_KEY);
  let notebook = moving ? await store.notebook(moving) : null;
  if (!notebook) {
    notebook = await store.createNotebook({
      title: S.scratchTitle,
      folder: null,
      cover: 0,
      // The old page had no ruling: plain white paper, at its own size.
      paper: { template: "blank", tone: "white" },
      width: page.width,
      height: page.height,
    });
    storage.setItem(SCRATCH_MOVING_KEY, notebook.id);
  }
  const [first] = await store.pages(notebook.id);
  const target = first ?? (await store.addPage(notebook.id, null));
  await store.savePage(target.id, page);
  const kept = await store.loadPage(target.id);
  if (encodePage(kept) !== encodePage(page)) throw new Error("The scratch page did not read back the same.");
  storage.removeItem(SCRATCH_KEY);
  storage.removeItem(SCRATCH_MOVING_KEY);
  return notebook.id;
}

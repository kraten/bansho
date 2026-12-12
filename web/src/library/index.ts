/*
 * The library screen: Bansho's home on the web, the same as Android's. Mount
 * it on an element with a store, and it opens notebooks through `actions`.
 */

import "./library.css";
import type { LibraryStore } from "../store/types";
import type { CloudSync } from "../sync/cloud";
import { moveScratchPage } from "./migrate";
import { LibraryScreen, type LibraryActions } from "./screen";

export type { LibraryActions } from "./screen";
export { moveScratchPage, SCRATCH_KEY } from "./migrate";
/** The light or dark chosen in the library's menu, for the rest of the app to put in force at start. */
export { applyAppearance, loadAppearance, type Appearance } from "./prefs";

export function mountLibrary(root: HTMLElement, store: LibraryStore, actions: LibraryActions, cloud: CloudSync | null = null): { destroy(): void } {
  let screen: LibraryScreen | null = null;
  let destroyed = false;
  // Anything written on the old single page comes in first, so it is on the shelf when the shelf is read.
  void moveScratchPage(store)
    .catch(() => undefined)
    .then(() => {
      if (!destroyed) screen = new LibraryScreen(root, store, actions, cloud);
    });
  return {
    destroy() {
      destroyed = true;
      screen?.destroy();
      screen = null;
    },
  };
}

/*
 * The app: the library at `#/`, a notebook at `#/notebook/<id>/<page>`. The
 * address says which screen is shown, so the browser's back and forward move
 * between them; the page in view is kept in it as it changes.
 */

import "./ui/theme.css";
import "./styles.css";
import { EditorScreen } from "./app/editorScreen";
import { setBlobSource } from "./ink/pictures";
import { applyAppearance, loadAppearance, mountLibrary } from "./library";
import { createLibraryStore } from "./store/libraryStore";
import type { LibraryStore } from "./store/types";
import { h } from "./ui/dom";

const root = document.getElementById("app")!;

/** Where the address says to be. */
type Route = { readonly screen: "library" } | { readonly screen: "notebook"; readonly id: string; readonly page: number };

function routeOf(hash: string): Route {
  const match = /^#\/notebook\/([0-9a-f-]{36})(?:\/(\d+))?$/i.exec(hash);
  if (match) return { screen: "notebook", id: match[1]!.toLowerCase(), page: Math.max(Number(match[2] ?? "1") - 1, 0) };
  return { screen: "library" };
}

let screen: { route: Route; destroy(): Promise<void> | void } | null = null;
/** The screen asked for last, shown or on its way. */
let wanted: Route | null = null;
let showing: Promise<void> = Promise.resolve();

function sameScreen(a: Route | null, b: Route): boolean {
  if (!a || a.screen !== b.screen) return false;
  return a.screen === "library" || (b.screen === "notebook" && a.id === b.id);
}

function show(store: LibraryStore): void {
  const route = routeOf(location.hash);
  if (sameScreen(wanted, route)) return;
  wanted = route;
  // One screen at a time: the last one has finished writing before the next one reads.
  showing = showing.then(async () => {
    const leaving = screen;
    screen = null;
    await leaving?.destroy();
    root.replaceChildren();
    if (route.screen === "notebook") {
      const editor = new EditorScreen(
        root,
        store,
        route.id,
        {
          back: () => {
            // Back to where the notebook was opened from, when that was the library; else the library afresh.
            if (history.state?.fromLibrary) history.back();
            else location.hash = "#/";
          },
          pageShown: (page) => {
            const hash = `#/notebook/${route.id}/${page}`;
            if (location.hash !== hash) history.replaceState(history.state, "", hash);
          },
        },
        route.page,
      );
      document.title = "Bansho";
      screen = { route, destroy: () => editor.destroy() };
    } else {
      const library = mountLibrary(root, store, {
        openNotebook: (id) => {
          history.pushState({ fromLibrary: true }, "", `#/notebook/${id}/1`);
          show(store);
        },
      });
      document.title = "Bansho";
      screen = { route, destroy: () => library.destroy() };
    }
  });
}

async function start(): Promise<void> {
  // The theme chosen in the library's menu is put in force before anything is drawn.
  applyAppearance(loadAppearance());
  let store: LibraryStore;
  try {
    store = await createLibraryStore();
  } catch (error) {
    root.replaceChildren(
      h(
        "p",
        { class: "no-store" },
        error instanceof Error ? error.message : "Bansho could not open its library in this browser.",
      ),
    );
    return;
  }
  // Pictures on pages are read from the library's files.
  setBlobSource((hash) => store.blob(hash));
  window.addEventListener("hashchange", () => show(store));
  window.addEventListener("popstate", () => show(store));
  show(store);
}

void start();

import { IDBFactory } from "fake-indexeddb";
import { describe, expect, test } from "vitest";
import { NotebookSession } from "../src/app/notebook";
import type { StrokeElement } from "../src/model/pageFile";
import { strokePoints } from "../src/model/strokePoints";
import { createLibraryStore } from "../src/store/libraryStore";
import { A4, DEFAULT_PAPER, type LibraryStore } from "../src/store/types";

let names = 0;

async function library(): Promise<LibraryStore> {
  return createLibraryStore({ indexedDB: new IDBFactory(), name: `notebook-${names++}`, now: () => 1_700_000_000_000, broadcast: false });
}

async function notebook(store: LibraryStore): Promise<NotebookSession> {
  const book = await store.createNotebook({ title: "Organic Chemistry", folder: null, cover: 1, paper: DEFAULT_PAPER, width: A4.width, height: A4.height });
  const session = new NotebookSession(book.id, store);
  await session.open();
  return session;
}

function stroke(id: string): Omit<StrokeElement, "z"> {
  return {
    type: "stroke",
    id,
    brush: { kind: "pen", colorArgb: 0xff1c2120, size: 1.4 },
    points: strokePoints(
      [
        { x: 10, y: 10, t: 0 },
        { x: 20, y: 20, t: 10 },
      ],
      "mouse",
      { pressure: false, tilt: false, orientation: false },
    ),
    transform: [1, 0, 0, 1, 0, 0],
  };
}

describe("the open notebook", () => {
  test("reads its pages and is ready; one that is not there is missing", async () => {
    const store = await library();
    const session = await notebook(store);
    expect(session.status).toBe("ready");
    expect(session.title).toBe("Organic Chemistry");
    expect(session.pages).toHaveLength(1);

    const gone = new NotebookSession("01890a5d-ac96-774b-bcce-b302099a8057", store);
    await gone.open();
    expect(gone.status).toBe("missing");
  });

  test("one history for every page: ink and pages are undone and redone in order", async () => {
    const store = await library();
    const session = await notebook(store);
    session.pages[0]!.editor.add(stroke("a"));
    const at = session.addPage(0);
    expect(at).toBe(1);
    session.pages[1]!.editor.add(stroke("b"));
    session.setPaper(1, { template: "grid", tone: "ivory" });
    expect(session.pages[1]!.record.paper).toBe("grid");

    session.undo();
    expect(session.pages[1]!.record.paper).toBe("ruled");
    session.undo();
    expect(session.pages[1]!.editor.page.elements).toHaveLength(0);
    session.undo();
    expect(session.pages).toHaveLength(1);
    session.undo();
    expect(session.pages[0]!.editor.page.elements).toHaveLength(0);
    expect(session.canUndo).toBe(false);

    session.redo();
    session.redo();
    session.redo();
    expect(session.pages).toHaveLength(2);
    expect(session.pages[1]!.editor.page.elements.map((e) => e.id)).toEqual(["b"]);
    expect(session.canRedo).toBe(true);
    // A new change lets go of what could have been redone.
    session.pages[0]!.editor.add(stroke("c"));
    expect(session.canRedo).toBe(false);
  });

  test("a deleted page comes back with what was on it; the last page cannot go", async () => {
    const store = await library();
    const session = await notebook(store);
    expect(session.deletePage(0)).toBe(false);
    session.addPage(0);
    session.pages[1]!.editor.add(stroke("kept"));
    const id = session.pages[1]!.id;
    expect(session.deletePage(1)).toBe(true);
    expect(session.pages).toHaveLength(1);
    session.undo();
    expect(session.pages[1]!.id).toBe(id);
    expect(session.pages[1]!.editor.page.elements.map((e) => e.id)).toEqual(["kept"]);
    await session.flush();
    const read = await store.loadPage(id);
    expect(read.elements.map((e) => e.id)).toEqual(["kept"]);
  });

  test("pages are moved, copied and kept in the store in their order", async () => {
    const store = await library();
    const session = await notebook(store);
    const first = session.pages[0]!.id;
    session.pages[0]!.editor.add(stroke("one"));
    session.duplicatePage(0);
    session.addPage(1);
    session.movePage(0, 2);
    expect(session.pages[2]!.id).toBe(first);
    await session.flush();
    const records = await store.pages(session.notebookId);
    expect(records.map((r) => r.id)).toEqual(session.pages.map((p) => p.id));
    // The copy has what the page had, under new ids.
    const copy = await store.loadPage(records[0]!.id);
    expect(copy.elements).toHaveLength(1);
    expect(copy.elements[0]!.id).not.toBe("one");
  });

  test("what is written reaches the store, and a notebook opened again finds it", async () => {
    const store = await library();
    const session = await notebook(store);
    session.pages[0]!.editor.add(stroke("written"));
    session.setPaper(0, { template: "dots", tone: "mist" });
    await session.rename("  Biology  ");
    await session.close();

    const again = new NotebookSession(session.notebookId, store);
    await again.open();
    expect(again.title).toBe("Biology");
    expect(again.pages[0]!.record.paper).toBe("dots");
    expect(again.pages[0]!.record.tone).toBe("mist");
    expect(again.pages[0]!.editor.page.elements.map((e) => e.id)).toEqual(["written"]);
  });

  test("a failed write is said, once", async () => {
    const store = await library();
    const session = await notebook(store);
    let told = 0;
    session.listen({ state: () => told++ });
    const failing = { ...store, savePage: () => Promise.reject(new Error("full")) } as LibraryStore;
    (session as unknown as { store: LibraryStore }).store = failing;
    session.pages[0]!.editor.add(stroke("x"));
    told = 0;
    await session.flush();
    expect(session.saveFailed).toBe(true);
    expect(told).toBe(1);
  });
});

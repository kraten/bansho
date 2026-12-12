/*
 * What another device changes arrives in an open notebook: its ink, its
 * pages and its name show, and nothing the editor writes afterwards takes
 * any of it away, an undo included.
 */

import { describe, expect, test } from "vitest";
import { NotebookSession, patched } from "../src/app/notebook";
import { nextId } from "../src/model/ids";
import type { PageFile, TextElement } from "../src/model/pageFile";
import { A4, DEFAULT_PAPER } from "../src/store/types";
import { Device, MemoryStore, START, stroke, text } from "./syncHelpers";

const book = { title: "Biology", folder: null, cover: 1, paper: DEFAULT_PAPER, width: A4.width, height: A4.height };

/** Waits for what the session queued, and for what arrived, to be done with. */
async function settled(session: NotebookSession): Promise<void> {
  for (let i = 0; i < 5; i++) {
    await session.flush();
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
}

async function pair(): Promise<{ tablet: Device; laptop: Device; notebook: string; page: string }> {
  const store = new MemoryStore();
  const tablet = await Device.make(store, "Tablet", START);
  const laptop = await Device.make(store, "Laptop", START + 10);
  const made = await tablet.library.createNotebook(book);
  const page = (await tablet.library.pages(made.id))[0]!.id;
  await tablet.edit(page, [], [text("first")]);
  await tablet.sync();
  await laptop.sync();
  return { tablet, laptop, notebook: made.id, page };
}

describe("an open notebook and another device", () => {
  test("ink, pages and a new name from another device show in the open notebook", async () => {
    const { tablet, laptop, notebook, page } = await pair();
    const session = new NotebookSession(notebook, laptop.library);
    await session.open();
    let told = 0;
    session.listen({ ink: () => told++, pages: () => told++ });
    const unlisten = laptop.library.onIncoming((incoming) => {
      if (incoming.notebooks.has(notebook)) session.bringIn(incoming.pages, incoming.pageLists.has(notebook));
    });

    tablet.now += 1_000;
    await tablet.edit(page, [], [text("from the tablet")]);
    const added = await tablet.library.addPage(notebook, page);
    await tablet.library.updateNotebook(notebook, { title: "Cell biology" });
    await tablet.sync();
    await laptop.sync();
    await settled(session);
    unlisten();

    const words = session.pages[0]!.editor.page.elements.flatMap((e) => (e.type === "text" ? [e.text] : [])).sort();
    expect(words).toEqual(["first", "from the tablet"]);
    expect(session.pages.map((p) => p.id)).toEqual([page, added.id]);
    expect(session.title).toBe("Cell biology");
    expect(told).toBeGreaterThan(0);
    // Showing what arrived wrote nothing back.
    expect(await laptop.library.unsentCount()).toBe(0);
  });

  test("writing and undoing on an open page leaves what arrived in between", async () => {
    const { tablet, laptop, notebook, page } = await pair();
    const session = new NotebookSession(notebook, laptop.library);
    await session.open();
    // The laptop writes, and the tablet's ink arrives before the laptop's is even saved.
    const mine = stroke(10, nextId());
    session.pages[0]!.editor.add(mine);
    tablet.now += 1_000;
    const theirs = text("from the tablet", 20);
    await tablet.edit(page, [], [theirs]);
    await tablet.sync();
    await laptop.sync();
    await settled(session);
    // The editor never heard of the tablet's ink, yet saving keeps it.
    let kept = (await laptop.library.loadPage(page)).elements.map((e) => e.id);
    expect(kept).toContain(theirs.id);
    expect(kept).toContain(mine.id);

    // Undoing the laptop's stroke takes only that stroke away.
    session.undo();
    await settled(session);
    kept = (await laptop.library.loadPage(page)).elements.map((e) => e.id);
    expect(kept).toContain(theirs.id);
    expect(kept).not.toContain(mine.id);

    await laptop.sync();
    await tablet.sync();
    expect((await tablet.elements(page)).map((e) => e.id).sort()).toEqual(kept.sort());
  });

  test("a page brought back keeps what arrived on it while it was gone", async () => {
    const { tablet, laptop, notebook } = await pair();
    const second = await tablet.library.addPage(notebook, null);
    await tablet.sync();
    await laptop.sync();
    const held = await laptop.library.loadPage(second.id);
    const { stamp: _stamp, ...record } = (await laptop.library.pages(notebook)).find((p) => p.id === second.id)!;
    laptop.now += 1_000;
    await laptop.library.deletePage(second.id);
    // Meanwhile the tablet writes on that page.
    tablet.now += 2_000;
    await tablet.edit(second.id, [], [text("late")]);
    await tablet.sync();
    await laptop.sync();
    // Undo on the laptop brings the page back with what the editor held.
    laptop.now += 3_000;
    await laptop.library.putPage(record, held);
    expect((await laptop.elements(second.id)).map((e) => (e.type === "text" ? e.text : ""))).toEqual(["late"]);
  });

  test("an undo lays only its own change over the page", () => {
    const a = text("a", 1);
    const b = text("b", 2);
    const c = text("c", 3);
    const page = (elements: TextElement[]): PageFile => ({ width: 595, height: 842, elements, unread: [] });
    const before = page([a]);
    const after = page([a, b]);
    // Nothing came in between: the step is taken back exactly.
    expect(patched(after, after, before)).toBe(before);
    // c arrived in between: undoing the step that added b keeps c.
    const now = page([a, b, c]);
    expect(patched(now, after, before).elements.map((e) => e.id)).toEqual([a.id, c.id]);
    // Redo puts b back, beside c.
    expect(patched(page([a, c]), before, after).elements.map((e) => e.id).sort()).toEqual([a.id, b.id, c.id].sort());
  });
});

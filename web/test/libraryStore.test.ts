import { IDBFactory } from "fake-indexeddb";
import { describe, expect, test } from "vitest";
import { HlcClock, parseStamp } from "../src/model/hlc";
import { FIRST_KEY } from "../src/model/orderKey";
import { emptyPage, type PageFile } from "../src/model/pageFile";
import { cleanTitle, createLibraryStore } from "../src/store/libraryStore";
import { A4, DEFAULT_PAPER, type LibraryStore, type NewNotebook } from "../src/store/types";

let names = 0;

async function open(now: () => number = () => 1_700_000_000_000, factory = new IDBFactory()): Promise<LibraryStore> {
  return createLibraryStore({ indexedDB: factory, name: `test-${names++}`, now, broadcast: false });
}

function book(title: string, folder: string | null = null): NewNotebook {
  return { title, folder, cover: 2, paper: DEFAULT_PAPER, width: A4.width, height: A4.height };
}

function stamp(text: string): bigint {
  return parseStamp(text);
}

const page: PageFile = {
  width: A4.width,
  height: A4.height,
  elements: [
    {
      type: "text",
      id: "01890000-0000-7000-8000-000000000001",
      z: 0,
      transform: [1, 0, 0, 1, 40, 60],
      text: "Hello",
      width: 120,
      height: 30,
      fontSize: 18,
      color: 0xff000000,
      font: "sans",
      autoWidth: true,
      bold: false,
      italic: false,
      underline: false,
      strike: false,
      align: "start",
    },
  ],
  unread: [],
};

describe("library store", () => {
  test("a new notebook has one page, its paper and size, and fresh stamps", async () => {
    const store = await open();
    const notebook = await store.createNotebook(book("  Optics\u0007 "));
    expect(notebook.title).toBe("Optics");
    expect(notebook.trashed).toBeNull();
    expect(notebook.favorite).toBe(false);
    const pages = await store.pages(notebook.id);
    expect(pages).toHaveLength(1);
    expect(pages[0]!.order).toBe(FIRST_KEY);
    expect(pages[0]!.paper).toBe("ruled");
    expect(pages[0]!.width).toBe(A4.width);
    expect(stamp(pages[0]!.stamp) > stamp(notebook.stamp)).toBe(true);
    expect(HlcClock.millisOf(stamp(notebook.stamp))).toBe(1_700_000_000_000);

    const snapshot = await store.snapshot();
    expect(snapshot.notebooks.map((n) => n.id)).toEqual([notebook.id]);
    expect(snapshot.pageCounts.get(notebook.id)).toBe(1);
  });

  test("names fall back and are cut to length", () => {
    expect(cleanTitle("   ")).toBe("Untitled");
    expect(cleanTitle("", "Folder")).toBe("Folder");
    expect(cleanTitle("x".repeat(200))).toHaveLength(120);
  });

  test("every change takes a stamp later than the one before", async () => {
    const store = await open(() => 1_000);
    const notebook = await store.createNotebook(book("A"));
    await store.updateNotebook(notebook.id, { title: "B", favorite: true, cover: 4 });
    const renamed = (await store.notebook(notebook.id))!;
    expect(renamed.title).toBe("B");
    expect(renamed.favorite).toBe(true);
    expect(renamed.cover).toBe(4);
    expect(stamp(renamed.stamp) > stamp(notebook.stamp)).toBe(true);
  });

  test("the clock is kept, so a reopened library never stamps backwards", async () => {
    const factory = new IDBFactory();
    const name = `kept-${names++}`;
    const first = await createLibraryStore({ indexedDB: factory, name, now: () => 50_000, broadcast: false });
    const made = await first.createNotebook(book("A"));
    const again = await createLibraryStore({ indexedDB: factory, name, now: () => 10, broadcast: false });
    await again.updateNotebook(made.id, { title: "Later" });
    const after = (await again.notebook(made.id))!;
    expect(stamp(after.stamp) > stamp(made.stamp)).toBe(true);
  });

  test("opening a notebook moves it up the recent list without a stamp", async () => {
    let now = 1_000;
    const store = await open(() => now);
    const notebook = await store.createNotebook(book("A"));
    now = 9_000;
    await store.touchNotebook(notebook.id);
    const touched = (await store.notebook(notebook.id))!;
    expect(touched.opened).toBe(9_000);
    expect(touched.stamp).toBe(notebook.stamp);
  });

  test("pages are kept as page files and saving moves the notebook on", async () => {
    let now = 1_000;
    const store = await open(() => now);
    const notebook = await store.createNotebook(book("A"));
    const [first] = await store.pages(notebook.id);
    expect(await store.loadPage(first!.id)).toEqual({ ...emptyPage(), width: A4.width, height: A4.height });
    now = 5_000;
    await store.savePage(first!.id, page);
    expect(await store.loadPage(first!.id)).toEqual(page);
    expect((await store.notebook(notebook.id))!.changed).toBe(5_000);
  });

  test("pages are added, moved, copied and removed in order", async () => {
    const store = await open();
    const notebook = await store.createNotebook(book("A"));
    const [one] = await store.pages(notebook.id);
    const three = await store.addPage(notebook.id, null);
    const two = await store.addPage(notebook.id, one!.id, { template: "grid", tone: "mist" });
    expect(two.paper).toBe("grid");
    expect(three.paper).toBe("ruled");
    expect((await store.pages(notebook.id)).map((p) => p.id)).toEqual([one!.id, two.id, three.id]);

    await store.movePage(three.id, null, one!.id);
    expect((await store.pages(notebook.id)).map((p) => p.id)).toEqual([three.id, one!.id, two.id]);

    await store.savePage(one!.id, page);
    const copy = await store.duplicatePage(one!.id);
    const order = (await store.pages(notebook.id)).map((p) => p.id);
    expect(order).toEqual([three.id, one!.id, copy.id, two.id]);
    const copied = await store.loadPage(copy.id);
    expect(copied.elements).toHaveLength(1);
    expect(copied.elements[0]!.id).not.toBe(page.elements[0]!.id);

    await store.deletePage(two.id);
    expect((await store.snapshot()).pageCounts.get(notebook.id)).toBe(3);
  });

  test("a page's paper and size change, and its file agrees", async () => {
    const store = await open();
    const notebook = await store.createNotebook(book("A"));
    const [first] = await store.pages(notebook.id);
    await store.savePage(first!.id, page);
    await store.updatePage(first!.id, { tone: "night", width: A4.height, height: A4.width });
    const [changed] = await store.pages(notebook.id);
    expect(changed!.tone).toBe("night");
    expect(changed!.width).toBe(A4.height);
    expect((await store.loadPage(first!.id)).width).toBe(A4.height);
  });

  test("the trash keeps a notebook until it is deleted for good", async () => {
    let now = 1_000;
    const store = await open(() => now);
    const folder = await store.createFolder("Semester", null, -1);
    const notebook = await store.createNotebook(book("A", folder.id));
    now = 2_000;
    await store.trashNotebook(notebook.id);
    expect((await store.notebook(notebook.id))!.trashed).toBe(2_000);
    await store.deleteFolder(folder.id);
    await store.restoreNotebook(notebook.id);
    const back = (await store.notebook(notebook.id))!;
    expect(back.trashed).toBeNull();
    // Its folder went while it was in the trash, so it comes back to the top.
    expect(back.folder).toBeNull();

    await store.deleteNotebook(notebook.id);
    expect(await store.notebook(notebook.id)).toBeNull();
    expect((await store.snapshot()).pageCounts.size).toBe(0);
  });

  test("a duplicate copies every page under new ids", async () => {
    const store = await open();
    const notebook = await store.createNotebook(book("Optics"));
    await store.updateNotebook(notebook.id, { favorite: true });
    const [first] = await store.pages(notebook.id);
    await store.savePage(first!.id, page);
    await store.addPage(notebook.id, null);
    const copy = await store.duplicateNotebook(notebook.id);
    expect(copy.title).toBe("Optics copy");
    expect(copy.favorite).toBe(false);
    expect(copy.id).not.toBe(notebook.id);
    const pages = await store.pages(copy.id);
    expect(pages).toHaveLength(2);
    expect((await store.loadPage(pages[0]!.id)).elements).toHaveLength(1);
  });

  test("deleting a folder moves what was in it up a level", async () => {
    const store = await open();
    const top = await store.createFolder("Top", null, 3);
    const middle = await store.createFolder("Middle", top.id, -1);
    const inner = await store.createFolder("Inner", middle.id, -1);
    const notebook = await store.createNotebook(book("A", middle.id));
    await store.deleteFolder(middle.id);
    const snapshot = await store.snapshot();
    expect(snapshot.folders.map((f) => f.id).sort()).toEqual([inner.id, top.id].sort());
    expect(snapshot.folders.find((f) => f.id === inner.id)!.parent).toBe(top.id);
    expect(snapshot.notebooks[0]!.folder).toBe(top.id);
    expect(notebook.folder).toBe(middle.id);
  });

  test("a folder never goes into itself or a folder inside it", async () => {
    const store = await open();
    const top = await store.createFolder("Top", null, -1);
    const inner = await store.createFolder("Inner", top.id, -1);
    await store.updateFolder(top.id, { parent: inner.id });
    await store.updateFolder(top.id, { parent: top.id });
    await store.updateFolder(top.id, { parent: "missing" });
    const snapshot = await store.snapshot();
    expect(snapshot.folders.find((f) => f.id === top.id)!.parent).toBeNull();
    await store.updateFolder(inner.id, { parent: null, name: "Moved", colour: 6 });
    const moved = (await store.snapshot()).folders.find((f) => f.id === inner.id)!;
    expect(moved.parent).toBeNull();
    expect(moved.name).toBe("Moved");
    expect(moved.colour).toBe(6);
  });

  test("files are kept by their hash and let go when no page uses them", async () => {
    const store = await open();
    const bytes = new TextEncoder().encode("a picture");
    const hash = await store.putBlob(bytes, "image/png");
    expect(hash).toMatch(/^[0-9a-f]{64}$/);
    const blob = await store.blob(hash);
    expect(blob!.type).toBe("image/png");
    expect(new Uint8Array(await blob!.arrayBuffer())).toEqual(bytes);

    // A page names it, so it stays while that page does.
    const notebook = await store.createNotebook(book("A"));
    const [first] = await store.pages(notebook.id);
    await store.savePage(first!.id, {
      ...page,
      unread: [{ type: "image", id: "x", file: hash }],
    });
    const other = await store.addPage(notebook.id, null);
    await store.deletePage(other.id);
    expect(await store.blob(hash)).not.toBeNull();
    await store.deleteNotebook(notebook.id);
    expect(await store.blob(hash)).toBeNull();
  });

  test("listeners hear every change until they stop listening", async () => {
    const store = await open();
    let heard = 0;
    const stop = store.onChange(() => heard++);
    await store.createFolder("A", null, -1);
    await store.createNotebook(book("B"));
    stop();
    await store.createNotebook(book("C"));
    expect(heard).toBe(2);
  });
});

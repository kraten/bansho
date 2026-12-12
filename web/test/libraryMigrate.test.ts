import { IDBFactory } from "fake-indexeddb";
import { describe, expect, test } from "vitest";
import { SCRATCH_KEY, moveScratchPage } from "../src/library/migrate";
import { encodePage, type PageFile } from "../src/model/pageFile";
import { createLibraryStore } from "../src/store/libraryStore";

/** A `Storage` kept in memory, as the browser's `localStorage` behaves. */
class MemoryStorage implements Storage {
  private readonly items = new Map<string, string>();
  get length(): number {
    return this.items.size;
  }
  clear(): void {
    this.items.clear();
  }
  getItem(key: string): string | null {
    return this.items.get(key) ?? null;
  }
  key(index: number): string | null {
    return [...this.items.keys()][index] ?? null;
  }
  removeItem(key: string): void {
    this.items.delete(key);
  }
  setItem(key: string, value: string): void {
    this.items.set(key, value);
  }
}

const page: PageFile = {
  width: 595.28,
  height: 841.89,
  elements: [
    {
      type: "text",
      id: "01890000-0000-7000-8000-000000000002",
      z: 0,
      transform: [1, 0, 0, 1, 30, 40],
      text: "Written before the library",
      width: 200,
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

let names = 0;
const open = () => createLibraryStore({ indexedDB: new IDBFactory(), name: `migrate-${names++}`, broadcast: false });

describe("the old scratch page", () => {
  test("becomes a notebook called Scratch page, and only then leaves its old place", async () => {
    const store = await open();
    const storage = new MemoryStorage();
    storage.setItem(SCRATCH_KEY, encodePage(page));
    const id = await moveScratchPage(store, storage);
    expect(id).not.toBeNull();
    const notebook = (await store.notebook(id!))!;
    expect(notebook.title).toBe("Scratch page");
    expect(notebook.paper).toBe("blank");
    const [first] = await store.pages(id!);
    expect(await store.loadPage(first!.id)).toEqual(page);
    expect(storage.getItem(SCRATCH_KEY)).toBeNull();
    expect(storage.length).toBe(0);
    // Nothing more to move the next time.
    expect(await moveScratchPage(store, storage)).toBeNull();
    expect((await store.snapshot()).notebooks).toHaveLength(1);
  });

  test("a page this version cannot read is left where it is", async () => {
    const store = await open();
    const storage = new MemoryStorage();
    storage.setItem(SCRATCH_KEY, "{ not a page");
    await expect(moveScratchPage(store, storage)).rejects.toThrow();
    expect(storage.getItem(SCRATCH_KEY)).toBe("{ not a page");
    expect((await store.snapshot()).notebooks).toHaveLength(0);
  });

  test("a move cut short is finished in the same notebook, not a second one", async () => {
    const store = await open();
    const storage = new MemoryStorage();
    storage.setItem(SCRATCH_KEY, encodePage(page));
    const begun = await store.createNotebook({
      title: "Scratch page",
      folder: null,
      cover: 0,
      paper: { template: "blank", tone: "white" },
      width: page.width,
      height: page.height,
    });
    storage.setItem("bansho.scratch-page.notebook", begun.id);
    expect(await moveScratchPage(store, storage)).toBe(begun.id);
    expect((await store.snapshot()).notebooks).toHaveLength(1);
    expect(storage.getItem(SCRATCH_KEY)).toBeNull();
  });
});

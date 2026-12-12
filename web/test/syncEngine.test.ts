/*
 * Android's `SyncEngineTest`, on the web: simulated devices, each with its
 * own library and clock, syncing through one store kept in memory. Whatever
 * they do, and in whatever order they sync, once each has synced after the
 * last change they must hold the same library.
 */

import { beforeEach, describe, expect, test } from "vitest";
import { nextId } from "../src/model/ids";
import type { ImageElement, TextElement } from "../src/model/pageFile";
import { A4, DEFAULT_PAPER, type NewNotebook } from "../src/store/types";
import { SNAPSHOT_AFTER_OWN } from "../src/sync/engine";
import { UnsupportedStoreError } from "../src/sync/errors";
import { MANIFEST, STORE, blobPath, parseLog } from "../src/sync/format";
import { Device, MemoryStore, START, moved, seeded, stroke, text } from "./syncHelpers";

let store: MemoryStore;
let devices: Device[];

beforeEach(() => {
  store = new MemoryStore();
  devices = [];
});

async function device(name: string, now = START, id = nextId(now)): Promise<Device> {
  const made = await Device.make(store, name, now, id);
  devices.push(made);
  return made;
}

function book(title: string, folder: string | null = null, cover = 1): NewNotebook {
  return { title, folder, cover, paper: DEFAULT_PAPER, width: A4.width, height: A4.height };
}

/** Syncs every device in turn, twice, so each has seen everything every other one sent. */
async function settle(): Promise<void> {
  for (let round = 0; round < 2; round++) for (const each of devices) await each.sync();
}

async function expectSameEverywhere(): Promise<void> {
  const first = await devices[0]!.libraryText();
  for (const other of devices.slice(1)) expect(await other.libraryText()).toBe(first);
}

describe("sync between devices", () => {
  test("a second device receives the whole library", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    const folder = await tablet.library.createFolder("Semester 2", null, -1);
    const notebook = await tablet.library.createNotebook(book("Biology", folder.id, 2));
    const page = (await tablet.library.pages(notebook.id))[0]!;
    await tablet.edit(page.id, [], [stroke(1), text("Cells")]);

    const sent = await tablet.sync();
    const received = await phone.sync();

    expect(sent.sent).toBe(5);
    expect(received.received).toBe(5);
    expect([...received.incoming.notebooks]).toContain(notebook.id);
    expect((await phone.library.notebook(notebook.id))?.title).toBe("Biology");
    expect((await phone.elements(page.id)).flatMap((e) => (e.type === "text" ? [e.text] : []))).toEqual(["Cells"]);
    await expectSameEverywhere();
    // Nothing changed since: a second sync sends nothing.
    expect((await tablet.sync()).sent).toBe(0);
  });

  test("edits made offline on two devices converge", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    const notebook = await tablet.library.createNotebook(book("Biology"));
    const page = (await tablet.library.pages(notebook.id))[0]!;
    const shared = stroke(1);
    const other = stroke(2);
    await tablet.edit(page.id, [], [shared, other]);
    await tablet.sync();
    await phone.sync();

    // Both go offline. The tablet renames, writes, and erases one stroke; the phone, a little
    // later by its clock, renames too, moves the stroke the tablet erased, and adds a page.
    tablet.now += 1_000;
    await tablet.library.updateNotebook(notebook.id, { title: "Biology 101" });
    await tablet.edit(page.id, [shared.id], [text("Tablet")]);
    phone.now += 2_000;
    await phone.library.updateNotebook(notebook.id, { title: "Cell biology" });
    const theirs = (await phone.elements(page.id)).find((e) => e.id === shared.id)!;
    await phone.edit(page.id, [], [moved(theirs, 30, 40)]);
    const { stamp: _stamp, ...first } = (await phone.library.pages(notebook.id))[0]!;
    const extra = { ...first, id: nextId(phone.now), order: "b" };
    await phone.library.putPage(extra);
    // And the tablet erases the other stroke last of all.
    tablet.now += 5_000;
    await tablet.edit(page.id, [other.id], []);

    await tablet.sync();
    await phone.sync();
    await tablet.sync();

    await expectSameEverywhere();
    // The newer of each pair of changes won, on both.
    for (const each of devices) {
      expect((await each.library.notebook(notebook.id))?.title).toBe("Cell biology");
      const ids = (await each.elements(page.id)).map((e) => e.id);
      expect(ids).toContain(shared.id);
      expect(ids).not.toContain(other.id);
      expect((await each.library.pages(notebook.id)).map((p) => p.id)).toContain(extra.id);
    }
  });

  test("changes made in the same millisecond settle the same way everywhere", async () => {
    const a = await device("A", START, "01890000-0000-7000-8000-00000000000a");
    const b = await device("B", START, "01890000-0000-7000-8000-00000000000b");
    const notebook = await a.library.createNotebook(book("Shared"));
    await a.sync();
    await b.sync();

    // Both clocks read the same and have seen the same stamps: they mint the same stamp.
    const at = START + 10_000;
    a.now = at;
    b.now = at;
    await a.library.updateNotebook(notebook.id, { title: "From A" });
    await b.library.updateNotebook(notebook.id, { title: "From B" });
    const aStamp = (await a.library.notebook(notebook.id))!.stamp;
    const bStamp = (await b.library.notebook(notebook.id))!.stamp;
    expect(aStamp).toBe(bStamp);

    await a.sync();
    await b.sync();
    await a.sync();

    await expectSameEverywhere();
    // The larger device id wins the tie.
    expect((await a.library.notebook(notebook.id))?.title).toBe("From B");
  });

  test("a deletion that arrives first still wins", async () => {
    // Logs are read in the order of their devices' ids: "c..." is read before "d...".
    const writer = await device("Writer", START, "01890000-0000-7000-8000-0000000000d0");
    const eraser = await device("Eraser", START, "01890000-0000-7000-8000-0000000000c0");
    const reader = await device("Reader", START, "01890000-0000-7000-8000-0000000000e0");
    const notebook = await writer.library.createNotebook(book("Notes"));
    const page = (await writer.library.pages(notebook.id))[0]!;
    const line = stroke(1);
    await writer.edit(page.id, [], [line]);
    await writer.sync();
    await eraser.sync();
    eraser.now += 1_000;
    await eraser.edit(page.id, [line.id], []);
    await eraser.sync();

    // The reader brings in the eraser's log first: the deletion of a stroke it has never seen.
    // The stroke itself, older, arrives after and must stay deleted.
    await reader.sync();

    expect(await reader.elements(page.id)).toEqual([]);
    await settle();
    await expectSameEverywhere();
  });

  test("a change made while sending goes with the next sync", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    const notebook = await tablet.library.createNotebook(book("Biology"));
    await tablet.sync();
    await phone.sync();

    tablet.now += 1_000;
    await tablet.library.updateNotebook(notebook.id, { title: "First" });
    let renamed = false;
    store.onWrite = async (name) => {
      // The person renames again while the first name is on its way.
      if (!renamed && parseLog(name)) {
        renamed = true;
        tablet.now += 1_000;
        await tablet.library.updateNotebook(notebook.id, { title: "Second" });
      }
    };
    await tablet.sync();
    store.onWrite = () => undefined;
    expect(await tablet.library.unsentCount()).toBe(1);

    await settle();
    expect((await phone.library.notebook(notebook.id))?.title).toBe("Second");
    await expectSameEverywhere();
  });

  test("pictures travel with their notebook and wait when asked", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    const notebook = await tablet.library.createNotebook(book("Biology"));
    const page = (await tablet.library.pages(notebook.id))[0]!;
    const bytes = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 1, 2, 3]);
    const hash = await tablet.library.putBlob(bytes, "image/png");
    const picture: ImageElement = { type: "image", id: nextId(), z: 9, transform: [1, 0, 0, 1, 0, 0], file: hash, width: 40, height: 30, erased: [] };
    await tablet.edit(page.id, [], [picture]);

    // On a metered connection the picture waits; the notebook does not.
    expect((await tablet.sync(false)).waitingFiles).toBe(1);
    expect(store.files.has(blobPath(hash))).toBe(false);
    expect((await phone.sync()).received).toBeGreaterThan(0);
    expect(await phone.library.blob(hash)).toBeNull();

    await tablet.sync();
    await phone.sync();

    const fetched = await phone.library.blob(hash);
    expect(new Uint8Array(await fetched!.arrayBuffer())).toEqual(bytes);
    expect(fetched!.type).toBe("image/png");
  });

  test("a file that is not what its name says is not kept", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    const notebook = await tablet.library.createNotebook(book("Biology"));
    const page = (await tablet.library.pages(notebook.id))[0]!;
    const hash = await tablet.library.putBlob(new Uint8Array([1, 2, 3]), "application/octet-stream");
    await tablet.edit(page.id, [], [{ type: "image", id: nextId(), z: 9, transform: [1, 0, 0, 1, 0, 0], file: hash, width: 40, height: 30, erased: [] }]);
    await tablet.sync();
    store.files.set(blobPath(hash), new Uint8Array([9, 9, 9]));

    await phone.sync();

    expect(await phone.library.blob(hash)).toBeNull();
  });

  test("settings sync and the newest wins", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    // Chosen before sync existed: they travel, but lose to any change made since.
    await tablet.library.seedSettings(new Map([["tools.pen", "old"], ["library.sort", "name"]]));
    phone.now += 1_000;
    await phone.library.recordSettings(new Map([["tools.pen", "phone pen"]]));
    tablet.now += 2_000;
    await tablet.library.recordSettings(new Map([["notebooks.locked.x", "true"]]));

    await tablet.sync();
    const incoming = (await phone.sync()).incoming;
    await tablet.sync();

    expect([...incoming.settings].sort()).toEqual(["library.sort", "notebooks.locked.x"]);
    for (const each of devices) {
      expect(Object.fromEntries(await each.library.settingValues(["tools.pen", "library.sort", "notebooks.locked.x"]))).toEqual({
        "tools.pen": "phone pen",
        "library.sort": "name",
        "notebooks.locked.x": "true",
      });
    }
    // Unlocking removes the setting everywhere.
    phone.now += 5_000;
    await phone.library.recordSettings(new Map([["notebooks.locked.x", null]]));
    await settle();
    expect(Object.fromEntries(await tablet.library.settingValues(["notebooks.locked.x"]))).toEqual({ "notebooks.locked.x": null });
    await expectSameEverywhere();
  });

  test("a new device joins from a snapshot once old logs are gone", async () => {
    const tablet = await device("Tablet");
    const notebook = await tablet.library.createNotebook(book("Diary"));
    const page = (await tablet.library.pages(notebook.id))[0]!;
    // More than enough sets of changes for a snapshot.
    for (let day = 0; day < SNAPSHOT_AFTER_OWN + 2; day++) {
      tablet.now += 60_000;
      await tablet.edit(page.id, [], [text(`Day ${day}`)]);
      await tablet.sync();
    }
    expect([...store.files.keys()].filter((name) => name.endsWith(MANIFEST))).toHaveLength(1);

    // A day later, the tablet removes the sets of changes the snapshot holds.
    tablet.now += 2 * 24 * 60 * 60 * 1000;
    await tablet.edit(page.id, [], [text("Later")]);
    await tablet.sync();
    const logs = [...store.files.keys()].flatMap((name) => parseLog(name) ?? []);
    expect(Math.min(...logs.map((log) => log.sequence))).toBeGreaterThan(1);

    const laptop = await device("Laptop", tablet.now);
    await laptop.sync();

    expect(await laptop.elements(page.id)).toHaveLength(SNAPSHOT_AFTER_OWN + 3);
    await expectSameEverywhere();
  });

  test("a device away while logs were tidied catches up from the snapshot", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    const notebook = await tablet.library.createNotebook(book("Diary"));
    const page = (await tablet.library.pages(notebook.id))[0]!;
    await tablet.sync();
    await phone.sync();
    for (let day = 0; day < SNAPSHOT_AFTER_OWN + 2; day++) {
      tablet.now += 60_000;
      await tablet.edit(page.id, [], [text(`Day ${day}`)]);
      await tablet.sync();
    }
    tablet.now += 2 * 24 * 60 * 60 * 1000;
    await tablet.sync();
    // The sets the phone has not read yet are gone, but for the few written after the snapshot.
    const left = [...store.files.keys()].flatMap((name) => parseLog(name) ?? []).map((log) => log.sequence);
    expect(Math.min(...left)).toBeGreaterThan(SNAPSHOT_AFTER_OWN);

    phone.now = tablet.now;
    await phone.sync();

    expect(await phone.elements(page.id)).toHaveLength(SNAPSHOT_AFTER_OWN + 2);
    await expectSameEverywhere();
  });

  test("a store from a newer Bansho is left alone", async () => {
    const tablet = await device("Tablet");
    store.files.set(STORE, new TextEncoder().encode('{ "format": "bansho", "kind": "store", "version": 2 }'));

    await expect(tablet.sync()).rejects.toBeInstanceOf(UnsupportedStoreError);
    expect([...store.files.keys()]).toEqual([STORE]);
  });

  test("a synced deletion is kept", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    const notebook = await tablet.library.createNotebook(book("Notes"));
    const page = (await tablet.library.pages(notebook.id))[0]!;
    const line = stroke(1);
    await tablet.edit(page.id, [], [line]);
    await tablet.sync();
    await phone.sync();

    // Edited, which writes a fresh row, then erased, before the next sync.
    tablet.now += 1_000;
    await tablet.edit(page.id, [], [moved(line, 5, 5)]);
    await tablet.edit(page.id, [line.id], []);
    await tablet.sync();
    await phone.sync();

    expect(await phone.elements(page.id)).toEqual([]);
  });

  test("a notebook deleted for good takes its ink with it everywhere", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    const notebook = await tablet.library.createNotebook(book("Old"));
    const page = (await tablet.library.pages(notebook.id))[0]!;
    await tablet.edit(page.id, [], [stroke(1), text("x")]);
    await tablet.sync();
    await phone.sync();

    tablet.now += 1_000;
    await tablet.library.deleteNotebook(notebook.id);
    await tablet.sync();
    await phone.sync();

    expect(await phone.library.notebook(notebook.id)).toBeNull();
    expect(await phone.elements(page.id)).toEqual([]);
    await expectSameEverywhere();
  });

  test("an editor's save keeps what another device changed on the same page", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    const notebook = await tablet.library.createNotebook(book("Notes"));
    const page = (await tablet.library.pages(notebook.id))[0]!;
    const mine = text("mine");
    await tablet.edit(page.id, [], [mine]);
    await tablet.sync();
    await phone.sync();

    // The tablet's editor holds the page while the phone's change arrives under it.
    const held = await tablet.library.loadPage(page.id);
    phone.now += 1_000;
    await phone.edit(page.id, [], [text("theirs")]);
    await phone.sync();
    await tablet.sync();
    tablet.now += 2_000;
    const changed: TextElement = { ...(held.elements[0] as TextElement), text: "mine, changed" };
    await tablet.library.savePage(page.id, { ...held, elements: [changed] }, held);
    await settle();

    for (const each of devices) {
      const words = (await each.elements(page.id)).flatMap((e) => (e.type === "text" ? [e.text] : [])).sort();
      expect(words).toEqual(["mine, changed", "theirs"]);
    }
    await expectSameEverywhere();
  });

  test("ink written later on one device never undoes a rename made on another", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    const notebook = await tablet.library.createNotebook(book("Biology"));
    const page = (await tablet.library.pages(notebook.id))[0]!;
    await tablet.sync();
    await phone.sync();
    tablet.now += 1_000;
    await tablet.library.updateNotebook(notebook.id, { title: "Cell biology" });
    // The phone writes afterwards, by its clock, without having seen the rename.
    phone.now += 5_000;
    await phone.edit(page.id, [], [text("later")]);
    expect(await phone.library.unsentCount()).toBe(1);
    await phone.sync();
    await tablet.sync();
    await phone.sync();
    for (const each of devices) expect((await each.library.notebook(notebook.id))?.title).toBe("Cell biology");
    await expectSameEverywhere();
  });

  test("joining merges two libraries rather than replacing either", async () => {
    const tablet = await device("Tablet");
    const notebook = await tablet.library.createNotebook(book("From the tablet"));
    await tablet.sync();
    // A browser that kept its own library before it ever synced.
    const laptop = await Device.make(store, "Laptop", START + 500, nextId(START), false);
    devices.push(laptop);
    const own = await laptop.library.createNotebook(book("From the laptop"));
    const ownPage = (await laptop.library.pages(own.id))[0]!;
    await laptop.edit(ownPage.id, [], [text("kept")]);
    // Before it syncs, a deletion leaves nothing behind.
    const scrap = await laptop.library.createNotebook(book("Scrap"));
    await laptop.library.deleteNotebook(scrap.id);

    await laptop.library.resendAll();
    await laptop.library.markShared();
    await laptop.sync();
    await tablet.sync();

    for (const each of devices) {
      const titles = (await each.library.snapshot()).notebooks.map((n) => n.title).sort();
      expect(titles).toEqual(["From the laptop", "From the tablet"]);
    }
    expect((await tablet.elements(ownPage.id)).map((e) => (e.type === "text" ? e.text : ""))).toEqual(["kept"]);
    expect((await tablet.library.notebook(notebook.id))?.title).toBe("From the tablet");
    await expectSameEverywhere();
  });

  test("a page deleted on one device while another writes on it keeps the writing for undo", async () => {
    const tablet = await device("Tablet");
    const phone = await device("Phone");
    const notebook = await tablet.library.createNotebook(book("Notes"));
    const first = (await tablet.library.pages(notebook.id))[0]!;
    const second = await tablet.library.addPage(notebook.id, first.id);
    await tablet.sync();
    await phone.sync();

    phone.now += 1_000;
    await phone.library.deletePage(second.id);
    await phone.sync();
    tablet.now += 2_000;
    const held = await tablet.library.loadPage(second.id);
    await tablet.sync();
    // The page is gone here now, but the editor that held it still saves to it.
    await tablet.library.savePage(second.id, { ...held, elements: [text("late")] }, held);
    await settle();

    for (const each of devices) {
      expect((await each.library.pages(notebook.id)).map((p) => p.id)).toEqual([first.id]);
    }
    await expectSameEverywhere();
  });

  test.each([20261210, 7, 424242])("many devices doing random things always converge (seed %i)", async (seed) => {
    const random = seeded(seed);
    for (let index = 0; index < 3; index++) await device(`Device ${index}`, START + random.int(5_000));
    const first = devices[0]!;
    const notebook = await first.library.createNotebook(book("Shared"));
    await first.sync();
    for (const each of devices) await each.sync();

    for (let step = 0; step < 300; step++) {
      const each = devices[random.int(devices.length)]!;
      // Clocks drift apart and sometimes read the same.
      each.now += random.int(5) === 0 ? 0 : 1 + random.int(3_000);
      let pages = await each.library.pages(notebook.id);
      // Devices that each delete a page at once can leave none: the notebook, opened, makes one.
      if (pages.length === 0) pages = [await each.library.addPage(notebook.id, null)];
      const page = pages[random.int(pages.length)]!;
      const elements = await each.elements(page.id);
      switch (random.int(9)) {
        case 0:
          await each.library.updateNotebook(notebook.id, { title: `Name ${random.int(100)}` });
          break;
        case 1: {
          const { stamp: _stamp, ...kept } = page;
          await each.library.putPage({ ...kept, id: nextId(each.now), order: `a${random.int(1000)}` });
          break;
        }
        case 2:
          if (pages.length > 1) await each.library.deletePage(page.id);
          break;
        case 3:
        case 4:
          await each.edit(page.id, [], [text(`w${random.int(1000)}`, random.int(100))]);
          break;
        case 5:
          if (elements.length > 0) {
            const target = elements[random.int(elements.length)]!;
            await each.edit(page.id, [], [moved(target, random.float() * 50, 0)]);
          }
          break;
        case 6:
          if (elements.length > 0) await each.edit(page.id, [elements[random.int(elements.length)]!.id], []);
          break;
        case 7:
          await each.library.recordSettings(new Map([["tools.pen", `pen ${random.int(10)}`]]));
          break;
        case 8:
          await each.sync();
          break;
      }
      if (random.int(4) === 0) await devices[random.int(devices.length)]!.sync();
    }
    await settle();

    await expectSameEverywhere();
  });
});

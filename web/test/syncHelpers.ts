/*
 * Simulated devices for the sync tests, as Android's `SyncEngineTest` makes
 * them: each with a library of its own (its own IndexedDB) and a clock of its
 * own, syncing through one store kept in memory.
 */

import { IDBFactory } from "fake-indexeddb";
import { HlcClock } from "../src/model/hlc";
import { nextId } from "../src/model/ids";
import { IDENTITY, type Affine, type PageElement, type StrokeElement, type TextElement } from "../src/model/pageFile";
import { brushSpec } from "../src/model/brush";
import { strokePoints } from "../src/model/strokePoints";
import { createLibraryStore } from "../src/store/libraryStore";
import type { LibraryStore, LibrarySync, OutRecord } from "../src/store/types";
import { RemoteMissingError } from "../src/sync/errors";
import { SyncEngine, freshState, type CloudState, type SyncOutcome } from "../src/sync/engine";
import { encodeChanges } from "../src/sync/records";
import type { RemoteFile, RemoteStore } from "../src/sync/remote";

/** A store in memory. `onWrite` runs before each write, to make things happen mid-sync. */
export class MemoryStore implements RemoteStore {
  readonly files = new Map<string, Uint8Array>();
  onWrite: (name: string) => Promise<void> | void = () => undefined;

  async list(): Promise<RemoteFile[]> {
    return [...this.files].sort(([a], [b]) => (a < b ? -1 : 1)).map(([name, bytes]) => ({ name, size: bytes.length }));
  }

  async read(name: string): Promise<Uint8Array> {
    const bytes = this.files.get(name);
    if (!bytes) throw new RemoteMissingError(name);
    return bytes.slice();
  }

  async write(name: string, bytes: Uint8Array): Promise<void> {
    await this.onWrite(name);
    this.files.set(name, bytes.slice());
  }

  async delete(name: string): Promise<void> {
    this.files.delete(name);
  }
}

/** The start of every test's clocks: a whole millisecond of the hybrid clock. */
export const START = HlcClock.millisOf(HlcClock.pack(1_765_000_000_000, 0));

let databases = 0;

/** One device: a library of its own and a clock of its own. */
export class Device {
  now: number;
  state: CloudState;
  readonly engine: SyncEngine;

  private constructor(
    readonly name: string,
    now: number,
    id: string,
    readonly library: LibraryStore & LibrarySync,
    private readonly remote: MemoryStore,
  ) {
    this.now = now;
    this.state = freshState(id, "test@example.com");
    this.engine = new SyncEngine(library, { name, platform: "test", app: "1.0", appCode: 1 }, () => this.now);
  }

  static async make(remote: MemoryStore, name: string, now = START, id = nextId(now), shared = true): Promise<Device> {
    let device: Device | null = null;
    const library = await createLibraryStore({
      indexedDB: new IDBFactory(),
      name: `sync-${databases++}`,
      now: () => device?.now ?? now,
      broadcast: false,
    });
    if (shared) await library.markShared();
    device = new Device(name, now, id, library, remote);
    return device;
  }

  async sync(files = true): Promise<SyncOutcome> {
    const outcome = await this.engine.sync(this.remote, this.state, { files });
    this.state = outcome.state;
    return outcome;
  }

  /** What is on a page, as the editor reads it. */
  async elements(pageId: string): Promise<PageElement[]> {
    return [...(await this.library.loadPage(pageId)).elements];
  }

  /** One edit, as the editor makes it: some elements removed, some added or changed, written over what it read. */
  async edit(pageId: string, removed: readonly string[], saved: readonly PageElement[]): Promise<void> {
    const base = await this.library.loadPage(pageId);
    const gone = new Set(removed);
    const kept = new Map(base.elements.filter((element) => !gone.has(element.id)).map((element) => [element.id, element]));
    for (const element of saved) kept.set(element.id, element);
    await this.library.savePage(pageId, { ...base, elements: [...kept.values()] }, base);
  }

  /** Everything that syncs, as text, with what only this device keeps left out. */
  async libraryText(): Promise<string> {
    const self = this.state.device;
    const rows: OutRecord[] = [];
    for await (const row of this.library.everything()) rows.push(row);
    const pick = (kind: OutRecord["kind"]) =>
      rows
        .filter((row) => row.kind === kind)
        .map((row) => (row.kind === "unreadable" ? row : { ...row.record, by: row.record.by || self }))
        .sort((a, b) => (key(a) < key(b) ? -1 : key(a) > key(b) ? 1 : 0));
    const changes = {
      author: "",
      device: "",
      folders: pick("folder"),
      notebooks: pick("notebook").map((record) => ({ ...record, changed: 0 })),
      pages: pick("page"),
      elements: pick("element"),
      settings: pick("setting"),
    } as unknown as Parameters<typeof encodeChanges>[0];
    return new TextDecoder().decode(encodeChanges(changes, false));
  }
}

function key(record: object): string {
  const r = record as { id?: string; key?: string };
  return r.id ?? r.key ?? "";
}

export function stroke(z: number, id = nextId()): StrokeElement {
  return {
    type: "stroke",
    id,
    z,
    transform: IDENTITY,
    brush: brushSpec("pen", 0xff1b1c20, 1.4),
    points: strokePoints(
      [
        { x: 10, y: 10, t: 0 },
        { x: 20, y: 12, t: 8 },
      ],
      "stylus",
      { pressure: false, tilt: false, orientation: false },
    ),
  };
}

export function text(words: string, z = 50, id = nextId()): TextElement {
  return {
    type: "text",
    id,
    z,
    transform: IDENTITY,
    text: words,
    width: 160,
    height: 20,
    fontSize: 16,
    color: 0xff1b1c20,
    font: "",
    autoWidth: false,
    bold: false,
    italic: false,
    underline: false,
    strike: false,
    align: "start",
  };
}

export function moved(element: PageElement, dx: number, dy: number): PageElement {
  const transform: Affine = [1, 0, 0, 1, dx, dy];
  return { ...element, transform };
}

/** A small seeded random source (mulberry32), so a random test runs the same every time. */
export function seeded(seed: number): { int(bound: number): number; float(): number } {
  let a = seed >>> 0;
  const next = () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
  return { int: (bound) => Math.floor(next() * bound), float: next };
}

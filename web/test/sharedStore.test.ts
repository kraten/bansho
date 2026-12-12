/*
 * One sync store, three apps. `docs/spec/fixtures/sync/android/store` was
 * written by Android's sync engine (`SharedStoreTest`), and
 * `docs/spec/fixtures/sync/ios/store` is that store after an iPad joined it
 * and wrote changes of its own (`SharedStoreTests`). Beside each store,
 * `library.json` is the whole library its writer held afterwards. A web
 * device that joins either store from an empty library must hold exactly
 * that library: every row, at the same version, made by the same device.
 */

import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, test } from "vitest";
import { HlcClock } from "../src/model/hlc";
import type { OutRecord } from "../src/store/types";
import { decodeChanges, type Changes } from "../src/sync/records";
import { Device, MemoryStore } from "./syncHelpers";

/** The web device's own id, beside Android's `…a1` and the iPad's `…b1`. */
const WEB = "0193a000-0000-7000-8000-0000000000c1";

function fixtures(): string {
  let directory = dirname(fileURLToPath(import.meta.url));
  for (;;) {
    const found = join(directory, "docs", "spec", "fixtures", "sync");
    if (existsSync(found)) return found;
    const parent = dirname(directory);
    if (parent === directory) throw new Error("docs/spec/fixtures/sync was not found above this test");
    directory = parent;
  }
}

function readTree(root: string): Map<string, Uint8Array> {
  const files = new Map<string, Uint8Array>();
  for (const entry of readdirSync(root, { recursive: true }) as string[]) {
    const path = join(root, entry);
    if (statSync(path).isFile()) files.set(entry.split("\\").join("/"), new Uint8Array(readFileSync(path)));
  }
  return files;
}

/** Records in a form two libraries can be compared in: by kind, in id order, keys sorted, stamps as text. */
function canonical(changes: Pick<Changes, "folders" | "notebooks" | "pages" | "elements" | "settings">): unknown {
  const sorted = (value: unknown): unknown => {
    if (typeof value === "bigint") return value.toString();
    if (Array.isArray(value)) return value.map(sorted);
    if (value && typeof value === "object") {
      return Object.fromEntries(
        Object.keys(value)
          .sort()
          .map((key) => [key, sorted((value as Record<string, unknown>)[key])]),
      );
    }
    return value;
  };
  const byId = <T extends { id?: string; key?: string }>(rows: readonly T[]) => [...rows].sort((a, b) => ((a.id ?? a.key)! < (b.id ?? b.key)! ? -1 : 1));
  return sorted({
    folders: byId(changes.folders),
    // When ink last changed is this device's own business: Android's library leaves it out too.
    notebooks: byId(changes.notebooks.map((notebook) => ({ ...notebook, changed: 0 }))),
    pages: byId(changes.pages),
    elements: byId(changes.elements),
    settings: byId(changes.settings),
  });
}

async function joinStore(name: "android" | "ios"): Promise<{ device: Device; held: unknown; expected: unknown; remote: MemoryStore }> {
  const root = join(fixtures(), name);
  const remote = new MemoryStore();
  for (const [file, bytes] of readTree(join(root, "store"))) remote.files.set(file, bytes);
  const device = await Device.make(remote, "Firefox on Linux", HlcClock.millisOf(HlcClock.pack(1_765_100_000_000, 0)), WEB);
  await device.sync();
  const rows: OutRecord[] = [];
  for await (const row of device.library.everything()) rows.push(row);
  const pick = (kind: OutRecord["kind"]): unknown[] => rows.flatMap((row) => (row.kind === kind && row.kind !== "unreadable" ? [row.record] : []));
  const held = canonical({
    folders: pick("folder"),
    notebooks: pick("notebook"),
    pages: pick("page"),
    elements: pick("element"),
    settings: pick("setting"),
  } as unknown as Changes);
  const expected = canonical(decodeChanges(new Uint8Array(readFileSync(join(root, "library.json")))));
  return { device, held, expected, remote };
}

describe("the store Android and iOS share", () => {
  test("a web device joining Android's store holds Android's library", async () => {
    const { device, held, expected } = await joinStore("android");
    expect(held).toEqual(expected);
    // The picture came with it.
    expect(await device.library.blob("4353a1de7e0dcc4e87350e22d5c9ee9f3e70e8ce9c31533ec991bee8870c4814")).not.toBeNull();
    expect(await device.library.unsentCount()).toBe(0);
  });

  test("a web device joining after the iPad holds the iPad's library", async () => {
    const { device, held, expected } = await joinStore("ios");
    expect(held).toEqual(expected);
    for (const hash of ["4353a1de7e0dcc4e87350e22d5c9ee9f3e70e8ce9c31533ec991bee8870c4814", "b3baa27bb293d2dbc7d89fb8a023ebb77eb9ce8d5d5494b143a54153c54b9c5b"]) {
      expect(await device.library.blob(hash)).not.toBeNull();
    }
  });

  test("what the web then writes goes beside the others' files, and leaves theirs alone", async () => {
    const { device, remote } = await joinStore("ios");
    // Everything but this device's own note, which it rewrites each time it syncs.
    const before = new Map([...remote.files].filter(([name]) => !name.includes(WEB)));
    const notebook = (await device.library.snapshot()).notebooks[0]!;
    device.now += 1_000;
    await device.library.updateNotebook(notebook.id, { title: "Biology, from the web" });
    const outcome = await device.sync();
    expect(outcome.sent).toBe(1);
    for (const [name, bytes] of before) expect(remote.files.get(name)).toEqual(bytes);
    expect([...remote.files.keys()].filter((name) => !before.has(name)).sort()).toEqual([`devices/${WEB}.json`, `log/${WEB}/000000000001.json.gz`]);
    // Its note says how far it read each of the others.
    const note = JSON.parse(new TextDecoder().decode(remote.files.get(`devices/${WEB}.json`))) as { platform: string; read: Record<string, number> };
    expect(note.platform).toBe("test");
    expect(note.read).toEqual({ "0193a000-0000-7000-8000-0000000000a1": 1, "0193a000-0000-7000-8000-0000000000b1": 1 });
  });
});

/*
 * The files of a sync store, as `docs/spec/sync-format.md` lays them out:
 * where each lives, what is in it, and how forgivingly it is read.
 */

import { describe, expect, test } from "vitest";
import { MalformedFileError, NewerFormatError, UnsupportedStoreError } from "../src/sync/errors";
import {
  blobPath,
  checkStore,
  decodeChanges,
  decodeDevice,
  decodeManifest,
  devicePath,
  encodeChanges,
  encodeDevice,
  encodeManifest,
  encodeStore,
  logPath,
  manifestPath,
  parseBlob,
  parseDevice,
  parseLog,
  parseSnapshot,
  partName,
  partPath,
  snapshotName,
} from "../src/sync/format";
import { gunzip, gzip } from "../src/sync/gzip";
import { decodeChanges as decodeChangesJson, encodeChanges as encodeChangesJson, wins, type Changes } from "../src/sync/records";

const DEVICE = "01890000-0000-7000-8000-0000000000aa";
const OTHER = "01890000-0000-7000-8000-0000000000bb";
const HASH = "a".repeat(64);
const utf8 = (text: string) => new TextEncoder().encode(text);

describe("sync layout", () => {
  test("names are built and read back", () => {
    expect(logPath(DEVICE, 12)).toBe(`log/${DEVICE}/000000000012.json.gz`);
    expect(parseLog(logPath(DEVICE, 12))).toEqual({ device: DEVICE, sequence: 12 });
    expect(devicePath(DEVICE)).toBe(`devices/${DEVICE}.json`);
    expect(parseDevice(devicePath(DEVICE))).toBe(DEVICE);
    expect(blobPath(HASH)).toBe(`blobs/${HASH}`);
    expect(parseBlob(blobPath(HASH))).toBe(HASH);
    const snapshot = snapshotName(115_000_000_000_000_000n, DEVICE);
    expect(snapshot).toBe(`00115000000000000000-${DEVICE}`);
    expect(partName(0)).toBe("0001.json.gz");
    expect(parseSnapshot(manifestPath(snapshot))).toEqual({ snapshot, stamp: 115_000_000_000_000_000n, device: DEVICE, file: "manifest.json" });
    expect(parseSnapshot(partPath(snapshot, "0002.json.gz"))?.file).toBe("0002.json.gz");
  });

  test("names that are not the store's own are passed over", () => {
    for (const name of [
      `log/${DEVICE}/0000000012.json.gz`,
      `log/${DEVICE}/000000000000.json.gz`,
      `log/${DEVICE.toUpperCase()}/000000000001.json.gz`,
      `log/${DEVICE}/000000000001.json`,
      "log/x/000000000001.json.gz",
    ]) {
      expect(parseLog(name)).toBeNull();
    }
    expect(parseBlob(`blobs/${"A".repeat(64)}`)).toBeNull();
    expect(parseBlob("blobs/abc")).toBeNull();
    expect(parseDevice("devices/me.json")).toBeNull();
    expect(parseSnapshot(`snapshot/123-${DEVICE}/manifest.json`)).toBeNull();
    expect(parseSnapshot(`snapshot/${"0".repeat(20)}-${DEVICE}/a/b`)).toBeNull();
  });
});

describe("sync files", () => {
  test("gzip goes both ways, and refuses what is not gzip or opens too large", async () => {
    const bytes = utf8("hello ".repeat(1000));
    const packed = await gzip(bytes);
    expect(packed[0]).toBe(0x1f);
    expect(packed[1]).toBe(0x8b);
    expect(await gunzip(packed)).toEqual(bytes);
    await expect(gunzip(utf8("not gzip"))).rejects.toBeInstanceOf(MalformedFileError);
    await expect(gunzip(packed, 100)).rejects.toBeInstanceOf(MalformedFileError);
  });

  test("the store file says it is plain, and an encrypted or newer one is left alone", () => {
    expect(() => checkStore(encodeStore())).not.toThrow();
    expect(() => checkStore(utf8('{"format":"bansho","kind":"store","version":1,"encryption":"aes"}'))).toThrow(UnsupportedStoreError);
    expect(() => checkStore(utf8('{"format":"bansho","kind":"store","version":2}'))).toThrow(UnsupportedStoreError);
    expect(() => checkStore(utf8("{}"))).toThrow(UnsupportedStoreError);
    // A store that does not say is plain.
    expect(() => checkStore(utf8('{"format":"bansho","kind":"store","version":1}'))).not.toThrow();
  });

  test("a device's note goes both ways", () => {
    const note = { id: DEVICE, name: "Chrome on macOS", platform: "web", app: "0.1.0", seen: 1_765_000_000_000, wrote: 7, read: { [OTHER]: 3 } };
    expect(decodeDevice(encodeDevice(note))).toEqual(note);
    expect(() => decodeDevice(utf8('{"format":"bansho","kind":"device","version":1,"id":"me"}'))).toThrow(MalformedFileError);
  });

  test("a manifest goes both ways, and one with a part that is not a file name is refused", () => {
    const manifest = { device: DEVICE, stamp: 115_000_000_000_000_123n, app: 1, covers: { [DEVICE]: 52, [OTHER]: 4 }, parts: ["0001.json.gz"] };
    expect(decodeManifest(encodeManifest(manifest))).toEqual(manifest);
    const bad = `{"format":"bansho","kind":"snapshot","version":1,"device":"${DEVICE}","stamp":"1","parts":["../x"]}`;
    expect(() => decodeManifest(utf8(bad))).toThrow(MalformedFileError);
  });

  test("a set of changes goes both ways, compressed", async () => {
    const changes: Changes = {
      author: "Tablet",
      device: DEVICE,
      folders: [{ id: OTHER, name: "Semester 2", parent: null, colour: -1, created: 5, stamp: 9_000_000_000_000_000_001n, deleted: false, by: DEVICE }],
      notebooks: [],
      pages: [],
      elements: [{ id: DEVICE, page: OTHER, stamp: 3n, by: "", fields: null }],
      settings: [
        { key: "tools.pen", value: "ff000000|0|1.4|0", stamp: 4n, by: DEVICE },
        { key: "notebooks.locked.x", value: null, stamp: 5n, by: "" },
      ],
    };
    expect(await decodeChanges(await encodeChanges(changes))).toEqual(changes);
    // Stamps are written as text: they are larger than a JavaScript number holds exactly.
    expect(new TextDecoder().decode(encodeChangesJson(changes))).toContain('"stamp":"9000000000000000001"');
  });

  test("a record that cannot be read is skipped, never the whole set", () => {
    const text = JSON.stringify({
      format: "bansho",
      kind: "changes",
      version: 1,
      author: "Someone",
      folders: [
        { id: OTHER, stamp: "1", name: "Kept", parent: null },
        { id: "not-an-id", stamp: "1", name: "Bad id" },
        { id: DEVICE, stamp: "0", name: "No stamp" },
        { id: DEVICE, stamp: "2", name: "Bad parent", parent: "nope" },
      ],
      notebooks: [{ id: OTHER, stamp: "1", title: "No size" }],
      pages: [{ id: OTHER, stamp: "1", notebook: DEVICE, order: "", width: 595, height: 842 }],
      elements: [
        { id: OTHER, stamp: "1", page: DEVICE, type: "stroke" },
        { id: DEVICE, stamp: "1", type: "stroke" },
      ],
      settings: [{ key: "", stamp: "1", value: "x" }, { key: "k", stamp: "1" }],
    });
    const changes = decodeChangesJson(utf8(text));
    expect(changes.folders.map((f) => f.name)).toEqual(["Kept"]);
    expect(changes.folders[0]!.colour).toBe(-1);
    expect(changes.notebooks).toEqual([]);
    expect(changes.pages).toEqual([]);
    expect(changes.elements.map((e) => e.id)).toEqual([OTHER]);
    expect(changes.settings).toEqual([]);
  });

  test("a set from a newer Bansho is refused", () => {
    expect(() => decodeChangesJson(utf8('{"format":"bansho","kind":"changes","version":2}'))).toThrow(NewerFormatError);
    expect(() => decodeChangesJson(utf8('{"format":"bansho","kind":"page","version":1}'))).toThrow(MalformedFileError);
  });

  test("the newest stamp wins, and of equal stamps the larger device", () => {
    expect(wins(2n, "", 1n, "z")).toBe(true);
    expect(wins(1n, "z", 2n, "")).toBe(false);
    expect(wins(5n, OTHER, 5n, DEVICE)).toBe(true);
    expect(wins(5n, DEVICE, 5n, OTHER)).toBe(false);
    expect(wins(5n, DEVICE, 5n, DEVICE)).toBe(false);
  });
});

/*
 * A web device and an Android device share one sync store. The files in
 * `docs/spec/fixtures/sync`:
 *
 * - `android-snapshot/` was written by Android's own code (`SyncFixturesTest` in
 *   `android/core/model`): a web device joins that store here and must end up
 *   with everything in it, the newest version of each row winning.
 * - `web/` is written by the web's code here, when it is missing, and checked
 *   to be exactly what the web writes otherwise. `SyncFixturesTest` reads it
 *   back on Android to every value put in it. Delete it to write it afresh.
 */

import { existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, test } from "vitest";
import { HlcClock } from "../src/model/hlc";
import { elementRecord, type PageElement } from "../src/model/pageFile";
import { strokePoints } from "../src/model/strokePoints";
import { brushSpec } from "../src/model/brush";
import { vectorStyle } from "../src/model/vector";
import { sha256 } from "../src/sync/engine";
import { STORE, blobPath, devicePath, encodeChanges, encodeDevice, encodeStore, logPath } from "../src/sync/format";
import { gunzip } from "../src/sync/gzip";
import type { Changes, ElementRec } from "../src/sync/records";
import { Device, MemoryStore } from "./syncHelpers";

const ANDROID = "01890000-0000-7000-8000-0000000000a1";
const WEB = "01890000-0000-7000-8000-0000000000b2";
const FOLDER = "01890000-0000-7000-8000-000000000f01";
const NOTEBOOK = "01890000-0000-7000-8000-000000000b01";
const PAGE_ONE = "01890000-0000-7000-8000-000000000c01";
const PAGE_TWO = "01890000-0000-7000-8000-000000000c02";
const WEB_FOLDER = "01890000-0000-7000-8000-000000000f02";
const WEB_NOTEBOOK = "01890000-0000-7000-8000-000000000b02";
const WEB_PAGE = "01890000-0000-7000-8000-000000000c03";
const WEB_PICTURE = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 5, 6, 7, 8]);
const ANDROID_PICTURE = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1, 2, 3, 4]);

/** An element id: `e<n>` in the last part, `a` for Android's, `b` for the web's. */
function id(n: number, side: "a" | "b"): string {
  return `01890000-0000-7000-8000-0000000${side}00${String(n).padStart(2, "0")}`;
}

function fixtures(name: string): string {
  let directory = dirname(fileURLToPath(import.meta.url));
  for (;;) {
    const found = join(directory, "docs", "spec", "fixtures");
    if (existsSync(found)) return join(found, "sync", name);
    const parent = dirname(directory);
    if (parent === directory) throw new Error("docs/spec/fixtures was not found above this test");
    directory = parent;
  }
}

/** Every file under a directory, by its name in the store. */
function readTree(root: string): Map<string, Uint8Array> {
  const files = new Map<string, Uint8Array>();
  for (const entry of readdirSync(root, { recursive: true }) as string[]) {
    const path = join(root, entry);
    if (statSync(path).isFile()) files.set(entry.split("\\").join("/"), new Uint8Array(readFileSync(path)));
  }
  return files;
}

describe("a web device and an Android device share one store", () => {
  test("the web brings in a store Android wrote, snapshot and logs", async () => {
    const remote = new MemoryStore();
    for (const [name, bytes] of readTree(fixtures("android-snapshot"))) remote.files.set(name, bytes);
    const before = new Map(remote.files);
    const laptop = await Device.make(remote, "Laptop", HlcClock.millisOf(HlcClock.pack(1_765_000_200_000, 0)));

    const outcome = await laptop.sync();

    // From the snapshot, then the set after it: the notebook's later name wins.
    expect(outcome.state.read[ANDROID]).toBe(2);
    const library = laptop.library;
    const { folders, notebooks } = await library.snapshot();
    expect(folders).toEqual([expect.objectContaining({ id: FOLDER, name: "Semester 2", parent: null, colour: 3, created: 1_765_000_000_000 })]);
    expect(notebooks).toEqual([
      expect.objectContaining({ id: NOTEBOOK, title: "Cell biology", folder: FOLDER, cover: 2, paper: "grid", tone: "ivory", width: 595, height: 842, favorite: true, trashed: null }),
    ]);
    const pages = await library.pages(NOTEBOOK);
    expect(pages.map((p) => [p.id, p.order, p.width, p.height, p.paper, p.tone, p.pdf])).toEqual([
      [PAGE_ONE, "a", 595, 842, "grid", "ivory", null],
      [PAGE_TWO, "b", 612, 792, "dots", "white", { file: "c".repeat(64), page: 0 }],
    ]);

    const elements = new Map((await laptop.elements(PAGE_ONE)).map((e) => [e.id, e]));
    expect([...elements.keys()].sort()).toEqual([1, 2, 3, 4, 5, 6, 7, 8].map((n) => id(n, "a")));
    const stroke = elements.get(id(1, "a"));
    expect(stroke?.type === "stroke" && [stroke.brush.kind, stroke.brush.colorArgb, stroke.brush.size, stroke.points.tool, [...stroke.points.x]]).toEqual([
      "pen",
      0xff1b1c20,
      1.4,
      "stylus",
      [10, 20, 30],
    ]);
    const words = elements.get(id(2, "a"));
    expect(words?.type === "text" && [words.text, words.font, words.bold, words.underline, words.align, words.autoWidth, words.transform, words.extra?.link]).toEqual([
      "Cells",
      "lato",
      true,
      true,
      "center",
      true,
      [1, 0, 0, 1, 40, 60],
      "https://example.org/cells",
    ]);
    const picture = elements.get(id(3, "a"));
    expect(picture?.type === "image" && [picture.file, picture.erased]).toEqual([await sha256(ANDROID_PICTURE), [{ points: [5, 5, 10, 10], radius: 2 }]]);
    const box = elements.get(id(4, "a"));
    expect(box?.type === "shape" && [box.shape.kind, box.shape.width, box.shape.style.fillStyle, box.shape.style.strokeStyle, box.shape.style.opacity, box.shape.seed]).toEqual([
      "rectangle",
      120,
      "hachure",
      "dashed",
      90,
      7,
    ]);
    const line = elements.get(id(5, "a"));
    expect(line?.type === "shape" && [line.shape.kind, line.shape.points, line.shape.lineType, line.shape.endHead]).toEqual(["line", [0, 0, 50, 20], "curved", "arrow"]);
    expect(elements.get(id(6, "a"))).toMatchObject({ type: "sticker", sticker: "basics/star", tint: 0xffc2382e });
    expect(elements.get(id(7, "a"))).toMatchObject({ type: "web", kind: "card", url: "https://example.org/", title: "Example", site: "example.org" });
    expect(elements.get(id(8, "a"))).toMatchObject({ type: "table", rows: 2, columns: 2, cells: [["A", "B"], ["C", "D"]] });

    // The picture came too, checked against its name, and is known for what it is.
    const blob = await library.blob(await sha256(ANDROID_PICTURE));
    expect(blob?.type).toBe("image/png");
    expect(new Uint8Array(await blob!.arrayBuffer())).toEqual(ANDROID_PICTURE);

    expect(Object.fromEntries(await library.settingValues(["tools.pen", "library.sort", `notebooks.locked.${NOTEBOOK}`, "tools.fingers"]))).toEqual({
      "tools.pen": "ffc2382e,ffe2742b,fff2c94c,ff1f7a54,ff27479b,ff6e52df,ffcf4a8f,ff929292,ff1c2120,ffffffff|8|0.6,1.0,1.4,2.0,2.8,4.0|2",
      "library.sort": "name",
      [`notebooks.locked.${NOTEBOOK}`]: "true",
      "tools.fingers": null,
    });

    // It wrote only its own files beside Android's: its note, and nothing over theirs.
    for (const [name, bytes] of before) expect(remote.files.get(name)).toEqual(bytes);
    expect([...remote.files.keys()].filter((name) => !before.has(name))).toEqual([devicePath(laptop.state.device)]);

    // A change made on the web then goes into its own log, beside Android's.
    laptop.now += 1_000;
    await library.updateNotebook(NOTEBOOK, { title: "Cell biology, from the web" });
    expect((await laptop.sync()).sent).toBe(1);
    expect(remote.files.has(logPath(laptop.state.device, 1))).toBe(true);
  });

  test("the web writes a store Android reads", async () => {
    const files = await webStore();
    const dir = fixtures("web");
    if (!existsSync(dir)) {
      for (const [name, bytes] of files) {
        mkdirSync(dirname(join(dir, name)), { recursive: true });
        writeFileSync(join(dir, name), bytes);
      }
    }
    const kept = readTree(dir);
    expect([...kept.keys()].sort()).toEqual([...files.keys()].sort());
    for (const [name, bytes] of files) {
      const onDisk = kept.get(name)!;
      const [expected, actual] = name.endsWith(".gz") ? [await gunzip(bytes), await gunzip(onDisk)] : [bytes, onDisk];
      expect(new TextDecoder().decode(actual), name).toBe(new TextDecoder().decode(expected));
    }
  });
});

/** The store the web writes for `SyncFixturesTest`: a library of one notebook, an element of every kind on its page. */
async function webStore(): Promise<Map<string, Uint8Array>> {
  const stamp = (n: number) => HlcClock.pack(1_765_000_100_000, n);
  const ink = 0xff1c2120;
  const elements: PageElement[] = [
    {
      type: "stroke",
      id: id(1, "b"),
      z: 1,
      transform: [1, 0, 0, 1, 0, 0],
      brush: brushSpec("ballpoint", 0xff27479b, 1),
      points: strokePoints(
        [
          { x: 10, y: 10, t: 0, pressure: 0.2 },
          { x: 20, y: 14, t: 9, pressure: 0.6 },
          { x: 30, y: 12, t: 18, pressure: 0.9 },
        ],
        "touch",
        { pressure: true, tilt: false, orientation: false },
      ),
    },
    {
      type: "text",
      id: id(2, "b"),
      z: 2,
      transform: [1, 0, 0, 1, 40, 60],
      extra: { link: "https://example.org/web" },
      text: "Hello from the web",
      width: 200,
      height: 24,
      fontSize: 18,
      color: 0xff27479b,
      font: "",
      autoWidth: false,
      bold: false,
      italic: true,
      underline: false,
      strike: false,
      align: "end",
    },
    {
      type: "shape",
      id: id(3, "b"),
      z: 3,
      transform: [1, 0, 0, 1, 0, 0],
      shape: {
        kind: "ellipse",
        style: vectorStyle(0xffc2382e, { fillColor: 0xffa5d8ff, fillStyle: "cross-hatch", strokeStyle: "dotted", roughness: 2 }),
        seed: 11,
        width: 90,
        height: 60,
        points: [],
        lineType: "straight",
        startHead: "none",
        endHead: "none",
      },
    },
    {
      type: "shape",
      id: id(4, "b"),
      z: 4,
      transform: [1, 0, 0, 1, 0, 0],
      shape: { kind: "line", style: vectorStyle(ink), seed: 5, width: 0, height: 0, points: [0, 0, 40, 40, 80, 0], lineType: "elbow", startHead: "dot", endHead: "triangle" },
    },
    { type: "image", id: id(5, "b"), z: 5, transform: [1, 0, 0, 1, 0, 0], file: await sha256(WEB_PICTURE), width: 64, height: 48, erased: [] },
    { type: "sticker", id: id(6, "b"), z: 6, transform: [1, 0, 0, 1, 0, 0], sticker: "basics/heart", width: 48, height: 48, tint: 0 },
    { type: "web", id: id(7, "b"), z: 7, transform: [1, 0, 0, 1, 0, 0], kind: "link", url: "https://example.org/", title: "Example", description: "", site: "example.org", image: null, width: 180, height: 28 },
    {
      type: "table",
      id: id(8, "b"),
      z: 8,
      transform: [1, 0, 0, 1, 0, 0],
      rows: 2,
      columns: 2,
      columnWidths: [110, 110],
      rowHeights: [28, 28],
      cells: [
        ["Day", "Mood"],
        ["Mon", "Calm"],
      ],
      fontSize: 14,
      header: true,
      color: ink,
    },
  ];
  const records: ElementRec[] = elements.map((element, index) => ({ id: element.id, page: WEB_PAGE, stamp: stamp(10 + index), by: WEB, fields: elementRecord(element) }));
  records.push({ id: id(9, "b"), page: WEB_PAGE, stamp: stamp(20), by: WEB, fields: null });
  const changes: Changes = {
    author: "Firefox on Linux",
    device: WEB,
    folders: [{ id: WEB_FOLDER, name: "From the web", parent: null, colour: -1, created: 1_765_000_100_000, stamp: stamp(1), deleted: false, by: WEB }],
    notebooks: [
      {
        id: WEB_NOTEBOOK,
        title: "Web notes",
        folder: WEB_FOLDER,
        cover: 4,
        paper: "dots",
        tone: "mist",
        width: 612,
        height: 792,
        favorite: false,
        created: 1_765_000_100_000,
        changed: 1_765_000_100_500,
        trashed: null,
        stamp: stamp(2),
        deleted: false,
        by: WEB,
      },
    ],
    pages: [{ id: WEB_PAGE, notebook: WEB_NOTEBOOK, order: "a", width: 612, height: 792, paper: "dots", tone: "mist", pdf: null, stamp: stamp(3), deleted: false, by: WEB }],
    elements: records,
    settings: [
      { key: "tools.pen", value: "ff1c2120,ff27479b,ffc2382e,ff1f7a54,ffe2742b,fff2c94c,ff6e52df,ffcf4a8f,ff929292,ffffffff|1|0.6,1.0,1.4,2.0,2.8,4.0|3", stamp: stamp(30), by: WEB },
      { key: "notebooks.pageFlow", value: "horizontal", stamp: stamp(31), by: WEB },
      { key: "library.newLandscape", value: "true", stamp: stamp(32), by: WEB },
      { key: "tools.fingers", value: null, stamp: stamp(33), by: WEB },
    ],
  };
  return new Map<string, Uint8Array>([
    [STORE, encodeStore()],
    [devicePath(WEB), encodeDevice({ id: WEB, name: "Firefox on Linux", platform: "web", app: "0.1.0", seen: 1_765_000_101_000, wrote: 1, read: { [ANDROID]: 2 } })],
    [logPath(WEB, 1), await encodeChanges(changes)],
    [blobPath(await sha256(WEB_PICTURE)), WEB_PICTURE],
  ]);
}

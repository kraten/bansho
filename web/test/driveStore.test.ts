/*
 * Google Drive as a sync store, against a stand-in for Drive's REST API:
 * the requests Bansho makes, how it reads Drive's answers and refusals, and
 * the whole engine syncing two devices through it.
 */

import { describe, expect, test } from "vitest";
import { nextId } from "../src/model/ids";
import { A4, DEFAULT_PAPER } from "../src/store/types";
import { DriveStore, type TokenSource } from "../src/sync/drive";
import { RemoteAuthError, RemoteFullError, RemoteMissingError, RemoteOfflineError } from "../src/sync/errors";
import { FakeDrive } from "./fakeDrive";
import { Device, MemoryStore, START, text } from "./syncHelpers";

/** Tokens as Google gives them: `token-1` first, a fresh one each time Drive refuses one. */
class Tokens implements TokenSource {
  issued = 1;
  refreshed = 0;
  constructor(private readonly drive: FakeDrive) {}
  async token(): Promise<string> {
    return `token-${this.issued}`;
  }
  async refresh(): Promise<string> {
    this.refreshed++;
    this.issued++;
    this.drive.valid.add(`token-${this.issued}`);
    return `token-${this.issued}`;
  }
}

function setUp(): { drive: FakeDrive; tokens: Tokens; store: DriveStore; pauses: number[] } {
  const drive = new FakeDrive();
  const tokens = new Tokens(drive);
  const pauses: number[] = [];
  const store = new DriveStore(tokens, drive.fetch, async (millis) => void pauses.push(millis));
  return { drive, tokens, store, pauses };
}

const bytes = (text: string) => new TextEncoder().encode(text);

describe("Drive store", () => {
  test("files are written to the app data folder, listed in pages, read, replaced and removed", async () => {
    const { drive, store } = setUp();
    for (let i = 0; i < 7; i++) await store.write(`log/${i}.json.gz`, bytes(`set ${i}`));
    const listed = await store.list();
    expect(listed.map((f) => f.name).sort()).toEqual([0, 1, 2, 3, 4, 5, 6].map((i) => `log/${i}.json.gz`));
    expect(listed.find((f) => f.name === "log/3.json.gz")?.size).toBe(5);
    expect(new TextDecoder().decode(await store.read("log/3.json.gz"))).toBe("set 3");

    await store.write("log/3.json.gz", bytes("set three"));
    expect(drive.files.size).toBe(7);
    expect(new TextDecoder().decode(await store.read("log/3.json.gz"))).toBe("set three");

    await store.delete("log/3.json.gz");
    await store.delete("log/3.json.gz");
    expect(drive.files.size).toBe(6);
    await expect(store.read("log/3.json.gz")).rejects.toBeInstanceOf(RemoteMissingError);

    // Every request carried the token and nothing else of the person's.
    for (const request of drive.requests) {
      expect(request.headers.authorization).toBe("Bearer token-1");
      expect(request.credentials).toBe("omit");
      expect(request.url.startsWith("https://www.googleapis.com/drive/v3/") || request.url.startsWith("https://www.googleapis.com/upload/drive/v3/")).toBe(true);
    }
  });

  test("a file written by another device and not yet known is found by its name", async () => {
    const shared = new FakeDrive();
    const tokens = { token: async () => "token-1", refresh: async () => "token-1" };
    const mine = new DriveStore(tokens, shared.fetch);
    const theirs = new DriveStore(tokens, shared.fetch);
    await theirs.write("devices/x.json", bytes("{}"));
    expect(new TextDecoder().decode(await mine.read("devices/x.json"))).toBe("{}");
    expect(shared.requests.at(-2)?.url).toContain(`q=${encodeURIComponent("name = 'devices/x.json'")}`);
  });

  test("a large file goes up in a resumable upload", async () => {
    const { drive, store } = setUp();
    const big = new Uint8Array(5 * 1024 * 1024 + 10).fill(7);
    await store.write("blobs/big", big);
    expect(drive.requests.map((r) => new URL(r.url).searchParams.get("uploadType"))).toEqual(["resumable", "resumable"]);
    expect((await store.read("blobs/big")).length).toBe(big.length);
  });

  test("a refused token is swapped for a fresh one, quietly", async () => {
    const { drive, tokens, store } = setUp();
    await store.write("store.json", bytes("{}"));
    drive.valid.delete("token-1");
    await store.list();
    expect(tokens.refreshed).toBe(1);
    expect(drive.requests.at(-1)?.headers.authorization).toBe("Bearer token-2");
  });

  test("a token refused twice means signing in again", async () => {
    const drive = new FakeDrive();
    drive.valid.clear();
    const store = new DriveStore({ token: async () => "stale", refresh: async () => "still stale" }, drive.fetch);
    await expect(store.list()).rejects.toBeInstanceOf(RemoteAuthError);
  });

  test("a busy Drive is asked again after a growing pause", async () => {
    const { drive, store, pauses } = setUp();
    drive.refusals.push({ status: 429, reason: "rateLimitExceeded" }, { status: 503, reason: "backendError" }, { status: 403, reason: "userRateLimitExceeded" });
    expect(await store.list()).toEqual([]);
    expect(pauses).toEqual([1_000, 2_000, 4_000]);
  });

  test("Drive's refusals are told apart", async () => {
    const { drive, store } = setUp();
    drive.refusals.push({ status: 403, reason: "storageQuotaExceeded" });
    await expect(store.write("blobs/x", bytes("x"))).rejects.toBeInstanceOf(RemoteFullError);
    drive.refusals.push({ status: 403, reason: "insufficientPermissions" });
    await expect(store.list()).rejects.toBeInstanceOf(RemoteAuthError);
    drive.offline = true;
    await expect(store.list()).rejects.toBeInstanceOf(RemoteOfflineError);
  });

  test("about says who is signed in and how full their storage is", async () => {
    const { store } = setUp();
    expect(await store.about()).toEqual({ email: "student@gmail.com", space: { used: 1_048_576, limit: 16_106_127_360 } });
  });

  test("two devices sync through Drive exactly as through any store", async () => {
    const drive = new FakeDrive();
    drive.pageSize = 2;
    const tokens = { token: async () => "token-1", refresh: async () => "token-1" };
    // The devices are made against a store in memory, then sync through Drive instead.
    const unused = new MemoryStore();
    const tablet = await Device.make(unused, "Tablet", START);
    const laptop = await Device.make(unused, "Laptop", START + 100);
    const tabletDrive = new DriveStore(tokens, drive.fetch);
    const laptopDrive = new DriveStore(tokens, drive.fetch);

    const notebook = await tablet.library.createNotebook({ title: "Biology", folder: null, cover: 1, paper: DEFAULT_PAPER, width: A4.width, height: A4.height });
    const page = (await tablet.library.pages(notebook.id))[0]!;
    const picture = await tablet.library.putBlob(new Uint8Array([0x89, 0x50, 0x4e, 0x47, 9]), "image/png");
    await tablet.edit(page.id, [], [text("Cells"), { type: "image", id: nextId(), z: 3, transform: [1, 0, 0, 1, 0, 0], file: picture, width: 10, height: 10, erased: [] }]);
    let outcome = await tablet.engine.sync(tabletDrive, tablet.state);
    tablet.state = outcome.state;
    outcome = await laptop.engine.sync(laptopDrive, laptop.state);
    laptop.state = outcome.state;

    expect((await laptop.library.notebook(notebook.id))?.title).toBe("Biology");
    expect((await laptop.elements(page.id)).map((e) => e.type).sort()).toEqual(["image", "text"]);
    expect(await laptop.library.blob(picture)).not.toBeNull();
    expect([...drive.byName().keys()].some((name) => name === `blobs/${picture}`)).toBe(true);
    expect(await laptop.libraryText()).toBe(await tablet.libraryText());
  });
});

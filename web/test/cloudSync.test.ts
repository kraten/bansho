/*
 * Sync as the browser runs it (`CloudSync`): connecting an account, how a
 * refused or cancelled sign-in is told, what is kept in this browser, the
 * problems a sync can meet, and settings arriving from another device. Google
 * is a stand-in that answers as told; Drive is the stand-in REST API.
 */

import { IDBFactory } from "fake-indexeddb";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { loadStoredTools } from "../src/app/tools";
import { loadFlow, loadLocked } from "../src/app/notebookPrefs";
import { createLibraryStore } from "../src/store/libraryStore";
import { A4, DEFAULT_PAPER } from "../src/store/types";
import { CloudSync, STATE_KEY, type Tokens } from "../src/sync/cloud";
import { DriveStore } from "../src/sync/drive";
import type { Answer } from "../src/sync/google";
import { changingSettings, onSettingsArrived, setSettingsRecorder } from "../src/sync/settings";
import { FakeDrive } from "./fakeDrive";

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
    this.items.set(key, String(value));
  }
}

/** Google, as told to answer: the person agrees, backs out, or the window is blocked. */
class FakeTokens implements Tokens {
  account: string | null = null;
  answers: Answer[] = [];
  asked = 0;
  revoked = 0;
  quietlyRefused = false;
  constructor(readonly drive: FakeDrive) {}
  async ask(): Promise<Answer> {
    this.asked++;
    return this.answers.shift() ?? { kind: "token", token: "token-1", expiresAt: Date.now() + 3_600_000 };
  }
  async token(): Promise<string> {
    if (this.quietlyRefused) throw new (await import("../src/sync/errors")).RemoteAuthError("sign in again");
    return "token-1";
  }
  async refresh(): Promise<string> {
    return this.token();
  }
  async revoke(): Promise<void> {
    this.revoked++;
  }
  forget(): void {}
}

let storage: MemoryStorage;
let names = 0;

beforeEach(() => {
  storage = new MemoryStorage();
  vi.stubGlobal("localStorage", storage);
  // A sync that stops says why on the console; here that is expected.
  vi.spyOn(console, "warn").mockImplementation(() => undefined);
});

afterEach(() => {
  setSettingsRecorder(null);
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

async function setUp(options: { clientId?: string | null; drive?: FakeDrive } = {}) {
  const drive = options.drive ?? new FakeDrive();
  const library = await createLibraryStore({ indexedDB: new IDBFactory(), name: `cloud-${names++}`, broadcast: false });
  const tokens = new FakeTokens(drive);
  const cloud = new CloudSync({
    library,
    clientId: options.clientId === undefined ? "client.apps.googleusercontent.com" : options.clientId,
    storage,
    open: (t) => new DriveStore(t, drive.fetch, async () => undefined),
    tokens: () => tokens,
    identify: async (token) => (await new DriveStore({ token: async () => token, refresh: async () => token }, drive.fetch).about()).email,
    locks: null,
    channel: null,
    info: { name: "Chrome on macOS", platform: "web", app: "0.1.0", appCode: 1 },
  });
  return { drive, library, tokens, cloud };
}

describe("sync in the browser", () => {
  test("a copy built without a Google client says so and goes nowhere", async () => {
    const { cloud, drive, tokens } = await setUp({ clientId: null });
    expect(cloud.state.configured).toBe(false);
    await cloud.connect();
    expect(cloud.state.connectFailure).toBe("not-configured");
    expect(tokens.asked).toBe(0);
    expect(drive.requests).toEqual([]);
  });

  test("connecting asks Google, learns the account, sends the library and syncs", async () => {
    const { cloud, drive, library } = await setUp();
    const notebook = await library.createNotebook({ title: "Biology", folder: null, cover: 1, paper: DEFAULT_PAPER, width: A4.width, height: A4.height });

    await cloud.connect();

    expect(cloud.state.status.account).toBe("student@gmail.com");
    expect(cloud.state.status.problem).toBeNull();
    expect(cloud.state.status.lastSync).not.toBeNull();
    expect(cloud.state.connecting).toBe(false);
    const names = [...drive.byName().keys()];
    expect(names).toContain("store.json");
    expect(names).toContain(`devices/${cloud.device}.json`);
    expect(names).toContain(`log/${cloud.device}/000000000001.json.gz`);
    expect(await library.unsentCount()).toBe(0);
    // What this browser keeps about the store, and only in this browser.
    const kept = JSON.parse(storage.getItem(STATE_KEY)!) as Record<string, unknown>;
    expect(kept).toMatchObject({ device: cloud.device, account: "student@gmail.com", connected: true, wrote: 1 });
    expect(cloud.device).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    void notebook;
  });

  test("a person who backs out is not told of a failure; a refusal and a blocked window are", async () => {
    const { cloud, tokens, drive } = await setUp();
    tokens.answers.push({ kind: "cancelled" });
    await cloud.connect();
    expect(cloud.state.connectFailure).toBeNull();
    expect(cloud.state.status.account).toBeNull();
    tokens.answers.push({ kind: "refused", why: "access_denied" });
    await cloud.connect();
    expect(cloud.state.connectFailure).toBe("refused");
    tokens.answers.push({ kind: "blocked" });
    await cloud.connect();
    expect(cloud.state.connectFailure).toBe("blocked");
    drive.offline = true;
    await cloud.connect();
    expect(cloud.state.connectFailure).toBe("offline");
    expect(storage.getItem(STATE_KEY)).toBeNull();
  });

  test("when Google wants the person again, sync says so, and signing in carries on where it was", async () => {
    const { cloud, tokens, library } = await setUp();
    await cloud.connect();
    const before = JSON.parse(storage.getItem(STATE_KEY)!) as { wrote: number };
    tokens.quietlyRefused = true;
    // A fresh run of the app holds no store yet: its first request needs a token.
    const again = new CloudSync({
      library,
      clientId: "client",
      storage,
      open: (t) => new DriveStore(t, tokens.drive.fetch, async () => undefined),
      tokens: () => tokens,
      identify: async () => "student@gmail.com",
      locks: null,
      channel: null,
    });
    await again.syncNow();
    expect(again.state.status.problem).toBe("sign-in");

    tokens.quietlyRefused = false;
    await again.connect();
    expect(again.state.status.problem).toBeNull();
    // The same account: nothing is sent afresh, and the log carries on.
    expect((JSON.parse(storage.getItem(STATE_KEY)!) as { wrote: number }).wrote).toBe(before.wrote);
  });

  test("a full Drive, no connection and a newer Bansho are each told apart", async () => {
    const { cloud, drive, library } = await setUp();
    await cloud.connect();
    await library.createFolder("New", null, -1);
    drive.refusals.push({ status: 403, reason: "storageQuotaExceeded" });
    await cloud.syncNow();
    expect(cloud.state.status.problem).toBe("full");
    drive.offline = true;
    await cloud.syncNow();
    expect(cloud.state.status.problem).toBe("offline");
    drive.offline = false;
    await cloud.syncNow();
    expect(cloud.state.status.problem).toBeNull();
    const store = [...drive.files.values()].find((file) => file.name === "store.json")!;
    store.bytes = new TextEncoder().encode('{"format":"bansho","kind":"store","version":2}');
    const fresh = await setUp({ drive });
    await fresh.cloud.connect();
    expect(fresh.cloud.state.status.problem).toBe("update");
  });

  test("disconnecting stops syncing and gives back access; what is in Drive stays", async () => {
    const { cloud, tokens, drive } = await setUp();
    await cloud.connect();
    const files = drive.files.size;
    await cloud.disconnect();
    expect(cloud.state.status.account).toBeNull();
    expect(tokens.revoked).toBe(1);
    expect(drive.files.size).toBe(files);
    expect((JSON.parse(storage.getItem(STATE_KEY)!) as { connected: boolean }).connected).toBe(false);
    const requests = drive.requests.length;
    await cloud.syncNow();
    expect(drive.requests.length).toBe(requests);
  });

  test("settings changed on one browser arrive in force on another", async () => {
    const drive = new FakeDrive();
    const first = await setUp({ drive });
    setSettingsRecorder((changes) => void first.library.recordSettings(changes));
    await first.cloud.connect();
    // The person picks the second pen width, turns pages sideways and locks a notebook.
    changingSettings(() => {
      const tools = loadStoredTools();
      tools.pen = { ...tools.pen, sizeIndex: 4 };
      storage.setItem("bansho.tools", JSON.stringify(tools));
      storage.setItem("bansho.pageFlow", "horizontal");
      storage.setItem("bansho.locked", JSON.stringify(["01890000-0000-7000-8000-000000000b01"]));
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
    await first.cloud.syncNow();

    // Another browser: its own storage, its own library, the same Drive.
    storage = new MemoryStorage();
    vi.stubGlobal("localStorage", storage);
    const second = await setUp({ drive });
    second.cloud.start();
    let told = 0;
    const stop = onSettingsArrived(() => told++);
    await second.cloud.connect();
    await new Promise((resolve) => setTimeout(resolve, 0));
    second.cloud.stop();
    stop();

    expect(loadStoredTools().pen.sizeIndex).toBe(4);
    expect(loadFlow()).toBe("horizontal");
    expect([...loadLocked()]).toEqual(["01890000-0000-7000-8000-000000000b01"]);
    expect(told).toBeGreaterThan(0);
  });
});

/*
 * Where the library syncs to, if anywhere, and how that is going: Android's
 * `CloudSync`, in the browser.
 *
 * Nothing here goes online until the person connects an account. Once they
 * have, it syncs a few seconds after each change, when the tab comes back,
 * every minute while the tab is in view, and when asked. Only one tab of this
 * browser syncs at a time (Web Locks); the others hear how it went.
 *
 * Where this browser stands with the store (its device id, what it has read
 * and written) is kept in this browser only, never in the store and never
 * copied anywhere else: a copy would make two devices write under one id.
 */

import { nextId } from "../model/ids";
import type { Incoming, LibraryStore, LibrarySync } from "../store/types";
import { DriveStore, type TokenSource } from "./drive";
import { SyncEngine, freshState, type CloudState, type DeviceInfo, type Progress } from "./engine";
import { RemoteAuthError, RemoteFullError, RemoteOfflineError, UnsupportedStoreError } from "./errors";
import { GoogleTokens, googleClientId, type Answer, type ConnectFailure } from "./google";
import type { DriveSpace, RemoteStore } from "./remote";
import { announceSettings, applySynced, seedValues } from "./settings";

export type Problem =
  /** Google wants the person to sign in again, or Bansho lost its access. */
  | "sign-in"
  /** No connection. Tried again later. */
  | "offline"
  /** The person's Google storage is full. */
  | "full"
  /** Another device synced with a newer Bansho, which this one must be updated to read. */
  | "update"
  /** Something else failed. Tried again later. */
  | "failed";

export interface SyncStatus {
  /** The connected account, null when none is. */
  readonly account: string | null;
  readonly syncing: boolean;
  readonly progress: Progress | null;
  readonly lastSync: number | null;
  readonly problem: Problem | null;
  /** Pictures and PDFs waiting for a connection that does not cost by the byte. */
  readonly waitingFiles: number;
  readonly space: DriveSpace | null;
}

export const IDLE: SyncStatus = { account: null, syncing: false, progress: null, lastSync: null, problem: null, waitingFiles: 0, space: null };

/** Everything the screens show about sync. */
export interface SyncView {
  /** False when this copy of Bansho was built without a Google client id: then it cannot sync. */
  readonly configured: boolean;
  readonly status: SyncStatus;
  /** True while the person is connecting an account. */
  readonly connecting: boolean;
  /** Why the last attempt to connect did not, until the person tries again. */
  readonly connectFailure: ConnectFailure | null;
}

/** Tokens for one account, asked of Google with the person or quietly. */
export interface Tokens extends TokenSource {
  account: string | null;
  ask(): Promise<Answer>;
  revoke(): Promise<void>;
  /** Forgets the token kept in this browser. */
  forget(): void;
}

/** What is kept in this browser between visits. */
interface Saved {
  readonly cloud: CloudState;
  readonly connected: boolean;
  readonly lastSync: number | null;
}

export const STATE_KEY = "bansho.sync";
const LOCK = "bansho.sync";
const CHANNEL = "bansho.sync";
/** How long the library must be still before what changed is sent. */
const SETTLE_MILLIS = 4_000;
/** How often other devices' changes are looked for while the tab is in view. */
const POLL_MILLIS = 60_000;
/** A sync this recent makes coming back to the tab need no other. */
const FRESH_MILLIS = 20_000;
/** The first sync of a visit waits for the screen to be drawn. */
const FIRST_DELAY_MILLIS = 1_500;

export const WEB_APP_VERSION = "0.1.0";
/** The version code a snapshot is marked with: the web reads everything Android 1 writes. */
export const WEB_APP_CODE = 1;

export interface CloudSyncOptions {
  readonly library: LibraryStore & LibrarySync;
  readonly clientId?: string | null;
  readonly storage?: Storage | null;
  readonly now?: () => number;
  /** The store of an account: Google Drive's, unless a test hands in another. */
  readonly open?: (tokens: Tokens) => RemoteStore;
  readonly tokens?: (clientId: string, account: string | null) => Tokens;
  /** Who is signed in, asked of the store with a fresh token. */
  readonly identify?: (token: string) => Promise<string | null>;
  readonly locks?: LockManager | null;
  readonly channel?: BroadcastChannel | null;
  readonly info?: DeviceInfo;
  /** Whether the connection costs the person by the byte: pictures and PDFs then wait, unless asked for. */
  readonly metered?: () => boolean;
}

export class CloudSync {
  private view: SyncView;
  private readonly listeners = new Set<(view: SyncView) => void>();
  private readonly engine: SyncEngine;
  private readonly library: LibraryStore & LibrarySync;
  private readonly clientId: string | null;
  private readonly storage: Storage | null;
  private readonly now: () => number;
  private readonly locks: LockManager | null;
  private readonly channel: BroadcastChannel | null;
  private saved: Saved;
  private tokens: Tokens | null = null;
  private remote: RemoteStore | null = null;
  private seeded = false;
  private running: Promise<void> | null = null;
  private settleTimer: ReturnType<typeof setTimeout> | null = null;
  private readonly cleanups: (() => void)[] = [];

  constructor(private readonly options: CloudSyncOptions) {
    this.library = options.library;
    this.clientId = options.clientId === undefined ? googleClientId() : options.clientId;
    this.storage = options.storage === undefined ? browserStorage() : options.storage;
    this.now = options.now ?? Date.now;
    this.locks = options.locks === undefined ? (typeof navigator !== "undefined" && navigator.locks ? navigator.locks : null) : options.locks;
    this.channel = options.channel === undefined ? (typeof BroadcastChannel === "function" ? new BroadcastChannel(CHANNEL) : null) : options.channel;
    this.engine = new SyncEngine(this.library, options.info ?? webDeviceInfo(), this.now);
    this.saved = this.readSaved();
    this.view = {
      configured: this.clientId !== null,
      status: this.saved.connected ? { ...IDLE, account: this.saved.cloud.account, lastSync: this.saved.lastSync } : IDLE,
      connecting: false,
      connectFailure: null,
    };
  }

  get state(): SyncView {
    return this.view;
  }

  /** The device id this browser syncs under, once it has one. */
  get device(): string {
    return this.saved.cloud.device;
  }

  onChange(listener: (view: SyncView) => void): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  /**
   * Follows the library and the tab. Nothing goes online unless an account
   * is connected; then Google's script is loaded and the first sync runs.
   */
  start(): void {
    // Settings that arrive from another device, here or through another tab, are put in force.
    this.cleanups.push(this.library.onIncoming((incoming) => void this.takeInSettings(incoming)));
    this.cleanups.push(
      this.library.onChange(() => {
        if (!this.saved.connected) return;
        if (this.settleTimer) clearTimeout(this.settleTimer);
        this.settleTimer = setTimeout(() => {
          this.settleTimer = null;
          void this.library.unsentCount().then((count) => {
            if (count > 0) void this.cycle(false);
          });
        }, SETTLE_MILLIS);
      }),
    );
    if (typeof window !== "undefined") {
      const poll = window.setInterval(() => this.cycleIfStale(), POLL_MILLIS);
      const visible = () => this.cycleIfStale();
      const online = () => {
        if (this.view.status.problem === "offline") void this.cycle(false);
      };
      const stored = (event: StorageEvent) => {
        if (event.key === STATE_KEY) this.adoptSaved();
      };
      document.addEventListener("visibilitychange", visible);
      window.addEventListener("online", online);
      window.addEventListener("storage", stored);
      this.cleanups.push(
        () => window.clearInterval(poll),
        () => document.removeEventListener("visibilitychange", visible),
        () => window.removeEventListener("online", online),
        () => window.removeEventListener("storage", stored),
      );
    }
    const heard = (event: MessageEvent) => {
      const status = (event.data as { status?: SyncStatus } | null)?.status;
      if (!status) return;
      this.saved = this.readSaved();
      this.set({ status: this.saved.connected ? { ...status, account: this.saved.cloud.account } : IDLE });
    };
    this.channel?.addEventListener("message", heard);
    this.cleanups.push(() => this.channel?.removeEventListener("message", heard));
    if (this.saved.connected && this.clientId) {
      const first = setTimeout(() => void this.cycle(false), FIRST_DELAY_MILLIS);
      this.cleanups.push(() => clearTimeout(first));
    }
  }

  stop(): void {
    for (const cleanup of this.cleanups.splice(0)) cleanup();
    if (this.settleTimer) clearTimeout(this.settleTimer);
  }

  /**
   * Connects the person's Google Drive: asks Google, with the person, for
   * access to Drive's app data folder, then learns which account it is. A
   * different account from the last one is a different store: everything
   * this browser holds is sent to it, merged with what is already there.
   * Call it from the person's tap, so the browser lets Google's window open.
   */
  async connect(): Promise<void> {
    if (this.view.connecting) return;
    if (!this.clientId) {
      this.set({ connectFailure: "not-configured" });
      return;
    }
    this.set({ connecting: true, connectFailure: null });
    const tokens = this.tokensFor(this.saved.cloud.account);
    let answer: Answer;
    try {
      answer = await tokens.ask();
    } catch (failure) {
      this.set({ connecting: false, connectFailure: failure instanceof RemoteOfflineError ? "offline" : "refused" });
      return;
    }
    if (answer.kind !== "token") {
      const failure: ConnectFailure | null = answer.kind === "cancelled" ? null : answer.kind === "blocked" ? "blocked" : "refused";
      this.set({ connecting: false, connectFailure: failure });
      return;
    }
    let account: string | null;
    try {
      account = await (this.options.identify ?? identifyWithDrive)(answer.token);
    } catch (failure) {
      this.set({ connecting: false, connectFailure: failure instanceof RemoteOfflineError ? "offline" : "refused" });
      return;
    }
    if (!account) {
      this.set({ connecting: false, connectFailure: "refused" });
      return;
    }
    tokens.account = account;
    await this.withLock(true, async () => {
      const previous = this.readSaved().cloud;
      let cloud = previous;
      if (previous.account !== account) {
        await this.library.resendAll();
        cloud = freshState(previous.device, account);
      }
      await this.library.markShared();
      this.remote = null;
      this.writeSaved({ cloud, connected: true, lastSync: this.saved.lastSync });
    });
    this.set({ connecting: false, connectFailure: null, status: { ...IDLE, account, lastSync: this.saved.lastSync } });
    this.announce();
    await this.cycle(true);
  }

  /** Stops syncing and gives back Bansho's access. What is in Drive stays there, and so does everything here. */
  async disconnect(): Promise<void> {
    const tokens = this.tokens ?? (this.clientId ? this.tokensFor(this.saved.cloud.account) : null);
    this.tokens = null;
    this.remote = null;
    this.writeSaved({ ...this.readSaved(), connected: false });
    this.set({ status: IDLE, connectFailure: null });
    this.announce();
    await tokens?.revoke();
    tokens?.forget();
  }

  /** Syncs now, pictures and PDFs included whatever the connection. */
  syncNow(): Promise<void> {
    return this.cycle(true);
  }

  /** Puts away why the last connection failed. */
  dismissFailure(): void {
    if (this.view.connectFailure) this.set({ connectFailure: null });
  }

  // ---- Syncing -------------------------------------------------------------------------------

  private cycleIfStale(): void {
    if (typeof document !== "undefined" && document.visibilityState !== "visible") return;
    const last = this.saved.lastSync ?? 0;
    if (this.saved.connected && this.now() - last > FRESH_MILLIS) void this.cycle(false);
  }

  /** One sync, unless another is running here or in another tab and this one was not asked for. */
  async cycle(manual: boolean): Promise<void> {
    if (!this.clientId && !this.options.open) return;
    if (this.running) {
      if (!manual) return;
      await this.running.catch(() => undefined);
    }
    const run = this.withLock(manual, () => this.syncOnce(manual));
    this.running = run;
    try {
      await run;
    } finally {
      if (this.running === run) this.running = null;
    }
  }

  private async syncOnce(manual: boolean): Promise<void> {
    // Another tab may have moved on since this one last looked.
    const current = this.readSaved();
    this.saved = current;
    const account = current.cloud.account;
    if (!current.connected || !account) return;
    this.setStatus({ ...this.view.status, account, syncing: true, progress: null });
    try {
      if (!this.seeded) {
        await this.library.seedSettings(seedValues());
        this.seeded = true;
      }
      const remote = this.remote ?? (this.remote = (this.options.open ?? openDrive)(this.tokensFor(account)));
      const outcome = await this.engine.sync(remote, current.cloud, {
        files: manual || !(this.options.metered ?? metered)(),
        progress: (progress) => this.setStatus({ ...this.view.status, progress }),
        save: (cloud) => this.writeSaved({ ...this.saved, cloud }),
      });
      const now = this.now();
      this.writeSaved({ ...this.saved, cloud: outcome.state, lastSync: now });
      let space = this.view.status.space;
      if (remote instanceof DriveStore) {
        try {
          space = (await remote.space()) ?? space;
        } catch {
          // Shown when it is known.
        }
      }
      this.setStatus({ ...IDLE, account, lastSync: now, waitingFiles: outcome.waitingFiles, space });
    } catch (failure) {
      let problem: Problem = "failed";
      if (failure instanceof UnsupportedStoreError) problem = "update";
      else if (failure instanceof RemoteAuthError) {
        problem = "sign-in";
        this.remote = null;
      } else if (failure instanceof RemoteFullError) problem = "full";
      else if (failure instanceof RemoteOfflineError) problem = "offline";
      console.warn(`Sync stopped: ${problem}`, failure);
      this.setStatus({ ...this.view.status, syncing: false, progress: null, problem });
    }
  }

  /** Runs `work` while this tab holds the sync lock; without waiting for it unless `wait`. */
  private async withLock(wait: boolean, work: () => Promise<void>): Promise<void> {
    if (!this.locks) return work();
    await this.locks.request(LOCK, wait ? {} : { ifAvailable: true }, async (lock) => {
      if (lock) await work();
    });
  }

  private async takeInSettings(incoming: Incoming): Promise<void> {
    if (incoming.settings.size === 0) return;
    try {
      applySynced(await this.library.settingValues(incoming.settings));
    } catch {
      // Read again with the next change.
    }
    announceSettings();
  }

  // ---- Inside --------------------------------------------------------------------------------

  private tokensFor(account: string | null): Tokens {
    if (!this.tokens) {
      const make = this.options.tokens ?? ((clientId, who) => new GoogleTokens(clientId, who));
      this.tokens = make(this.clientId ?? "", account);
    }
    if (account) this.tokens.account = account;
    return this.tokens;
  }

  private set(change: Partial<SyncView>): void {
    this.view = { ...this.view, ...change };
    for (const listener of [...this.listeners]) listener(this.view);
  }

  private setStatus(status: SyncStatus): void {
    this.set({ status });
    this.announce();
  }

  /** Tells the other tabs how sync stands. */
  private announce(): void {
    try {
      this.channel?.postMessage({ status: { ...this.view.status, progress: null } });
    } catch {
      // Another tab learns at its next look.
    }
  }

  /** Another tab connected, disconnected or synced: this one follows. */
  private adoptSaved(): void {
    const was = this.saved.connected;
    this.saved = this.readSaved();
    if (this.saved.connected === was && this.saved.connected) {
      this.set({ status: { ...this.view.status, lastSync: this.saved.lastSync } });
      return;
    }
    if (!this.saved.connected) {
      this.tokens = null;
      this.remote = null;
    }
    this.set({ status: this.saved.connected ? { ...IDLE, account: this.saved.cloud.account, lastSync: this.saved.lastSync } : IDLE });
  }

  private readSaved(): Saved {
    const fallback: Saved = { cloud: freshState(this.saved?.cloud.device ?? nextId(this.now())), connected: false, lastSync: null };
    try {
      const text = this.storage?.getItem(STATE_KEY);
      if (!text) return fallback;
      const json = JSON.parse(text) as Record<string, unknown>;
      const device = typeof json.device === "string" && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(json.device) ? json.device : null;
      if (!device) return fallback;
      const read: Record<string, number> = {};
      if (json.read && typeof json.read === "object") {
        for (const [id, sequence] of Object.entries(json.read as Record<string, unknown>)) {
          if (typeof sequence === "number" && Number.isSafeInteger(sequence) && sequence >= 0) read[id] = sequence;
        }
      }
      const number = (value: unknown) => (typeof value === "number" && Number.isSafeInteger(value) ? value : 0);
      return {
        cloud: {
          device,
          account: typeof json.account === "string" ? json.account : null,
          read,
          wrote: number(json.wrote),
          noteAt: number(json.noteAt),
        },
        connected: json.connected === true,
        lastSync: typeof json.lastSync === "number" ? json.lastSync : null,
      };
    } catch {
      return fallback;
    }
  }

  private writeSaved(next: Saved): void {
    this.saved = next;
    try {
      this.storage?.setItem(
        STATE_KEY,
        JSON.stringify({
          device: next.cloud.device,
          account: next.cloud.account,
          connected: next.connected,
          wrote: next.cloud.wrote,
          noteAt: next.cloud.noteAt,
          lastSync: next.lastSync,
          read: next.cloud.read,
        }),
      );
    } catch {
      // Kept in memory; written with the next change.
    }
  }
}

function openDrive(tokens: Tokens): RemoteStore {
  return new DriveStore(tokens);
}

/** Which account a fresh token is for, asked of Drive itself. */
async function identifyWithDrive(token: string): Promise<string | null> {
  const fixed: TokenSource = {
    token: async () => token,
    refresh: async () => {
      throw new RemoteAuthError("the new token was refused");
    },
  };
  return (await new DriveStore(fixed).about()).email;
}

function browserStorage(): Storage | null {
  try {
    return typeof localStorage === "undefined" ? null : localStorage;
  } catch {
    return null;
  }
}

/** Whether the connection costs by the byte, as far as the browser says. */
function metered(): boolean {
  const connection = (navigator as Navigator & { connection?: { saveData?: boolean; type?: string } }).connection;
  return connection?.saveData === true || connection?.type === "cellular";
}

/** How this browser names itself to the person's other devices: "Chrome on macOS", say. */
export function webDeviceInfo(): DeviceInfo {
  return { name: browserName(), platform: "web", app: WEB_APP_VERSION, appCode: WEB_APP_CODE };
}

function browserName(): string {
  const agent = typeof navigator === "undefined" ? "" : navigator.userAgent;
  const browser = /Edg\//.test(agent)
    ? "Edge"
    : /Firefox\//.test(agent)
      ? "Firefox"
      : /OPR\//.test(agent)
        ? "Opera"
        : /Chrome\//.test(agent)
          ? "Chrome"
          : /Safari\//.test(agent)
            ? "Safari"
            : "A browser";
  const system = /iPad/.test(agent)
    ? "iPad"
    : /iPhone/.test(agent)
      ? "iPhone"
      : /Android/.test(agent)
        ? "Android"
        : /CrOS/.test(agent)
          ? "ChromeOS"
          : /Mac OS X|Macintosh/.test(agent)
            ? "macOS"
            : /Windows/.test(agent)
              ? "Windows"
              : /Linux/.test(agent)
                ? "Linux"
                : null;
  return system ? `${browser} on ${system}` : browser;
}

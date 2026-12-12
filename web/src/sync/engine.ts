/*
 * Syncs the library with a `RemoteStore`, as `docs/spec/sync-format.md`
 * describes and Android's `SyncEngine` does, step for step: brings in every
 * other device's sets of changes, fetches and sends pictures and PDFs, sends
 * what changed here, and keeps the store compact. Every row is merged by its
 * stamp, the newest winning, so any two devices that have seen the same
 * changes hold the same library, whatever they run on.
 *
 * One sync at a time per library: the caller serialises them.
 */

import { HlcClock } from "../model/hlc";
import type { Incoming, LibrarySync, OutRecord, SentRow } from "../store/types";
import { MalformedFileError, NewerFormatError, RemoteMissingError, UnsupportedStoreError } from "./errors";
import {
  MANIFEST,
  STORE,
  blobPath,
  checkStore,
  decodeChanges,
  decodeManifest,
  devicePath,
  encodeChanges,
  encodeDevice,
  encodeManifest,
  encodeStore,
  logPath,
  manifestPath,
  parseBlob,
  parseLog,
  parseSnapshot,
  partName,
  partPath,
  snapshotName,
  type Manifest,
} from "./format";
import type { Changes, ElementRec, FolderRec, NotebookRec, PageRec, SettingRec } from "./records";
import type { RemoteFile, RemoteStore } from "./remote";

/**
 * Where this device stands with one store. Kept on the device, never copied
 * to another: a copy would make two devices write under one id.
 *
 * `account` says which store `read` and `wrote` are about, null before the
 * first connection; `read`, for each other device, the last of its sets of
 * changes brought in; `wrote`, the last set this device wrote; `noteAt`, when
 * this device last wrote its note.
 */
export interface CloudState {
  readonly device: string;
  readonly account: string | null;
  readonly read: Readonly<Record<string, number>>;
  readonly wrote: number;
  readonly noteAt: number;
}

export function freshState(device: string, account: string | null = null): CloudState {
  return { device, account, read: {}, wrote: 0, noteAt: 0 };
}

/** What the engine says about this device in its note. `appCode` decides whose snapshots it may trust. */
export interface DeviceInfo {
  readonly name: string;
  readonly platform: string;
  readonly app: string;
  readonly appCode: number;
}

export type Phase = "looking" | "bringing-in" | "fetching-files" | "sending-files" | "sending" | "tidying";

/** How far a sync has got, for whoever is watching. */
export interface Progress {
  readonly phase: Phase;
  readonly done: number;
  readonly total: number;
}

/**
 * What one sync did: records brought in and sent, and pictures and PDFs left
 * to move because files were not to be moved this time.
 */
export interface SyncOutcome {
  readonly state: CloudState;
  readonly incoming: Incoming;
  readonly received: number;
  readonly sent: number;
  readonly waitingFiles: number;
}

export interface SyncOptions {
  /** Whether to move pictures and PDFs this time; records go either way. */
  readonly files?: boolean;
  readonly progress?: (progress: Progress) => void;
  /** Called with the state as it moves, so a sync cut short keeps what it did. */
  readonly save?: (state: CloudState) => void;
}

/** Most records in one set of changes. */
export const BATCH = 1_000;
/** Most records in one part of a snapshot. */
export const PART = 2_000;
/** A snapshot is due once other devices have written more sets than this since the newest one... */
export const SNAPSHOT_AFTER_OTHERS = 200;
/** ...or this device has. */
export const SNAPSHOT_AFTER_OWN = 50;
/** At most this many files are removed in one sync, so tidying never holds a sync up for long. */
const TIDY_BUDGET = 200;
const HOUR_MILLIS = 60 * 60 * 1000;
const DAY_MILLIS = 24 * HOUR_MILLIS;
/** A device writes its note at least this often while it syncs, even with nothing new. */
const NOTE_EVERY_MILLIS = 6 * HOUR_MILLIS;

export class SyncEngine {
  /** Manifests already read: a finished snapshot never changes. */
  private readonly manifests = new Map<string, Manifest | null>();
  /** Whether the store was checked in this run of the app. */
  private checkedStore = false;

  constructor(
    private readonly library: LibrarySync,
    private readonly info: DeviceInfo,
    private readonly wallClock: () => number = Date.now,
  ) {}

  async sync(store: RemoteStore, start: CloudState, options: SyncOptions = {}): Promise<SyncOutcome> {
    const files = options.files ?? true;
    const progress = options.progress ?? (() => undefined);
    const save = options.save ?? (() => undefined);
    const self = start.device;
    progress({ phase: "looking", done: 0, total: 0 });
    const view = new StoreView(await store.list());
    if (!this.checkedStore) {
      if (view.names.has(STORE)) checkStore(await store.read(STORE));
      else await store.write(STORE, encodeStore());
      this.checkedStore = true;
    }

    // ---- Bring in ------------------------------------------------------------------
    let state = start;
    const read: Record<string, number> = { ...start.read };
    let incoming: Incoming = emptyIncoming();
    let received = 0;
    const newest = view.newestSnapshot;
    const manifest = newest ? await this.manifest(store, newest) : null;
    const others = [...new Set([...view.logs.keys(), ...Object.keys(manifest?.covers ?? {})])].filter((device) => device !== self);
    const fresh = Object.keys(start.read).length === 0 && start.wrote === 0;
    const behind = others.some((device) => {
      const at = read[device] ?? 0;
      const sequences = view.logs.get(device) ?? new Set<number>();
      return !sequences.has(at + 1) && (manifest?.covers[device] ?? 0) > at;
    });
    if (manifest && newest && (fresh || behind)) {
      const parts = manifest.parts;
      let whole = true;
      for (let index = 0; index < parts.length; index++) {
        progress({ phase: "bringing-in", done: index, total: parts.length });
        let bytes: Uint8Array;
        try {
          bytes = await store.read(partPath(newest, parts[index]!));
        } catch (failure) {
          if (!(failure instanceof RemoteMissingError)) throw failure;
          whole = false;
          break;
        }
        const changes = await decode(bytes);
        if (!changes) continue;
        incoming = merge(incoming, await this.library.apply(changes, self, manifest.device));
        received += size(changes);
      }
      if (whole) {
        for (const [device, sequence] of Object.entries(manifest.covers)) {
          if (device !== self) read[device] = Math.max(read[device] ?? 0, sequence);
        }
        state = { ...state, read: { ...read } };
        save(state);
      }
    }
    const toRead = others.reduce((sum, device) => {
      const at = read[device] ?? 0;
      return sum + [...(view.logs.get(device) ?? [])].filter((sequence) => sequence > at).length;
    }, 0);
    let readNow = 0;
    for (const device of [...others].sort()) {
      const sequences = view.logs.get(device);
      if (!sequences) continue;
      let at = read[device] ?? 0;
      while (sequences.has(at + 1)) {
        progress({ phase: "bringing-in", done: readNow, total: toRead });
        let bytes: Uint8Array;
        try {
          bytes = await store.read(logPath(device, at + 1));
        } catch (failure) {
          // Tidied away a moment ago: the newest snapshot holds it, next time.
          if (failure instanceof RemoteMissingError) break;
          throw failure;
        }
        const changes = await decode(bytes);
        if (changes) {
          incoming = merge(incoming, await this.library.apply(changes, self, device));
          received += size(changes);
        }
        at += 1;
        readNow += 1;
        read[device] = at;
        state = { ...state, read: { ...read } };
        save(state);
      }
    }

    // ---- Pictures and PDFs -----------------------------------------------------------
    const live = await this.library.liveFiles();
    const have = await this.library.blobHashes();
    const lacking = [...live].filter((hash) => !have.has(hash) && view.blobs.has(hash));
    const unsent = [...live].filter((hash) => !view.blobs.has(hash) && have.has(hash));
    let waiting = 0;
    if (files) {
      for (let index = 0; index < lacking.length; index++) {
        progress({ phase: "fetching-files", done: index, total: lacking.length });
        await this.fetch(store, lacking[index]!);
      }
      for (let index = 0; index < unsent.length; index++) {
        progress({ phase: "sending-files", done: index, total: unsent.length });
        const blob = await this.library.blob(unsent[index]!);
        if (blob) await store.write(blobPath(unsent[index]!), new Uint8Array(await blob.arrayBuffer()));
      }
    } else {
      waiting = lacking.length + unsent.length;
    }

    // ---- Send ----------------------------------------------------------------------
    const own = view.logs.get(self);
    let sequence = [...(own ?? [])].reduce((top, s) => Math.max(top, s), start.wrote);
    let sent = 0;
    const total = await this.library.unsentCount();
    let out = new Outgoing();
    const flush = async (): Promise<void> => {
      if (out.size === 0) return;
      progress({ phase: "sending", done: sent, total });
      sequence += 1;
      await store.write(logPath(self, sequence), await encodeChanges(out.changes(this.info.name, self)));
      const written = out;
      await this.library.markSent(written.rows, self);
      sent += written.size;
      out = new Outgoing();
      state = { ...state, wrote: sequence };
      save(state);
    };
    for await (const row of this.library.unsent()) {
      if (row.kind === "unreadable") {
        // A row this version cannot read is never sent; it must not stay pending for ever.
        await this.library.markSent([{ kind: "element", id: row.id, stamp: row.stamp }], self);
        continue;
      }
      out.add(row, self);
      if (out.size >= BATCH) await flush();
    }
    await flush();

    // ---- This device's note ----------------------------------------------------------
    const now = this.wallClock();
    if (sent > 0 || received > 0 || now - start.noteAt > NOTE_EVERY_MILLIS) {
      const note = { id: self, name: this.info.name, platform: this.info.platform, app: this.info.app, seen: now, wrote: sequence, read: { ...read } };
      await store.write(devicePath(self), encodeDevice(note));
      state = { ...state, noteAt: now };
      save(state);
    }

    // ---- Keep the store compact --------------------------------------------------------
    progress({ phase: "tidying", done: 0, total: 0 });
    const sinceOthers = others.reduce((sum, device) => {
      const covered = manifest?.covers[device] ?? 0;
      return sum + [...(view.logs.get(device) ?? [])].filter((s) => s > covered).length;
    }, 0);
    const sinceOwn = sequence - (manifest?.covers[self] ?? 0);
    const newestAge = manifest ? now - HlcClock.millisOf(manifest.stamp) : Number.POSITIVE_INFINITY;
    if ((sinceOthers > SNAPSHOT_AFTER_OTHERS || sinceOwn > SNAPSHOT_AFTER_OWN) && newestAge > HOUR_MILLIS) {
      await this.snapshot(store, self, { ...read, [self]: sequence });
    }
    await this.tidy(store, view, self, now);

    return { state, incoming, received, sent, waitingFiles: waiting };
  }

  // ---- Reading -------------------------------------------------------------------------------

  private async manifest(store: RemoteStore, snapshot: string): Promise<Manifest | null> {
    if (this.manifests.has(snapshot)) return this.manifests.get(snapshot) ?? null;
    let found: Manifest | null;
    try {
      found = decodeManifest(await store.read(manifestPath(snapshot)));
    } catch (failure) {
      if (failure instanceof RemoteMissingError) return null;
      if (failure instanceof NewerFormatError) throw new UnsupportedStoreError("a snapshot was written by a newer Bansho");
      if (failure instanceof MalformedFileError) found = null;
      else throw failure;
    }
    this.manifests.set(snapshot, found);
    return found;
  }

  // ---- Files ---------------------------------------------------------------------------------

  /** Fetches one stored file, keeping it only if its bytes have the hash it is named by. */
  private async fetch(store: RemoteStore, hash: string): Promise<void> {
    let bytes: Uint8Array;
    try {
      bytes = await store.read(blobPath(hash));
    } catch (failure) {
      if (failure instanceof RemoteMissingError) return;
      throw failure;
    }
    if ((await sha256(bytes)) !== hash) return;
    await this.library.putBlob(bytes, sniffMime(bytes));
  }

  // ---- Compaction ----------------------------------------------------------------------------

  /** Writes every row this device holds, deletions included, as a snapshot: parts first, manifest last. */
  private async snapshot(store: RemoteStore, self: string, covers: Record<string, number>): Promise<void> {
    const stamp = await this.library.nextStamp();
    const name = snapshotName(stamp, self);
    const parts: string[] = [];
    let out = new Outgoing();
    const flush = async (): Promise<void> => {
      if (out.size === 0) return;
      const part = partName(parts.length);
      await store.write(partPath(name, part), await encodeChanges(out.changes(this.info.name, self)));
      parts.push(part);
      out = new Outgoing();
    };
    for await (const row of this.library.everything()) {
      if (row.kind === "unreadable") continue;
      out.add(row, self);
      if (out.size >= PART) await flush();
    }
    await flush();
    const manifest: Manifest = { device: self, stamp, app: this.info.appCode, covers, parts };
    await store.write(manifestPath(name), encodeManifest(manifest));
    this.manifests.set(name, manifest);
  }

  /**
   * Removes this device's own files that the newest snapshot has made
   * unneeded, once it has been there a day: its sets of changes the snapshot
   * holds, and its older or unfinished snapshots.
   */
  private async tidy(store: RemoteStore, view: StoreView, self: string, now: number): Promise<void> {
    let budget = TIDY_BUDGET;
    const newest = view.newestSnapshot;
    const manifest = newest ? await this.manifest(store, newest) : null;
    const settled = manifest !== null && now - HlcClock.millisOf(manifest.stamp) > DAY_MILLIS;
    if (settled && manifest && manifest.app >= this.info.appCode) {
      const covered = manifest.covers[self] ?? 0;
      for (const sequence of [...(view.logs.get(self) ?? [])].sort((a, b) => a - b)) {
        if (sequence > covered || budget <= 0) break;
        await store.delete(logPath(self, sequence));
        budget -= 1;
      }
    }
    for (const [snapshot, files] of view.snapshots) {
      if (budget <= 0) break;
      const parsed = parseSnapshot(manifestPath(snapshot));
      if (!parsed || parsed.device !== self || snapshot === newest) continue;
      const finished = files.has(MANIFEST);
      const old = now - HlcClock.millisOf(parsed.stamp) > DAY_MILLIS;
      if ((finished && settled) || (!finished && old)) {
        // The manifest goes first, so nobody starts reading a snapshot that is half gone.
        if (finished) await store.delete(manifestPath(snapshot));
        for (const file of files) {
          if (file !== MANIFEST) await store.delete(partPath(snapshot, file));
        }
        budget -= files.size;
      }
    }
  }
}

/** The files of a store, sorted out by what they are. */
class StoreView {
  readonly names: Set<string>;
  readonly logs = new Map<string, Set<number>>();
  readonly snapshots = new Map<string, Set<string>>();
  readonly blobs = new Set<string>();

  constructor(listing: readonly RemoteFile[]) {
    this.names = new Set(listing.map((file) => file.name));
    for (const name of this.names) {
      const log = parseLog(name);
      if (log) {
        const sequences = this.logs.get(log.device) ?? new Set<number>();
        sequences.add(log.sequence);
        this.logs.set(log.device, sequences);
        continue;
      }
      const part = parseSnapshot(name);
      if (part) {
        const parts = this.snapshots.get(part.snapshot) ?? new Set<string>();
        parts.add(part.file);
        this.snapshots.set(part.snapshot, parts);
        continue;
      }
      const hash = parseBlob(name);
      if (hash) this.blobs.add(hash);
    }
  }

  /** Snapshots whose manifest is written, oldest first. */
  get finished(): string[] {
    return [...this.snapshots].filter(([, files]) => files.has(MANIFEST)).map(([name]) => name).sort();
  }

  get newestSnapshot(): string | null {
    const finished = this.finished;
    return finished[finished.length - 1] ?? null;
  }
}

/** Records gathered for one set of changes. */
class Outgoing {
  readonly settings: SettingRec[] = [];
  readonly folders: FolderRec[] = [];
  readonly notebooks: NotebookRec[] = [];
  readonly pages: PageRec[] = [];
  readonly elements: ElementRec[] = [];
  readonly rows: SentRow[] = [];

  get size(): number {
    return this.rows.length;
  }

  /** Adds a row; one made here and not yet sent says it was made by `self`. */
  add(row: Exclude<OutRecord, { kind: "unreadable" }>, self: string): void {
    switch (row.kind) {
      case "setting":
        this.settings.push({ ...row.record, by: row.record.by || self });
        this.rows.push({ kind: "setting", id: row.record.key, stamp: row.record.stamp });
        return;
      case "folder":
        this.folders.push({ ...row.record, by: row.record.by || self });
        break;
      case "notebook":
        this.notebooks.push({ ...row.record, by: row.record.by || self });
        break;
      case "page":
        this.pages.push({ ...row.record, by: row.record.by || self });
        break;
      case "element":
        this.elements.push({ ...row.record, by: row.record.by || self });
        break;
    }
    this.rows.push({ kind: row.kind, id: row.record.id, stamp: row.record.stamp });
  }

  changes(author: string, device: string): Changes {
    return { author, device, folders: this.folders, notebooks: this.notebooks, pages: this.pages, elements: this.elements, settings: this.settings };
  }
}

/** A set of changes, or null when it is damaged and must be passed over. */
async function decode(bytes: Uint8Array): Promise<Changes | null> {
  try {
    return await decodeChanges(bytes);
  } catch (failure) {
    if (failure instanceof NewerFormatError) throw new UnsupportedStoreError("a set of changes was written by a newer Bansho");
    if (failure instanceof MalformedFileError) return null;
    throw failure;
  }
}

function size(changes: Changes): number {
  return changes.folders.length + changes.notebooks.length + changes.pages.length + changes.elements.length + changes.settings.length;
}

export function emptyIncoming(): Incoming {
  return { notebooks: new Set(), pages: new Set(), pageLists: new Set(), settings: new Set() };
}

export function merge(a: Incoming, b: Incoming): Incoming {
  return {
    notebooks: new Set([...a.notebooks, ...b.notebooks]),
    pages: new Set([...a.pages, ...b.pages]),
    pageLists: new Set([...a.pageLists, ...b.pageLists]),
    settings: new Set([...a.settings, ...b.settings]),
  };
}

export async function sha256(bytes: Uint8Array): Promise<string> {
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", bytes.slice().buffer as ArrayBuffer));
  return Array.from(digest, (b) => b.toString(16).padStart(2, "0")).join("");
}

/** What a stored file is, read from its first bytes, for whoever opens it later (Android's `sniffMime`). */
export function sniffMime(head: Uint8Array): string {
  const starts = (...bytes: number[]) => head.length >= bytes.length && bytes.every((b, i) => head[i] === b);
  if (starts(0x25, 0x50, 0x44, 0x46)) return "application/pdf";
  if (starts(0x89, 0x50, 0x4e, 0x47)) return "image/png";
  if (starts(0xff, 0xd8, 0xff)) return "image/jpeg";
  if (starts(0x47, 0x49, 0x46, 0x38)) return "image/gif";
  if (head.length >= 12 && starts(0x52, 0x49, 0x46, 0x46) && head[8] === 0x57 && head[9] === 0x45 && head[10] === 0x42 && head[11] === 0x50) {
    return "image/webp";
  }
  return "application/octet-stream";
}

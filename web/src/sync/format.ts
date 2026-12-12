/*
 * Where each file of a sync store lives and what is in it, as Android's
 * `SyncLayout` and `SyncFormat` (`docs/spec/sync-format.md`). The store is a
 * flat set of names; `/` only groups them.
 */

import { isValidId } from "../model/pageFile";
import { MalformedFileError, UnsupportedStoreError } from "./errors";
import { gunzip, gzip } from "./gzip";
import { decodeChanges as decodeChangesJson, document, encodeChanges as encodeChangesJson, intOf, isRecord, longOf, open, type Changes } from "./records";

export const STORE = "store.json";
const DEVICES = "devices/";
const LOG = "log/";
const SNAPSHOT = "snapshot/";
const BLOBS = "blobs/";
export const MANIFEST = "manifest.json";
const DEVICE_LENGTH = 36;

export const KIND_STORE = "store";
export const KIND_DEVICE = "device";
export const KIND_SNAPSHOT = "snapshot";
/** No encryption: the only kind this version reads and writes. */
export const ENCRYPTION_NONE = "none";
const MAX_NAME = 200;

export function devicePath(device: string): string {
  return `${DEVICES}${device}.json`;
}

export function logPath(device: string, sequence: number): string {
  return `${LOG}${device}/${String(sequence).padStart(12, "0")}.json.gz`;
}

export function blobPath(hash: string): string {
  return `${BLOBS}${hash}`;
}

/** A snapshot's directory name: its stamp, so snapshots sort in the order they were taken, and its writer. */
export function snapshotName(stamp: bigint, device: string): string {
  return `${stamp.toString().padStart(20, "0")}-${device}`;
}

export function manifestPath(snapshot: string): string {
  return `${SNAPSHOT}${snapshot}/${MANIFEST}`;
}

export function partPath(snapshot: string, part: string): string {
  return `${SNAPSHOT}${snapshot}/${part}`;
}

export function partName(index: number): string {
  return `${String(index + 1).padStart(4, "0")}.json.gz`;
}

export interface LogName {
  readonly device: string;
  readonly sequence: number;
}

export interface SnapshotFile {
  readonly snapshot: string;
  readonly stamp: bigint;
  readonly device: string;
  readonly file: string;
}

/** Which device's log, and which set in it, `name` is; null for any other name. */
export function parseLog(name: string): LogName | null {
  if (!name.startsWith(LOG) || !name.endsWith(".json.gz")) return null;
  const rest = name.slice(LOG.length, name.length - ".json.gz".length);
  const slash = rest.indexOf("/");
  if (slash !== DEVICE_LENGTH) return null;
  const device = rest.slice(0, slash);
  if (!isValidId(device)) return null;
  const digits = rest.slice(slash + 1);
  if (!/^\d{12}$/.test(digits)) return null;
  const sequence = Number(digits);
  return sequence > 0 ? { device, sequence } : null;
}

export function parseSnapshot(name: string): SnapshotFile | null {
  if (!name.startsWith(SNAPSHOT)) return null;
  const rest = name.slice(SNAPSHOT.length);
  const slash = rest.indexOf("/");
  if (slash < 0) return null;
  const snapshot = rest.slice(0, slash);
  const file = rest.slice(slash + 1);
  if (file === "" || file.includes("/")) return null;
  const dash = snapshot.indexOf("-");
  if (dash !== 20) return null;
  const digits = snapshot.slice(0, dash);
  if (!/^\d{20}$/.test(digits)) return null;
  const device = snapshot.slice(dash + 1);
  if (!isValidId(device)) return null;
  return { snapshot, stamp: BigInt(digits), device, file };
}

/** The hash a stored file is kept under, or null when `name` is not one. */
export function parseBlob(name: string): string | null {
  if (!name.startsWith(BLOBS)) return null;
  const hash = name.slice(BLOBS.length);
  return /^[0-9a-f]{64}$/.test(hash) ? hash : null;
}

/** The device a note is about, or null when `name` is not a device's note. */
export function parseDevice(name: string): string | null {
  if (!name.startsWith(DEVICES) || !name.endsWith(".json")) return null;
  const device = name.slice(DEVICES.length, name.length - ".json".length);
  return isValidId(device) ? device : null;
}

// ---- Files -------------------------------------------------------------------------------

/**
 * What one device says about itself.
 *
 * `seen` is when it last synced, in Unix milliseconds; `wrote` the last set of
 * changes it wrote; `read`, for each other device, the last set it brought in.
 */
export interface DeviceNote {
  readonly id: string;
  readonly name: string;
  readonly platform: string;
  readonly app: string;
  readonly seen: number;
  readonly wrote: number;
  readonly read: Readonly<Record<string, number>>;
}

/**
 * A finished snapshot. `app` is the version code of the app that wrote it;
 * `covers`, for each device, the set of changes up to which it holds its
 * changes; `parts`, the names of its part files.
 */
export interface Manifest {
  readonly device: string;
  readonly stamp: bigint;
  readonly app: number;
  readonly covers: Readonly<Record<string, number>>;
  readonly parts: readonly string[];
}

export function encodeStore(): Uint8Array {
  return document(KIND_STORE, { encryption: ENCRYPTION_NONE });
}

/** Throws when the store is one this version must leave alone. */
export function checkStore(bytes: Uint8Array): void {
  let root: Record<string, unknown>;
  try {
    root = open(bytes, KIND_STORE);
  } catch (unreadable) {
    throw new UnsupportedStoreError(unreadable instanceof Error ? unreadable.message : "unreadable store");
  }
  const encryption = typeof root.encryption === "string" ? root.encryption : ENCRYPTION_NONE;
  if (encryption !== ENCRYPTION_NONE) throw new UnsupportedStoreError(`the store is encrypted (${encryption})`);
}

export function encodeDevice(note: DeviceNote): Uint8Array {
  return document(KIND_DEVICE, {
    id: note.id,
    name: note.name,
    platform: note.platform,
    app: note.app,
    seen: note.seen,
    wrote: note.wrote,
    read: { ...note.read },
  });
}

export function decodeDevice(bytes: Uint8Array): DeviceNote {
  const root = open(bytes, KIND_DEVICE);
  const id = root.id;
  if (typeof id !== "string" || !isValidId(id)) throw new MalformedFileError("no device id");
  const text = (value: unknown) => (typeof value === "string" ? value.slice(0, MAX_NAME) : "");
  return {
    id,
    name: text(root.name),
    platform: text(root.platform),
    app: text(root.app),
    seen: longOf(root.seen) ?? 0,
    wrote: longOf(root.wrote) ?? 0,
    read: sequences(root.read),
  };
}

export function encodeManifest(manifest: Manifest): Uint8Array {
  return document(KIND_SNAPSHOT, {
    device: manifest.device,
    stamp: manifest.stamp.toString(),
    app: manifest.app,
    covers: { ...manifest.covers },
    parts: [...manifest.parts],
  });
}

export function decodeManifest(bytes: Uint8Array): Manifest {
  const root = open(bytes, KIND_SNAPSHOT);
  const parts = Array.isArray(root.parts) ? root.parts.filter((p): p is string => typeof p === "string") : [];
  if (parts.some((p) => p === "" || p.includes("/"))) throw new MalformedFileError("a part name is not a file name");
  const device = root.device;
  if (typeof device !== "string" || !isValidId(device)) throw new MalformedFileError("no device");
  const stampText = typeof root.stamp === "string" ? root.stamp : typeof root.stamp === "number" ? String(root.stamp) : "";
  if (!/^\d{1,19}$/.test(stampText)) throw new MalformedFileError("no stamp");
  return { device, stamp: BigInt(stampText), app: intOf(root.app) ?? 0, covers: sequences(root.covers), parts };
}

/** A set of changes as a sync store keeps it: compact JSON, compressed. */
export async function encodeChanges(changes: Changes): Promise<Uint8Array> {
  return gzip(encodeChangesJson(changes, true));
}

export async function decodeChanges(bytes: Uint8Array): Promise<Changes> {
  return decodeChangesJson(await gunzip(bytes));
}

/** A map of device id to sequence, skipping anything that is not one. */
function sequences(value: unknown): Record<string, number> {
  const out: Record<string, number> = {};
  if (!isRecord(value)) return out;
  for (const [device, sequence] of Object.entries(value)) {
    if (!isValidId(device)) continue;
    const n = longOf(sequence);
    if (n !== null && n >= 0) out[device] = n;
  }
  return out;
}

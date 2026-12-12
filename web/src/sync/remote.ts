/*
 * Where a library syncs: a flat set of named files, as
 * `docs/spec/sync-format.md` describes (Android's `RemoteStore`). Google
 * Drive's app data folder is one; a test keeps one in memory.
 *
 * Every call does its own input and output, and may fail with one of the
 * errors in `errors.ts` or any other error.
 */

export interface RemoteFile {
  readonly name: string;
  readonly size: number;
}

export interface RemoteStore {
  /** Every file in the store. It may lag behind a file written a moment ago. */
  list(): Promise<RemoteFile[]>;
  /** The bytes of the file named `name`. Fails with `RemoteMissingError` when there is none. */
  read(name: string): Promise<Uint8Array>;
  /** Writes the file named `name`, replacing the one of that name if there is one. */
  write(name: string, bytes: Uint8Array): Promise<void>;
  /** Removes the file named `name`. Nothing happens when there is none. */
  delete(name: string): Promise<void>;
}

/** How much of the person's Google storage is used, in bytes; `limit` is null when there is none. */
export interface DriveSpace {
  readonly used: number;
  readonly limit: number | null;
}

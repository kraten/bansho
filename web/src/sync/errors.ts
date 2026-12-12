/*
 * What can go wrong while syncing, as Android names it: a file that cannot be
 * read, one from a newer Bansho, a store this version must leave alone, and
 * the ways a store can refuse.
 */

/** A file that cannot be read as what it claims to be (Android's `MalformedFolderFileException`). */
export class MalformedFileError extends Error {
  override name = "MalformedFileError";
}

/** A file written by a newer Bansho, in a version of the format this one does not know. */
export class NewerFormatError extends MalformedFileError {
  override name = "NewerFormatError";

  constructor(readonly version: number) {
    super(`written by a newer Bansho (version ${version})`);
  }
}

/** A sync store this version of Bansho must not write to: encrypted, say, or from a newer version. */
export class UnsupportedStoreError extends Error {
  override name = "UnsupportedStoreError";
}

/** The file asked for is not in the store, or no longer. */
export class RemoteMissingError extends Error {
  override name = "RemoteMissingError";

  constructor(readonly file: string) {
    super(`${file} is not in the store`);
  }
}

/** The store refused because the person's storage is full. */
export class RemoteFullError extends Error {
  override name = "RemoteFullError";
}

/** The store needs the person to sign in again, or to grant access again. */
export class RemoteAuthError extends Error {
  override name = "RemoteAuthError";
}

/** The store could not be reached: no connection. */
export class RemoteOfflineError extends Error {
  override name = "RemoteOfflineError";
}

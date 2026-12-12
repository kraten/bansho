/*
 * How notebooks open, kept in this browser as Android's `SettingsStore`
 * keeps it: which way the pages run, and which notebooks are locked for
 * reading only. Both sync (`notebooks.pageFlow`, `notebooks.locked.<id>`).
 */

export type PageFlow = "vertical" | "horizontal";

export const FLOW_KEY = "bansho.pageFlow";
export const LOCKED_KEY = "bansho.locked";
/** The longest notebook id a lock is kept for, as Android's `MAX_ID_LENGTH`. */
const MAX_ID_LENGTH = 64;

function storage(): Storage | null {
  try {
    return typeof localStorage === "undefined" ? null : localStorage;
  } catch {
    return null;
  }
}

export function loadFlow(): PageFlow {
  try {
    return storage()?.getItem(FLOW_KEY) === "horizontal" ? "horizontal" : "vertical";
  } catch {
    return "vertical";
  }
}

export function saveFlow(flow: PageFlow): void {
  try {
    storage()?.setItem(FLOW_KEY, flow);
  } catch {
    // A preference not kept loses nothing written.
  }
}

/** The notebooks locked for reading only. */
export function loadLocked(): Set<string> {
  try {
    const kept = JSON.parse(storage()?.getItem(LOCKED_KEY) ?? "[]") as unknown;
    if (!Array.isArray(kept)) return new Set();
    return new Set(kept.filter((id): id is string => typeof id === "string" && id.length > 0 && id.length <= MAX_ID_LENGTH));
  } catch {
    return new Set();
  }
}

export function saveLocked(locked: ReadonlySet<string>): void {
  try {
    storage()?.setItem(LOCKED_KEY, JSON.stringify([...locked].sort()));
  } catch {
    // Not kept: the lock still holds while the notebook is open.
  }
}

/** Locks a notebook for reading only, or opens it for writing again. */
export function setLocked(notebookId: string, locked: boolean): void {
  const all = loadLocked();
  if (locked) all.add(notebookId);
  else all.delete(notebookId);
  saveLocked(all);
}

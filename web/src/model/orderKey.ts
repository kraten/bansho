/**
 * Sort keys for pages, the same as Android's `OrderKey`.
 *
 * A key is a string that compares with plain byte order. A new key can always
 * be made between any two existing keys without touching either, so inserting
 * or moving a page changes exactly one record. That is what lets two devices
 * reorder pages offline and still merge: neither has to renumber the list.
 *
 * Keys are four base-62 digits (a counter, so appending stays short) followed
 * by an optional fraction that grows only when pages are inserted between two
 * neighbours. Two devices may mint the same key; callers break ties by page id.
 */

const ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
const BASE = 62;
const HEAD = 4;
const MAX_HEAD = BASE * BASE * BASE * BASE - 1;

/** The key for the first page of a notebook: the middle of the counter range. */
export const FIRST_KEY: string = encodeHead((BASE * BASE * BASE * BASE) / 2);

/** A key that sorts after `key`. */
export function keyAfter(key: string | null): string {
  if (key === null) return FIRST_KEY;
  const head = decodeHead(key);
  if (head !== null && head < MAX_HEAD) return encodeHead(head + 1);
  return keyBetween(key, null);
}

/** A key that sorts before `key`. */
export function keyBefore(key: string | null): string {
  if (key === null) return FIRST_KEY;
  const head = decodeHead(key);
  // Stay off head 0: it is the lower bound that `keyBetween` bisects against.
  if (head !== null && head > 1) return encodeHead(head - 1);
  return keyBetween(null, key);
}

/**
 * A key strictly between `lower` and `upper`. Null means "no bound on that
 * side". When both are given, `lower` must sort before `upper`.
 */
export function keyBetween(lower: string | null, upper: string | null): string {
  if (lower !== null && upper !== null && !(lower < upper)) {
    throw new RangeError("lower key must sort before upper key");
  }
  let out = "";
  let upperOpen = upper === null;
  for (let i = 0; ; i++) {
    const lo = lower !== null && i < lower.length ? digit(lower[i]!) : 0;
    const hi = !upperOpen && upper !== null && i < upper.length ? digit(upper[i]!) : BASE;
    if (hi - lo > 1) return out + ALPHABET[Math.floor((lo + hi) / 2)];
    out += ALPHABET[lo];
    // Once the prefix is strictly below the upper key, the rest of the
    // new key only has to stay above what is left of the lower key.
    if (hi - lo === 1) upperOpen = true;
  }
}

/** True when `key` only uses the key alphabet and is not empty. */
export function isValidKey(key: string): boolean {
  if (key.length === 0) return false;
  for (const c of key) if (!ALPHABET.includes(c)) return false;
  return true;
}

function digit(c: string): number {
  const value = ALPHABET.indexOf(c);
  if (value < 0) throw new RangeError(`'${c}' is not an order key character`);
  return value;
}

/**
 * The counter at the front of `key`, or null when the key is too short to
 * have one. Any fraction after the counter is ignored: stepping the counter
 * already moves past every key that shares it.
 */
function decodeHead(key: string): number | null {
  if (key.length < HEAD) return null;
  let value = 0;
  for (let i = 0; i < HEAD; i++) value = value * BASE + digit(key[i]!);
  return value;
}

function encodeHead(value: number): string {
  let out = "";
  let v = value;
  for (let i = 0; i < HEAD; i++) {
    out = ALPHABET[v % BASE] + out;
    v = Math.floor(v / BASE);
  }
  return out;
}

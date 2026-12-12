/**
 * Hybrid logical clock, the same as Android's `HlcClock`.
 *
 * Every change to a record is stamped with a value from this clock. When two
 * devices edit the same record, the larger stamp wins. Unlike a plain wall
 * clock, the stamps a device issues never go backwards (even if its clock is
 * adjusted) and they always move past any stamp the device has already seen
 * from another device, so "later" keeps meaning later across the whole
 * account.
 *
 * A stamp packs the Unix milliseconds and a 16-bit counter into one positive
 * 64-bit number. JavaScript numbers cannot hold 64 bits exactly, so stamps
 * are `bigint` here and are kept as decimal text (`stampText`).
 */

const COUNTER_BITS = 16n;
const COUNTER_MASK = (1n << COUNTER_BITS) - 1n;
const MAX_MILLIS = (1n << 47n) - 1n;

export class HlcClock {
  private last: bigint;

  constructor(
    initial: bigint = 0n,
    private readonly wallClock: () => number = Date.now,
  ) {
    this.last = initial;
  }

  /** The most recent stamp issued or observed. Keep this across launches. */
  get latest(): bigint {
    return this.last;
  }

  /** A new stamp, strictly greater than every stamp issued or observed so far. */
  tick(): bigint {
    const now = BigInt(Math.floor(this.wallClock()));
    const wall = now < 0n ? 0n : now > MAX_MILLIS ? MAX_MILLIS : now;
    // When the counter is used up, adding one carries into the milliseconds, which keeps the order.
    const next = wall > this.last >> COUNTER_BITS ? wall << COUNTER_BITS : this.last + 1n;
    this.last = next;
    return next;
  }

  /** Folds in a stamp received from another device, or another tab. */
  observe(remote: bigint): void {
    if (remote > this.last) this.last = remote;
  }

  static pack(millis: number, counter: number): bigint {
    return (BigInt(Math.floor(millis)) << COUNTER_BITS) | (BigInt(counter) & COUNTER_MASK);
  }

  static millisOf(stamp: bigint): number {
    return Number(stamp >> COUNTER_BITS);
  }

  static counterOf(stamp: bigint): number {
    return Number(stamp & COUNTER_MASK);
  }
}

/** A stamp as records keep it: decimal text. */
export function stampText(stamp: bigint): string {
  return stamp.toString(10);
}

/** A stamp read back from its text, or 0 when the text is not one. */
export function parseStamp(text: string | null | undefined): bigint {
  if (!text || !/^\d{1,20}$/.test(text)) return 0n;
  return BigInt(text);
}

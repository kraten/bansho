/**
 * A new id, the same as Android's `Ids` and the iPhone and iPad app's: a UUID
 * version 7 in lower-case text, 48 bits of Unix time in milliseconds followed
 * by random bits, so ids made on different devices never collide and sort by
 * when they were made.
 */
export function nextId(nowMillis: number = Date.now()): string {
  const entropy = new Uint8Array(16);
  crypto.getRandomValues(entropy);
  return formatId(Math.max(0, Math.floor(nowMillis)), entropy);
}

/** Builds the UUIDv7 text for a timestamp and 16 bytes of entropy. */
export function formatId(millis: number, entropy: Uint8Array): string {
  if (entropy.length !== 16) throw new Error("entropy must be 16 bytes");
  const bytes = Uint8Array.from(entropy);
  // 48 bits do not fit JavaScript's 32-bit bit operations, so the time is split by division.
  let rest = millis;
  for (let i = 5; i >= 0; i--) {
    bytes[i] = rest % 256;
    rest = Math.floor(rest / 256);
  }
  bytes[6] = (bytes[6]! & 0x0f) | 0x70; // version 7
  bytes[8] = (bytes[8]! & 0x3f) | 0x80; // RFC 9562 variant
  let text = "";
  bytes.forEach((byte, i) => {
    if (i === 4 || i === 6 || i === 8 || i === 10) text += "-";
    text += byte.toString(16).padStart(2, "0");
  });
  return text;
}

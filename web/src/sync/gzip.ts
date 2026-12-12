/*
 * Gzip, with the browser's own `CompressionStream`: the files of a sync store
 * that end in `.gz` are gzip-compressed, as Android's `SyncFormat.gzip`
 * writes them with `java.util.zip`.
 */

import { MalformedFileError } from "./errors";

/** Largest a compressed file may grow when opened, so a damaged or hostile one cannot fill the memory. */
export const MAX_UNPACKED_BYTES = 256 * 1024 * 1024;

export async function gzip(bytes: Uint8Array): Promise<Uint8Array> {
  const stream = new Blob([bytes as BlobPart]).stream().pipeThrough(new CompressionStream("gzip"));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

/** Opens compressed bytes, refusing anything that is not gzip or would open larger than `limit`. */
export async function gunzip(bytes: Uint8Array, limit = MAX_UNPACKED_BYTES): Promise<Uint8Array> {
  const reader = new Blob([bytes as BlobPart]).stream().pipeThrough(new DecompressionStream("gzip")).getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  try {
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > limit) {
        await reader.cancel().catch(() => undefined);
        throw new MalformedFileError("the file opens too large");
      }
      chunks.push(value);
    }
  } catch (broken) {
    if (broken instanceof MalformedFileError) throw broken;
    throw new MalformedFileError(`not a compressed file: ${broken instanceof Error ? broken.message : String(broken)}`);
  }
  const out = new Uint8Array(total);
  let at = 0;
  for (const chunk of chunks) {
    out.set(chunk, at);
    at += chunk.byteLength;
  }
  return out;
}

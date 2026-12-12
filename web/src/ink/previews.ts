/*
 * What a YouTube video shows on its card, fetched once when its address is
 * added, as Android's `WebPreviews.videoPreview` does: YouTube's own
 * description of the video (oEmbed: its title and channel) and its picture
 * (`hqdefault.jpg`), which is kept with the notebook as a file so the card
 * shows it on every device and offline.
 *
 * This is one of the few times the web goes online, and only when a person
 * adds a YouTube address. Both of YouTube's addresses answer a browser
 * (they allow cross-origin reads), and the site's content security policy
 * lets the page reach those two and nothing else for this. Ordinary web
 * pages do not allow a browser to read them, so the web fetches no preview
 * for any other site: their links are added as links.
 */

/** Limits and patience, as Android's. */
export const MAX_JSON_BYTES = 64 * 1024;
export const MAX_IMAGE_BYTES = 5 * 1024 * 1024;
export const TIMEOUT_MILLIS = 8_000;

export interface VideoPreview {
  /** The video's title, or empty when YouTube did not say. */
  readonly title: string;
  /** The channel, kept as the card's description, as on Android. */
  readonly channel: string;
  /** The picture's bytes, or null when it could not be had. */
  readonly picture: Uint8Array | null;
}

type Fetch = (input: string, init?: RequestInit) => Promise<Response>;

/**
 * Fetches what a video's card shows. Never throws: a video whose title or
 * picture could not be had still plays, so whatever came is returned.
 */
export async function fetchVideoPreview(video: string, fetchImpl: Fetch = (input, init) => fetch(input, init)): Promise<VideoPreview> {
  const watch = `https://www.youtube.com/watch?v=${encodeURIComponent(video)}`;
  let title = "";
  let channel = "";
  const json = await download(`https://www.youtube.com/oembed?format=json&url=${encodeURIComponent(watch)}`, MAX_JSON_BYTES, fetchImpl);
  if (json) {
    try {
      const found = JSON.parse(new TextDecoder().decode(json)) as unknown;
      if (typeof found === "object" && found !== null) {
        const record = found as Record<string, unknown>;
        if (typeof record.title === "string") title = record.title.trim();
        if (typeof record.author_name === "string") channel = record.author_name.trim();
      }
    } catch {
      // A video without a title still plays.
    }
  }
  const picture = await download(`https://i.ytimg.com/vi/${encodeURIComponent(video)}/hqdefault.jpg`, MAX_IMAGE_BYTES, fetchImpl);
  return { title, channel, picture: picture && looksLikeJpeg(picture) ? picture : null };
}

/** The body of a successful answer, at most `limit` bytes, or null for anything else. */
async function download(url: string, limit: number, fetchImpl: Fetch): Promise<Uint8Array | null> {
  try {
    const response = await fetchImpl(url, {
      signal: AbortSignal.timeout(TIMEOUT_MILLIS),
      credentials: "omit",
      referrerPolicy: "no-referrer",
    });
    if (!response.ok) return null;
    const declared = Number(response.headers.get("content-length") ?? "0");
    if (declared > limit) return null;
    const bytes = new Uint8Array(await response.arrayBuffer());
    return bytes.length > 0 && bytes.length <= limit ? bytes : null;
  } catch {
    return null;
  }
}

/** A JPEG starts with its marker: anything else is not the picture asked for. */
function looksLikeJpeg(bytes: Uint8Array): boolean {
  return bytes.length > 3 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff;
}

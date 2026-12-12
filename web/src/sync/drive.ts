/*
 * A `RemoteStore` in the app data folder of the person's own Google Drive,
 * as Android's `DriveStore`: a folder only Bansho (any Bansho client of the
 * same Google Cloud project, the Android app's included) can see, which
 * counts toward their Google storage. See `docs/spec/sync-format.md`.
 *
 * Names are kept whole as Drive file names; Drive's file ids are learnt from
 * the listing. Requests go to Drive's own addresses with `fetch` and carry
 * the access token and nothing else of the person's: no cookies, no referrer.
 */

import { RemoteAuthError, RemoteFullError, RemoteMissingError, RemoteOfflineError } from "./errors";
import type { DriveSpace, RemoteFile, RemoteStore } from "./remote";

export const DRIVE_API = "https://www.googleapis.com/drive/v3";
export const DRIVE_UPLOAD = "https://www.googleapis.com/upload/drive/v3";
const OCTETS = "application/octet-stream";
/** Larger files go in a resumable upload, as Drive asks. */
const SIMPLE_LIMIT = 5 * 1024 * 1024;
const RETRIES = 4;
const BACKOFF_MILLIS = 1_000;

/** Access tokens for the person's Drive, from whatever signed them in. */
export interface TokenSource {
  /** A token for Drive's app data folder. Fails with `RemoteAuthError` when the person must sign in again. */
  token(): Promise<string>;
  /** Drive refused `stale`: forget it, and give a fresh one. */
  refresh(stale: string): Promise<string>;
}

export type Fetch = (url: string, init: RequestInit) => Promise<Response>;

interface DriveRequest {
  readonly method: string;
  readonly url: string;
  readonly headers?: Record<string, string>;
  readonly body?: Uint8Array | string;
}

interface DriveResponse {
  readonly status: number;
  readonly ok: boolean;
  readonly headers: Headers;
  readonly body: Uint8Array;
}

export class DriveStore implements RemoteStore {
  /** Drive's id for each name, from the last listing and from what this store wrote since. */
  private readonly ids = new Map<string, string>();
  private token: string | null = null;

  constructor(
    private readonly tokens: TokenSource,
    private readonly fetcher: Fetch = (url, init) => fetch(url, init),
    private readonly pause: (millis: number) => Promise<void> = (millis) => new Promise((resolve) => setTimeout(resolve, millis)),
  ) {}

  async list(): Promise<RemoteFile[]> {
    const found = new Map<string, RemoteFile>();
    const learnt = new Map<string, string>();
    let page: string | null = null;
    do {
      const url =
        `${DRIVE_API}/files?spaces=appDataFolder&pageSize=1000&fields=${encode("nextPageToken,files(id,name,size)")}` +
        (page ? `&pageToken=${encode(page)}` : "");
      const json = parse((await this.call({ method: "GET", url })).body);
      for (const file of Array.isArray(json.files) ? json.files : []) {
        if (!isRecord(file) || typeof file.name !== "string" || typeof file.id !== "string") continue;
        // Drive allows two files of one name; either will do, since such files are the same.
        if (found.has(file.name)) continue;
        const size = typeof file.size === "string" ? Number(file.size) : typeof file.size === "number" ? file.size : 0;
        found.set(file.name, { name: file.name, size: Number.isFinite(size) ? size : 0 });
        learnt.set(file.name, file.id);
      }
      page = typeof json.nextPageToken === "string" ? json.nextPageToken : null;
    } while (page !== null);
    // A file written a moment ago may not be listed yet: its id is kept until the listing has it.
    for (const [name, id] of learnt) this.ids.set(name, id);
    return [...found.values()];
  }

  async read(name: string): Promise<Uint8Array> {
    const id = await this.idOf(name);
    if (!id) throw new RemoteMissingError(name);
    return (await this.call({ method: "GET", url: `${DRIVE_API}/files/${encode(id)}?alt=media` }, name)).body;
  }

  async write(name: string, bytes: Uint8Array): Promise<void> {
    const id = this.ids.get(name);
    if (id) {
      try {
        await this.call({ method: "PATCH", url: `${DRIVE_UPLOAD}/files/${encode(id)}?uploadType=media`, headers: { "Content-Type": OCTETS }, body: bytes }, name);
        return;
      } catch (failure) {
        // Removed since it was listed: make it afresh.
        if (!(failure instanceof RemoteMissingError)) throw failure;
      }
    }
    if (bytes.length <= SIMPLE_LIMIT) await this.create(name, bytes);
    else await this.resumable(name, bytes);
  }

  async delete(name: string): Promise<void> {
    let id: string | null | undefined = this.ids.get(name);
    this.ids.delete(name);
    id ??= await this.lookUp(name);
    if (!id) return;
    const response = await this.send({ method: "DELETE", url: `${DRIVE_API}/files/${encode(id)}` });
    if (!response.ok && response.status !== 404) throw failure(response);
  }

  async space(): Promise<DriveSpace | null> {
    return (await this.about()).space;
  }

  /** Who is signed in and how full their storage is: shown to the person, never stored elsewhere. */
  async about(): Promise<{ email: string | null; space: DriveSpace | null }> {
    const json = parse((await this.call({ method: "GET", url: `${DRIVE_API}/about?fields=${encode("user(emailAddress),storageQuota(limit,usage)")}` })).body);
    const user = isRecord(json.user) ? json.user : {};
    const quota = isRecord(json.storageQuota) ? json.storageQuota : {};
    const email = typeof user.emailAddress === "string" ? user.emailAddress : null;
    const used = typeof quota.usage === "string" ? Number(quota.usage) : NaN;
    const limit = typeof quota.limit === "string" ? Number(quota.limit) : NaN;
    return { email, space: Number.isFinite(used) ? { used, limit: Number.isFinite(limit) ? limit : null } : null };
  }

  // ---- Requests ------------------------------------------------------------------------------

  /** A new file, its name and bytes in one request. */
  private async create(name: string, bytes: Uint8Array): Promise<void> {
    const random = new Uint8Array(8);
    crypto.getRandomValues(random);
    const boundary = `bansho${Array.from(random, (b) => b.toString(16).padStart(2, "0")).join("")}`;
    const encoder = new TextEncoder();
    const head = encoder.encode(`--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${metadata(name)}\r\n--${boundary}\r\nContent-Type: ${OCTETS}\r\n\r\n`);
    const tail = encoder.encode(`\r\n--${boundary}--\r\n`);
    const body = new Uint8Array(head.length + bytes.length + tail.length);
    body.set(head, 0);
    body.set(bytes, head.length);
    body.set(tail, head.length + bytes.length);
    const response = await this.call({
      method: "POST",
      url: `${DRIVE_UPLOAD}/files?uploadType=multipart&fields=id`,
      headers: { "Content-Type": `multipart/related; boundary=${boundary}` },
      body,
    });
    this.remember(name, response);
  }

  /** A large file, in a resumable upload: one request to open it, one to send the bytes. */
  private async resumable(name: string, bytes: Uint8Array): Promise<void> {
    const open = await this.call({
      method: "POST",
      url: `${DRIVE_UPLOAD}/files?uploadType=resumable&fields=id`,
      headers: { "Content-Type": "application/json; charset=UTF-8", "X-Upload-Content-Type": OCTETS, "X-Upload-Content-Length": String(bytes.length) },
      body: metadata(name),
    });
    const location = open.headers.get("location");
    if (!location) throw new Error("Drive gave no upload address");
    if (!location.startsWith(`${DRIVE_UPLOAD}/`)) throw new Error("Drive gave an unexpected upload address");
    const sent = await this.call({ method: "PUT", url: location, headers: { "Content-Type": OCTETS }, body: bytes });
    this.remember(name, sent);
  }

  private remember(name: string, response: DriveResponse): void {
    const id = parse(response.body).id;
    if (typeof id !== "string") throw new Error("Drive did not say which file it made");
    this.ids.set(name, id);
  }

  private async idOf(name: string): Promise<string | null> {
    return this.ids.get(name) ?? (await this.lookUp(name));
  }

  /** Finds a file Drive did not list yet, by its name. */
  private async lookUp(name: string): Promise<string | null> {
    const query = `name = '${name.replace(/\\/g, "\\\\").replace(/'/g, "\\'")}'`;
    const url = `${DRIVE_API}/files?spaces=appDataFolder&q=${encode(query)}&fields=${encode("files(id,name)")}`;
    const json = parse((await this.call({ method: "GET", url })).body);
    const first = (Array.isArray(json.files) ? json.files : []).find((file): file is { id: string } => isRecord(file) && typeof file.id === "string");
    if (!first) return null;
    this.ids.set(name, first.id);
    return first.id;
  }

  /**
   * Sends `request` with a token, once more with a fresh token if Drive
   * refused the first, and again after a pause when Drive is busy. A missing
   * file is `RemoteMissingError` when `missing` names it.
   */
  private async call(request: DriveRequest, missing?: string): Promise<DriveResponse> {
    for (let attempt = 0; ; attempt++) {
      const response = await this.send(request);
      if (response.ok) return response;
      if (response.status === 404 && missing !== undefined) {
        this.ids.delete(missing);
        throw new RemoteMissingError(missing);
      }
      if (busy(response) && attempt < RETRIES) {
        await this.pause(BACKOFF_MILLIS * 2 ** attempt);
        continue;
      }
      throw failure(response);
    }
  }

  private async send(request: DriveRequest): Promise<DriveResponse> {
    const first = this.token ?? (this.token = await this.tokens.token());
    const response = await this.fetchWith(request, first);
    if (response.status !== 401) return response;
    const fresh = await this.tokens.refresh(first);
    this.token = fresh;
    const again = await this.fetchWith(request, fresh);
    if (again.status === 401) throw new RemoteAuthError("Google refused the sign-in");
    return again;
  }

  private async fetchWith(request: DriveRequest, token: string): Promise<DriveResponse> {
    let response: Response;
    try {
      response = await this.fetcher(request.url, {
        method: request.method,
        headers: { ...request.headers, Authorization: `Bearer ${token}` },
        ...(request.body === undefined ? {} : { body: request.body as BodyInit }),
        cache: "no-store",
        credentials: "omit",
        referrerPolicy: "no-referrer",
      });
    } catch (unreachable) {
      // fetch fails only when there is no answer at all: no connection, or the request was refused on the way.
      throw new RemoteOfflineError(unreachable instanceof Error ? unreachable.message : "Drive could not be reached");
    }
    let body: Uint8Array;
    try {
      body = new Uint8Array(await response.arrayBuffer());
    } catch (cut) {
      throw new RemoteOfflineError(cut instanceof Error ? cut.message : "the connection was cut");
    }
    return { status: response.status, ok: response.ok, headers: response.headers, body };
  }
}

function busy(response: DriveResponse): boolean {
  const why = reason(response);
  return response.status === 429 || response.status >= 500 || (response.status === 403 && (why === "rateLimitExceeded" || why === "userRateLimitExceeded"));
}

function failure(response: DriveResponse): Error {
  const why = reason(response);
  if (why === "storageQuotaExceeded") return new RemoteFullError("Google storage is full");
  if (response.status === 403 && (why === "insufficientPermissions" || why === "appNotAuthorizedToFile" || why === "insufficientFilePermissions")) {
    return new RemoteAuthError(`Bansho may no longer use this Drive (${why})`);
  }
  return new Error(`Drive answered ${response.status}${why ? ` (${why})` : ""}`);
}

/** The reason Drive gives for an error, as in `{"error": {"errors": [{"reason": ...}]}}`. */
function reason(response: DriveResponse): string | null {
  try {
    const error = parse(response.body).error;
    if (!isRecord(error)) return null;
    const first = Array.isArray(error.errors) ? error.errors.find((e): e is { reason: string } => isRecord(e) && typeof e.reason === "string") : undefined;
    if (first) return first.reason;
    return typeof error.status === "string" ? error.status : null;
  } catch {
    return null;
  }
}

function metadata(name: string): string {
  return JSON.stringify({ name, parents: ["appDataFolder"] });
}

function parse(bytes: Uint8Array): Record<string, unknown> {
  let json: unknown;
  try {
    json = JSON.parse(new TextDecoder().decode(bytes));
  } catch {
    throw new Error("Drive sent something unexpected");
  }
  if (!isRecord(json)) throw new Error("Drive sent something unexpected");
  return json;
}

function encode(text: string): string {
  return encodeURIComponent(text);
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/*
 * A stand-in for the parts of Google Drive's REST API (v3) that Bansho uses,
 * answering `fetch` calls in memory: listing the app data folder in pages,
 * looking a file up by name, reading, multipart and resumable uploads,
 * updating, deleting and `about`. It checks every request carries a token it
 * issued, and can be told to refuse in the ways Drive does.
 */

import { DRIVE_API, DRIVE_UPLOAD } from "../src/sync/drive";

interface DriveFile {
  readonly id: string;
  readonly name: string;
  bytes: Uint8Array;
}

export interface Seen {
  readonly method: string;
  readonly url: string;
  readonly headers: Record<string, string>;
  readonly credentials: RequestCredentials | undefined;
}

export class FakeDrive {
  readonly files = new Map<string, DriveFile>();
  readonly requests: Seen[] = [];
  /** Tokens it accepts. */
  readonly valid = new Set<string>(["token-1"]);
  /** How many files a listing holds per page, so paging is exercised. */
  pageSize = 3;
  /** Answers to give before the real one, by status and Drive's error reason. */
  readonly refusals: { status: number; reason: string }[] = [];
  /** When set, `fetch` fails outright, as it does with no connection. */
  offline = false;
  email = "student@gmail.com";
  private nextId = 1;
  private uploads = new Map<string, { name: string }>();

  /** The store's contents by name, for comparing with an in-memory store. */
  byName(): Map<string, Uint8Array> {
    return new Map([...this.files.values()].map((file) => [file.name, file.bytes]));
  }

  readonly fetch = async (url: string, init: RequestInit): Promise<Response> => {
    const headers = Object.fromEntries(Object.entries((init.headers ?? {}) as Record<string, string>).map(([k, v]) => [k.toLowerCase(), v]));
    this.requests.push({ method: init.method ?? "GET", url, headers, credentials: init.credentials });
    if (this.offline) throw new TypeError("Failed to fetch");
    const token = (headers.authorization ?? "").replace(/^Bearer /, "");
    if (!this.valid.has(token)) return error(401, "authError");
    const refusal = this.refusals.shift();
    if (refusal) return error(refusal.status, refusal.reason);
    const body: Uint8Array = init.body instanceof Uint8Array ? init.body : typeof init.body === "string" ? new TextEncoder().encode(init.body) : new Uint8Array();
    const { pathname, searchParams } = new URL(url);
    const method = init.method ?? "GET";
    const api = new URL(DRIVE_API).pathname;
    const upload = new URL(DRIVE_UPLOAD).pathname;

    if (method === "GET" && pathname === `${api}/about`) {
      return json({ user: { emailAddress: this.email }, storageQuota: { limit: "16106127360", usage: "1048576" } });
    }
    if (method === "GET" && pathname === `${api}/files`) {
      if (searchParams.get("spaces") !== "appDataFolder") return error(400, "badRequest");
      const query = searchParams.get("q");
      if (query) {
        const name = /^name = '(.*)'$/.exec(query)?.[1]?.replace(/\\'/g, "'").replace(/\\\\/g, "\\");
        return json({ files: [...this.files.values()].filter((f) => f.name === name).map((f) => ({ id: f.id, name: f.name })) });
      }
      const all = [...this.files.values()].sort((a, b) => (a.id < b.id ? -1 : 1));
      const start = Number(searchParams.get("pageToken") ?? "0");
      const page = all.slice(start, start + this.pageSize);
      const next = start + this.pageSize < all.length ? String(start + this.pageSize) : undefined;
      return json({ files: page.map((f) => ({ id: f.id, name: f.name, size: String(f.bytes.length) })), ...(next ? { nextPageToken: next } : {}) });
    }
    const fileMatch = new RegExp(`^${api}/files/([^/]+)$`).exec(pathname);
    if (fileMatch) {
      const file = this.files.get(fileMatch[1]!);
      if (!file) return error(404, "notFound");
      if (method === "GET" && searchParams.get("alt") === "media") return new Response(file.bytes.slice(), { status: 200 });
      if (method === "DELETE") {
        this.files.delete(file.id);
        return new Response(null, { status: 204 });
      }
    }
    if (method === "POST" && pathname === `${upload}/files` && searchParams.get("uploadType") === "multipart") {
      const boundary = /boundary=(.+)$/.exec(headers["content-type"] ?? "")?.[1];
      if (!boundary) return error(400, "badContent");
      const { meta, bytes } = splitMultipart(body, boundary);
      if (!meta.parents?.includes("appDataFolder")) return error(403, "insufficientPermissions");
      return json({ id: this.add(meta.name!, bytes) });
    }
    if (method === "POST" && pathname === `${upload}/files` && searchParams.get("uploadType") === "resumable") {
      const meta = JSON.parse(new TextDecoder().decode(body)) as { name: string };
      const session = `s${this.nextId++}`;
      this.uploads.set(session, meta);
      return new Response(null, { status: 200, headers: { Location: `${DRIVE_UPLOAD}/files?uploadType=resumable&upload_id=${session}` } });
    }
    if (method === "PUT" && pathname === `${upload}/files` && searchParams.has("upload_id")) {
      const meta = this.uploads.get(searchParams.get("upload_id")!);
      if (!meta) return error(404, "notFound");
      return json({ id: this.add(meta.name, body) });
    }
    const updateMatch = new RegExp(`^${upload}/files/([^/]+)$`).exec(pathname);
    if (method === "PATCH" && updateMatch) {
      const file = this.files.get(updateMatch[1]!);
      if (!file) return error(404, "notFound");
      file.bytes = body.slice();
      return json({ id: file.id });
    }
    return error(400, "badRequest");
  };

  private add(name: string, bytes: Uint8Array): string {
    const id = `f${String(this.nextId++).padStart(5, "0")}`;
    this.files.set(id, { id, name, bytes: bytes.slice() });
    return id;
  }
}

function json(value: unknown): Response {
  return new Response(JSON.stringify(value), { status: 200, headers: { "Content-Type": "application/json" } });
}

function error(status: number, reason: string): Response {
  return new Response(JSON.stringify({ error: { code: status, errors: [{ reason }], message: reason } }), { status });
}

/** The metadata and bytes of a `multipart/related` body, as Drive reads it, byte for byte. */
function splitMultipart(body: Uint8Array, boundary: string): { meta: { name?: string; parents?: string[] }; bytes: Uint8Array } {
  const marker = new TextEncoder().encode(`--${boundary}`);
  const find = (from: number): number => {
    for (let i = from; i + marker.length <= body.length; i++) {
      if (marker.every((b, k) => body[i + k] === b)) return i;
    }
    return -1;
  };
  const blank = (from: number): number => {
    for (let i = from; i + 3 < body.length; i++) {
      if (body[i] === 13 && body[i + 1] === 10 && body[i + 2] === 13 && body[i + 3] === 10) return i + 4;
    }
    return -1;
  };
  const first = find(0);
  const second = find(first + marker.length);
  const third = find(second + marker.length);
  const metaStart = blank(first);
  const bytesStart = blank(second);
  const meta = JSON.parse(new TextDecoder().decode(body.subarray(metaStart, second - 2))) as { name?: string; parents?: string[] };
  return { meta, bytes: body.slice(bytesStart, third - 2) };
}

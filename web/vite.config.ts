import { existsSync, readFileSync, readdirSync } from "node:fs";
import { fileURLToPath } from "node:url";
import type { Plugin } from "vite";
import { defineConfig } from "vitest/config";
import { DONATE_AT, withDonations } from "./src/site/donate";

/** Where the Android app keeps the fonts typed words are set in. The web serves the same files. */
const FONT_FOLDER = new URL("../android/app/src/main/res/font/", import.meta.url);

/**
 * Serves the fonts for typed words at `fonts/<id>.ttf`, from the Android
 * app's own copies: in development straight from that folder, in a build as
 * files beside the page. The page loads one only when words on it use it.
 */
function textFonts(): Plugin {
  const files = (): Map<string, URL> =>
    new Map(
      readdirSync(FONT_FOLDER)
        .filter((name) => /^font_[a-z0-9_]+\.ttf$/.test(name))
        .map((name) => [`${name.slice(5, -4).replaceAll("_", "-")}.ttf`, new URL(name, FONT_FOLDER)] as const),
    );
  return {
    name: "bansho-text-fonts",
    configureServer(server) {
      const fonts = files();
      server.middlewares.use("/fonts/", (request, response, next) => {
        const file = fonts.get((request.url ?? "").replace(/^\//, "").split("?")[0] ?? "");
        if (!file) return next();
        response.setHeader("Content-Type", "font/ttf");
        response.end(readFileSync(file));
      });
    },
    generateBundle() {
      for (const [name, file] of files()) {
        this.emitFile({ type: "asset", fileName: `fonts/${name}`, source: readFileSync(file) });
      }
    },
  };
}

/** Where the Android app keeps its sticker packs (AFFiNE's, under MIT). The web serves the same files. */
const STICKER_FOLDER = new URL("../android/app/src/main/assets/stickers/", import.meta.url);

/** The module the page reads the sticker shelf from: the page may never `fetch`, so the index comes in with the script. */
const STICKER_INDEX = "virtual:bansho-stickers";

/** A sticker's name, as Android's `StickerElement.isValidKey` takes it: only such a name ever becomes a file's address. */
const STICKER_KEY = /^[a-z0-9]+(-[a-z0-9]+)*\/[a-z0-9]+(-[a-z0-9]+)*$/;

interface ShelfSticker {
  id: string;
  name: string;
  /** The art's own size, from its `viewBox`, so a sticker can be placed before its drawing has loaded. */
  width: number;
  height: number;
}

interface ShelfPack {
  id: string;
  name: string;
  scale: number | null;
  tintable: boolean;
  cover: string;
  stickers: ShelfSticker[];
}

/** The size an SVG drawing is drawn at: its `viewBox`, or its `width` and `height`, as Android's `SvgArtReader` reads it. */
function artSize(svg: string): { width: number; height: number } | null {
  const tag = /<svg\b[^>]*>/.exec(svg)?.[0] ?? "";
  const attribute = (name: string): string | undefined => new RegExp(`\\s${name}="([^"]*)"`).exec(tag)?.[1];
  const box = attribute("viewBox")?.trim().split(/[\s,]+/).map(Number);
  const width = box?.[2] ?? Number(attribute("width"));
  const height = box?.[3] ?? Number(attribute("height"));
  return width > 0 && height > 0 && Number.isFinite(width) && Number.isFinite(height) ? { width, height } : null;
}

/**
 * The sticker shelf: `index.json` lists the packs and `<pack>/<sticker>.svg`
 * holds each drawing. The index becomes a module the page imports, with
 * each drawing's size, and the drawings are served at
 * `stickers/<pack>/<sticker>.svg`: in development straight from the Android
 * app's assets, in a build as files beside the page. Only a sticker the index
 * lists is ever served.
 */
function stickerShelf(): Plugin {
  const read = (): { packs: ShelfPack[]; files: Map<string, URL> } => {
    const index = JSON.parse(readFileSync(new URL("index.json", STICKER_FOLDER), "utf8")) as {
      packs: { id: string; name: string; scale?: number; tintable?: boolean; cover?: string; stickers: { id: string; name: string }[] }[];
    };
    const files = new Map<string, URL>();
    const packs = index.packs.map((pack) => ({
      id: pack.id,
      name: pack.name,
      scale: typeof pack.scale === "number" ? pack.scale : null,
      tintable: pack.tintable === true,
      cover: pack.cover ?? "",
      stickers: pack.stickers.flatMap((sticker) => {
        const key = `${pack.id}/${sticker.id}`;
        const file = new URL(`${key}.svg`, STICKER_FOLDER);
        if (!STICKER_KEY.test(key) || !existsSync(file)) return [];
        const size = artSize(readFileSync(file, "utf8"));
        if (!size) return [];
        files.set(`${key}.svg`, file);
        return [{ id: sticker.id, name: sticker.name, ...size }];
      }),
    }));
    return { packs, files };
  };
  return {
    name: "bansho-sticker-shelf",
    resolveId(id) {
      return id === STICKER_INDEX ? `\0${STICKER_INDEX}` : null;
    },
    load(id) {
      if (id !== `\0${STICKER_INDEX}`) return null;
      this.addWatchFile(fileURLToPath(new URL("index.json", STICKER_FOLDER)));
      return `export default ${JSON.stringify(read().packs)};`;
    },
    configureServer(server) {
      const { files } = read();
      server.middlewares.use("/stickers/", (request, response, next) => {
        const file = files.get((request.url ?? "").replace(/^\//, "").split("?")[0] ?? "");
        if (!file) return next();
        response.setHeader("Content-Type", "image/svg+xml");
        response.end(readFileSync(file));
      });
    },
    generateBundle() {
      for (const [name, file] of read().files) {
        this.emitFile({ type: "asset", fileName: `stickers/${name}`, source: readFileSync(file) });
      }
    },
  };
}

/** The parts of the site that ask for a donation: left out of a build until there is an address, shown in development all the same. */
function donations(): Plugin {
  let at = DONATE_AT;
  return {
    name: "bansho-donations",
    configResolved({ command }) {
      if (at === "" && command === "serve") at = "https://ko-fi.com/";
    },
    transformIndexHtml: { order: "pre", handler: (html) => withDonations(html, at) },
  };
}

/**
 * The headers `public/_headers` gives every page on Cloudflare Pages, so that
 * `npm run preview` serves the build under the same content security policy.
 */
function siteHeaders(): Record<string, string> {
  const headers: Record<string, string> = {};
  let inSiteBlock = false;
  for (const line of readFileSync(new URL("./public/_headers", import.meta.url), "utf8").split("\n")) {
    if (line.startsWith("#") || line.trim() === "") continue;
    if (!/^\s/.test(line)) {
      inSiteBlock = line.trim() === "/*";
      continue;
    }
    const colon = line.indexOf(":");
    if (inSiteBlock && colon > 0) headers[line.slice(0, colon).trim()] = line.slice(colon + 1).trim();
  }
  return headers;
}

// A static site: `npm run build` writes plain files to dist/, which any static
// host can serve. Nothing here talks to a server at run time. Three pages:
// the homepage at `/`, the app at `/app/` and the privacy page at
// `/privacy/`. Every address is from the site's root, so the fonts and
// stickers the app and the homepage share are served once, at `/fonts/` and
// `/stickers/`.
export default defineConfig({
  base: "/",
  plugins: [textFonts(), stickerShelf(), donations()],
  build: {
    outDir: "dist",
    target: "es2022",
    sourcemap: true,
    // Every browser it targets preloads modules itself: no polyfill is shipped.
    modulePreload: { polyfill: false },
    rolldownOptions: {
      input: {
        home: fileURLToPath(new URL("./index.html", import.meta.url)),
        app: fileURLToPath(new URL("./app/index.html", import.meta.url)),
        privacy: fileURLToPath(new URL("./privacy/index.html", import.meta.url)),
      },
    },
  },
  preview: {
    headers: siteHeaders(),
  },
  test: {
    include: ["test/**/*.test.ts"],
    environment: "node",
  },
});

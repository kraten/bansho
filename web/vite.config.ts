import { readFileSync, readdirSync } from "node:fs";
import type { Plugin } from "vite";
import { defineConfig } from "vitest/config";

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
// host can serve. Nothing here talks to a server at run time.
export default defineConfig({
  base: "./",
  plugins: [textFonts()],
  build: {
    outDir: "dist",
    target: "es2022",
    sourcemap: true,
    // One script, and every browser it targets preloads modules itself: no polyfill is shipped.
    modulePreload: { polyfill: false },
  },
  preview: {
    headers: siteHeaders(),
  },
  test: {
    include: ["test/**/*.test.ts"],
    environment: "node",
  },
});

import { readFileSync } from "node:fs";
import { defineConfig } from "vitest/config";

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

import { defineConfig } from "vitest/config";

// A static site: `npm run build` writes plain files to dist/, which any static
// host can serve. Nothing here talks to a server at run time.
export default defineConfig({
  base: "./",
  build: {
    outDir: "dist",
    target: "es2022",
    sourcemap: true,
  },
  test: {
    include: ["test/**/*.test.ts"],
    environment: "node",
  },
});

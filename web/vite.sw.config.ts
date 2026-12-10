import { createHash } from "node:crypto";
import { readdirSync, readFileSync } from "node:fs";
import { defineConfig } from "vite";

const outDir = "../server/internal/web/dist";

// The service worker is built after the app, so it knows the files to keep.
const files = readdirSync(outDir, { recursive: true, withFileTypes: true })
  .filter((f) => f.isFile() && f.name !== "sw.js" && !f.name.startsWith("."))
  .map((f) => `${f.parentPath}/${f.name}`)
  .sort();
const hash = createHash("sha256");
for (const f of files) hash.update(readFileSync(f));

export default defineConfig({
  publicDir: false,
  define: {
    __FILES__: JSON.stringify(files.map((f) => f.slice(outDir.length)).map((f) => (f === "/index.html" ? "/" : f))),
    __VERSION__: JSON.stringify(hash.digest("hex").slice(0, 12)),
  },
  build: {
    outDir,
    emptyOutDir: false,
    lib: { entry: "src/sw.ts", formats: ["iife"], name: "sw", fileName: () => "sw.js" },
  },
});

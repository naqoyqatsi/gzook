import { defineConfig } from "vite";

// Server for `npm run dev`. Start it with -public-url http://localhost:5173.
const server = process.env.GZOOK_DEV_SERVER ?? "http://127.0.0.1:8080";

export default defineConfig({
  build: { outDir: "../server/internal/web/dist", emptyOutDir: true, assetsInlineLimit: 0 },
  server: { proxy: { "/rpc": server, "/ws": { target: server, ws: true } } },
});

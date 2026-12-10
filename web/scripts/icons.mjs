// Renders public/icon.svg to the PNG files that phones need. Run it after
// changing the icon: node scripts/icons.mjs
import { readFileSync } from "node:fs";
import { chromium } from "playwright-core";

const svg = readFileSync("public/icon.svg", "utf8");
const badge = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 96 96"><path fill="#fff" d="M8 34h18v28H8zM32 34h32v28H32zM70 34h18v28H70z"/></svg>`;
const browser = await chromium.launch({ channel: "chrome" });
const page = await browser.newPage();
for (const [name, size, image] of [["icon-192", 192, svg], ["icon-512", 512, svg], ["apple-touch-icon", 180, svg], ["badge", 96, badge]]) {
  await page.setViewportSize({ width: size, height: size });
  await page.setContent(`<style>body{margin:0}svg{display:block;width:100vw}</style>${image}`);
  await page.screenshot({ path: `public/${name}.png`, omitBackground: true });
}
await browser.close();

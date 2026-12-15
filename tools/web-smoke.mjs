// Browser smoke test for the Kotlin/Wasm build.
//
// Usage:
//   ./gradlew :webApp:wasmJsBrowserDistribution
//   PLAYWRIGHT_CORE=<path to playwright-core/index.mjs> node tools/web-smoke.mjs [distDir] [channel]
//
// Needs `playwright-core` (any recent version) and an installed Chromium-based browser (channel
// "msedge" or "chrome"); no browser download. Exits non-zero on the first failed check.
import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import { pathToFileURL } from "node:url";

const dist = path.resolve(process.argv[2] ?? "webApp/build/dist/wasmJs/productionExecutable");
const channel = process.argv[3] ?? "msedge";
const pw = process.env.PLAYWRIGHT_CORE;
if (!pw) fail("Set PLAYWRIGHT_CORE to playwright-core's index.mjs");
if (!fs.existsSync(path.join(dist, "index.html"))) fail(`No build at ${dist}; run :webApp:wasmJsBrowserDistribution first`);

function fail(msg) {
  console.error(`SMOKE FAIL: ${msg}`);
  process.exit(1);
}

const types = { ".html": "text/html", ".js": "text/javascript", ".wasm": "application/wasm", ".css": "text/css", ".map": "application/json" };
const server = http.createServer((req, res) => {
  const p = path.join(dist, decodeURIComponent(new URL(req.url, "http://x").pathname));
  const f = fs.existsSync(p) && fs.statSync(p).isDirectory() ? path.join(p, "index.html") : p;
  if (!f.startsWith(dist) || !fs.existsSync(f)) { res.writeHead(404); return res.end(); }
  res.writeHead(200, { "Content-Type": types[path.extname(f)] ?? "application/octet-stream" });
  fs.createReadStream(f).pipe(res);
});
await new Promise((r) => server.listen(0, r));
const url = `http://localhost:${server.address().port}/`;

const { chromium } = await import(pw.startsWith("file:") ? pw : pathToFileURL(pw).href);
const browser = await chromium.launch({ channel, headless: true });
const errors = [];
try {
  const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  page.on("console", (m) => { if (m.type() === "error") errors.push(`console: ${m.text()}`); });
  page.on("pageerror", (e) => errors.push(`page: ${e.message}`));
  page.on("response", (r) => { if (r.status() >= 400) errors.push(`http ${r.status()}: ${r.url()}`); });

  await page.goto(url);
  const title = await page.title();
  if (!/simulation/i.test(title)) fail(`title does not mark a simulation: "${title}"`);
  console.log(`ok  title: ${title}`);

  await page.waitForSelector("canvas", { timeout: 20_000 });
  console.log("ok  Compose canvas mounted");

  await page.waitForTimeout(3_000);
  const a = await page.screenshot();
  await page.waitForTimeout(1_200);
  const b = await page.screenshot();
  if (a.length < 20_000) fail(`first frame looks blank (${a.length} bytes)`);
  if (Buffer.compare(a, b) === 0) fail("two frames 1.2 s apart are identical: the console is not ticking");
  console.log(`ok  rendering and ticking (${a.length} / ${b.length} byte frames differ)`);

  if (errors.length) fail(`errors during load:\n  ${errors.join("\n  ")}`);
  console.log("ok  no console, page or HTTP errors");
  console.log("SMOKE PASS");
} finally {
  await browser.close();
  server.close();
}

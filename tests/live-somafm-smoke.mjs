import { createServer } from "node:http";
import { readFile, stat } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { chromium } from "playwright";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..", "dist");
const server = createServer(async (req, res) => {
  try {
    const pathname = decodeURIComponent(new URL(req.url, "http://127.0.0.1").pathname);
    if (pathname === "/probe.html") {
      res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
      res.end("<!doctype html><html><head><title>OndaRadio live probe</title></head><body>Live probe</body></html>");
      return;
    }
    const relative = pathname.replace(/^\/+/, "") || "index.html";
    const file = path.resolve(root, relative);
    if (!file.startsWith(root + path.sep) && file !== path.join(root, "index.html")) {
      res.writeHead(403).end("Forbidden"); return;
    }
    await stat(file);
    res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
    res.end(await readFile(file));
  } catch (_) {
    res.writeHead(404).end("Not found");
  }
});
await new Promise(resolve => server.listen(4174, "127.0.0.1", resolve));
let browser;
try {
  browser = await chromium.launch({ headless: true });
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto("http://127.0.0.1:4174/probe.html", { waitUntil: "domcontentloaded" });
  const playlist = await page.evaluate(async () => {
    const response = await fetch("https://somafm.com/groovesalad.pls", { cache: "no-store" });
    if (!response.ok) throw new Error("PLS HTTP " + response.status);
    const body = await response.text();
    const match = body.match(/^File\d+=(https?:\/\/[^\r\n]+)$/mi);
    if (!match) throw new Error("La PLS no contiene una URL FileN HTTP(S) reconocible.");
    return { url: match[1].trim(), entries: (body.match(/^File\d+=/gmi) || []).length };
  });
  console.log("SomaFM PLS CORS OK; entradas:", playlist.entries, "; primer servidor:", playlist.url);
  await page.evaluate(url => {
    window.__liveStatus = "ready";
    const audio = new Audio();
    audio.preload = "none";
    audio.addEventListener("playing", () => { window.__liveStatus = "playing"; });
    audio.addEventListener("error", () => { window.__liveStatus = "error:" + (audio.error ? audio.error.code : "unknown"); });
    const button = document.createElement("button");
    button.id = "start-live";
    button.textContent = "Start real stream";
    button.addEventListener("click", () => {
      audio.src = url;
      audio.play().catch(error => { window.__liveStatus = "play-rejected:" + error.name; });
    });
    document.body.appendChild(button);
  }, playlist.url);
  await page.locator("#start-live").click();
  await page.waitForFunction(() => window.__liveStatus === "playing" || String(window.__liveStatus).startsWith("error:") || String(window.__liveStatus).startsWith("play-rejected:"), null, { timeout: 25000 });
  const status = await page.evaluate(() => window.__liveStatus);
  if (status !== "playing") throw new Error("SomaFM no llegó a estado playing: " + status);
  console.log("SomaFM live playback OK: el navegador recibió el evento playing.");
} finally {
  if (browser) await browser.close();
  await new Promise(resolve => server.close(resolve));
}

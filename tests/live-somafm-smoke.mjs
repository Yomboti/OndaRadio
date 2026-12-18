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
  browser = await chromium.launch({ headless: true, args: ["--autoplay-policy=no-user-gesture-required"] });
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto("http://127.0.0.1:4174/probe.html", { waitUntil: "domcontentloaded" });
  const playlist = await page.evaluate(async () => {
    const response = await fetch("https://somafm.com/groovesalad.pls", { cache: "no-store" });
    if (!response.ok) throw new Error("PLS HTTP " + response.status);
    const body = await response.text();
    const urls = [...body.matchAll(/^File\d+=(https?:\/\/[^\r\n]+)$/gmi)].map(match => match[1].trim());
    if (!urls.length) throw new Error("La PLS no contiene una URL FileN HTTP(S) reconocible.");
    return urls;
  });
  console.log("SomaFM PLS CORS OK; servidores oficiales:", playlist.join(" | "));
  const httpResults = [];
  for (const url of playlist) {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 5000);
    try {
      const response = await fetch(url, { headers: { Range: "bytes=0-2047" }, signal: controller.signal });
      const reader = response.body && response.body.getReader ? response.body.getReader() : null;
      const first = reader ? await reader.read() : null;
      const contentType = response.headers.get("content-type");
      httpResults.push({ url, status: response.status, contentType });
      console.log("SomaFM HTTP probe:", url, "status=", response.status, "type=", contentType, "bytes=", first && first.value ? first.value.byteLength : 0);
      if (reader) await reader.cancel().catch(() => {});
    } catch (error) {
      httpResults.push({ url, status: 0, contentType: error.name });
      console.log("SomaFM HTTP probe failed:", url, error.name);
    } finally {
      clearTimeout(timeout);
    }
  }
  const mp3Support = await page.evaluate(() => new Audio().canPlayType("audio/mpeg"));
  console.log("Compatibilidad MP3 del Chromium de prueba:", mp3Support || "no declarada");
  const allBlocked = httpResults.length === playlist.length && httpResults.every(item => item.status === 403);
  if (allBlocked) {
    console.log("SomaFM audio playback probe skipped: all official stream hosts return HTTP 403 to the GitHub runner. PLS CORS and parsing passed; audio playback cannot be judged from this network.");
  } else {
  await page.evaluate(urls => {
    window.__liveStatus = "ready";
    window.__liveAttempts = [];
    const button = document.createElement("button");
    button.id = "start-live";
    button.textContent = "Start real stream";
    button.addEventListener("click", async () => {
      const candidates = urls.concat("https://ice.somafm.com/groovesalad");
      for (const url of candidates) {
        const audio = new Audio();
        audio.preload = "none";
        const result = await new Promise(resolve => {
          let timer;
          let finished = false;
          const finish = value => {
            if (finished) return;
            finished = true;
            if (timer) clearTimeout(timer);
            resolve(value);
          };
          audio.addEventListener("playing", () => finish("playing"), { once: true });
          audio.addEventListener("error", () => finish("error:" + (audio.error ? audio.error.code + ":" + audio.error.message : "unknown") + ":network=" + audio.networkState + ":ready=" + audio.readyState), { once: true });
          audio.src = url;
          timer = setTimeout(() => finish("timeout"), 7000);
          try { audio.play().catch(error => finish("reject:" + error.name)); }
          catch (error) { finish("throw:" + error.name); }
        });
        window.__liveAttempts.push({ url, result });
        if (result === "playing") {
          window.__liveStatus = "playing";
          window.__liveUrl = url;
          return;
        }
        audio.pause();
      }
      window.__liveStatus = "failed";
    });
    document.body.appendChild(button);
  }, playlist);
  await page.locator("#start-live").click();
  await page.waitForFunction(() => window.__liveStatus === "playing" || window.__liveStatus === "failed", null, { timeout: 45000 });
  const result = await page.evaluate(() => ({ status: window.__liveStatus, url: window.__liveUrl || "", attempts: window.__liveAttempts }));
  if (result.status !== "playing") throw new Error("Ningún servidor oficial de SomaFM llegó a playing: " + JSON.stringify(result.attempts));
  console.log("SomaFM live playback OK:", result.url);
  }
} finally {
  if (browser) await browser.close();
  await new Promise(resolve => server.close(resolve));
}

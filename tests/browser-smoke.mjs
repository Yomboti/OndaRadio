import { createServer } from "node:http";
import { readFile, stat } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { chromium } from "playwright";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..", "dist");
const mime = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".webmanifest": "application/manifest+json",
  ".png": "image/png"
};
const server = createServer(async (req, res) => {
  try {
    const pathname = decodeURIComponent(new URL(req.url, "http://127.0.0.1").pathname);
    const relative = pathname.replace(/^\/+/, "") || "index.html";
    const file = path.resolve(root, relative);
    if (!file.startsWith(root + path.sep) && file !== path.join(root, "index.html")) {
      res.writeHead(403).end("Forbidden"); return;
    }
    const info = await stat(file);
    if (!info.isFile()) throw new Error("Not a file");
    const body = await readFile(file);
    res.writeHead(200, { "content-type": mime[path.extname(file)] || "application/octet-stream" });
    res.end(body);
  } catch (_) {
    res.writeHead(404).end("Not found");
  }
});
await new Promise(resolve => server.listen(4173, "127.0.0.1", resolve));

let browser;
try {
  browser = await chromium.launch({ headless: true });
  // Emula un móvil táctil cercano al tamaño de pantalla del dispositivo de referencia.
  const context = await browser.newContext({ viewport: { width: 393, height: 873 }, deviceScaleFactor: 2.75, isMobile: true, hasTouch: true });
  await context.addInitScript(() => {
    window.__mockAudioCalls = [];
    window.__mockAudioInstances = [];
    window.Audio = class {
      constructor() {
        this.paused = true; this.ended = false; this.readyState = 0;
        this.volume = 1; this.error = null; this.preload = "none";
        window.__mockAudioInstances.push(this);
      }
      set src(value) { this._src = value; }
      get src() { return this._src || ""; }
      play() {
        window.__mockAudioCalls.push(this._src || "");
        this.paused = false; this.readyState = 4;
        if (typeof this.onplaying === "function") this.onplaying();
        return Promise.resolve();
      }
      pause() {
        const wasPlaying = !this.paused;
        this.paused = true;
        if (wasPlaying && typeof this.onpause === "function") this.onpause();
      }
      removeAttribute(name) { if (name === "src") this._src = ""; }
      load() {}
    };
  });

  const station = ["one","two","three","four","five"].map((name,index)=>({
    stationuuid:"browser-smoke-"+name,
    name:"Jazz FM "+name,
    url:"https://stream.example.test/"+name+".mp3",
    url_resolved:"https://stream.example.test/"+name+".mp3",
    homepage:"https://radio.example.test/",
    favicon:"https://radio.example.test/logo.png",
    country:"United States",countrycode:"US",
    tags:"jazz music",codec:"MP3",bitrate:128,
    hls:0,lastcheckok:1,votes:100-index
  }));
  const page = await context.newPage();
  const pageErrors = [];
  page.on("pageerror", error => pageErrors.push(error.message));

  await page.route(/^https:\/\/[^/]+\.api\.radio-browser\.info\//, async route => {
    const url = new URL(route.request().url());
    if (url.pathname.endsWith("/servers")) {
      await route.fulfill({ json: [], headers: { "access-control-allow-origin": "*" } }); return;
    }
    if (url.pathname.includes("/countries")) {
      await route.fulfill({ json: [{ name: "United States", iso_3166_1: "US", stationcount: 100 }], headers: { "access-control-allow-origin": "*" } }); return;
    }
    if (url.pathname.includes("/url/")) {
      await route.fulfill({ json: { ok: false }, headers: { "access-control-allow-origin": "*" } }); return;
    }
    if (url.pathname.includes("/stations/")) {
      await route.fulfill({ json: station, headers: { "access-control-allow-origin": "*" } }); return;
    }
    await route.fulfill({ json: [], headers: { "access-control-allow-origin": "*" } });
  });
  await page.route("https://stream.example.test/**", async route => {
    if (route.request().url().endsWith("/status-json.xsl")) {
      await route.fulfill({ json: { icestats: { source: [] } }, headers: { "access-control-allow-origin": "*" } }); return;
    }
    if (route.request().method() === "OPTIONS") {
      await route.fulfill({ status: 204, headers: { "access-control-allow-origin": "*", "access-control-allow-methods": "GET, OPTIONS", "access-control-allow-headers": "Icy-Metadata" } }); return;
    }
    await route.fulfill({ status: 200, contentType: "audio/mpeg", body: "", headers: { "access-control-allow-origin": "*" } });
  });
  await page.route("https://itunes.apple.com/**", route => route.fulfill({ json: { results: [] }, headers: { "access-control-allow-origin": "*" } }));
  await page.route("https://api.deezer.com/**", route => route.fulfill({ json: { data: [] }, headers: { "access-control-allow-origin": "*" } }));
  await page.route("https://cdn.jsdelivr.net/**", route => route.fulfill({
    status: 200, contentType: "application/javascript",
    body: "window.Hls={isSupported:function(){return false;}};"
  }));

  await page.goto("http://127.0.0.1:4173/", { waitUntil: "domcontentloaded" });
  await page.waitForSelector(".st", { timeout: 15000 });
  if (await page.evaluate(() => typeof window.OndaPlaybackCoordinator?.nextVariant !== "function")) {
    throw new Error("El coordinador de reproducción no se cargó en el navegador.");
  }
  await page.locator(".st .fav").first().click();
  await page.locator(".st").first().click();
  await page.waitForFunction(() => window.__mockAudioCalls.length > 0, null, { timeout: 8000 });
  if (!(await page.locator("#sheet").evaluate(el => el.classList.contains("open")))) {
    throw new Error("Tocar una emisora no abrió el reproductor.");
  }
  if (await page.locator("#mini").evaluate(el => el.classList.contains("hide"))) {
    throw new Error("El mini reproductor no apareció al iniciar la emisora.");
  }

  // Cierra el panel superpuesto antes de seleccionar otra fila de la lista.
  const selectStation = async index => {
    if (await page.locator("#sheet").evaluate(el => el.classList.contains("open"))) {
      await page.locator("#closeSheet").click();
    }
    await page.locator(".st").nth(index).click();
    await page.waitForFunction(() => document.querySelector("#playBtn").textContent === "⏸", null, { timeout: 8000 });
  };

  // Simula una emisora que llega a reproducir y luego agota sus dos modos.
  const failCurrentStream = async () => {
    const before = await page.evaluate(() => window.__mockAudioInstances.length);
    await page.evaluate(() => {
      const a = window.__mockAudioInstances[window.__mockAudioInstances.length - 1];
      window.__staleAudioError = { element: a, callback: a.onerror };
      a.error = { code: 4 };
      if (typeof a.onerror === "function") a.onerror();
    });
    await page.waitForFunction(n => window.__mockAudioInstances.length > n, before, { timeout: 5000 });
    const released = await page.evaluate(() => {
      const a = window.__staleAudioError.element;
      return {
        paused: a.paused,
        src: a.src,
        handlersCleared: !a.onerror && !a.onplaying && !a.onwaiting && !a.onpause && !a.onabort && !a.onstalled
      };
    });
    if (!released.paused || released.src || !released.handlersCleared) {
      throw new Error("El intento fallido no liberó por completo su elemento de audio: " + JSON.stringify(released));
    }
    await page.evaluate(() => {
      const a = window.__mockAudioInstances[window.__mockAudioInstances.length - 1];
      a.error = { code: 4 };
      if (typeof a.onerror === "function") a.onerror();
    });
    await page.waitForFunction(() => document.querySelector("#playBtn").textContent === "▶", null, { timeout: 8000 });
  };

  const triggerStaleError = async () => {
    await page.evaluate(() => {
      const stale = window.__staleAudioError;
      if (stale && typeof stale.callback === "function") stale.callback();
    });
    await page.waitForFunction(() => document.querySelector("#playBtn").textContent === "⏸", null, { timeout: 3000 });
  };

  await selectStation(1);
  await failCurrentStream();
  await selectStation(2);
  await triggerStaleError();
  await selectStation(3);
  await failCurrentStream();
  await selectStation(4);
  await triggerStaleError();

  await page.locator("#closeSheet").click();
  await page.locator('#sectionTabs [data-section="favorites"]').click();
  await page.waitForFunction(() => document.querySelector("#count").textContent.includes("1 emisora"));
  await page.locator('#sectionTabs [data-section="recent"]').click();
  await page.waitForFunction(() => document.querySelector("#count").textContent.includes("5 emisoras"));
  await page.locator('#sectionTabs [data-section="explore"]').click();
  await page.waitForFunction(() => document.querySelector("#count").textContent.includes("5 emisoras"));
  await context.setOffline(true);
  await page.waitForFunction(() => document.querySelector("#networkStatus").textContent.includes("Sin conexión") && !document.querySelector("#retryBtn").hidden);
  await context.setOffline(false);
  await page.waitForFunction(() => document.querySelector("#networkStatus").textContent.includes("En línea") && !document.querySelector("#retryBtn").hidden);
  await page.locator("#retryBtn").click();
  await page.waitForFunction(() => document.querySelector("#count").textContent.includes("5 emisoras"));
  await page.evaluate(() => {
    const event = new Event("beforeinstallprompt", { cancelable: true });
    event.prompt = () => Promise.resolve();
    event.userChoice = Promise.resolve({ outcome: "accepted" });
    window.dispatchEvent(event);
  });
  if (!(await page.locator("#pwaInstallBtn").evaluate(el => !el.hidden))) {
    throw new Error("No se mostró el botón de instalación PWA al recibir beforeinstallprompt.");
  }
  await page.locator("#pwaInstallBtn").evaluate(el => el.click());
  await page.waitForFunction(() => document.querySelector("#pwaInstallBtn").hidden);
  if (pageErrors.length) throw new Error("Errores JavaScript en navegador: " + pageErrors.join(" | "));
  console.log("Browser smoke OK: carga, módulos, cambio de emisoras tras dos fallos, mini-player, Favoritos, Recientes y PWA.");
} finally {
  if (browser) await browser.close();
  await new Promise(resolve => server.close(resolve));
}

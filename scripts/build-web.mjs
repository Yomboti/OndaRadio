import { cp, mkdir, readFile, rm, stat } from "node:fs/promises";
import path from "node:path";
import vm from "node:vm";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const out = path.join(root, "dist");
const files = [
  "index.html", "app.js", "pwa-ui.js", "manifest.webmanifest", "sw.js",
  "content-policy.js", "playlist-resolver.js", "station-model.js", "catalog-query.js",
  "catalog-service.js", "radio-browser-adapter.js", "station-adapters.js",
  "state-store.js", "station-state.js", "web-playback-engine.js",
  "playback-recovery.js", "quality-policy.js", "playback-coordinator.js", "icon-192.png", "icon-512.png", "apple-touch-icon.png"
];

const html = await readFile(path.join(root, "index.html"), "utf8");
const openingScriptTags = [...html.matchAll(/<script\b[^>]*>/gi)];
const closingScriptTags = [...html.matchAll(/<\/script\s*>/gi)];
const scriptBlocks = [...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script\s*>/gi)];
if (openingScriptTags.length !== closingScriptTags.length || scriptBlocks.length !== openingScriptTags.length) {
  throw new Error("Etiquetas <script> desbalanceadas o anidadas en index.html.");
}
for (const [, attributes, body] of scriptBlocks) {
  const source = attributes.match(/\bsrc\s*=\s*["']([^"']+)["']/i);
  if (source && body.trim()) {
    throw new Error("El script externo " + source[1] + " contiene código o etiquetas anidadas; debe cerrarse antes del siguiente script.");
  }
}
const scriptSources = scriptBlocks.map(([, attributes]) => {
  const match = attributes.match(/\bsrc\s*=\s*["']([^"']+)["']/i);
  return match ? match[1] : "";
});
const requiredModuleScripts = ["content-policy.js", "playlist-resolver.js", "station-model.js", "catalog-query.js", "catalog-service.js", "radio-browser-adapter.js", "station-adapters.js", "state-store.js", "station-state.js", "web-playback-engine.js", "playback-recovery.js", "quality-policy.js", "playback-coordinator.js", "pwa-ui.js", "app.js"];
for (const source of requiredModuleScripts) {
  if (!scriptSources.includes(source)) throw new Error("Falta cargar el módulo requerido: " + source);
}
if (scriptSources.indexOf("playback-recovery.js") > scriptSources.indexOf("playback-coordinator.js")) {
  throw new Error("playback-recovery.js debe cargarse antes de playback-coordinator.js.");
}
if (scriptSources.indexOf("pwa-ui.js") > scriptSources.indexOf("app.js") || scriptSources.indexOf("playback-coordinator.js") > scriptSources.indexOf("pwa-ui.js")) {
  throw new Error("playback-coordinator.js y pwa-ui.js deben cargarse antes de app.js.");
}
const inlineScripts = [...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)]
  .filter(match => !/\bsrc\s*=/.test(match[1]))
  .map(match => match[2]);
if (!inlineScripts.length) throw new Error("No se encontraron scripts de la aplicación.");
inlineScripts.forEach((source, index) => new vm.Script(source, { filename: "index.inline-" + (index + 1) + ".js" }));

const localRefs = [...html.matchAll(/(?:src|href)=["']([^"']+)["']/gi)]
  .map(match => match[1])
  .filter(ref => !/^(?:https?:|#|data:|mailto:|tel:|\$\{)/i.test(ref));
for (const ref of localRefs) {
  const clean = ref.split(/[?#]/, 1)[0];
  if (!clean) continue;
  const info = await stat(path.join(root, clean)).catch(() => null);
  if (!info?.isFile()) throw new Error("Referencia local rota en index.html: " + ref);
}

await rm(out, { recursive: true, force: true });
await mkdir(out, { recursive: true });
for (const file of files) {
  const source = path.join(root, file);
  const info = await stat(source).catch(() => null);
  if (!info?.isFile()) throw new Error("Falta un recurso necesario para la web: " + file);
  await cp(source, path.join(out, file));
}
console.log("OndaRadio web preparada en dist/ (" + files.length + " archivos); shell, módulos externos, scripts inline y referencias locales verificados.");

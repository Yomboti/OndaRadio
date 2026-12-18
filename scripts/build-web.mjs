import { cp, mkdir, rm, stat } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const out = path.join(root, "dist");
const files = [
  "index.html",
  "manifest.webmanifest",
  "sw.js",
  "content-policy.js",
  "playlist-resolver.js",
  "station-model.js",
  "catalog-service.js",
  "radio-browser-adapter.js",
  "station-adapters.js",
  "state-store.js",
  "station-state.js",
  "web-playback-engine.js",
  "playback-recovery.js",
  "icon-192.png",
  "icon-512.png",
  "apple-touch-icon.png"
];

await rm(out, { recursive: true, force: true });
await mkdir(out, { recursive: true });
for (const file of files) {
  const source = path.join(root, file);
  const info = await stat(source).catch(() => null);
  if (!info?.isFile()) throw new Error(`Falta un recurso necesario para la web: ${file}`);
  await cp(source, path.join(out, file));
}
console.log(`OndaRadio web preparada en dist/ (${files.length} archivos).`);

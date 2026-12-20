"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const root = path.join(__dirname, "..");
const html = fs.readFileSync(path.join(root, "index.html"), "utf8");
const sw = fs.readFileSync(path.join(root, "sw.js"), "utf8");

test("Service Worker shell version advances when the web shell changes", () => {
  assert.match(sw, /const CACHE_NAME = "ondaradio-shell-v16"/);
});

test("every local JavaScript module loaded by the page is precached", () => {
  const shellMatch = sw.match(/const SHELL_URLS = \[([\s\S]*?)\];/);
  assert.ok(shellMatch, "SHELL_URLS must be declared");
  const shell = [...shellMatch[1].matchAll(/"([^"]+)"/g)].map(match => match[1]);
  const sources = [...html.matchAll(/<script\b([^>]*)>/gi)]
    .map(([, attrs]) => attrs.match(/\bsrc\s*=\s*["']([^"']+)["']/i))
    .filter(Boolean)
    .map(([, src]) => src)
    .filter(src => !/^https?:/i.test(src));
  for (const source of sources) assert.ok(shell.includes("./" + source), source + " is missing from the PWA shell");
});

test("Service Worker caches only same-origin static resources, not audio or API responses", () => {
  assert.match(sw, /if \(url\.origin !== self\.location\.origin\) return;/);
  assert.match(sw, /const staticDestination = \["script", "style", "image", "font"\]\.includes\(request\.destination\);/);
  assert.match(sw, /if \(!staticDestination\) return;/);
});

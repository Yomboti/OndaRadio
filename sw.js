/* OndaRadio PWA shell cache. Never cache radio streams or live API responses. */
"use strict";
const CACHE_NAME = "ondaradio-shell-v13";
const SHELL_URLS = ["./", "./index.html", "./manifest.webmanifest", "./content-policy.js", "./playlist-resolver.js", "./station-model.js", "./catalog-query.js", "./catalog-service.js", "./radio-browser-adapter.js", "./station-adapters.js", "./state-store.js", "./station-state.js", "./web-playback-engine.js", "./playback-recovery.js", "./quality-policy.js", "./playback-coordinator.js", "./pwa-ui.js", "./app.js", "./icon-192.png", "./icon-512.png", "./apple-touch-icon.png"];

self.addEventListener("install", event => {
  event.waitUntil(
    caches.open(CACHE_NAME)
      .then(cache => cache.addAll(SHELL_URLS))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener("activate", event => {
  event.waitUntil(
    caches.keys()
      .then(keys => Promise.all(keys.filter(key => key.startsWith("ondaradio-shell-") && key !== CACHE_NAME)
        .map(key => caches.delete(key))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener("fetch", event => {
  const request = event.request;
  if (request.method !== "GET") return;

  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;

  if (request.mode === "navigate") {
    event.respondWith(
      fetch(request).then(response => {
        if (response && response.ok) {
          const copy = response.clone();
          caches.open(CACHE_NAME).then(cache => cache.put("./index.html", copy));
        }
        return response;
      }).catch(async () => (await caches.match("./index.html")) || Response.error())
    );
    return;
  }

  // Only cache static assets. Audio/media, streams, and JSON API responses bypass SW.
  const staticDestination = ["script", "style", "image", "font"].includes(request.destination);
  if (!staticDestination) return;

  /* Paso48-web v13: scripts desde la RED primero (un app.js viejo en cache dejaba el log
     de Diagnostico sin registrar: el HTML nuevo se veia pero el JS era el anterior).
     Si la red falla, se usa la copia en cache. */
  event.respondWith(
    fetch(request).then(response => {
      if (response && response.ok && response.type === "basic") {
        const copy = response.clone();
        caches.open(CACHE_NAME).then(cache => cache.put(request, copy));
      }
      return response;
    }).catch(async () => (await caches.match(request)) || Response.error())
    })
  );
});

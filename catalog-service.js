(function(root) {
  "use strict";

  async function loadCatalog(options) {
    const opts = options || {};
    if (typeof opts.fetchPrimary !== "function") {
      throw new TypeError("fetchPrimary es obligatorio");
    }
    const normalize = opts.normalizeStation ||
      (root.OndaStationModel && root.OndaStationModel.normalizeStation);
    const isAllowed = opts.isAllowed ||
      (root.OndaStationModel && root.OndaStationModel.isPlayableStation);
    if (typeof normalize !== "function" || typeof isAllowed !== "function") {
      throw new Error("El modelo de emisoras no está disponible");
    }

    const attempts = Math.max(1, Number(opts.attempts) || 3);
    const delay = typeof opts.delay === "function"
      ? opts.delay
      : ms => new Promise(resolve => setTimeout(resolve, ms));
    let data = null;
    let lastError = null;

    for (let attempt = 0; attempt < attempts && !data; attempt++) {
      try {
        data = await opts.fetchPrimary(attempt);
      } catch (error) {
        lastError = error;
        if (attempt + 1 < attempts) {
          if (typeof opts.onRetry === "function") opts.onRetry(attempt + 1);
          await delay(Number(opts.retryDelayMs) || 2500);
        }
      }
    }

    if (data) {
      const stations = (Array.isArray(data) ? data : [])
        .map(normalize)
        .filter(station => station &&
          station.streamUrl &&
          station.lastcheckok === 1 &&
          isAllowed(station));
      return { source: "radio-browser", stations, error: null };
    }

    if (typeof opts.fetchFallback === "function") {
      try {
        const fallback = await opts.fetchFallback();
        const stations = (Array.isArray(fallback) ? fallback : [])
          .map(normalize)
          .filter(station => station && station.streamUrl && isAllowed(station));
        if (stations.length) {
          return { source: "fallback", stations, error: lastError };
        }
      } catch (fallbackError) {
        if (!lastError) lastError = fallbackError;
      }
    }

    throw lastError || new Error("No hay emisoras disponibles");
  }

  const api = { loadCatalog };
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  root.OndaCatalogService = api;
})(typeof globalThis !== "undefined" ? globalThis : this);

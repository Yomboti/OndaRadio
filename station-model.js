(function(root) {
  "use strict";

  function text(value) {
    return String(value == null ? "" : value).trim();
  }

  function safeWebUrl(value) {
    const candidate = text(value);
    try {
      const parsed = new URL(candidate);
      return parsed.protocol === "http:" || parsed.protocol === "https:" ? parsed.href : "";
    } catch (_) {
      return "";
    }
  }

  function normalizeStation(input) {
    if (!input || typeof input !== "object") return null;

    const station = Object.assign({}, input);
    const url = text(input.url);
    const resolved = text(input.url_resolved) || url;
    const streamUrl = resolved || url;
    const id = text(input.stationuuid || input.id) ||
      (streamUrl ? "url-" + streamUrl : "");

    station.stationuuid = id;
    station.name = text(input.name) || "Emisora sin nombre";
    station.url = url || resolved;
    station.url_resolved = resolved || url;
    station.streamUrl = streamUrl;
    station.homepage = safeWebUrl(input.homepage);
    station.favicon = safeWebUrl(input.favicon);
    station.tags = text(input.tags || input.genre);
    station.country = text(input.country);
    station.countrycode = text(input.countrycode || input.country_code).toUpperCase();
    station.language = text(input.language);
    station.codec = text(input.codec).toUpperCase();
    station.bitrate = Math.max(0, Number(input.bitrate) || 0);
    station.hls = input.hls === true || Number(input.hls) === 1 ? 1 : 0;
    station.source = text(input.source || input.altSource) ||
      (id.startsWith("laut-") ? "laut.fm" :
       id.startsWith("soma-") ? "SomaFM" :
       id.startsWith("url-") ? "direct" : "Radio Browser");
    return station;
  }

  function qualityKey(input) {
    const station = normalizeStation(input);
    if (!station) return "";
    const url = station.streamUrl || station.url || "";
    const match = url.match(/-(\\d+)-(mp3|aac)(?:$|[/?#])/i);
    const codec = (match ? match[2] : station.codec).toUpperCase().replace("AAC+", "AAC");
    const bitrate = match ? Number(match[1]) : station.bitrate;
    if (!codec && !bitrate && !station.hls) return "url:" + url.toLowerCase();
    return [codec || "unknown", bitrate || 0, station.hls ? "hls" : "direct"].join("|");
  }

  function isPlayableStation(input) {
    const station = normalizeStation(input);
    if (!station || !/^https?:\/\//i.test(station.streamUrl)) return false;
    const policy = root.OndaContentPolicy;
    return !!(policy && typeof policy.isAllowedMusicStation === "function" &&
      policy.isAllowedMusicStation(station));
  }

  const api = { normalizeStation, qualityKey, isPlayableStation };
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  root.OndaStationModel = api;
})(typeof globalThis !== "undefined" ? globalThis : this);

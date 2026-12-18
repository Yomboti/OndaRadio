(function(root) {
  "use strict";

  function parsePlaylistText(text, baseUrl) {
    const source = String(text == null ? "" : text);
    const base = String(baseUrl || "");
    const plsFiles = [];
    const plsPattern = /^File(\d+)\s*=\s*(.+)$/gim;
    let match;
    while ((match = plsPattern.exec(source)) !== null) {
      const index = Number(match[1]);
      const titleMatch = source.match(new RegExp("^Title" + index + "\\s*=\\s*(.+)$", "im"));
      plsFiles.push({ index, rawUrl: match[2].trim(), title: titleMatch ? titleMatch[1].trim() : "" });
    }
    if (plsFiles.length) {
      plsFiles.sort((a,b) => a.index - b.index);
      return plsFiles.map(item => toEntry(item.rawUrl, item.title, base)).filter(Boolean);
    }

    const lines = source.split(/\r?\n/);
    const entries = [];
    let pendingTitle = "";
    for (const line of lines) {
      const value = line.trim();
      if (!value) continue;
      if (/^#EXTINF:/i.test(value)) {
        const comma = value.indexOf(",");
        pendingTitle = comma >= 0 ? value.slice(comma + 1).trim() : "";
        continue;
      }
      if (value.startsWith("#")) continue;
      if (/^https?:\/\//i.test(value) || !/^[a-z][a-z0-9+.-]*:/i.test(value)) {
        const entry = toEntry(value, pendingTitle, base);
        if (entry) entries.push(entry);
      }
      pendingTitle = "";
    }
    return entries;
  }

  function toEntry(rawUrl, title, baseUrl) {
    try {
      if (!rawUrl || /\\s/.test(rawUrl)) return null;
      const url = new URL(rawUrl, baseUrl).href;
      if (!/^https?:/i.test(url)) return null;
      return { url, title: title || "" };
    } catch (_) {
      return null;
    }
  }

  function isPlaylistUrl(value) {
    return /\.(?:pls|m3u)(?:$|[?#])/i.test(String(value || ""));
  }

  function isHlsManifest(value) {
    return /\.m3u8(?:$|[?#])/i.test(String(value || ""));
  }

  const api = { parsePlaylistText, isPlaylistUrl, isHlsManifest };
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  root.OndaPlaylistResolver = api;
})(typeof globalThis !== "undefined" ? globalThis : this);

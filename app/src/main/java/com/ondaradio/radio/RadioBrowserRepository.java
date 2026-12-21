package com.ondaradio.radio;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;


/**
 * MPDServersRepository (clon del de RadioDroid): pide /json/servers, clasifica
 * espejos vivos/muertos, los cachea en SharedPreferences y siempre cae a de1.
 * La cascada por cantidad se mantiene: Radio Browser -> laut.fm -> SomaFM.
 */
public class RadioBrowserRepository {

    // Paso50: solo estos 26 paises (seleccion del usuario, 2026-12-19); el resto se elimina de la lista.
    private static final java.util.Set<String> KEEP_COUNTRIES = new java.util.HashSet<>(java.util.Arrays.asList(
            "The United States Of America", "Germany", "France", "Brazil",
            "The Russian Federation", "The United Kingdom Of Great Britain And Northern Ireland",
            "Mexico", "Spain", "Canada", "Colombia", "Argentina", "Chile", "Belgium", "Peru",
            "Bolivarian Republic Of Venezuela", "Uruguay", "The Dominican Republic", "Bolivia",
            "Paraguay", "Honduras", "El Salvador", "Guatemala", "Panama", "Nicaragua",
            "Costa Rica", "Puerto Rico"));
    private static final java.util.Set<String> KEEP_CODES = new java.util.HashSet<>(java.util.Arrays.asList(
            "US", "DE", "FR", "BR", "RU", "GB", "MX", "ES", "CA", "CO", "AR", "CL", "BE",
            "PE", "VE", "UY", "DO", "BO", "PY", "HN", "SV", "GT", "PA", "NI", "CR", "PR"));

    public static boolean keepCountry(Station s) {
        if (s == null) return false;
        String code = s.countryCode == null ? "" : s.countryCode.trim().toUpperCase(java.util.Locale.ROOT);
        if (!code.isEmpty()) return KEEP_CODES.contains(code);
        String c = s.country == null ? "" : s.country.trim();
        if (c.isEmpty()) return false;
        if (KEEP_COUNTRIES.contains(c)) return true;
        // SomaFM queda como "EEUU (SomaFM)": es de EEUU, pais guardado.
        if (c.toLowerCase(java.util.Locale.ROOT).startsWith("eeuu")) return true;
        // laut.fm usa location libre: aceptar si menciona un pais guardado.
        String low = c.toLowerCase(java.util.Locale.ROOT);
        for (String k : KEEP_COUNTRIES) {
            if (low.contains(k.toLowerCase(java.util.Locale.ROOT))) return true;
        }
        return false;
    }

    private static final java.util.Set<String> failedHosts = java.util.Collections.synchronizedSet(new java.util.HashSet<>()); /* Paso69 */

    private static final String[] FALLBACK = {
            "https://de1.api.radio-browser.info/json",
            "https://de2.api.radio-browser.info/json",
            "https://all.api.radio-browser.info/json"
    };
    private static final long ALIVE_REFRESH_MS = 15 * 60 * 1000L;

    private final SharedPreferences prefs;

    private List<String> alive = new ArrayList<>();
    private String base = FALLBACK[0];

    public interface Callback<T> {
        void onResult(T value);
        void onError(Exception e);
    }

    public RadioBrowserRepository(SharedPreferences prefs) {
        this.prefs = prefs;
        restore();
    }

    private void restore() {
        try {
            String saved = prefs.getString("mpd36", null);
            if (saved != null) {
                JSONObject o = new JSONObject(saved);
                JSONArray a = o.optJSONArray("alive");
                if (a != null) {
                    for (int i = 0; i < a.length(); i++) alive.add(a.optString(i));
                }
                if (!alive.isEmpty()) base = alive.get(0);
            }
        } catch (Exception ignored) {
        }
    }

    public String base() {
        return base;
    }

    public void refreshMirrors() {
        Thread t = new Thread(() -> {
            try {
                String text = getText(FALLBACK[0] + "/servers");
                if (text == null) return;
                JSONArray arr = new JSONArray(text);
                List<String> live = new ArrayList<>();
                List<String> dead = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String url = o.optString("url", "");
                    if (url.startsWith("http")) {
                        // sondeo rapido: /stats responde 200 si el espejo vive
                        try {
                            if (ping(url)) live.add(url); else dead.add(url);
                        } catch (Exception e) {
                            dead.add(url);
                        }
                    }
                }
                if (!live.isEmpty()) {
                    alive = live;
                    base = live.get(0);
                    try {
                        JSONObject o = new JSONObject();
                        o.put("alive", new JSONArray(live));
                        o.put("dead", new JSONArray(dead));
                        o.put("at", System.currentTimeMillis());
                        prefs.edit().putString("mpd36", o.toString()).apply();
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception ignored) {
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private boolean ping(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url + "/stats").openConnection();
        c.setConnectTimeout(4000);
        c.setReadTimeout(6000);
        c.setRequestProperty("User-Agent", "OndaRadio/1.0");
        try {
            int code = c.getResponseCode();
            return code >= 200 && code < 300;
        } finally { c.disconnect(); }
    }

    public String getText(String url) {
        return getText(url, null);
    }

    public String getText(String url, AtomicReference<Object> activeCall) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", "OndaRadio/1.0");
            c.setRequestProperty("Accept", "application/json");
            if (activeCall != null) {
                activeCall.set(c);
                if (Thread.currentThread().isInterrupted()) c.disconnect();
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            return sb.toString();
        } catch (Exception e) {
            /* Paso69: el poll de cancion (cada 20s) inundaba el diagnostico con
               el stack completo por cada fallo DNS/red. Ahora: hostname fallido
               anotado UNA vez y solo el nombre de la excepcion, sin stack. */
            if (!(e instanceof java.io.InterruptedIOException)) {
                String host = "";
                try { host = new java.net.URL(url).getHost(); } catch (Exception ignored) {}
                boolean firstFail = failedHosts.add(host);
                if (firstFail) {
                    CrashDiagnostics.record("network.getText.error", "host=" + host + " ex=" + e.getClass().getSimpleName());
                }
            }
            return null;
        } finally {
            if (activeCall != null && c != null) activeCall.compareAndSet(c, null);
            if (c != null) c.disconnect();
        }
    }

    public String getTextFromStream(URL url) {
        try {
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", "OndaRadio/1.0");
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Busca estaciones: primero Radio Browser (con reintentos entre espejos),
     * y si todo falla, laut.fm y SomaFM (misma cascada que la web, Paso 28).
     */
    public void searchStations(String query, String tag, String country, int limit, Callback<List<Station>> cb) {
        Thread t = new Thread(() -> {
            List<Station> result = searchRadioBrowser(query, tag, country, limit);
            if (result == null || result.isEmpty()) {
                List<Station> alt = searchAlt(query);
                if (alt != null && !alt.isEmpty()) result = alt;
            }
            if (result == null) result = new ArrayList<>();
            final List<Station> fin = result;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> cb.onResult(fin));
        });
        t.setDaemon(true);
        t.start();
    }

    private List<Station> searchRadioBrowser(String query, String tag, String country, int limit) {
        StringBuilder qs = new StringBuilder();
        qs.append("/stations/search?hidebroken=true&limit=").append(Math.max(20, limit));
        qs.append("&order=clickcount&reverse=true");
        if (query != null && !query.trim().isEmpty()) qs.append("&name=").append(java.net.URLEncoder.encode(query.trim(), StandardCharsets.UTF_8));
        if (tag != null && !tag.isEmpty()) qs.append("&tag=").append(java.net.URLEncoder.encode(tag, StandardCharsets.UTF_8));
        if (country != null && !country.isEmpty()) qs.append("&country=").append(java.net.URLEncoder.encode(country, StandardCharsets.UTF_8));
        String path = qs.toString();

        List<String> candidates = new ArrayList<>();
        candidates.add(base);
        for (String f : FALLBACK) if (!candidates.contains(f)) candidates.add(f);
        for (String aliveUrl : alive) if (!candidates.contains(aliveUrl)) candidates.add(aliveUrl);

        Exception last = null;
        for (int round = 0; round < 2; round++) {
            for (String b : candidates) {
                String text = getText(b + path);
                if (text != null) {
                    try {
                        JSONArray arr = new JSONArray(text);
                        List<Station> list = Station.fromJsonArray(arr);
                        { int w=0; for (int i2=0;i2<list.size();i2++) if (keepCountry(list.get(i2))) list.set(w++, list.get(i2)); while (list.size()>w) list.remove(list.size()-1); } // Paso50
                        if (!list.isEmpty()) {
                            base = b;
                            return list;
                        }
                    } catch (Exception e) {
                        last = e;
                    }
                }
            }
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
            }
        }
        if (last != null) android.util.Log.w("OndaRadio", "RB search failed: " + last);
        return null;
    }

    private List<Station> searchAlt(String query) {
        String needle = query == null ? "" : query.trim().toLowerCase();
        List<Station> out = new ArrayList<>();
        // 2) laut.fm (17.162 estaciones)
        try {
            String text = getText("https://api.laut.fm/stations");
            if (text != null) {
                JSONArray arr = new JSONArray(text);
                int added = 0;
                for (int i = 0; i < arr.length() && added < 120; i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null || !o.optBoolean("active", false)) continue;
                    String stream = o.optString("stream_url", "");
                    String name = o.optString("display_name", o.optString("name", "Radio"));
                    String genres = joinJsonStrings(o.optJSONArray("genres"));
                    String loc = o.optString("location", "");
                    String hay = (name + " " + genres + " " + loc).toLowerCase();
                    if (!needle.isEmpty() && !hay.contains(needle)) continue;
                    Station s = new Station();
                    s.uuid = "laut-" + o.optString("name", "");
                    s.name = name;
                    s.url = stream;
                    s.tags = (genres + " music " + loc).toLowerCase();
                    s.country = loc;
                    JSONObject imgs = o.optJSONObject("images");
                    s.favicon = imgs != null ? imgs.optString("station_120x120", "") : "";
                    s.codec = "MP3";
                    s.bitrate = 128;
                    if (s.isMusic() && keepCountry(s)) { // Paso50
                        out.add(s);
                        added++;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        // 3) SomaFM (51 canales) — playlist oficial .pls, el resolvedor interno la abre
        try {
            String text = getText("https://somafm.com/channels.json");
            if (text != null) {
                JSONObject root = new JSONObject(text);
                JSONArray chans = root.optJSONArray("channels");
                if (chans != null) {
                    for (int i = 0; i < chans.length(); i++) {
                        JSONObject c = chans.optJSONObject(i);
                        if (c == null) continue;
                        String id = c.optString("id", "");
                        if (id.isEmpty()) continue;
                        String title = c.optString("title", id);
                        if (!needle.isEmpty() && !title.toLowerCase().contains(needle)) continue;
                        JSONArray pls = c.optJSONArray("playlists");
                        String plsUrl = "";
                        String fmt = "MP3";
                        if (pls != null && pls.length() > 0) {
                            // preferir playlist mp3 si existe (como la web)
                            for (int j = 0; j < pls.length(); j++) {
                                JSONObject pl = pls.optJSONObject(j);
                                if (pl != null && pl.optString("format", "").equalsIgnoreCase("mp3")) {
                                    plsUrl = pl.optString("url", "");
                                    fmt = "MP3";
                                    break;
                                }
                            }
                            if (plsUrl.isEmpty()) {
                                JSONObject pl = pls.optJSONObject(0);
                                if (pl != null) {
                                    plsUrl = pl.optString("url", "");
                                    fmt = pl.optString("format", "MP3").toUpperCase();
                                }
                            }
                        }
                        if (plsUrl.isEmpty()) continue;
                        Station s = new Station();
                        s.uuid = "soma-" + id;
                        s.name = title;
                        s.url = plsUrl;
                        s.homepage = "https://somafm.com/" + id + "/";
                        s.favicon = c.optString("image", c.optString("largeimage", ""));
                        s.tags = (c.optString("genre", "") + " " + c.optString("description", "")).toLowerCase();
                        s.country = "EEUU (SomaFM)";
                        s.countryCode = "US";
                        s.codec = fmt.replace("AACP", "AAC");
                        s.bitrate = plsUrl.contains("256") ? 256 : 128;
                        if (s.isMusic() && keepCountry(s)) out.add(s); // Paso50: US guardado
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private String joinJsonStrings(JSONArray arr) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            if (i > 0) sb.append(",");
            sb.append(arr.optString(i, ""));
        }
        return sb.toString();
    }

    /** Resuelve una playlist (.pls/.m3u/.m3u8) hasta la senal real (mecanica AIMP/ Paso33). */
    public static class Resolved {
        public String url;
        public List<String> alternates = new ArrayList<>();
    }

    public Resolved resolveStreamUrl(String raw) {
        return resolveStreamUrl(raw, 0);
    }

    private Resolved resolveStreamUrl(String raw, int depth) {
        if (raw == null || depth > 3) return null;
        boolean looksPl = raw.matches("(?i).*\\.(pls|m3u8?)([?#].*)?$");
        String text = null;
        if (looksPl || raw.contains(".pls") || raw.contains(".m3u")) {
            text = getTextFromStream(safeUrl(raw));
            if (text == null) {
                Resolved r = new Resolved();
                r.url = raw;
                return r;
            }
        } else {
            Resolved r = new Resolved();
            r.url = raw;
            return r;
        }
        List<String> items = parsePlaylistText(text, raw);
        if (items.isEmpty()) {
            Resolved r = new Resolved();
            r.url = raw;
            return r;
        }
        String first = items.get(0);
        if (first.matches("(?i).*\\.(pls|m3u8?)([?#].*)?$")) {
            Resolved sub = resolveStreamUrl(first, depth + 1);
            if (sub != null) {
                if (items.size() > 1) sub.alternates.addAll(items.subList(1, items.size()));
                return sub;
            }
        }
        Resolved r = new Resolved();
        r.url = first;
        if (items.size() > 1) r.alternates.addAll(items.subList(1, items.size()));
        return r;
    }

    private URL safeUrl(String s) {
        try {
            return new URL(s);
        } catch (Exception e) {
            return null;
        }
    }

    private List<String> parsePlaylistText(String txt, String base) {
        List<String> out = new ArrayList<>();
        if (txt == null) return out;
        String[] lines = txt.split("\\r?\\n");
        boolean sawFile = false;
        for (String line : lines) {
            String l = line.trim();
            if (l.matches("(?i)File\\d+\\s*=\\s*.+")) {
                sawFile = true;
                String u = l.substring(l.indexOf('=') + 1).trim();
                String abs = absolutize(u, base);
                if (abs != null) out.add(abs);
            }
        }
        if (sawFile) return out;
        for (String line : lines) {
            String l = line.trim();
            if (l.startsWith("http://") || l.startsWith("https://")) {
                String abs = absolutize(l, base);
                if (abs != null) out.add(abs);
            }
        }
        return out;
    }

    private String absolutize(String u, String base) {
        try {
            return new URL(new URL(base), u).toString();
        } catch (Exception e) {
            return u;
        }
    }
}

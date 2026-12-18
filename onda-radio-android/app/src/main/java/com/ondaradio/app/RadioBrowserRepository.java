package com.ondaradio.app;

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

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * MPDServersRepository (clon del de RadioDroid): pide /json/servers, clasifica
 * espejos vivos/muertos, los cachea en SharedPreferences y siempre cae a de1.
 * La cascada por cantidad se mantiene: Radio Browser -> laut.fm -> SomaFM.
 */
public class RadioBrowserRepository {

    private static final String[] FALLBACK = {
            "https://de1.api.radio-browser.info/json",
            "https://de2.api.radio-browser.info/json",
            "https://all.api.radio-browser.info/json"
    };
    private static final long ALIVE_REFRESH_MS = 15 * 60 * 1000L;

    private final SharedPreferences prefs;
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build();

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
        Request req = new Request.Builder().url(url + "/stats").header("User-Agent", "OndaRadio/1.0").build();
        try (Response r = http.newCall(req).execute()) {
            return r.isSuccessful();
        }
    }

    public String getText(String url) {
        try {
            Request req = new Request.Builder().url(url).header("User-Agent", "OndaRadio/1.0").build();
            try (Response r = http.newCall(req).execute()) {
                if (!r.isSuccessful() || r.body() == null) return null;
                return r.body().string();
            }
        } catch (Exception e) {
            return null;
        }
    }

    public String getTextFromStream(URL url) {
        HttpURLConnection connection = null;
        try {
            if (url == null) return null;
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(12000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "OndaRadio/1.0");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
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
                List<Station> alt = searchAlt(query, tag, country);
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

    private List<Station> searchAlt(String query, String tag, String country) {
        String needle = query == null ? "" : query.trim().toLowerCase();
        String genreNeedle = tag == null ? "" : tag.trim().toLowerCase();
        String countryNeedle = country == null ? "" : country.trim().toLowerCase();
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
                    if (!genreNeedle.isEmpty() && !genres.toLowerCase().contains(genreNeedle)) continue;
                    if (!countryNeedle.isEmpty() && !loc.toLowerCase().contains(countryNeedle)) continue;
                    Station s = new Station();
                    s.uuid = "laut-" + o.optString("name", "");
                    s.name = name;
                    s.url = stream;
                    s.tags = genres.toLowerCase();
                    s.country = loc;
                    JSONObject imgs = o.optJSONObject("images");
                    s.favicon = imgs != null ? imgs.optString("station_120x120", "") : "";
                    s.codec = "MP3";
                    s.bitrate = 128;
                    if (s.isMusic()) {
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
                        String somaGenres = c.optString("genre", "");
                        String somaDescription = c.optString("description", "");
                        String somaHay = (title + " " + somaGenres + " " + somaDescription).toLowerCase();
                        if (!needle.isEmpty() && !somaHay.contains(needle)) continue;
                        String somaGenreHay = (somaGenres + " " + somaDescription).toLowerCase();
                        if (!genreNeedle.isEmpty() && !somaGenreHay.contains(genreNeedle)) continue;
                        if (!countryNeedle.isEmpty() && !("us".equals(countryNeedle) || "usa".equals(countryNeedle)
                                || "united states".equals(countryNeedle) || "united states of america".equals(countryNeedle)
                                || "estados unidos".equals(countryNeedle) || "eeuu".equals(countryNeedle))) continue;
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
                        if (s.isMusic()) out.add(s);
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
        boolean looksPl = raw.matches("(?i).*\\.(pls|m3u)([?#].*)?$");
        String text = null;
        if (looksPl) {
            text = getTextFromStream(safeUrl(raw));
            if (text == null) return null;
        } else {
            Resolved r = new Resolved();
            r.url = raw;
            return r;
        }
        List<String> items = parsePlaylistText(text, raw);
        if (items.isEmpty()) return null;
        String first = items.get(0);
        if (first.matches("(?i).*\\.(pls|m3u)([?#].*)?$")) {
            Resolved sub = resolveStreamUrl(first, depth + 1);
            if (sub == null) return null;
            if (items.size() > 1) sub.alternates.addAll(items.subList(1, items.size()));
            return sub;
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

    static List<String> parsePlaylistText(String txt, String base) {
        List<String> out = new ArrayList<>();
        if (txt == null || base == null) return out;
        java.util.TreeMap<Integer, String> plsFiles = new java.util.TreeMap<>();
        String[] lines = txt.split("\n");
        for (String line : lines) {
            String value = line.trim();
            if (!value.regionMatches(true, 0, "File", 0, 4)) continue;
            int equals = value.indexOf('=');
            if (equals <= 4) continue;
            String indexText = value.substring(4, equals).trim();
            if (!indexText.matches("[0-9]+")) continue;
            try {
                plsFiles.put(Integer.parseInt(indexText), value.substring(equals + 1).trim());
            } catch (NumberFormatException ignored) {}
        }
        if (!plsFiles.isEmpty()) {
            for (String value : plsFiles.values()) {
                String absolute = absolutize(value, base);
                if (absolute != null) out.add(absolute);
            }
            return out;
        }

        for (String line : lines) {
            String value = line.trim();
            if (value.isEmpty() || value.startsWith("#") || hasWhitespace(value)) continue;
            int colon = value.indexOf(':');
            boolean http = value.regionMatches(true, 0, "http://", 0, 7)
                    || value.regionMatches(true, 0, "https://", 0, 8);
            if (colon > 0 && !http) continue;
            String absolute = absolutize(value, base);
            if (absolute != null) out.add(absolute);
        }
        return out;
    }

    private static boolean hasWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) return true;
        }
        return false;
    }

    static String absolutize(String value, String base) {
        try {
            if (value == null || value.trim().isEmpty() || hasWhitespace(value)) return null;
            URL resolved = new URL(new URL(base), value.trim());
            String protocol = resolved.getProtocol();
            if (!"http".equalsIgnoreCase(protocol) && !"https".equalsIgnoreCase(protocol)) return null;
            return resolved.toString();
        } catch (Exception ignored) {
            return null;
        }
    }

}

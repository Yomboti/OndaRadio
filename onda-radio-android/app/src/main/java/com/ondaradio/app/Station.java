package com.ondaradio.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Una emisora tal como la entrega Radio Browser (mismos campos que la web). */
public class Station {
    public String uuid = "";
    public String name = "";
    public String url = "";
    public String homepage = "";
    public String favicon = "";
    public String tags = "";
    public String country = "";
    public String countryCode = "";
    public String codec = "";
    public int bitrate = 0;
    public int hls = 0;
    public int votes = 0;

    public String effectiveUrl() {
        return url != null ? url : "";
    }

    public boolean isMusic() {
        return ContentPolicy.isAllowedMusicStation(name, tags, "", homepage);
    }

    public static List<Station> fromJsonArray(JSONArray arr) {
        List<Station> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            try {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Station s = new Station();
                s.uuid = o.optString("stationuuid", "");
                s.name = o.optString("name", "Radio");
                s.url = o.optString("url_resolved", "");
                if (s.url == null || s.url.isEmpty()) s.url = o.optString("url", "");
                if (s.url == null || s.url.isEmpty()) continue;
                s.homepage = o.optString("homepage", "");
                s.favicon = o.optString("favicon", "");
                s.tags = o.optString("tags", "");
                s.country = o.optString("country", "");
                s.countryCode = o.optString("countrycode", "");
                s.codec = o.optString("codec", "");
                s.bitrate = o.optInt("bitrate", 0);
                s.hls = o.optInt("hls", 0);
                s.votes = o.optInt("votes", 0);
                if (!s.isMusic()) continue;
                out.add(s);
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    /** Pide /json/url/<uuid> : el enlace real resuelto por el servidor (GetRealLink de RadioDroid). */
    public static String fetchRealLink(String base, String uuid) {
        if (uuid == null || uuid.isEmpty() || uuid.startsWith("laut-") || uuid.startsWith("soma-")) return null;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(base + "/url/" + uuid).openConnection();
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(6000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "OndaRadio/1.0");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            JSONObject o = new JSONObject(sb.toString());
            String u = o.optString("url", "");
            return u.isEmpty() ? null : u;
        } catch (Exception e) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}

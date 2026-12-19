package com.ondaradio.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Sondeo HTTP de respaldo para emisoras cuyo servidor expone una API o status endpoint.
 * El propietario es PlaybackService, no la Activity.
 */
public final class StationMetadataPoller {
    public interface Listener {
        void onSong(String title, String source);
    }

    private final Station station;
    private final Listener listener;
    private volatile boolean stopped;
    private Thread worker;

    public StationMetadataPoller(Station station, Listener listener) {
        this.station = station;
        this.listener = listener;
    }

    public synchronized void start() {
        if (worker != null || stopped || station == null || station.effectiveUrl().isEmpty()) return;
        worker = new Thread(this::runLoop, "station-metadata-poll");
        worker.setDaemon(true);
        worker.start();
    }

    public synchronized void stop() {
        stopped = true;
        Thread t = worker;
        worker = null;
        if (t != null) t.interrupt();
    }

    private void runLoop() {
        while (!stopped && !Thread.currentThread().isInterrupted()) {
            String[] hit = pollApi();
            if (!stopped && validTitle(hit)) {
                listener.onSong(hit[0].trim(), hit[1]);
            } else if (!stopped) {
                String status = pollStatus();
                if (!stopped && validTitle(new String[]{status, "status"})) {
                    listener.onSong(status.trim(), "status");
                }
            }
            try {
                Thread.sleep(20_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private boolean validTitle(String[] hit) {
        return hit != null && hit.length > 0 && !isJunkTitle(hit[0]);
    }

    private String[] pollApi() {
        try {
            URL u = new URL(station.effectiveUrl());
            String host = u.getHost().toLowerCase(Locale.ROOT);
            if (host.contains("somafm.com")) {
                String id = firstPathSegment(u).replaceFirst("(?i)-(?:32|64|128|256)-(?:mp3|aac)$", "");
                String body = get("https://somafm.com/channels.json");
                if (body == null) return null;
                JSONArray channels = new JSONObject(body).optJSONArray("channels");
                if (channels == null) return null;
                for (int i = 0; i < channels.length(); i++) {
                    JSONObject channel = channels.optJSONObject(i);
                    if (channel != null && id.equals(channel.optString("id", ""))) {
                        String title = channel.optString("lastPlaying", "");
                        return title.isEmpty() ? null : new String[]{title, "api"};
                    }
                }
            } else if (host.contains("radioparadise.com")) {
                String path = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
                String chan = (path.contains("mellow") || path.contains("world") || path.contains("rock")) ? "1" : "main";
                String body = get("https://api.radioparadise.com/api/now_playing?chan=" + chan);
                if (body == null) return null;
                JSONObject o = new JSONObject(body);
                String title = o.optString("title", "");
                String artist = o.optString("artist", "");
                if (!title.isEmpty()) return new String[]{artist.isEmpty() ? title : artist + " - " + title, "api"};
            } else if (host.contains("laut.fm")) {
                String slug = firstPathSegment(u);
                if (slug.isEmpty()) return null;
                String body = get("https://api.laut.fm/station/" + slug + "/current_song?format=json");
                if (body == null) return null;
                JSONObject o = new JSONObject(body);
                String title = o.optString("title", "");
                String artist = o.optString("artist", "");
                JSONObject nested = o.optJSONObject("current_song");
                if (nested != null) {
                    title = nested.optString("title", title);
                    artist = nested.optString("artist", artist);
                }
                nested = o.optJSONObject("song");
                if (nested != null) {
                    title = nested.optString("title", title);
                    artist = nested.optString("artist", artist);
                }
                if (!title.isEmpty()) return new String[]{artist.isEmpty() ? title : artist + " - " + title, "api"};
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String pollStatus() {
        try {
            URL u = new URL(station.effectiveUrl());
            String base = u.getProtocol() + "://" + u.getAuthority();
            String body = get(base + "/status-json.xsl");
            if (body != null) {
                JSONObject root = new JSONObject(body);
                JSONObject stats = root.optJSONObject("icestats");
                if (stats != null) {
                    Object source = stats.opt("source");
                    JSONArray rows = null;
                    if (source instanceof JSONArray) rows = (JSONArray) source;
                    else if (source instanceof JSONObject) {
                        rows = new JSONArray();
                        rows.put((JSONObject) source);
                    }
                    if (rows != null) {
                        String mount = u.getPath() == null ? "" : u.getPath();
                        for (int i = 0; i < rows.length(); i++) {
                            JSONObject row = rows.optJSONObject(i);
                            if (row == null) continue;
                            String listen = row.optString("listenurl", "");
                            if (listen.endsWith(mount) || mount.endsWith(pathOf(listen))) {
                                String title = row.optString("title", "");
                                if (!isJunkTitle(title)) return title;
                            }
                        }
                    }
                }
            }
            String current = get(base + "/currentsong?sid=1");
            return isJunkTitle(current) ? null : current.trim();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String get(String address) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(6000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "OndaRadio/1.0");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) return null;
            try (InputStream in = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                StringBuilder out = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) out.append(line);
                return out.toString();
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String firstPathSegment(URL u) {
        String path = u.getPath();
        if (path == null) return "";
        for (String part : path.split("/")) if (!part.isEmpty()) return part;
        return "";
    }

    private static String pathOf(String value) {
        try { return new URL(value).getPath(); } catch (Exception e) { return value; }
    }

    private static boolean isJunkTitle(String value) {
        if (value == null) return true;
        String s = value.trim();
        if (s.length() < 3) return true;
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) return true;
        if (lower.contains("tracklist")) return true;
        return lower.matches("^\\d+\\s*kbps?\\b.*") && s.length() < 14;
    }
}

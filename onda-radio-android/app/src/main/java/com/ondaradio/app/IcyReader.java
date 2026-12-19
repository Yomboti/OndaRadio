package com.ondaradio.app;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Lector ICY continuo (equivalente web del IcyDataSource de RadioDroid).
 * En Android no hay CORS: lee StreamTitle='...' + icy-name/genre/br/metaint
 * directamente del flujo, en un hilo propio, igual que el de la web (Paso31).
 */
public class IcyReader {

    public interface Listener {
        void onSong(String streamTitle, String source);
        void onStreamInfo(String name, String genre, int bitrate);
    }

    private Thread thread;
    private volatile boolean running = false;
    // Se conserva la conexión activa para poder cerrarla desde stop(), incluso
    // cuando el hilo está bloqueado esperando bytes del flujo.
    private volatile HttpURLConnection activeConnection;
    private final Listener listener;
    private final String url;
    private final String stationName;

    public IcyReader(String url, String stationName, Listener listener) {
        this.url = url;
        this.stationName = stationName;
        this.listener = listener;
    }

    public void start() {
        stop();
        running = true;
        thread = new Thread(this::loop, "icy-reader");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        running = false;
        Thread activeThread = thread;
        thread = null;
        if (activeThread != null) activeThread.interrupt();
        HttpURLConnection active = activeConnection;
        activeConnection = null;
        if (active != null) active.disconnect();
    }

    private void loop() {
        HttpURLConnection conn = null;
        try {
            // Usar la URL exacta del reproductor. No forzar HTTP a HTTPS:
            // muchos servidores de radio no ofrecen TLS en el mismo host/puerto.
            URL u = new URL(url);
            conn = (HttpURLConnection) u.openConnection();
            activeConnection = conn;
            if (!running) {
                conn.disconnect();
                return;
            }
            conn.setConnectTimeout(8000);
            // Un stream radio puede permanecer en silencio más de 15 s.
            // La lectura ICY debe vivir mientras el flujo siga abierto; stop() desconecta
            // la conexión activa para cancelar la lectura al cambiar de emisora.
            conn.setReadTimeout(0);
            conn.setRequestProperty("Icy-Metadata", "1");
            conn.setRequestProperty("User-Agent", "OndaRadio/1.0");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return;

            Map<String, String> h = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
                if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                    h.put(e.getKey(), e.getValue().get(0));
                }
            }
            int metaint = parseInt(h.get("icy-metaint"), 0);
            String icyName = h.getOrDefault("icy-name", "");
            String icyGenre = h.getOrDefault("icy-genre", "");
            int icyBr = parseInt(h.get("icy-br"), 0);
            if (icyName.isEmpty() && icyGenre.isEmpty() && icyBr == 0) {
                // sin metadatos ICY: el titulo vendra por API/polling si la emisora lo publica
            } else if (listener != null) {
                final String n = icyName, g = icyGenre;
                final int b = icyBr;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> listener.onStreamInfo(n, g, b));
            }

            if (metaint <= 0) return; // sin bloque de metadatos: nada que leer aqui

            InputStream in = new BufferedInputStream(conn.getInputStream(), 16384);
            byte[] buf = new byte[8192];
            long sinceMeta = 0;
            boolean inMeta = false;
            int metaLeft = 0;
            String lastTitle = "";
            List<Byte> metaAcc = new ArrayList<>(1024);

            while (running && !Thread.currentThread().isInterrupted()) {
                int n = in.read(buf);
                if (n < 0) break;
                for (int i = 0; i < n && running; i++) {
                    if (inMeta) {
                        if (metaLeft > 0) {
                            metaAcc.add(buf[i]);
                            metaLeft--;
                            if (metaLeft == 0) {
                                String meta = bytesToLatin1(metaAcc);
                                metaAcc.clear();
                                inMeta = false;
                                sinceMeta = 0;
                                String title = parseStreamTitle(meta);
                                if (title != null && !title.isEmpty() && !title.equals(lastTitle)) {
                                    lastTitle = title;
                                    final String t = title;
                                    if (listener != null) {
                                        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> listener.onSong(t, "icy"));
                                    }
                                }
                            }
                        }
                    } else {
                        sinceMeta++;
                        if (sinceMeta >= metaint) {
                            metaLeft = (buf[i] & 0xff) * 16;
                            sinceMeta = 0;
                            if (metaLeft > 0) {
                                inMeta = true;
                                metaAcc.clear();
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            if (running) CrashDiagnostics.recordException("icy.reader.error", e);
            // corriente cortada o sin ICY: el polling por API sigue su curso
        } finally {
            if (conn != null) {
                conn.disconnect();
                if (activeConnection == conn) activeConnection = null;
            }
        }
    }

    private int parseInt(String s, int dflt) {
        if (s == null) return dflt;
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return dflt;
        }
    }

    private String bytesToLatin1(List<Byte> bytes) {
        byte[] arr = new byte[bytes.size()];
        for (int i = 0; i < bytes.size(); i++) arr[i] = bytes.get(i);
        return new String(arr, StandardCharsets.ISO_8859_1);
    }

    private String parseStreamTitle(String meta) {
        if (meta == null) return null;
        int a = meta.indexOf("StreamTitle='");
        if (a < 0) return null;
        int start = a + "StreamTitle='".length();
        int end = meta.indexOf("';", start);
        if (end < 0) end = meta.indexOf("'", start);
        if (end < 0) return null;
        String t = meta.substring(start, end).trim();
        return (t.isEmpty() || t.length() < 3) ? null : t;
    }

    /** http -> https para el lector (mixed-content no existe en nativo, pero el https suele ser el mismo flujo). */
    public static String icyHttpsUrl(String u) {
        if (u != null && u.toLowerCase(Locale.ROOT).startsWith("http://")) {
            return "https://" + u.substring(7);
        }
        return u;
    }
}

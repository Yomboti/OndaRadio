package com.ondaradio.radio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Paso81: log activo dentro de la app. ContentProvider arranca antes que la UI:
 * instala UncaughtExceptionHandler (stacktrace completo a disco) y vuelca el logcat
 * del propio proceso (sin root). Archivo legible sin root en:
 * Android/data/com.ondaradio.poweramp/files/ondaradio-log.txt */
public class GuardDiagProvider extends ContentProvider {
    private static volatile boolean started = false;

    @Override public boolean onCreate() {
        if (started) return true;
        started = true;
        final Context ctx = getContext();
        File dir = null;
        try { dir = ctx.getExternalFilesDir(null); } catch (Exception ignored) {}
        if (dir == null) dir = ctx.getFilesDir();
        final File logFile = new File(dir, "ondaradio-log.txt");
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                append(logFile, "FATAL thread=" + t.getName() + "\n" + stamp() + "\n" + sw.toString());
            } catch (Exception ignored) {}
            // Paso90: un hilo accesorio de Milk (visualizador) no debe tumbar el proceso:
            // se registra el fallo y muere solo el hilo; la app sigue usable.
            String tn = t.getName();
            if (tn != null && tn.toLowerCase(Locale.ROOT).contains("milk")) return;
            if (prev != null) prev.uncaughtException(t, e);
        });
        append(logFile, "==== GuardDiag inicio " + stamp() + " uid=" + android.os.Process.myUid() + " ====");
        new Thread(() -> {
            try {
                Thread.sleep(300);
                dumpLogcat(logFile);
                while (true) {
                    Thread.sleep(15000);
                    dumpLogcat(logFile);
                }
            } catch (Exception ignored) {}
        }, "guard-diag").start();
        return true;
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
    }

    private static void append(File f, String text) {
        try (FileWriter w = new FileWriter(f, true)) {
            w.write(text);
            if (!text.endsWith("\n")) w.write("\n");
        } catch (Exception ignored) {}
    }

    private static void dumpLogcat(File f) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-t", "300"});
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line; int n = 0;
            while ((line = r.readLine()) != null && n < 400) {
                String low = line.toLowerCase(Locale.ROOT);
                if (low.contains("ondaradio") || low.contains("poweramp") || low.contains("maxmpz")
                        || low.contains("fatal") || low.contains("androidruntime") || low.contains("theme")
                        || low.contains("layout-sw2dp") || low.contains("exception") || low.contains("error")
                        || low.contains("killing process") || low.contains("findclass")
                        || low.contains("failed") || low.contains("nativeloader") || low.contains("jni")) {
                    sb.append(line).append("\n"); n++;
                }
            }
            p.waitFor();
            if (sb.length() > 0) append(f, "---- logcat " + stamp() + " ----\n" + sb.toString());
        } catch (Exception ignored) {}
    }

    public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    public String getType(Uri u) { return null; }
    public Uri insert(Uri u, ContentValues v) { return null; }
    public int delete(Uri u, String p, String[] a) { return 0; }
    public int update(Uri u, ContentValues v, String p, String[] a) { return 0; }
}

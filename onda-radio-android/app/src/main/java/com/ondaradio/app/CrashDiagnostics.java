package com.ondaradio.app;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.Debug;
import android.os.Process;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

import java.util.regex.Pattern;

/** Persistent, bounded and privacy-filtered diagnostic log. */
public final class CrashDiagnostics {
    private static final Object LOCK = new Object();
    /* Paso62: escritura en hilo de fondo unico — nunca en el hilo llamante (UI/servicio). */
    private static final BlockingQueue<String> WRITE_QUEUE = new ArrayBlockingQueue<>(512);
    private static volatile boolean writerStarted = false;
    private static void ensureWriter() {
        if (writerStarted) return;
        synchronized (LOCK) {
            if (writerStarted) return;
            writerStarted = true;
            Thread t = new Thread(() -> {
                while (true) {
                    try {
                        String line = WRITE_QUEUE.take();
                        writeLine(line);
                    } catch (InterruptedException e) {
                        return;
                    } catch (Throwable ignored) {}
                }
            }, "diag-writer");
            t.setDaemon(true);
            t.start();
        }
    }
    private static final String LOG_NAME = "ondaradio-diagnostics.log";
    private static final long MAX_FILE_BYTES = 256L * 1024L;
    private static final int MAX_SHARE_CHARS = 120_000;
    private static final Pattern URL_PATTERN = Pattern.compile("(?i)https?://[^\\s\\\"'<>]+");
    private static final Pattern AUTH_PATTERN = Pattern.compile("(?i)(authorization\\s*[:=]\\s*)(?:bearer\\s+)?[^\\s,;&]+");
    private static final Pattern SECRET_PATTERN = Pattern.compile("(?i)(authorization|cookie|set-cookie|access_token|refresh_token|token|api[_-]?key|password|secret)(\\s*[:=]\\s*)([^\\s,;&\\\"']+)");

    private static volatile Context appContext;
    private static boolean initialized;
    private static Thread.UncaughtExceptionHandler previousHandler;

    private CrashDiagnostics() {}

    public static void initialize(Context context) {
        if (context == null) return;
        synchronized (LOCK) {
            if (initialized) return;
            appContext = context.getApplicationContext();
            previousHandler = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
                recordFatalException("process.uncaughtException",
                        "thread=" + (thread == null ? "unknown" : thread.getName()), error);
                if (previousHandler != null) previousHandler.uncaughtException(thread, error);
                else {
                    Process.killProcess(Process.myPid());
                    System.exit(10);
                }
            });
            initialized = true;
        }
        record("process.start", "pid=" + Process.myPid()
                + " model=" + Build.MODEL + " manufacturer=" + Build.MANUFACTURER
                + " sdk=" + Build.VERSION.SDK_INT + " app=" + context.getPackageName());
        recordPreviousExitReasons();
    }

    public static void record(String event, String detail) {
        Context context = appContext;
        if (context == null) return;
        try {
            String safeEvent = sanitize(event == null ? "unknown" : event);
            String safeDetail = sanitize(detail == null ? "" : detail)
                    .replace('\r', ' ').replace('\n', ' ');
            Runtime runtime = Runtime.getRuntime();
            long usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L);
            long maxMb = runtime.maxMemory() / (1024L * 1024L);
            long nativeMb = Debug.getNativeHeapAllocatedSize() / (1024L * 1024L);
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            if (am != null) am.getMemoryInfo(mi);
            long availMb = mi.availMem / (1024L * 1024L);
            String time = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US)
                    .format(new Date());
            String line = time + " | " + safeEvent
                    + " | thread=" + sanitize(Thread.currentThread().getName())
                    + " | heap=" + usedMb + "/" + maxMb + "MB"
                    + " native=" + nativeMb + "MB systemAvailable=" + availMb + "MB"
                    + " lowMemory=" + mi.lowMemory + " | " + safeDetail + "\n";
            append(context, line);
        } catch (Throwable ignored) {
            // Diagnostics must never crash playback or the app.
        }
    }

    public static void recordException(String event, Throwable error) {
        recordException(event, "", error);
    }

    public static void recordException(String event, String detail, Throwable error) {
        try {
            StringWriter buffer = new StringWriter();
            if (error != null) error.printStackTrace(new PrintWriter(buffer));
            String stack = buffer.toString();
            if (stack.length() > 24_000) stack = stack.substring(0, 24_000) + "\n[stack truncated]";
            record(event, detail + " exception=" + (error == null ? "unknown" : error)
                    + " stack=" + stack);
        } catch (Throwable ignored) {}
    }

    /**
     * Fatal exceptions are written synchronously before delegating to Android's
     * original uncaught-exception handler. The normal event queue may not drain
     * before that handler terminates the process.
     */
    private static void recordFatalException(String event, String detail, Throwable error) {
        if (appContext == null) return;
        try {
            writeFatalLine(formatFatalRecord(event, detail, error));
        } catch (Throwable ignored) {
            // A diagnostic failure must never replace the original crash handling.
        }
    }

    static String formatFatalRecord(String event, String detail, Throwable error) {
        StringWriter buffer = new StringWriter();
        if (error != null) error.printStackTrace(new PrintWriter(buffer));
        String stack = sanitize(buffer.toString()).replace("\\r", "").replace("\\n", "\\\\n");
        if (stack.length() > 24_000) stack = stack.substring(0, 24_000) + " [stack truncated]";
        String safeDetail = sanitize(detail == null ? "" : detail)
                .replace('\\r', ' ').replace('\\n', ' ');
        String safeEvent = sanitize(event == null ? "unknown" : event);
        String time = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US)
                .format(new Date());
        return time + " | " + safeEvent + " | FATAL | " + safeDetail
                + " | exception=" + sanitize(error == null ? "unknown" : error.toString())
                + " | stack=" + stack + "\\n";
    }

    static String sanitize(String value) {
        if (value == null) return "";
        String safe = AUTH_PATTERN.matcher(value).replaceAll("$1[REDACTED]");
        safe = SECRET_PATTERN.matcher(safe).replaceAll("$1$2[REDACTED]");
        return URL_PATTERN.matcher(safe).replaceAll("[URL_REDACTED]");
    }

    private static void append(Context context, String line) {
        ensureWriter();
        if (!WRITE_QUEUE.offer(line)) {
            /* cola llena: se descarta la linea en vez de bloquear al llamante */
        }
    }

    private static void writeLine(String line) throws Exception {
        writeLineToDisk(line, false);
    }

    private static void writeFatalLine(String line) throws Exception {
        writeLineToDisk(line, true);
    }

    private static void writeLineToDisk(String line, boolean forceSync) throws Exception {
        Context context = appContext;
        if (context == null) return;
        synchronized (LOCK) {
            File dir = new File(context.getFilesDir(), "diagnostics");
            if (!dir.exists() && !dir.mkdirs()) return;
            File current = new File(dir, LOG_NAME);
            byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
            if (current.exists() && current.length() + bytes.length > MAX_FILE_BYTES) {
                File oldest = new File(dir, LOG_NAME + ".2");
                File previous = new File(dir, LOG_NAME + ".1");
                if (oldest.exists()) oldest.delete();
                if (previous.exists()) previous.renameTo(oldest);
                if (current.exists()) current.renameTo(previous);
            }
            try (FileOutputStream output = new FileOutputStream(current, true)) {
                output.write(bytes);
                output.flush();
                // Only the fatal path forces storage; normal writes stay off the UI thread.
                if (forceSync) output.getFD().sync();
            }
        }
    }

    public static String readRecent() {
        Context context = appContext;
        if (context == null) return "OndaRadio: diagnóstico no inicializado.";
        synchronized (LOCK) {
            File dir = new File(context.getFilesDir(), "diagnostics");
            File[] files = {new File(dir, LOG_NAME + ".2"),
                    new File(dir, LOG_NAME + ".1"), new File(dir, LOG_NAME)};
            StringBuilder result = new StringBuilder();
            for (File file : files) {
                if (!file.isFile()) continue;
                try (FileInputStream input = new FileInputStream(file);
                     InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
                    char[] buffer = new char[4096];
                    int count;
                    while ((count = reader.read(buffer)) >= 0) {
                        result.append(buffer, 0, count);
                        if (result.length() > MAX_SHARE_CHARS) {
                            result.delete(0, result.length() - MAX_SHARE_CHARS);
                        }
                    }
                } catch (Exception ignored) {}
            }
            if (result.length() == 0) return "OndaRadio: todavía no hay eventos registrados.";
            return result.toString();
        }
    }

    public static File exportRecent(Context context) throws Exception {
        if (context == null) throw new IllegalArgumentException("context is null");
        File out = new File(context.getCacheDir(), "ondaradio-diagnostics.txt");
        byte[] bytes = readRecent().getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream stream = new FileOutputStream(out, false)) {
            stream.write(bytes);
            stream.flush();
        }
        return out;
    }

    private static void recordPreviousExitReasons() {
        Context context = appContext;
        if (context == null || Build.VERSION.SDK_INT < 30) return;
        try {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) return;
            List<ApplicationExitInfo> exits =
                    manager.getHistoricalProcessExitReasons(context.getPackageName(), 0, 5);
            if (exits == null) return;
            for (ApplicationExitInfo exit : exits) {
                if (exit == null) continue;
                record("process.previousExit", "reason=" + exit.getReason()
                        + " status=" + exit.getStatus() + " timestamp=" + exit.getTimestamp()
                        + " pssKb=" + exit.getPss() + " rssKb=" + exit.getRss()
                        + " description=" + exit.getDescription());
            }
        } catch (Throwable error) {
            recordException("process.exitHistory.error", error);
        }
    }
}

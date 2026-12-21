package com.ondaradio.poweramp.diagnostics;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.ContentResolver;
import android.provider.MediaStore;
import android.os.Environment;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.os.Bundle;
import android.content.ComponentCallbacks2;
import android.content.res.Configuration;

import java.io.File;
import java.io.FileOutputStream;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Early-start diagnostic recorder for OndaRadio's Poweramp-based APK.
 * It records only this app's own lifecycle and fatal exceptions; it does not
 * depend on privileged/global Logcat access and never suppresses other threads.
 */
public final class OndaRadioDiagnosticsProvider extends ContentProvider {
    private static final Object LOCK = new Object();
    private static File logFile;
    private static Uri publicLogUri;
    private static Thread.UncaughtExceptionHandler previousHandler;
    private static String appClassLoaderAtStart = "unknown";

    @Override public boolean onCreate() {
        try {
            if (getContext() == null) return true;
            File dir = new File(getContext().getFilesDir(), "ondaradio-diagnostics");
            if (!dir.exists() && !dir.mkdirs()) return true;
            logFile = new File(dir, "OndaRadio_diagnostico.txt");
            preparePublicLog();
            try { appClassLoaderAtStart = String.valueOf(getContext().getApplicationContext().getClassLoader()); }
            catch (Throwable ignored) { }
            registerLifecycleCallbacks();
            previousHandler = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
                // A diagnostic failure must never swallow or replace the app's
                // original uncaught-exception handling, including native-thread crashes.
                try {
                    writeFatal(thread, error);
                } catch (Throwable ignored) {
                    // Continue to the original Android/Poweramp handler.
                } finally {
                    Thread.UncaughtExceptionHandler delegate = previousHandler;
                    if (delegate != null) {
                        delegate.uncaughtException(thread, error);
                    } else {
                        Process.killProcess(Process.myPid());
                        System.exit(10);
                    }
                }
            });
            append("START", "package=" + getContext().getPackageName()
                    + " appClass=" + getContext().getApplicationContext().getClass().getName()
                    + " providerClassLoader=" + getContext().getClassLoader()
                    + " appClassLoader=" + appClassLoaderAtStart
                    + " threadContextClassLoader=" + Thread.currentThread().getContextClassLoader()
                    + " model=" + Build.MODEL + " sdk=" + Build.VERSION.SDK_INT
                    + " pid=" + Process.myPid());
            recordPreviousExits();
        } catch (Throwable error) {
            // Initialization failures are best-effort diagnostics, never a
            // reason to prevent the original Application from starting.
            try { append("DIAGNOSTICS_INIT_ERROR", error.toString()); }
            catch (Throwable ignored) { }
        }
        return true;
    }

    private void registerLifecycleCallbacks() {
        try {
            android.content.Context appContext = getContext().getApplicationContext();
            if (!(appContext instanceof Application)) return;
            Application app = (Application) appContext;
            app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityCreated(Activity activity, Bundle state) {
                    String activityLoader = "unknown";
                    try { activityLoader = String.valueOf(activity.getClass().getClassLoader()); }
                    catch (Throwable ignored) { }
                    append("ACTIVITY_CREATED", activity.getClass().getName()
                            + " activityClassLoader=" + activityLoader
                            + " nativeLibraryMappings=" + nativeLibraryMappings());
                }
                @Override public void onActivityStarted(Activity activity) {
                    append("ACTIVITY_STARTED", activity.getClass().getName());
                }
                @Override public void onActivityResumed(Activity activity) {
                    append("ACTIVITY_RESUMED", activity.getClass().getName());
                }
                @Override public void onActivityPaused(Activity activity) {
                    append("ACTIVITY_PAUSED", activity.getClass().getName());
                }
                @Override public void onActivityStopped(Activity activity) {
                    append("ACTIVITY_STOPPED", activity.getClass().getName());
                }
                @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
                @Override public void onActivityDestroyed(Activity activity) {
                    append("ACTIVITY_DESTROYED", activity.getClass().getName());
                }
            });
            app.registerComponentCallbacks(new ComponentCallbacks2() {
                @Override public void onTrimMemory(int level) {
                    append("MEMORY_TRIM", "level=" + level);
                }
                @Override public void onLowMemory() {
                    append("LOW_MEMORY", "system requested memory release");
                }
                @Override public void onConfigurationChanged(Configuration configuration) { }
            });
        } catch (Throwable error) {
            append("LIFECYCLE_HOOK_ERROR", error.toString());
        }
    }

    private void preparePublicLog() {
        if (Build.VERSION.SDK_INT < 29 || getContext() == null) return;
        try {
            ContentResolver resolver = getContext().getContentResolver();
            staticResolver = resolver;
            String relativePath = Environment.DIRECTORY_DOWNLOADS + "/OndaRadio/";
            String[] projection = { MediaStore.MediaColumns._ID };
            String selection = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND "
                    + MediaStore.MediaColumns.RELATIVE_PATH + "=?";
            try (Cursor cursor = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection, selection,
                    new String[] { "OndaRadio_diagnostico.txt", relativePath }, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    publicLogUri = Uri.withAppendedPath(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            Long.toString(cursor.getLong(0)));
                }
            }
            if (publicLogUri == null) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, "OndaRadio_diagnostico.txt");
                values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath);
                publicLogUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            }
        } catch (Throwable ignored) {
            publicLogUri = null;
        }
    }

    private static String timestamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
    }

    private static void append(String type, String detail) {
        File target = logFile;
        if (target == null) return;
        String line = timestamp() + " | " + type + " | "
                + (detail == null ? "" : detail.replace('\r', ' ').replace('\n', ' '))
                + "\n";
        synchronized (LOCK) {
            byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream out = new FileOutputStream(target, true)) {
                out.write(bytes);
                out.flush();
            } catch (Throwable ignored) { }
            appendPublic(bytes);
        }
    }

    private static void writeFatal(Thread thread, Throwable error) {
        File target = logFile;
        if (target == null) return;
        StringWriter sw = new StringWriter();
        if (error != null) error.printStackTrace(new PrintWriter(sw));
        String threadLoader = "unknown";
        try { if (thread != null) threadLoader = String.valueOf(thread.getContextClassLoader()); }
        catch (Throwable ignored) { threadLoader = "unavailable"; }
        String detail = "thread=" + (thread == null ? "unknown" : thread.getName())
                + " appClassLoader=" + appClassLoaderAtStart
                + " threadContextClassLoader=" + threadLoader
                + " nativeLibraryMappings=" + nativeLibraryMappings()
                + "\n" + sw;
        synchronized (LOCK) {
            try (FileOutputStream out = new FileOutputStream(target, true)) {
                out.write((timestamp() + " | FATAL | " + detail + "\n")
                        .getBytes(StandardCharsets.UTF_8));
                out.flush();
                out.getFD().sync();
            } catch (Throwable ignored) { }
            // Do not perform MediaStore I/O on the fatal path. The private
            // file is synchronously flushed before delegating to Android.
        }
    }

    private static String nativeLibraryMappings() {
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/maps"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.contains("libpowerampcore.so") || line.contains("libffmpeg_neon.so")) {
                    if (result.length() > 0) result.append(" ; ");
                    result.append(line.trim());
                }
            }
        } catch (Throwable error) {
            return "unavailable:" + error.getClass().getSimpleName();
        }
        return result.length() == 0 ? "not_mapped" : result.toString();
    }

    private static void appendPublic(byte[] bytes) {
        Uri uri = publicLogUri;
        if (uri == null || bytes == null) return;
        try (java.io.OutputStream out = getStaticResolver().openOutputStream(uri, "wa")) {
            if (out != null) { out.write(bytes); out.flush(); }
        } catch (Throwable ignored) { }
    }

    private static ContentResolver staticResolver;
    private static ContentResolver getStaticResolver() { return staticResolver; }

    private void recordPreviousExits() {
        if (Build.VERSION.SDK_INT < 30 || getContext() == null) return;
        try {
            ActivityManager am = (ActivityManager) getContext()
                    .getSystemService(android.content.Context.ACTIVITY_SERVICE);
            if (am == null) return;
            List<ApplicationExitInfo> exits =
                    am.getHistoricalProcessExitReasons(getContext().getPackageName(), 0, 5);
            if (exits == null) return;
            for (ApplicationExitInfo info : exits) {
                if (info != null) append("PREVIOUS_EXIT",
                        "reason=" + info.getReason() + " status=" + info.getStatus()
                                + " time=" + info.getTimestamp()
                                + " description=" + info.getDescription());
            }
        } catch (Throwable error) {
            append("EXIT_HISTORY_ERROR", error.toString());
        }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection,
                                String[] selectionArgs) { return 0; }
}

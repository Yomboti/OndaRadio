package com.ondaradio.radio;
/** Stub minimo: el repo solo llama record(evento, detalle). Sin disco. */
public final class CrashDiagnostics {
    public static void record(String event, String detail) {}
    public static String sanitize(String s) { return s == null ? "" : s.replaceAll("\\s+", " "); }
}

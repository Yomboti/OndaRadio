package com.ondaradio.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class CrashDiagnosticsTest {
    @Test public void removesFullUrls() {
        assertFalse(CrashDiagnostics.sanitize("stream https://radio.example/live?token=secret").contains("radio.example"));
        assertTrue(CrashDiagnostics.sanitize("stream https://radio.example/live").contains("[URL_REDACTED]"));
    }

    @Test public void redactsAuthorizationAndSecrets() {
        String safe = CrashDiagnostics.sanitize("Authorization: Bearer abc123 password=hunter2 api_key=xyz");
        assertFalse(safe.contains("abc123"));
        assertFalse(safe.contains("hunter2"));
        assertFalse(safe.contains("xyz"));
        assertTrue(safe.contains("[REDACTED]"));
    }


    @Test public void fatalRecordIsSanitizedAndSingleLine() {
        RuntimeException error = new RuntimeException(
                "failed https://radio.example/live?token=abc password=hunter2");
        String record = CrashDiagnostics.formatFatalRecord(
                "process.uncaughtException", "source=https://private.example", error);
        assertTrue(record.contains("FATAL"));
        assertTrue(record.contains("[URL_REDACTED]"));
        assertTrue(record.contains("[REDACTED]"));
        assertFalse(record.contains("radio.example"));
        assertFalse(record.contains("private.example"));
        assertFalse(record.contains("hunter2"));
        assertFalse(record.contains("token=abc"));
        assertFalse(record.substring(0, record.length() - 1).contains("\n"));
    }

    @Test public void toleratesNull() {
        assertEquals("", CrashDiagnostics.sanitize(null));
    }
}


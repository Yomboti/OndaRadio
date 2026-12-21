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

    @Test public void toleratesNull() {
        assertEquals("", CrashDiagnostics.sanitize(null));
    }
}


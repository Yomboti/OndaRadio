package com.ondaradio.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CrashDiagnosticsTest {
    @Test
    public void removesFullUrlsAndQueryCredentials() {
        String input = "request https://radio.example/live?token=private123&key=secret";
        String safe = CrashDiagnostics.sanitize(input);
        assertFalse(safe.contains("radio.example"));
        assertFalse(safe.contains("private123"));
        assertFalse(safe.contains("secret"));
        assertTrue(safe.contains("[URL_REDACTED]"));
    }

    @Test
    public void redactsAuthorizationAndNamedSecrets() {
        String input = "Authorization: Bearer abc123 api_key=key987 password=hunter2";
        String safe = CrashDiagnostics.sanitize(input);
        assertFalse(safe.contains("abc123"));
        assertFalse(safe.contains("key987"));
        assertFalse(safe.contains("hunter2"));
        assertTrue(safe.contains("[REDACTED]"));
    }

    @Test
    public void handlesNullAndPlainText() {
        assertTrue(CrashDiagnostics.sanitize(null).isEmpty());
        assertTrue(CrashDiagnostics.sanitize("player state ready").contains("ready"));
    }
}

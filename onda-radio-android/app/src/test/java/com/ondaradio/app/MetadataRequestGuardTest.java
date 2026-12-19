package com.ondaradio.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MetadataRequestGuardTest {
    @Test public void acceptsCurrentStationAndUrl() {
        assertTrue(MetadataRequestGuard.isCurrent(7, 7, true, "https://radio.test/live", "https://radio.test/live"));
    }

    @Test public void rejectsOldGenerationEvenWhenSameStationWasSelectedAgain() {
        assertFalse(MetadataRequestGuard.isCurrent(6, 7, true, "https://radio.test/live", "https://radio.test/live"));
    }

    @Test public void rejectsDifferentStationOrVariant() {
        assertFalse(MetadataRequestGuard.isCurrent(7, 7, false, "https://radio.test/live", "https://radio.test/live"));
        assertFalse(MetadataRequestGuard.isCurrent(7, 7, true, "https://radio.test/128.mp3", "https://radio.test/256.mp3"));
    }

    @Test public void rejectsMissingUrls() {
        assertFalse(MetadataRequestGuard.isCurrent(7, 7, true, null, "https://radio.test/live"));
        assertFalse(MetadataRequestGuard.isCurrent(7, 7, true, "", ""));
    }
    @Test public void acceptsHttpFallbackWhenNoIcyTitleHasArrived() {
        assertTrue(MetadataRequestGuard.shouldAcceptHttpFallback(0L, 100_000L, 45_000L));
    }

    @Test public void rejectsHttpFallbackWhileIcyTitleIsFresh() {
        assertFalse(MetadataRequestGuard.shouldAcceptHttpFallback(80_000L, 100_000L, 45_000L));
    }

    @Test public void acceptsHttpFallbackAfterIcyFreshnessWindowExpires() {
        assertTrue(MetadataRequestGuard.shouldAcceptHttpFallback(50_000L, 100_000L, 45_000L));
    }

    @Test public void treatsClockBeforeIcyTimestampAsFresh() {
        assertFalse(MetadataRequestGuard.shouldAcceptHttpFallback(110_000L, 100_000L, 45_000L));
    }

}

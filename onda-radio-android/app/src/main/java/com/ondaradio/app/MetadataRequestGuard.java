package com.ondaradio.app;

/** Guards asynchronous metadata responses against obsolete station selections. */
public final class MetadataRequestGuard {
    private MetadataRequestGuard() {}

    public static boolean isCurrent(long requestGeneration, long activeGeneration,
                                    boolean sameStation, String requestUrl, String activeUrl) {
        if (requestGeneration != activeGeneration || !sameStation) return false;
        if (requestUrl == null || activeUrl == null) return false;
        return !requestUrl.isEmpty() && requestUrl.equals(activeUrl);
    }

    /** HTTP polling is fallback only while no recent ICY title has arrived. */
    public static boolean shouldAcceptHttpFallback(long lastIcyAtMs, long nowMs,
                                                   long freshnessWindowMs) {
        if (lastIcyAtMs <= 0L) return true;
        long age = nowMs - lastIcyAtMs;
        return age >= freshnessWindowMs;
    }
}

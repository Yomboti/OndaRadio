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
}

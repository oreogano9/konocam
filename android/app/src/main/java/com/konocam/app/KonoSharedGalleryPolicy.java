package com.konocam.app;

final class KonoSharedGalleryPolicy {
    // 3 October 2026 at midnight Europe/Rome.
    static final long START_MS = 1790978400000L;

    static boolean eligible(long createdAt, String mediaType) {
        return createdAt >= START_MS && "photo".equals(mediaType);
    }
}

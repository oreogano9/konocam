package com.konocam.app;

final class KonoSharedGalleryPolicy {
    // 3 October 2026 at midnight Europe/Rome.
    static final long START_MS = 1790978400000L;

    static boolean eligible(long createdAt, String mediaType) {
        return createdAt >= START_MS && "photo".equals(mediaType);
    }

    // For now only favorited photos go to the cloud (user request, 2026-12-01). One switch for
    // the phone uploader and the Mac Mods hand-off; widen here when other things should upload.
    static final boolean FAVORITES_ONLY = true;

    static boolean uploadAllowed(boolean favorite) {
        return !FAVORITES_ONLY || favorite;
    }
}

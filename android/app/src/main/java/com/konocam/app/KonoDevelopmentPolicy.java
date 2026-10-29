package com.konocam.app;

final class KonoDevelopmentPolicy {
    static final long IDLE_MS = 5000;

    static long delayMs(boolean foreground, boolean gallery, long lastShot, long now) {
        if (!foreground) return Long.MAX_VALUE;
        return gallery ? 0 : Math.max(0, IDLE_MS - Math.max(0, now - lastShot));
    }
}

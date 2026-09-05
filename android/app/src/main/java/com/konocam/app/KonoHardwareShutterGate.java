package com.konocam.app;

final class KonoHardwareShutterGate {
    static final long PROGRAMMABLE_CROSS_SOURCE_WINDOW_MS = 1_200;
    static final long PROGRAMMABLE_KEY_REPEAT_WINDOW_MS = 180;
    static final long PROGRAMMABLE_INTENT_REPEAT_WINDOW_MS = 250;

    private long currentPressStartedAtMs = Long.MIN_VALUE;
    private long lastProgrammableKeyAtMs = Long.MIN_VALUE;
    private long lastProgrammableIntentAtMs = Long.MIN_VALUE;
    private boolean currentPressSawKey;
    private boolean currentPressSawIntent;

    synchronized boolean shouldAccept(String source, long nowMs) {
        String normalizedSource = source == null ? "" : source;
        if (isProgrammableKey(normalizedSource)) {
            long keyAgeMs = elapsed(nowMs, lastProgrammableKeyAtMs);
            lastProgrammableKeyAtMs = nowMs;
            if (currentPressSawKey) {
                if (keyAgeMs < PROGRAMMABLE_KEY_REPEAT_WINDOW_MS) return false;
                startPress(nowMs, true);
                return true;
            }
            if (currentPressSawIntent && elapsed(nowMs, currentPressStartedAtMs) <= PROGRAMMABLE_CROSS_SOURCE_WINDOW_MS) {
                currentPressSawKey = true;
                return false;
            }
            startPress(nowMs, true);
            return true;
        }

        if (isProgrammableIntent(normalizedSource)) {
            long intentAgeMs = elapsed(nowMs, lastProgrammableIntentAtMs);
            lastProgrammableIntentAtMs = nowMs;
            if (currentPressSawIntent) {
                if (intentAgeMs < PROGRAMMABLE_INTENT_REPEAT_WINDOW_MS) return false;
                startPress(nowMs, false);
                return true;
            }
            if (currentPressSawKey && elapsed(nowMs, currentPressStartedAtMs) <= PROGRAMMABLE_CROSS_SOURCE_WINDOW_MS) {
                currentPressSawIntent = true;
                return false;
            }
            startPress(nowMs, false);
            return true;
        }
        return true;
    }

    private void startPress(long nowMs, boolean keySource) {
        currentPressStartedAtMs = nowMs;
        currentPressSawKey = keySource;
        currentPressSawIntent = !keySource;
    }

    private static long elapsed(long nowMs, long previousMs) {
        return previousMs == Long.MIN_VALUE ? Long.MAX_VALUE : Math.max(0, nowMs - previousMs);
    }

    private static boolean isProgrammableKey(String source) {
        return "programmableKey".equals(source);
    }

    private static boolean isProgrammableIntent(String source) {
        return "jellyProgrammableButtonIntent".equals(source);
    }
}

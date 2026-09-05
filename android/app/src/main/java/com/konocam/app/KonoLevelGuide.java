package com.konocam.app;

final class KonoLevelGuide {
    static final float ACTIVE_RATIO = 0.12f;
    static final float MIN_SCREEN_GRAVITY_RATIO = 0.55f;
    static final long SLOW_INTERVAL_MS = 560;
    static final long FAST_INTERVAL_MS = 105;
    private static final float FILTER_WEIGHT = 0.28f;

    private boolean initialized;
    private float filteredX;
    private float filteredY;
    private float filteredZ;

    long update(float x, float y, float z) {
        if (!initialized) {
            filteredX = x;
            filteredY = y;
            filteredZ = z;
            initialized = true;
        } else {
            filteredX += (x - filteredX) * FILTER_WEIGHT;
            filteredY += (y - filteredY) * FILTER_WEIGHT;
            filteredZ += (z - filteredZ) * FILTER_WEIGHT;
        }

        double screenGravity = Math.hypot(filteredX, filteredY);
        double totalGravity = Math.sqrt(
            filteredX * filteredX + filteredY * filteredY + filteredZ * filteredZ
        );
        double screenGravityRatio = totalGravity < 0.01 ? 0 : screenGravity / totalGravity;
        double horizonRatio = screenGravity < 0.01
            ? 1
            : Math.min(Math.abs(filteredX), Math.abs(filteredY)) / screenGravity;

        if (screenGravityRatio < MIN_SCREEN_GRAVITY_RATIO || horizonRatio > ACTIVE_RATIO) return -1;

        double proximity = 1.0 - (horizonRatio / ACTIVE_RATIO);
        double easedProximity = proximity * proximity;
        return Math.round(SLOW_INTERVAL_MS - easedProximity * (SLOW_INTERVAL_MS - FAST_INTERVAL_MS));
    }

    void reset() {
        initialized = false;
    }
}

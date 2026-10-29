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
    private boolean visualValid;
    private boolean red;
    private boolean enteredRed;
    private boolean bubbleMode;
    private double bubbleX;
    private double bubbleY;

    boolean bubbleMode() { return bubbleMode; }
    double bubbleX() { return bubbleX; }
    double bubbleY() { return bubbleY; }

    boolean visualValid() { return visualValid; }
    boolean isRed() { return red; }
    boolean enteredRed() { return enteredRed; }
    double angleDegrees() { return Math.toDegrees(Math.atan2(-filteredX, filteredY)); }
    double orientationDegrees() { return Math.rint(angleDegrees() / 90.0) * 90.0; }
    double tiltDegrees() { return angleDegrees() - orientationDegrees(); }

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

        boolean wasBubble = bubbleMode;
        // Enter within 35 degrees of the camera axis; leave beyond 40 degrees.
        bubbleMode = totalGravity >= 0.01 && screenGravityRatio <= Math.sin(Math.toRadians(bubbleMode ? 40 : 35));
        visualValid = totalGravity >= 0.01;
        boolean wasRed = red && wasBubble == bubbleMode;
        double axisError = Math.toDegrees(Math.asin(Math.min(1, screenGravityRatio)));
        red = visualValid && (bubbleMode
            ? axisError <= (wasRed ? 3.0 : 2.0)
            : Math.abs(tiltDegrees()) <= (wasRed ? 2.0 : 1.0));
        // Android sensor Y points up the screen. Camera-down targets -gravity;
        // camera-up targets +gravity, so the dot reverses direction across Z.
        double direction = filteredZ >= 0 ? -1 : 1;
        double denominator = Math.max(0.01, totalGravity * Math.sin(Math.toRadians(35)));
        bubbleX = direction * filteredX / denominator;
        bubbleY = -direction * filteredY / denominator;
        double offset = Math.hypot(bubbleX, bubbleY);
        if (offset > 1) { bubbleX /= offset; bubbleY /= offset; }
        enteredRed = red && !wasRed;
        if (screenGravityRatio < MIN_SCREEN_GRAVITY_RATIO || horizonRatio > ACTIVE_RATIO) return -1;

        double proximity = 1.0 - (horizonRatio / ACTIVE_RATIO);
        double easedProximity = proximity * proximity;
        return Math.round(SLOW_INTERVAL_MS - easedProximity * (SLOW_INTERVAL_MS - FAST_INTERVAL_MS));
    }

    void reset() {
        initialized = false;
        red = false;
        enteredRed = false;
        visualValid = false;
        bubbleMode = false;
        bubbleX = bubbleY = 0;
    }
}

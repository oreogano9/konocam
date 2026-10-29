package com.konocam.app;

final class KonoLevelRotation {
    private KonoLevelRotation() {}

    static float screenReference(float sensorOrientation) {
        return -sensorOrientation;
    }

    static float targetNear(float current, float target) {
        float delta = ((target - current) % 360 + 540) % 360 - 180;
        return current + delta;
    }
}

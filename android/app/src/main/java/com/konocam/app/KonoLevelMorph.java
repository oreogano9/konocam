package com.konocam.app;

/** Each straight outer segment becomes one half of the ring. Units are dp. */
final class KonoLevelMorph {
    static final int STEPS = 32;
    static final float RADIUS = 28f;

    static float mix(float from, float to, float amount) {
        return from + (to - from) * Math.max(0f, Math.min(1f, amount));
    }

    static float centerAngle(float orientation, float tilt, boolean aligned, float amount) {
        return (orientation - (aligned ? 0f : tilt)) * (1f - amount);
    }

    static float x(boolean left, float along, float amount) {
        float p = Math.max(0, Math.min(1, amount));
        float center = (left ? -1 : 1) * mix(26, RADIUS, p);
        if (p == 0) return center + 26 * (along - .5f);
        double sweep = Math.PI * p;
        double radius = mix(26, (float) Math.PI * RADIUS, p) / sweep;
        double angle = sweep * (along - .5);
        double rotation = (left ? -1 : 1) * sweep / 2;
        double tangent = radius * Math.sin(angle);
        double bend = 2 * radius * Math.pow(Math.sin(angle / 2), 2);
        return center + (float) (tangent * Math.cos(rotation) - bend * Math.sin(rotation));
    }

    static float y(boolean left, float along, float amount) {
        float p = Math.max(0, Math.min(1, amount));
        if (p == 0) return 0;
        double sweep = Math.PI * p;
        double radius = mix(26, (float) Math.PI * RADIUS, p) / sweep;
        double angle = sweep * (along - .5);
        double rotation = (left ? -1 : 1) * sweep / 2;
        double tangent = radius * Math.sin(angle);
        double bend = 2 * radius * Math.pow(Math.sin(angle / 2), 2);
        return (float) (tangent * Math.sin(rotation) + bend * Math.cos(rotation));
    }
}

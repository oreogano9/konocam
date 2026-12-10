package com.konocam.app;

import org.json.JSONObject;

final class KonoNomoStages {
    static final int PRISM = 1, BARREL = 2, GAUSSIAN = 3, TILT = 4, MIX = 5, FISHEYE = 6,
        COLOR = 7, HIGHLIGHTS = 8, HAZE = 9, SKY = 10, BOKEH = 11, ANAMORPHIC = 12,
        LIGHT = 13, MIXTURE_ZOOM = 14;
    static final float PRISM_RADIUS = .075f;
    static final int MAX_GAUSSIAN_PAIRS = 12;

    interface Step {}
    record SkyLut(byte[] rgb, float strength) implements Step {}
    interface Parameters { String get(String key); }

    record Effect(int kind, float a, float b, float c, float d) implements Step {
        Effect(int kind, float a) { this(kind, a, 0, 0, 0); }
    }

    private KonoNomoStages() {}

    static Effect parse(JSONObject entry, int seed, int colorKey) {
        if (ignored(entry)) return null;
        JSONObject p = entry.optJSONObject("params");
        return parse(entry.optString("type"), value(entry, seed),
            p == null ? key -> "" : p::optString, colorKey);
    }

    static Effect parse(String type, float value, Parameters p, int colorKey) {
        return switch (type.toLowerCase(java.util.Locale.ROOT)) {
            case "prism" -> value > 0 ? new Effect(PRISM, .12f * value / 10f,
                prismRefraction(PRISM_RADIUS), 0, 0) : null;
            case "tilt" -> value > 0 ? new Effect(TILT, value * (Float.isFinite(number(p.get("Value"), Float.NaN)) ? .875f : .5f)) : null;
            case "barrel" -> new Effect(BARREL, number(p.get("v1"), 0), number(p.get("v2"), 0), 0, 0);
            case "anamorphic" -> new Effect(ANAMORPHIC, number(p.get("v3"), .8f));
            case "blur" -> value > 0 ? new Effect(GAUSSIAN, value / 2) : null;
            case "doubleblur", "doubletilt" -> {
                float first = number(p.get("v1"), 0) / 2, second = number(p.get("v2"), 0) / 2;
                boolean tilt = type.equalsIgnoreCase("doubletilt");
                yield first > 0 || second > 0 ? new Effect(MIX, first, second,
                    tilt ? -1 : unit(number(p.get("v2a"), .1f)),
                    tilt ? unit(number(p.get("light2"), .5f)) : .5f) : null;
            }
            case "fisheye" -> value > 0 ? new Effect(FISHEYE, Math.min(.99f, value / 10),
                Math.max(.01f, number(p.get("zoom"), 1)), 0, 0) : null;
            // NOMO's FISHEYE camera helper: refractiveIndex 0.25, hard circular edge (step0 = 0.50, no blurred rim).
            // zoom 1.1 cancels fisheyeScale's 1.1 so the mapping equals the original refract() shader.
            case "nomofisheye" -> new Effect(FISHEYE, .25f, 1.1f, 1, 0);
            case "color" -> color(p, value, colorKey);
            case "highlightsuppress" -> new Effect(HIGHLIGHTS, (value / 10 + 1) / 2);
            case "atmospherichaze" -> value > 0 ? new Effect(HAZE, value / 10) : null;
            case "sky" -> value > 0 ? new Effect(SKY, value / 10) : null;
            case "bokeh" -> new Effect(BOKEH, 1);
            default -> null;
        };
    }

    private static Effect color(Parameters p, float value, int key) {
        String[] keys = {"", "blue", "cyan", "red", "yellow"};
        if (value <= 0 || key <= 0 || key >= keys.length) return null;
        String hex = p.get(keys[key]);
        if (hex == null || !hex.matches("(?i)[0-9a-f]{6}")) return null;
        int rgb = Integer.parseInt(hex, 16);
        return new Effect(COLOR, unit(value / 10), (rgb >> 16) / 255f,
            (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f);
    }

    static boolean ignored(JSONObject entry) {
        if (entry == null || entry.optBoolean("Ignore")) return true;
        JSONObject p = entry.optJSONObject("params");
        return p != null && p.optBoolean("Ignore");
    }

    static float value(JSONObject entry, int seed) {
        JSONObject p = entry.optJSONObject("params");
        return value(p == null ? key -> "" : p::optString, number(entry, "value", 0), seed);
    }

    static float value(Parameters p, float fallback, int seed) {
        float min = number(p.get("ValueMin"), Float.NaN), max = number(p.get("ValueMax"), Float.NaN);
        if (Float.isFinite(min) && Float.isFinite(max)) return pick(min, max, seed);
        String numeric = p.get("v");
        if (numeric != null) {
            String[] range = numeric.split("~");
            if (range.length == 2) {
                min = number(range[0], Float.NaN);
                max = number(range[1], Float.NaN);
                if (Float.isFinite(min) && Float.isFinite(max)) return pick(min, max, seed);
            }
        }
        return number(numeric, number(p.get("Value"), fallback));
    }

    static float number(JSONObject json, String key, float fallback) {
        return json == null ? fallback : number(json.optString(key), fallback);
    }

    private static float number(String text, float fallback) {
        if (text == null) return fallback;
        try {
            float value = Float.parseFloat(text);
            return Float.isFinite(value) ? value : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    static float pick(float first, float last, int seed) {
        float min = Math.min(first, last), max = Math.max(first, last);
        int count = 1 + (int)Math.min(1_000_000, Math.floor(max - min));
        return min + Math.floorMod(seed, count);
    }

    static float prismRefraction(float radius) {
        return (float)(.08 * Math.exp(1.466 * radius) + 2.399e-8 * Math.exp(19.1 * radius));
    }

    static int prismTaps(float spread) {
        float distance = 3 * spread;
        return distance < .01f ? 4 : distance < .04f ? 8 : distance < .1f ? 16 : 32;
    }

    static float barrelScale(float radiusSquared, float k1, float k2) {
        float scale = Math.abs(k1) < 1 ? 1 - Math.abs(k1) : 1 / (k1 + 1);
        float corner = .5f * (1 + scale * (1 + 2 * k1 + 4 * k2));
        return Math.abs(corner) < 1e-6f ? 1 : scale * (1 + k1 * radiusSquared + k2 * radiusSquared * radiusSquared) / corner;
    }

    static float fisheyeScale(float radius, float eta, float zoom) {
        float depth = (float)Math.sqrt(Math.max(0, 1 - 4 * radius * radius));
        float bend = (float)Math.sqrt(1 - eta * eta * (1 - depth * depth)) - eta * depth;
        return 1.1f * bend / ((float)Math.sqrt(1 - eta * eta) * zoom);
    }

    // NOMO rounds the recipe sigma before building its separable kernel. The source reference is a 3000px scan.
    static float[] gaussian(float value) {
        int sigma = Math.round(value);
        float[] kernel = new float[1 + 2 * MAX_GAUSSIAN_PAIRS];
        kernel[0] = 1;
        if (sigma <= 0) return kernel;
        double cutoff = Math.sqrt(2 * Math.PI) * sigma / 256;
        int radius = (int)Math.sqrt(-2 * sigma * (double)sigma * Math.log(Math.min(1, cutoff)));
        radius = Math.max(2, radius + radius % 2);
        // Keep the tap count bounded for larger sigmas and use fractional texel offsets.
        float stride = Math.max(1, radius / (2f * MAX_GAUSSIAN_PAIRS));
        kernel[0] = 1;
        float sum = 1;
        for (int i = 1; i <= MAX_GAUSSIAN_PAIRS; i++) {
            float left = (2 * i - 1) * stride, right = 2 * i * stride;
            if (left > radius) break;
            float a = (float)Math.exp(-.5 * left * left / (sigma * sigma));
            float b = (float)Math.exp(-.5 * right * right / (sigma * sigma));
            kernel[2 * i - 1] = (left * a + right * b) / (a + b);
            kernel[2 * i] = a + b;
            sum += 2 * (a + b);
        }
        for (int i = 0; i < kernel.length; i += 2) kernel[i] /= sum;
        return kernel;
    }

    static float smooth(float low, float high, float value) {
        float t = unit((value - low) / (high - low));
        return t * t * (3 - 2 * t);
    }

    static float unit(float value) { return Math.max(0, Math.min(1, value)); }

    static float fisheyeRimMix(float x, float y) {
        float length = (float)Math.sqrt(x * x + y * y);
        x /= length;
        y /= length;
        float a = Math.min(directionDistance(x, y, 596, -439), Math.min(
            directionDistance(x, y, -393, -615), directionDistance(x, y, -61, 617)));
        float b = Math.min(directionDistance(x, y, 713, -194), Math.min(
            directionDistance(x, y, 265, -615), directionDistance(x, y, -700, -296)));
        return .5f * (1 + (float)Math.sin((b - a) / (a + b) * Math.PI / 2));
    }

    private static float directionDistance(float x, float y, float dx, float dy) {
        float length = (float)Math.sqrt(dx * dx + dy * dy);
        dx = x - dx / length;
        dy = y - dy / length;
        return (float)Math.sqrt(dx * dx + dy * dy);
    }

    static float softLight(float x, float tint) {
        return (1 - 2 * tint) * x * x + 2 * tint * x;
    }

    // Natural spline used by GPUImageToneCurveFilter, with evenly spaced control points.
    static float[] curve(float... y) {
        int n = y.length;
        float[] second = new float[n], rhs = new float[n];
        for (int i = 1; i < n - 1; i++) {
            float denominator = 4 + second[i - 1];
            second[i] = -1 / denominator;
            rhs[i] = (6 * (y[i + 1] - 2 * y[i] + y[i - 1]) - rhs[i - 1]) / denominator;
        }
        for (int i = n - 2; i > 0; i--) second[i] = second[i] * second[i + 1] + rhs[i];
        float[] table = new float[256];
        for (int i = 0; i < table.length; i++) {
            float position = i * (n - 1) / 255f;
            int left = Math.min(n - 2, (int)position);
            float b = position - left, a = 1 - b;
            table[i] = unit(a * y[left] + b * y[left + 1] +
                ((a * a * a - a) * second[left] + (b * b * b - b) * second[left + 1]) / 6);
        }
        return table;
    }

    static float[] hazeCurve(float amount) {
        float contrast = .045f * amount, lift = .04f * amount;
        float[] first = curve(0, .25f + contrast, .5f, .75f - contrast, 1);
        float[] second = curve(lift, .25f + lift, .5f + lift, .75f - lift, 1 + lift);
        for (int i = 0; i < first.length; i++) first[i] = second[Math.round(first[i] * 255)];
        return first;
    }

    static float[] highlights(float strength) {
        return curve(0, .25f, .5f - .05f * strength, .75f - .18f * strength, 1 - .28f * strength);
    }
}

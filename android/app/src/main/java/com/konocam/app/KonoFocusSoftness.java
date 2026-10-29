package com.konocam.app;

import android.graphics.Bitmap;

final class KonoFocusSoftness {
    static final int MAX_RADIUS = 32;
    private static final float[] LINEAR = new float[256];
    private static final int[] SRGB = new int[4097];
    static {
        for (int i = 0; i < LINEAR.length; i++) {
            double value = i / 255.0;
            LINEAR[i] = (float)(value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4));
        }
        for (int i = 0; i < SRGB.length; i++) {
            double value = i / 4096.0;
            SRGB[i] = (int)Math.round(255 * (value <= .0031308 ? value * 12.92 : 1.055 * Math.pow(value, 1 / 2.4) - .055));
        }
    }

    // LAB's displayed percentage uses the long edge, despite its "width" label.
    static float sigma(int width, int height) { return sigma(width, height, .06); }

    static float sigma(int width, int height, double percent) {
        double safePercent = Double.isFinite(percent) ? Math.max(0, Math.min(.07, percent)) : .06;
        return (float)(Math.max(width, height) * safePercent / 100);
    }

    static float[] kernel(float sigma) {
        float[] weights = new float[MAX_RADIUS + 1];
        if (!(sigma > 0)) { weights[0] = 1; return weights; }
        int radius = Math.min(MAX_RADIUS, (int)Math.ceil(3 * sigma));
        double total = 0;
        for (int i = 0; i <= radius; i++) {
            weights[i] = (float)Math.exp(-.5 * i * i / (sigma * sigma));
            total += weights[i] * (i == 0 ? 1 : 2);
        }
        for (int i = 0; i <= radius; i++) weights[i] /= total;
        return weights;
    }

    static final String GLSL = """
        precision highp float;
        varying vec2 vTexCoord;
        uniform sampler2D uSource;
        uniform vec2 uStep;
        uniform float uFramebufferInput;
        uniform int uRadius;
        uniform float uWeights[33];
        vec3 linearColor(vec3 value) {
            return mix(value / 12.92, pow((value + .055) / 1.055, vec3(2.4)), step(vec3(.04045), value));
        }
        void main() {
            vec2 uv = vec2(vTexCoord.x, mix(vTexCoord.y, 1.0 - vTexCoord.y, uFramebufferInput));
            vec4 center = texture2D(uSource, uv);
            vec3 color = linearColor(center.rgb) * uWeights[0];
            for (int i = 1; i <= 32; i++) {
                if (i > uRadius) break;
                vec2 offset = uStep * float(i);
                color += (linearColor(texture2D(uSource, uv + offset).rgb)
                    + linearColor(texture2D(uSource, uv - offset).rgb)) * uWeights[i];
            }
            color = mix(color * 12.92, 1.055 * pow(max(color, vec3(0.0)), vec3(1.0 / 2.4)) - .055, step(vec3(.0031308), color));
            gl_FragColor = vec4(color, center.a);
        }
        """;

    static void applyCpu(Bitmap image) {
        applyCpu(image, .06);
    }

    static void applyCpu(Bitmap image, double percent) {
        int width = image.getWidth(), height = image.getHeight();
        float sigma = sigma(width, height, percent);
        float[] weights = kernel(sigma);
        int radius = Math.min(MAX_RADIUS, (int)Math.ceil(3 * sigma));
        Bitmap temporary = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            int[] source = new int[width], output = new int[width];
            for (int y = 0; y < height; y++) {
                image.getPixels(source, 0, width, 0, y, width, 1);
                for (int x = 0; x < width; x++) {
                    float red = 0, green = 0, blue = 0;
                    for (int k = -radius; k <= radius; k++) {
                        int pixel = source[Math.max(0, Math.min(width - 1, x + k))];
                        float weight = weights[Math.abs(k)];
                        red += LINEAR[(pixel >>> 16) & 255] * weight;
                        green += LINEAR[(pixel >>> 8) & 255] * weight;
                        blue += LINEAR[pixel & 255] * weight;
                    }
                    output[x] = (source[x] & 0xff000000) | (encode(red) << 16) | (encode(green) << 8) | encode(blue);
                }
                temporary.setPixels(output, 0, width, 0, y, width, 1);
            }
            int rows = radius * 2 + 1;
            int[][] window = new int[rows][width];
            for (int k = -radius; k <= radius; k++) {
                temporary.getPixels(window[Math.floorMod(k, rows)], 0, width, 0, Math.max(0, Math.min(height - 1, k)), width, 1);
            }
            int[] indices = new int[rows];
            for (int y = 0; y < height; y++) {
                for (int k = -radius; k <= radius; k++) indices[k + radius] = Math.floorMod(y + k, rows);
                for (int x = 0; x < width; x++) {
                    float red = 0, green = 0, blue = 0;
                    for (int k = -radius; k <= radius; k++) {
                        int pixel = window[indices[k + radius]][x];
                        float weight = weights[Math.abs(k)];
                        red += LINEAR[(pixel >>> 16) & 255] * weight;
                        green += LINEAR[(pixel >>> 8) & 255] * weight;
                        blue += LINEAR[pixel & 255] * weight;
                    }
                    output[x] = (window[y % rows][x] & 0xff000000) | (encode(red) << 16) | (encode(green) << 8) | encode(blue);
                }
                image.setPixels(output, 0, width, 0, y, width, 1);
                int next = y + radius + 1;
                temporary.getPixels(window[next % rows], 0, width, 0, Math.min(height - 1, next), width, 1);
            }
        } finally { temporary.recycle(); }
    }

    private static int encode(float value) {
        return SRGB[Math.max(0, Math.min(4096, Math.round(value * 4096)))];
    }
}

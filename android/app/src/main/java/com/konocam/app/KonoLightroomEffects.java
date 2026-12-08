package com.konocam.app;

import android.graphics.Bitmap;
import java.util.Random;

/** The saved KONO LAB Lightroom Effects recipe, not an Adobe preset interpreter. */
final class KonoLightroomEffects {
    static final int MAX_SIDE = 2560; // Bound the two camera passes and their source on low-RAM phones.
    static final String WATER_TEXTURE = "assets/42/res/Skin42/filters/water030.jpg";
    private static final float[] LINEAR = new float[256];
    private static final int TABLE_MAX = 16384;
    private static final float[] DENSITY = new float[TABLE_MAX + 1];
    private static final int[] SRGB_FROM_DENSITY = new int[TABLE_MAX + 1];
    private static final float[] GAUSSIAN = new float[4096];
    private static final float[] HALO_COLOR = {1, .30f, .04f};

    static {
        Random random = new Random(0);
        for (int i = 0; i < GAUSSIAN.length; i++) GAUSSIAN[i] = (float)random.nextGaussian();
        for (int i = 0; i < LINEAR.length; i++) {
            double s = i / 255.0;
            LINEAR[i] = (float)(s <= .04045 ? s / 12.92 : Math.pow((s + .055) / 1.055, 2.4));
        }
        for (int i = 0; i <= TABLE_MAX; i++) {
            DENSITY[i] = (float)-Math.log10(Math.max(.0005, i / (double)TABLE_MAX));
            double l = Math.pow(10, -3.4 * i / TABLE_MAX);
            SRGB_FROM_DENSITY[i] = byteValue(255 * (float)(l <= .0031308 ? l * 12.92 : 1.055 * Math.pow(l, 1 / 2.4) - .055));
        }
    }

    static int mixedPixel(int original, int clean, int full) {
        float tone = .18f * (luma(clean) - luma(original)); // .53 tone minus .35 chroma
        int out = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int o = channel(original, shift), s = channel(clean, shift), f = channel(full, shift);
            out |= byteValue(o + .35f * (s - o) + tone + (f - s)) << shift;
        }
        return out;
    }

    static void mix(Bitmap original, Bitmap clean, Bitmap full) {
        int w = full.getWidth();
        int[] a = new int[w], b = new int[w], c = new int[w];
        for (int y = 0; y < full.getHeight(); y++) {
            original.getPixels(a, 0, w, 0, y, w, 1);
            clean.getPixels(b, 0, w, 0, y, w, 1);
            full.getPixels(c, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) c[x] = mixedPixel(a[x], b[x], c[x]);
            full.setPixels(c, 0, w, 0, y, w, 1);
        }
    }

    static void finish(Bitmap image, int seed) {
        int w = image.getWidth(), h = image.getHeight(), sw = (w + 3) / 4, sh = (h + 3) / 4;
        float[] light = new float[sw * sh], mask = new float[light.length];
        int[] row = new int[w];
        for (int y = 0; y < sh; y++) {
            image.getPixels(row, 0, w, 0, y * 4, w, 1);
            for (int x = 0; x < sw; x++) {
                int p = row[x * 4];
                light[y * sw + x] = .2126f * LINEAR[channel(p, 16)] + .7152f * LINEAR[channel(p, 8)] + .0722f * LINEAR[channel(p, 0)];
            }
        }
        // Approximate Black Pro-Mist's small scatter with a quarter-size luminance field.
        double pixelSize = 36000.0 / Math.max(w, h);
        float[] scatter = gaussianBlur(light, sw, sh, 95 / pixelSize / 4);
        for (int i = 0; i < mask.length; i++) mask[i] = Math.max(0, light[i] + .018f * (scatter[i] - light[i]) - .35f) / .65f;
        float[] halo = gaussianBlur(mask, sw, sh, (20 + .35 * 380) / pixelSize / 4);
        Grain grain = new Grain(w, seed);
        for (int y = 0; y < h; y++) {
            image.getPixels(row, 0, w, 0, y, w, 1);
            grain.moveTo(y);
            for (int x = 0; x < w; x++) {
                int cell = (y / 4) * sw + x / 4, p = row[x], out = 0xff000000;
                float diffusion = .018f * (scatter[cell] - light[cell]);
                float glow = .21f * halo[cell] * (1 - .75f * mask[cell]);
                float shared = grain.sample(x, 0);
                for (int k = 0; k < 3; k++) {
                    int shift = 16 - 8 * k;
                    float linear = LINEAR[channel(p, shift)] + diffusion + glow * HALO_COLOR[k];
                    float density = DENSITY[tableIndex(linear)];
                    float weight = Math.min(1, density / .6f) * Math.max(0, 1 - density / 3);
                    density += (shared + grain.sample(x, k + 1)) * (.7071068f * 1.04f * .09f) * weight;
                    out |= SRGB_FROM_DENSITY[tableIndex(density / 3.4f)] << shift;
                }
                row[x] = out;
            }
            image.setPixels(row, 0, w, 0, y, w, 1);
        }
    }

    static float[] gaussianBlur(float[] input, int w, int h, double sigma) {
        int radius = (int)Math.ceil(sigma * 3);
        float[] weights = new float[radius + 1], horizontal = new float[input.length], result = new float[input.length];
        double norm = 1;
        weights[0] = 1;
        for (int i = 1; i <= radius; i++) {
            weights[i] = (float)Math.exp(-.5 * (i / sigma) * (i / sigma));
            norm += 2 * weights[i];
        }
        for (int i = 0; i <= radius; i++) weights[i] /= norm;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            float value = input[i] * weights[0];
            for (int k = 1; k <= radius; k++) {
                value += weights[k] * (input[y * w + Math.max(0, x - k)] + input[y * w + Math.min(w - 1, x + k)]);
            }
            horizontal[i] = value;
        }
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            float value = horizontal[i] * weights[0];
            for (int k = 1; k <= radius; k++) {
                value += weights[k] * (horizontal[Math.max(0, y - k) * w + x] + horizontal[Math.min(h - 1, y + k) * w + x]);
            }
            result[i] = value;
        }
        return result;
    }

    private static final class Grain {
        private final int seed, width;
        private final int[] columns;
        private final float[] fractions;
        private float[] top, bottom;
        private int last = -2;
        private float fy;

        Grain(int pixels, int seed) {
            this.seed = seed;
            width = (int)(pixels / 1.73) + 2;
            columns = new int[pixels];
            fractions = new float[pixels];
            top = new float[width * 4];
            bottom = new float[width * 4];
            for (int x = 0; x < pixels; x++) {
                double gx = x / 1.73;
                columns[x] = (int)gx * 4;
                fractions[x] = (float)(gx - (int)gx);
            }
        }

        void moveTo(int row) {
            double gy = row / 1.73;
            int y = (int)gy;
            fy = (float)(gy - y);
            if (y == last) return;
            if (y == last + 1) {
                float[] oldTop = top;
                top = bottom;
                bottom = oldTop;
            } else fill(top, y);
            fill(bottom, y + 1);
            last = y;
        }

        private void fill(float[] row, int y) {
            for (int i = 0; i < row.length; i++) {
                int hash = (y * row.length + i) * 0x9e3779b1 ^ seed;
                hash = (hash ^ (hash >>> 16)) * 0x7feb352d;
                hash = (hash ^ (hash >>> 15)) * 0x846ca68b;
                row[i] = GAUSSIAN[(hash ^ (hash >>> 16)) & (GAUSSIAN.length - 1)];
            }
        }

        float sample(int x, int channel) {
            int i = columns[x] + channel;
            float fx = fractions[x];
            float a = top[i] + (top[i + 4] - top[i]) * fx;
            float b = bottom[i] + (bottom[i + 4] - bottom[i]) * fx;
            return a + (b - a) * fy;
        }
    }

    private static float luma(int p) { return .299f * channel(p, 16) + .587f * channel(p, 8) + .114f * channel(p, 0); }
    private static int channel(int p, int shift) { return (p >>> shift) & 255; }
    private static int byteValue(float value) { return Math.min(255, Math.max(0, Math.round(value))); }
    private static int tableIndex(float value) { return Math.min(TABLE_MAX, Math.max(0, Math.round(value * TABLE_MAX))); }
}

package com.konocam.app;

import android.graphics.Bitmap;

import static com.konocam.app.KonoNomoStages.*;

final class KonoNomoCpu {
    private KonoNomoCpu() {}

    static void apply(Bitmap bitmap, Effect effect) {
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        float a = effect.a(), b = effect.b(), c = effect.c(), d = effect.d();
        switch (effect.kind()) {
            case TILT, GAUSSIAN -> {
                Pixels blurred = blur(bitmap, a);
                write(bitmap, (pixel, x, y) -> blurred.sample(x, y));
            }
            case MIX -> {
                Pixels first = blur(bitmap, a), second = blur(bitmap, b);
                float[] light = d == .5f ? null : curve(0, d, 1);
                write(bitmap, (pixel, x, y) -> {
                    int soft = second.sample(x, y);
                    if (light != null) soft = map(soft, light);
                    int base = first.sample(x, y);
                    if (c >= 0) return mix(base, soft, c);
                    return pack(base, softLight(red(base), red(soft)),
                        softLight(green(base), green(soft)), softLight(blue(base), blue(soft)));
                });
            }
            case PRISM, BARREL, FISHEYE, BOKEH, ANAMORPHIC, MIXTURE_ZOOM -> warp(bitmap, effect);
            case COLOR -> write(bitmap, (pixel, x, y) -> pack(pixel,
                lerp(red(pixel), softLight(red(pixel), b), a),
                lerp(green(pixel), softLight(green(pixel), c), a),
                lerp(blue(pixel), softLight(blue(pixel), d), a)));
            case HIGHLIGHTS -> {
                float[] table = highlights(a);
                write(bitmap, (pixel, x, y) -> map(pixel, table));
            }
            case HAZE -> {
                Pixels blur = blur(bitmap, 2.5f * a);
                float[] tone = hazeCurve(a);
                write(bitmap, (pixel, x, y) -> {
                    int soft = map(blur.sample(x, y), tone);
                    float luma = .2126f * red(soft) + .7152f * green(soft) + .0722f * blue(soft);
                    return pack(pixel, haze(red(pixel), red(soft), luma, a),
                        haze(green(pixel), green(soft), luma, a), haze(blue(pixel), blue(soft), luma, a));
                });
            }
            default -> { }
        }
    }

    static void applySkyLut(Bitmap bitmap, SkyLut sky) {
        float[] rgb = new float[3];
        write(bitmap, (pixel, x, y) -> {
            float r = red(pixel), g = green(pixel), b = blue(pixel);
            KonoImageProcessor.sampleLut(sky.rgb(), r, g, b, rgb);
            return pack(pixel, lerp(r, rgb[0], sky.strength()), lerp(g, rgb[1], sky.strength()),
                lerp(b, rgb[2], sky.strength()));
        });
    }

    private static void warp(Bitmap bitmap, Effect effect) {
        Pixels source = new Pixels(bitmap);
        float a = effect.a(), b = effect.b();
        float longer = Math.max(source.width, source.height), shorter = Math.min(source.width, source.height);
        Pixels rim = effect.kind() == FISHEYE && effect.c() <= 0 ? blur(bitmap, 12 * b / 2) : null;
        write(bitmap, (pixel, x, y) -> {
            float dx = x - .5f, dy = y - .5f;
            return switch (effect.kind()) {
                case PRISM -> prism(source, pixel, x, y, dx, dy, a, b);
                case BARREL -> {
                    float scale = barrelScale(4 * (dx * dx + dy * dy), a, b);
                    yield source.sample(.5f + dx * scale, .5f + dy * scale);
                }
                case MIXTURE_ZOOM -> source.sample(.5f + dx / a, .5f + dy / a);
                case FISHEYE -> fisheye(source, rim, dx * source.width / shorter, dy * source.height / shorter, a, b, effect.c() > 0);
                case BOKEH -> bokeh(source, pixel, x, y, dx, dy, longer, shorter);
                case ANAMORPHIC -> {
                    float r = red(pixel), g = green(pixel), blue = blue(pixel);
                    for (int i = 1; i <= 6; i++) {
                        int left = source.sample(x - i * .036f, y), right = source.sample(x + i * .036f, y);
                        float weight = a * .21f / i;
                        r += Math.max(0, Math.max(red(left), red(right)) - .78f) * weight;
                        g += Math.max(0, Math.max(green(left), green(right)) - .78f) * weight;
                        blue += Math.max(0, Math.max(blue(left), blue(right)) - .78f) * weight;
                    }
                    yield pack(pixel, r, g, blue);
                }
                default -> pixel;
            };
        });
    }

    private static int prism(Pixels src, int pixel, float x, float y, float dx, float dy, float strength, float refraction) {
        float radius = (float)Math.sqrt(dx * dx + dy * dy);
        if (radius <= PRISM_RADIUS) return pixel;
        float spread = (radius - PRISM_RADIUS) * strength * refraction;
        int taps = prismTaps(spread);
        float r = 0, g = 0, b = 0;
        for (int i = 0; i < taps; i++) {
            float t = 1 + (float)i / taps;
            float offset = (t * t - 2.3f) * spread / radius;
            int color = src.sample(x + dy * offset, y - dx * offset);
            if (i >= taps / 2) r += red(color);
            if (i >= taps / 4 && i < taps * 3 / 4) g += green(color);
            if (i < taps / 2) b += blue(color);
        }
        float weight = 2f / taps;
        return pack(0xff000000, r * weight, g * weight, b * weight);
    }

    private static int fisheye(Pixels source, Pixels blur, float x, float y, float eta, float zoom, boolean hardEdge) {
        float radius = (float)Math.sqrt(x * x + y * y);
        if (radius >= .5f) return 0xff000000;
        float scale = fisheyeScale(radius, eta, zoom);
        x *= scale;
        y *= scale;
        int base = source.sample(.5f + x, .5f + y);
        if (hardEdge || radius <= .48f) return base;
        float r = 0, g = 0, b = 0;
        for (int i = 0; i < 8; i++) {
            int color = blur.sample(.5f + x, .5f + y);
            float weight = switch (i) {
                case 0 -> .10f;
                case 4 -> .62f;
                case 1, 7 -> .02f;
                case 2, 6 -> .04f;
                default -> .08f;
            };
            r += red(color) * weight;
            g += green(color) * weight;
            b += blue(color) * weight;
            float nextX = (x - y) * .70710678f;
            y = (x + y) * .70710678f;
            x = nextX;
        }
        float rim = fisheyeRimMix(x, y), tint = .5f + .3f * rim;
        float mix = unit((radius - (.485f - .005f * rim)) / Math.max(.005f * rim, 1e-6f));
        float edge = unit((.5f - radius) / .01f);
        return pack(0xff000000, lerp(red(base), r * tint, mix) * edge,
            lerp(green(base), g * tint, mix) * edge, lerp(blue(base), b * tint, mix) * edge);
    }

    private static final float[] BOKEH_X = new float[16], BOKEH_Y = new float[16];
    static {
        for (int i = 0; i < 16; i++) {
            double radius = Math.sqrt((i + .5) / 16) * .023;
            BOKEH_X[i] = (float)(radius * .55 * Math.cos(i * 2.39996323));
            BOKEH_Y[i] = (float)(radius * Math.sin(i * 2.39996323));
        }
    }

    private static int bokeh(Pixels source, int pixel, float x, float y, float dx, float dy, float longSide, float shortSide) {
        float px = dx * source.width / shortSide, py = dy * source.height / shortSide;
        float depth = smooth(.19f, .62f, (float)Math.sqrt(px * px + py * py));
        if (depth == 0) return pixel;
        float distance = (float)Math.sqrt(dx * dx + dy * dy);
        float r = red(pixel), g = green(pixel), b = blue(pixel), total = 1;
        float scaleX = depth * longSide / (source.width * distance), scaleY = depth * longSide / (source.height * distance);
        for (int i = 0; i < 16; i++) {
            int color = source.sample(x + scaleX * (dx * BOKEH_X[i] - dy * BOKEH_Y[i]),
                y + scaleY * (dy * BOKEH_X[i] + dx * BOKEH_Y[i]));
            float level = .1f + luma(color), weight = level * level * level + .1f;
            total += weight;
            r += red(color) * weight;
            g += green(color) * weight;
            b += blue(color) * weight;
        }
        return pack(pixel, lerp(red(pixel), r / total, depth), lerp(green(pixel), g / total, depth),
            lerp(blue(pixel), b / total, depth));
    }

    private static Pixels blur(Bitmap bitmap, float sigma) {
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        // Keep the CPU fallback bounded. Bilinear taps still use the same normalized scan offsets.
        // Preserve the smaller blur kernels at full resolution so a 1px blur does not become a resize.
        float scale = Math.min(1, Math.max(1600, 9000 / Math.max(1, sigma)) / Math.max(width, height));
        Bitmap small = Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(width * scale)),
            Math.max(1, Math.round(height * scale)), true);
        Pixels input;
        try { input = new Pixels(small); }
        finally { if (small != bitmap) small.recycle(); }
        float[] kernel = gaussian(sigma);
        float offset = Math.max(width, height) / 3000f;
        Pixels scratch = new Pixels(input.width, input.height);
        blurAxis(input, scratch, kernel, offset / width, 0);
        blurAxis(scratch, input, kernel, 0, offset / height);
        return input;
    }

    private static void blurAxis(Pixels input, Pixels output, float[] kernel, float dx, float dy) {
        for (int y = 0; y < input.height; y++) {
            float v = (y + .5f) / input.height;
            for (int x = 0; x < input.width; x++) {
                float u = (x + .5f) / input.width;
                int base = input.at(x, y);
                float r = red(base) * kernel[0], g = green(base) * kernel[0], b = blue(base) * kernel[0];
                for (int i = 1; i < kernel.length && kernel[i + 1] > 0; i += 2) {
                    int left = input.sample(u - dx * kernel[i], v - dy * kernel[i]);
                    int right = input.sample(u + dx * kernel[i], v + dy * kernel[i]);
                    r += (red(left) + red(right)) * kernel[i + 1];
                    g += (green(left) + green(right)) * kernel[i + 1];
                    b += (blue(left) + blue(right)) * kernel[i + 1];
                }
                output.pixels[y * input.width + x] = pack(base, r, g, b);
            }
        }
    }

    private static float haze(float x, float blurred, float luma, float amount) {
        float muted = lerp(blurred, luma, .2f * amount);
        return 1 - (1 - muted) * (1 - x * .3f * amount);
    }

    private static int map(int p, float[] curve) {
        return pack(p, curve[p >>> 16 & 255], curve[p >>> 8 & 255], curve[p & 255]);
    }

    private static float luma(int p) { return .299f * red(p) + .587f * green(p) + .114f * blue(p); }
    private static float red(int p) { return (p >>> 16 & 255) / 255f; }
    private static float green(int p) { return (p >>> 8 & 255) / 255f; }
    private static float blue(int p) { return (p & 255) / 255f; }
    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
    private static int pack(int alpha, float r, float g, float b) {
        return (alpha & 0xff000000) | Math.round(255 * unit(r)) << 16 |
            Math.round(255 * unit(g)) << 8 | Math.round(255 * unit(b));
    }
    private static int mix(int a, int b, float t) {
        return pack(a, lerp(red(a), red(b), t), lerp(green(a), green(b), t), lerp(blue(a), blue(b), t));
    }

    private interface PixelEffect { int apply(int pixel, float x, float y); }

    private static void write(Bitmap bitmap, PixelEffect operation) {
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1);
            for (int x = 0; x < width; x++) row[x] = operation.apply(row[x], (x + .5f) / width, (y + .5f) / height);
            bitmap.setPixels(row, 0, width, 0, y, width, 1);
        }
    }

    private static final class Pixels {
        final int width, height;
        final int[] pixels;

        Pixels(int width, int height) {
            this.width = width;
            this.height = height;
            pixels = new int[width * height];
        }

        Pixels(Bitmap bitmap) {
            this(bitmap.getWidth(), bitmap.getHeight());
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        }

        int at(int x, int y) { return pixels[y * width + x]; }

        int sample(float u, float v) {
            float x = Math.max(0, Math.min(width - 1, u * width - .5f));
            float y = Math.max(0, Math.min(height - 1, v * height - .5f));
            int x0 = (int)x, y0 = (int)y;
            int x1 = Math.min(x0 + 1, width - 1), y1 = Math.min(y0 + 1, height - 1);
            int a = at(x0, y0), b = at(x1, y0), c = at(x0, y1), d = at(x1, y1);
            float h = x - x0, k = y - y0;
            return pack(a, lerp(lerp(red(a), red(b), h), lerp(red(c), red(d), h), k),
                lerp(lerp(green(a), green(b), h), lerp(green(c), green(d), h), k),
                lerp(lerp(blue(a), blue(b), h), lerp(blue(c), blue(d), h), k));
        }
    }
}

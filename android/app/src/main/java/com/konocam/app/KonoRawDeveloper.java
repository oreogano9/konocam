package com.konocam.app;

import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.util.Log;

import androidx.exifinterface.media.ExifInterface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * RAW mode: the camera writes a DNG plus a normal JPEG from the same exposure. The DNG is developed here,
 * then its colours and contrast are matched to that JPEG (a fitted colour curve, baked into a 3D lookup),
 * and the result replaces the JPEG as the photo the rest of KONO develops. If anything fails, the
 * camera's own JPEG stays, so a shot is never lost.
 */
final class KonoRawDeveloper {
    private static final String TAG = "KonoRaw";
    private static final int FIT_MAX_SIDE = 256;
    private static final int LUT = 33;
    private static final int TERMS = 20;

    private KonoRawDeveloper() {}

    static File dngFor(File jpeg) { return new File(jpeg.getPath() + ".dng"); }

    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CountDownLatch> WRITING =
        new java.util.concurrent.ConcurrentHashMap<>();

    /** The camera is about to write {@code dng}; developing waits until {@link #dngReady} is called. */
    static void expectDng(File dng) { WRITING.put(dng.getPath(), new java.util.concurrent.CountDownLatch(1)); }

    /** True when a DNG exists or is still being written for this capture (the shot completes on the JPEG). */
    static boolean hasDng(File jpeg) {
        File dng = dngFor(jpeg);
        return WRITING.containsKey(dng.getPath()) || dng.isFile();
    }

    static void dngReady(File dng) {
        java.util.concurrent.CountDownLatch latch = WRITING.remove(dng.getPath());
        if (latch != null) latch.countDown();
    }

    private static void awaitDng(File dng) {
        java.util.concurrent.CountDownLatch latch = WRITING.get(dng.getPath());
        if (latch == null) return;
        try {
            if (!latch.await(15, java.util.concurrent.TimeUnit.SECONDS)) Log.w(TAG, "DNG still writing after 15 s");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Develops the DNG next to {@code jpeg} into {@code jpeg}; returns true when the RAW was used. */
    static boolean developIfPresent(File jpeg) {
        File dng = dngFor(jpeg);
        long waitStart = System.currentTimeMillis();
        boolean wasWriting = WRITING.containsKey(dng.getPath());
        awaitDng(dng);
        Log.i(TAG, "develop " + jpeg.getName() + " dng=" + dng.isFile() + " writing=" + wasWriting
            + " waited " + (System.currentTimeMillis() - waitStart) + " ms");
        if (!dng.isFile()) return false;
        long started = System.currentTimeMillis();
        Bitmap raw = null, reference = null;
        String path = "fast";
        try {
            if (dng.length() <= 0) throw new IOException("Empty DNG");
            reference = decode(jpeg, FIT_MAX_SIDE);
            Frame frame;
            long decoded;
            float[] lut = null;
            KonoDngSensor sensor = null;
            try { sensor = KonoDngSensor.open(dng); }
            catch (Throwable unsupported) { Log.w(TAG, "Fast DNG read unavailable; using the platform decoder", unsupported); }
            if (sensor != null) {
                // Frame on a cheap half-size image, then demosaic only the cropped area at full resolution.
                Bitmap half = sensor.halfSize();
                decoded = System.currentTimeMillis();
                float[] fastLut;
                try {
                    frame = register(half, reference);
                    // Fit the colour match on the framed half-size image, then apply it inside the demosaic.
                    Bitmap framed = half;
                    if (frame.degrees != 0) framed = rotate(Bitmap.createBitmap(half), frame.degrees);
                    framed = crop(framed, frame);
                    Bitmap thumb = areaScale(framed, reference.getWidth(), reference.getHeight());
                    fastLut = fitLut(thumb, reference);
                    if (thumb != framed) thumb.recycle();
                    if (framed != half) framed.recycle();
                } finally { half.recycle(); }
                raw = sensor.develop(sensorRegion(frame, sensor.width, sensor.height), fastLut);
                if (frame.degrees != 0) raw = rotate(raw, frame.degrees);
                lut = fastLut;
            } else {
                path = "platform";
                raw = decode(dng, 0);
                decoded = System.currentTimeMillis();
                // The RAW is always the whole sensor; the camera JPEG is turned and cropped by the zoom.
                // Find that frame inside the RAW (rotation, scale, centre), crop to it, then fit colours on
                // pixels that really line up. Fitting misaligned pixels flattens contrast and colour.
                frame = register(raw, reference);
                if (frame.degrees != 0) raw = rotate(raw, frame.degrees);
                raw = crop(raw, frame);
            }
            long registered = System.currentTimeMillis();
            if (lut == null) lut = fitLut(areaScale(raw, reference.getWidth(), reference.getHeight()), reference);
            long fitted = System.currentTimeMillis();
            if (sensor == null) applyLut(raw, lut);
            long applied = System.currentTimeMillis();
            File temp = new File(jpeg.getPath() + ".dev.tmp");
            try (FileOutputStream out = new FileOutputStream(temp)) {
                if (!raw.compress(Bitmap.CompressFormat.JPEG, 98, out)) throw new IOException("JPEG encode failed");
                out.getFD().sync();
            }
            copyExif(jpeg, temp);
            if (!temp.renameTo(jpeg)) { temp.delete(); throw new IOException("Could not replace the camera JPEG"); }
            Log.i(TAG, "RAW developed (" + path + ") " + raw.getWidth() + "x" + raw.getHeight() + " rot=" + frame.degrees
                + String.format(java.util.Locale.US, " zoom=%.3f off=%.3f,%.3f match=%.3f", frame.scale, frame.offsetX, frame.offsetY, frame.score)
                + " in " + (System.currentTimeMillis() - started) + " ms (read " + (decoded - started)
                + ", frame+demosaic " + (registered - decoded) + ", fit " + (fitted - registered) + ", colour " + (applied - fitted)
                + ", save " + (System.currentTimeMillis() - applied) + ")");
            return true;
        } catch (Throwable error) {
            Log.w(TAG, "RAW develop failed; keeping the camera JPEG", error);
            return false;
        } finally {
            dng.delete();
            if (raw != null) raw.recycle();
            if (reference != null) reference.recycle();
        }
    }

    static void discard(File jpeg) { dngFor(jpeg).delete(); }

    static Bitmap decode(File file, int maxSide) throws IOException {
        Bitmap bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, source) -> {
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setMutableRequired(true);
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
            if (maxSide > 0) {
                android.util.Size size = info.getSize();
                float scale = Math.min(1f, maxSide / (float)Math.max(size.getWidth(), size.getHeight()));
                decoder.setTargetSize(Math.max(1, Math.round(size.getWidth() * scale)), Math.max(1, Math.round(size.getHeight() * scale)));
            }
        });
        if (bitmap.getConfig() != Bitmap.Config.ARGB_8888) {
            Bitmap copy = bitmap.copy(Bitmap.Config.ARGB_8888, true);
            bitmap.recycle();
            if (copy == null) throw new IOException("Out of memory converting RAW");
            bitmap = copy;
        }
        return bitmap;
    }

    /**
     * Shrinks by averaging every source pixel into its output cell (a box filter), like the JPEG decoder's own
     * downscale of the reference. createScaledBitmap only samples 2x2 pixels per output pixel when shrinking ~8x,
     * so the fit's input kept full sensor noise while its target was smooth: least squares then shrinks the fitted
     * slopes toward the mean (regression dilution), and chroma, a small signal next to chroma noise, lost the
     * most. That made RAW shots ~14% less colourful than their JPEG (up to ~30% in dim, noisy light).
     */
    static Bitmap areaScale(Bitmap source, int w, int h) {
        int sw = source.getWidth(), sh = source.getHeight();
        if (sw <= w || sh <= h) return Bitmap.createScaledBitmap(source, w, h, true);
        long[] sum = new long[w * h * 3];
        int[] count = new int[w * h];
        int[] row = new int[sw];
        int[] cellX = new int[sw];
        for (int x = 0; x < sw; x++) cellX[x] = Math.min(w - 1, (int)((long)x * w / sw));
        for (int y = 0; y < sh; y++) {
            source.getPixels(row, 0, sw, 0, y, sw, 1);
            int base = Math.min(h - 1, (int)((long)y * h / sh)) * w;
            for (int x = 0; x < sw; x++) {
                int p = row[x], cell = base + cellX[x], i = cell * 3;
                sum[i] += (p >> 16) & 255; sum[i + 1] += (p >> 8) & 255; sum[i + 2] += p & 255;
                count[cell]++;
            }
        }
        int[] out = new int[w * h];
        for (int cell = 0; cell < out.length; cell++) {
            int n = Math.max(1, count[cell]), i = cell * 3;
            out[cell] = 0xff000000 | (int)((sum[i] + n / 2) / n) << 16 | (int)((sum[i + 1] + n / 2) / n) << 8 | (int)((sum[i + 2] + n / 2) / n);
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888);
    }

    private static Bitmap rotate(Bitmap source, int degrees) {
        Matrix m = new Matrix();
        m.postRotate(degrees);
        Bitmap out = Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), m, true);
        if (out != source) source.recycle();
        return out;
    }

    static final class Frame {
        int degrees;
        /** Zoom of the JPEG relative to the RAW (1 = same field of view). */
        float scale = 1f;
        /** Crop centre offset, as a fraction of the RAW width/height. */
        float offsetX, offsetY;
        /** Width / height of the camera JPEG frame. */
        float aspect = 4f / 3f;
        double score = Double.MAX_VALUE;
    }

    /**
     * Finds the camera JPEG's frame inside the RAW: each plausible rotation, then a coarse zoom sweep,
     * then a fine zoom + centre search, all on small luma images (correlation distance, lower is better).
     */
    static Frame register(Bitmap raw, Bitmap fullReference) {
        // Registration runs on a 128 px wide reference: plenty for framing, and ~4x cheaper than the fit size.
        int rw = Math.min(128, fullReference.getWidth());
        int rh = Math.max(1, Math.round(rw * fullReference.getHeight() / (float)fullReference.getWidth()));
        Bitmap reference = Bitmap.createScaledBitmap(fullReference, rw, rh, true);
        float[] ref = normalize(luma(reference));
        if (reference != fullReference) reference.recycle();
        Frame best = new Frame();
        for (int degrees = 0; degrees < 360; degrees += 90) {
            boolean swapped = degrees % 180 != 0;
            int w = swapped ? raw.getHeight() : raw.getWidth(), h = swapped ? raw.getWidth() : raw.getHeight();
            if ((w > h) != (rw > rh) && w != h) continue;
            int tw = rw * 2, th = Math.max(1, Math.round(tw * h / (float)w));
            Matrix m = new Matrix();
            m.postRotate(degrees);
            m.postScale(tw / (float)w, th / (float)h);
            Bitmap small = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), m, true);
            float[] thumb = luma(small);
            int sw = small.getWidth(), sh = small.getHeight();
            small.recycle();
            float[] sample = new float[rw * rh];
            Frame candidate = new Frame();
            candidate.degrees = degrees;
            candidate.aspect = rw / (float)rh;
            for (float scale = 1f; scale <= 4.01f; scale *= 1.02f) {
                score(candidate, thumb, sw, sh, scale, 0, 0, sample, ref, rw, rh);
            }
            float coarse = candidate.scale;
            for (float scale = coarse * 0.97f; scale <= coarse * 1.03f; scale += coarse * 0.005f) {
                for (int dy = -3; dy <= 3; dy++) for (int dx = -3; dx <= 3; dx++) {
                    score(candidate, thumb, sw, sh, scale, dx / (float)sw, dy / (float)sh, sample, ref, rw, rh);
                }
            }
            if (candidate.score < best.score) best = candidate;
        }
        return best;
    }

    private static void score(Frame frame, float[] thumb, int sw, int sh, float scale, float ox, float oy,
                              float[] sample, float[] ref, int rw, int rh) {
        // Crop with the reference's aspect, centred (plus offset), then bilinear-sample it at reference size.
        float aspect = rw / (float)rh;
        float cw = Math.min(sw, sh * aspect) / scale, ch = cw / aspect;
        float x0 = sw / 2f + ox * sw - cw / 2f, y0 = sh / 2f + oy * sh - ch / 2f;
        if (x0 < -0.5f || y0 < -0.5f || x0 + cw > sw + 0.5f || y0 + ch > sh + 0.5f) return;
        float stepX = cw / rw, stepY = ch / rh;
        for (int y = 0; y < rh; y++) {
            float fy = Math.max(0, Math.min(sh - 1.001f, y0 + (y + 0.5f) * stepY - 0.5f));
            int iy = (int)fy; float ty = fy - iy;
            for (int x = 0; x < rw; x++) {
                float fx = Math.max(0, Math.min(sw - 1.001f, x0 + (x + 0.5f) * stepX - 0.5f));
                int ix = (int)fx; float tx = fx - ix;
                int i = iy * sw + ix;
                float top = thumb[i] + (thumb[i + 1] - thumb[i]) * tx;
                float bottom = thumb[i + sw] + (thumb[i + sw + 1] - thumb[i + sw]) * tx;
                sample[y * rw + x] = top + (bottom - top) * ty;
            }
        }
        double score = correlationDistance(sample, ref);
        if (score < frame.score) { frame.score = score; frame.scale = scale; frame.offsetX = ox; frame.offsetY = oy; }
    }

    /** The registered frame as a rectangle in an image of {@code w} x {@code h} (already rotated). */
    private static android.graphics.RectF cropRect(int w, int h, Frame frame) {
        float aspect = frame.aspect;
        float cw = Math.min(w, h * aspect) / frame.scale, ch = cw / aspect;
        float x = w / 2f + frame.offsetX * w - cw / 2f, y = h / 2f + frame.offsetY * h - ch / 2f;
        x = Math.max(0, Math.min(w - 1, x)); y = Math.max(0, Math.min(h - 1, y));
        return new android.graphics.RectF(x, y, Math.min(w, x + cw), Math.min(h, y + ch));
    }

    /**
     * The registered frame in unrotated sensor coordinates, so only that area is demosaiced. Matches
     * {@link #rotate}: a clockwise turn by {@code degrees} of a W x H image.
     */
    static android.graphics.Rect sensorRegion(Frame frame, int w, int h) {
        boolean swapped = frame.degrees % 180 != 0;
        int rw = swapped ? h : w, rh = swapped ? w : h;
        android.graphics.RectF c = cropRect(rw, rh, frame);
        float left, top, right, bottom;
        switch (frame.degrees) {
            case 90 -> { left = c.top; right = c.bottom; top = h - c.right; bottom = h - c.left; }
            case 180 -> { left = w - c.right; right = w - c.left; top = h - c.bottom; bottom = h - c.top; }
            case 270 -> { left = w - c.bottom; right = w - c.top; top = c.left; bottom = c.right; }
            default -> { left = c.left; right = c.right; top = c.top; bottom = c.bottom; }
        }
        return new android.graphics.Rect(Math.max(0, Math.round(left)), Math.max(0, Math.round(top)),
            Math.min(w, Math.round(right)), Math.min(h, Math.round(bottom)));
    }

    /** Crops the (already rotated) full RAW to the registered frame. */
    private static Bitmap crop(Bitmap raw, Frame frame) {
        if (frame.scale <= 1.004f && Math.abs(frame.offsetX) < 0.002f && Math.abs(frame.offsetY) < 0.002f) return raw;
        int w = raw.getWidth(), h = raw.getHeight();
        float aspect = frame.aspect;
        float cw = Math.min(w, h * aspect) / frame.scale, ch = cw / aspect;
        int x = Math.round(w / 2f + frame.offsetX * w - cw / 2f), y = Math.round(h / 2f + frame.offsetY * h - ch / 2f);
        x = Math.max(0, Math.min(w - 1, x)); y = Math.max(0, Math.min(h - 1, y));
        int cwi = Math.max(1, Math.min(w - x, Math.round(cw))), chi = Math.max(1, Math.min(h - y, Math.round(ch)));
        Bitmap out = Bitmap.createBitmap(raw, x, y, cwi, chi);
        if (out != raw) raw.recycle();
        return out;
    }

    private static float[] normalize(float[] values) {
        double mean = 0;
        for (float v : values) mean += v;
        mean /= values.length;
        for (int i = 0; i < values.length; i++) values[i] -= (float)mean;
        return values;
    }

    private static float[] luma(Bitmap b) {
        int[] px = new int[b.getWidth() * b.getHeight()];
        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        float[] out = new float[px.length];
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            out[i] = 0.299f * ((p >> 16) & 255) + 0.587f * ((p >> 8) & 255) + 0.114f * (p & 255);
        }
        return out;
    }

    private static double correlationDistance(float[] a, float[] b) {
        double ma = 0, mb = 0;
        for (int i = 0; i < a.length; i++) { ma += a[i]; mb += b[i]; }
        ma /= a.length; mb /= b.length;
        double ab = 0, aa = 0, bb = 0;
        for (int i = 0; i < a.length; i++) {
            double x = a[i] - ma, y = b[i] - mb;
            ab += x * y; aa += x * x; bb += y * y;
        }
        return 1 - ab / Math.sqrt(Math.max(1e-9, aa * bb));
    }

    private static void terms(double r, double g, double b, double[] t) {
        t[0] = 1; t[1] = r; t[2] = g; t[3] = b;
        t[4] = r * r; t[5] = g * g; t[6] = b * b; t[7] = r * g; t[8] = r * b; t[9] = g * b;
        t[10] = r * r * r; t[11] = g * g * g; t[12] = b * b * b; t[13] = r * g * b;
        t[14] = r * r * g; t[15] = r * r * b; t[16] = g * g * r; t[17] = g * g * b; t[18] = b * b * r; t[19] = b * b * g;
    }

    /** Least-squares cubic colour transform RAW -> camera JPEG, evaluated into a LUT x LUT x LUT table. */
    static float[] fitLut(Bitmap raw, Bitmap reference) {
        int n = raw.getWidth() * raw.getHeight();
        int[] a = new int[n], b = new int[n];
        raw.getPixels(a, 0, raw.getWidth(), 0, 0, raw.getWidth(), raw.getHeight());
        reference.getPixels(b, 0, reference.getWidth(), 0, 0, reference.getWidth(), reference.getHeight());
        double[][] ata = new double[TERMS][TERMS];
        double[][] aty = new double[3][TERMS];
        double[] t = new double[TERMS];
        for (int i = 0; i < n; i++) {
            terms(((a[i] >> 16) & 255) / 255.0, ((a[i] >> 8) & 255) / 255.0, (a[i] & 255) / 255.0, t);
            double[] y = {((b[i] >> 16) & 255) / 255.0, ((b[i] >> 8) & 255) / 255.0, (b[i] & 255) / 255.0};
            for (int j = 0; j < TERMS; j++) {
                for (int k = j; k < TERMS; k++) ata[j][k] += t[j] * t[k];
                for (int c = 0; c < 3; c++) aty[c][j] += t[j] * y[c];
            }
        }
        for (int j = 0; j < TERMS; j++) {
            for (int k = 0; k < j; k++) ata[j][k] = ata[k][j];
            ata[j][j] += 1e-3 * n / 10000.0; // light ridge keeps rarely seen colours sane
        }
        double[][] coeff = new double[3][];
        for (int c = 0; c < 3; c++) coeff[c] = solve(ata, aty[c]);
        float[] lut = new float[LUT * LUT * LUT * 3];
        int o = 0;
        for (int bi = 0; bi < LUT; bi++) for (int gi = 0; gi < LUT; gi++) for (int ri = 0; ri < LUT; ri++) {
            double r = ri / (LUT - 1.0), g = gi / (LUT - 1.0), bl = bi / (LUT - 1.0);
            terms(r, g, bl, t);
            for (int c = 0; c < 3; c++) {
                double v = 0;
                for (int j = 0; j < TERMS; j++) v += coeff[c][j] * t[j];
                lut[o++] = (float)Math.max(0, Math.min(1, v));
            }
        }
        return lut;
    }

    private static double[] solve(double[][] m, double[] y) {
        int n = y.length;
        double[][] a = new double[n][n + 1];
        for (int i = 0; i < n; i++) { System.arraycopy(m[i], 0, a[i], 0, n); a[i][n] = y[i]; }
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int r = col + 1; r < n; r++) if (Math.abs(a[r][col]) > Math.abs(a[pivot][col])) pivot = r;
            double[] tmp = a[col]; a[col] = a[pivot]; a[pivot] = tmp;
            double d = a[col][col];
            if (Math.abs(d) < 1e-12) continue;
            for (int r = 0; r < n; r++) {
                if (r == col) continue;
                double f = a[r][col] / d;
                if (f == 0) continue;
                for (int k = col; k <= n; k++) a[r][k] -= f * a[col][k];
            }
        }
        double[] x = new double[n];
        for (int i = 0; i < n; i++) x[i] = Math.abs(a[i][i]) < 1e-12 ? 0 : a[i][n] / a[i][i];
        return x;
    }

    /** Trilinear lookup of one ARGB pixel. */
    static int lookup(int p, float[] lut) {
        final float s = (LUT - 1) / 255f;
        final int strideG = LUT * 3, strideB = LUT * LUT * 3;
        float fr = ((p >> 16) & 255) * s, fg = ((p >> 8) & 255) * s, fb = (p & 255) * s;
        int r0 = Math.min((int)fr, LUT - 2), g0 = Math.min((int)fg, LUT - 2), b0 = Math.min((int)fb, LUT - 2);
        float dr = fr - r0, dg = fg - g0, db = fb - b0;
        int base = b0 * strideB + g0 * strideG + r0 * 3;
        int out = p & 0xff000000;
        for (int c = 0; c < 3; c++) {
            int i = base + c;
            float c00 = lut[i] + (lut[i + 3] - lut[i]) * dr;
            float c10 = lut[i + strideG] + (lut[i + strideG + 3] - lut[i + strideG]) * dr;
            float c01 = lut[i + strideB] + (lut[i + strideB + 3] - lut[i + strideB]) * dr;
            float c11 = lut[i + strideB + strideG] + (lut[i + strideB + strideG + 3] - lut[i + strideB + strideG]) * dr;
            float c0 = c00 + (c10 - c00) * dg, c1 = c01 + (c11 - c01) * dg;
            int v = Math.round((c0 + (c1 - c0) * db) * 255f);
            out |= Math.max(0, Math.min(255, v)) << (16 - 8 * c);
        }
        return out;
    }

    /** Trilinear lookup, row by row, in place. */
    static void applyLut(Bitmap bitmap, float[] lut) {
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        int[] row = new int[w];
        final float s = (LUT - 1) / 255f;
        final int strideG = LUT * 3, strideB = LUT * LUT * 3;
        for (int y = 0; y < h; y++) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                int p = row[x];
                float fr = ((p >> 16) & 255) * s, fg = ((p >> 8) & 255) * s, fb = (p & 255) * s;
                int r0 = Math.min((int)fr, LUT - 2), g0 = Math.min((int)fg, LUT - 2), b0 = Math.min((int)fb, LUT - 2);
                float dr = fr - r0, dg = fg - g0, db = fb - b0;
                int base = b0 * strideB + g0 * strideG + r0 * 3;
                int out = p & 0xff000000;
                for (int c = 0; c < 3; c++) {
                    int i = base + c;
                    float c00 = lut[i] + (lut[i + 3] - lut[i]) * dr;
                    float c10 = lut[i + strideG] + (lut[i + strideG + 3] - lut[i + strideG]) * dr;
                    float c01 = lut[i + strideB] + (lut[i + strideB + 3] - lut[i + strideB]) * dr;
                    float c11 = lut[i + strideB + strideG] + (lut[i + strideB + strideG + 3] - lut[i + strideB + strideG]) * dr;
                    float c0 = c00 + (c10 - c00) * dg, c1 = c01 + (c11 - c01) * dg;
                    int v = Math.round((c0 + (c1 - c0) * db) * 255f);
                    out |= Math.max(0, Math.min(255, v)) << (16 - 8 * c);
                }
                row[x] = out;
            }
            bitmap.setPixels(row, 0, w, 0, y, w, 1);
        }
    }

    private static final String[] EXIF_TAGS = {
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_FLASH
    };

    static void copyExif(File from, File to) {
        try {
            ExifInterface src = new ExifInterface(from.getAbsolutePath());
            ExifInterface dst = new ExifInterface(to.getAbsolutePath());
            for (String tag : EXIF_TAGS) {
                String value = src.getAttribute(tag);
                if (value != null) dst.setAttribute(tag, value);
            }
            dst.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(ExifInterface.ORIENTATION_NORMAL));
            dst.setAttribute(ExifInterface.TAG_SOFTWARE, "KONO CAM RAW");
            dst.saveAttributes();
        } catch (Exception error) {
            Log.w(TAG, "EXIF copy failed", error);
        }
    }
}

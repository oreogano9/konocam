package com.konocam.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import androidx.exifinterface.media.ExifInterface;

/** Orthogonal EXIF transforms do not need an intermediate rotated full-size image. */
final class KonoImageNormalizer {
    static Bitmap normalize(Bitmap source, int requestedWidth, int requestedHeight,
                            double cropFactor, boolean mirrored, int orientation, boolean singleUseLab) {
        return normalize(source, requestedWidth, requestedHeight, cropFactor, mirrored, orientation, singleUseLab, false);
    }

    static Bitmap normalize(Bitmap source, int requestedWidth, int requestedHeight,
                            double cropFactor, boolean mirrored, int orientation, boolean singleUseLab, boolean fixedCanvas) {
        Matrix transform = orientationMatrix(orientation, mirrored);
        RectF orientedBounds = new RectF(0, 0, source.getWidth(), source.getHeight());
        transform.mapRect(orientedBounds);
        int orientedWidth = Math.round(orientedBounds.width());
        int orientedHeight = Math.round(orientedBounds.height());
        transform.postTranslate(-orientedBounds.left, -orientedBounds.top);

        int width = Math.max(1, requestedWidth);
        int height = Math.max(1, requestedHeight);
        if (!fixedCanvas && (orientedWidth > orientedHeight) != (width > height)) {
            int swap = width; width = height; height = swap;
        }
        double targetScale = Math.min(1.0, Math.max(orientedWidth, orientedHeight) / (double)Math.max(width, height));
        width = Math.max(1, (int)Math.round(width * targetScale));
        height = Math.max(1, (int)Math.round(height * targetScale));
        int drawWidth = singleUseLab ? Math.max(2, Math.round(width * 0.51f)) : width;
        int drawHeight = singleUseLab ? Math.max(2, Math.round(height * 0.51f)) : height;
        double zoom = Math.max(1.0, cropFactor);
        Bitmap target;
        if (transform.isIdentity() && source.getWidth() == drawWidth && source.getHeight() == drawHeight
            && Math.abs(zoom - 1.0) < 0.0001) {
            target = source;
        } else {
            float scale = Math.max(drawWidth / (float)orientedWidth, drawHeight / (float)orientedHeight) * (float)zoom;
            transform.postScale(scale, scale);
            transform.postTranslate((drawWidth - orientedWidth * scale) * 0.5f,
                (drawHeight - orientedHeight * scale) * 0.5f);
            target = drawWidth == orientedWidth && drawHeight == orientedHeight && scale == 1f
                ? exactTurn(source, transform, drawWidth, drawHeight) : null;
            if (target == null) {
                target = Bitmap.createBitmap(drawWidth, drawHeight, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(target);
                canvas.drawColor(Color.BLACK);
                // No ANTI_ALIAS: the photo always covers the canvas, and AA on a rotated 12 MP draw cost ~1.4 s.
                canvas.drawBitmap(source, transform, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));
            }
        }
        // The lab's deliberate low-fi reduction/enlargement is part of its look, not redundant work.
        if (singleUseLab && (target.getWidth() != width || target.getHeight() != height)) {
            Bitmap enlarged = Bitmap.createScaledBitmap(target, width, height, true);
            if (target != source && enlarged != target) target.recycle();
            target = enlarged;
        }
        return target;
    }

    static Matrix orientationMatrix(int orientation, boolean mirrored) {
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90);
            case ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180);
            case ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270);
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1, 1);
            case ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1, -1);
            case ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90); matrix.postScale(-1, 1); }
            case ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270); matrix.postScale(-1, 1); }
            default -> { }
        }
        if (mirrored) matrix.postScale(-1, 1);
        return matrix;
    }

    private static final int TURN_THREADS = 4;
    private static final int TURN_TILE_ROWS = 64;
    private static final java.util.concurrent.ExecutorService TURN_POOL = java.util.concurrent.Executors.newFixedThreadPool(TURN_THREADS, task -> {
        Thread thread = new Thread(task, "kono-exact-turn");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * A 1:1 quarter turn / flip is pure pixel moves: no resampling, so the result is identical to the filtered
     * Canvas draw, ~10x faster on a 12 MP capture (tiled, 4 threads). Returns null when the transform is not exact.
     */
    static Bitmap exactTurn(Bitmap source, Matrix transform, int outWidth, int outHeight) {
        if (source.getConfig() != Bitmap.Config.ARGB_8888 || source.hasAlpha()) return null;
        float[] v = new float[9];
        transform.getValues(v);
        int a = Math.round(v[0]), b = Math.round(v[1]), c = Math.round(v[3]), d = Math.round(v[4]);
        if (Math.abs(v[0] - a) > 1e-4 || Math.abs(v[1] - b) > 1e-4 || Math.abs(v[3] - c) > 1e-4 || Math.abs(v[4] - d) > 1e-4
            || Math.abs(a) + Math.abs(b) != 1 || Math.abs(c) + Math.abs(d) != 1 || v[6] != 0 || v[7] != 0 || v[8] != 1) return null;
        // Pixel (x, y) has its centre at (x + .5, y + .5); its image must land on an exact pixel centre.
        double fx = 0.5 * (a + b) + v[2] - 0.5, fy = 0.5 * (c + d) + v[5] - 0.5;
        final int ox = (int) Math.round(fx), oy = (int) Math.round(fy);
        if (Math.abs(fx - ox) > 1e-3 || Math.abs(fy - oy) > 1e-3) return null;
        final int width = source.getWidth(), height = source.getHeight();
        int[] probe = {0, 0, width - 1, height - 1};
        for (int i = 0; i < 4; i += 2) {
            int x = a * probe[i] + b * probe[i + 1] + ox, y = c * probe[i] + d * probe[i + 1] + oy;
            if (x < 0 || y < 0 || x >= outWidth || y >= outHeight) return null;
        }
        final Bitmap target = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888);
        int tiles = (height + TURN_TILE_ROWS - 1) / TURN_TILE_ROWS;
        java.util.List<java.util.concurrent.Future<?>> jobs = new java.util.ArrayList<>();
        for (int t = 0; t < TURN_THREADS; t++) {
            final int first = tiles * t / TURN_THREADS, last = tiles * (t + 1) / TURN_THREADS;
            jobs.add(TURN_POOL.submit(() -> {
                int[] in = new int[TURN_TILE_ROWS * width], out = new int[TURN_TILE_ROWS * width];
                for (int tile = first; tile < last; tile++) {
                    int y0 = tile * TURN_TILE_ROWS, rows = Math.min(TURN_TILE_ROWS, height - y0);
                    source.getPixels(in, 0, width, 0, y0, width, rows);
                    int x1 = a * 0 + b * y0 + ox, x2 = a * (width - 1) + b * (y0 + rows - 1) + ox;
                    int y1 = c * 0 + d * y0 + oy, y2 = c * (width - 1) + d * (y0 + rows - 1) + oy;
                    int left = Math.min(x1, x2), top = Math.min(y1, y2);
                    int rectWidth = Math.abs(x2 - x1) + 1, rectHeight = Math.abs(y2 - y1) + 1;
                    int step = c * rectWidth + a;
                    for (int r = 0; r < rows; r++) {
                        int y = y0 + r;
                        int index = (d * y + oy - top) * rectWidth + (b * y + ox - left), base = r * width;
                        for (int x = 0; x < width; x++, index += step) out[index] = in[base + x];
                    }
                    target.setPixels(out, 0, rectWidth, left, top, rectWidth, rectHeight);
                }
                return null;
            }));
        }
        try {
            for (java.util.concurrent.Future<?> job : jobs) job.get();
        } catch (Exception error) {
            target.recycle();
            return null;
        }
        return target;
    }
}

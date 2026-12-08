package com.konocam.app;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.SystemClock;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.MatrixTransformation;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Shared luma decode for hand-jitter stabilization and optional rolling-shutter rectification. */
@UnstableApi
final class KonoVideoStabilizer {
    private static final int SAMPLE_EDGE = 160;
    private static final int SEARCH = 6;
    private static final long INTERVAL_US = 60_000;
    private static final long WINDOW_US = 240_000;
    private static final float LIMIT = .025f;
    static final float DEFAULT_STRENGTH = 3;

    record Shift(float x, float y) {}
    record Point(long timeUs, float x, float y, int segment) {}
    record Corrections(MatrixTransformation stabilization, KonoRollingShutter.Plan rolling) {}

    static Corrections analyze(File file, double visibleWidth, double visibleHeight,
            BooleanSupplier cancelled, LongConsumer progress) throws IOException {
        var tracker = new KonoRollingShutter.Tracker();
        var path = readPath(file, cancelled, progress, tracker);
        var rolling = tracker.finish(cancelled);
        if (rolling != null) android.util.Log.i("KonoVideo", "Rolling shutter: axis=" + rolling.axis()
            + " readout/frame=" + rolling.fraction());
        return new Corrections(correction(path, visibleWidth, visibleHeight, DEFAULT_STRENGTH,
            rolling != null ? KonoRollingShutter.EDGE_LIMIT : 0), rolling);
    }

    static MatrixTransformation correction(List<Point> path, double visibleWidth, double visibleHeight, float strength) {
        return correction(path, visibleWidth, visibleHeight, strength, 0);
    }

    private static MatrixTransformation correction(List<Point> path, double visibleWidth, double visibleHeight,
            float strength, float rollingMargin) {
        List<Point> offsets = smooth(path, strength);
        float maxX = 0, maxY = 0;
        for (Point point : offsets) {
            maxX = Math.max(maxX, Math.abs(point.x));
            maxY = Math.max(maxY, Math.abs(point.y));
        }
        if (Math.max(maxX, maxY) < .0015f && rollingMargin == 0) return null;
        float scale = (float) Math.max(1, Math.max(visibleWidth / (1 - 2 * (maxX + rollingMargin)),
            visibleHeight / (1 - 2 * (maxY + rollingMargin))));
        android.util.Log.i("KonoVideo", "Stabilization " + Math.round(strength * 100) + "%: " + path.size() + " samples, scale=" + scale);
        return timeUs -> {
            Shift shift = interpolate(offsets, timeUs);
            Matrix matrix = new Matrix();
            matrix.setScale(scale, scale);
            // Input pixels point down; Media3 normalized GL coordinates point up.
            matrix.postTranslate(shift.x * 2 * scale, -shift.y * 2 * scale);
            return matrix;
        };
    }

    static List<Point> readPath(File file, BooleanSupplier cancelled, LongConsumer progress) throws IOException {
        return readPath(file, cancelled, progress, null);
    }

    private static List<Point> readPath(File file, BooleanSupplier cancelled, LongConsumer progress,
            KonoRollingShutter.Tracker rolling) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        try {
            extractor.setDataSource(file.getAbsolutePath());
            MediaFormat format = null;
            String mime = null;
            for (int track = 0; track < extractor.getTrackCount(); track++) {
                MediaFormat candidate = extractor.getTrackFormat(track);
                String type = candidate.getString(MediaFormat.KEY_MIME);
                if (type != null && type.startsWith("video/")) {
                    extractor.selectTrack(track);
                    format = candidate;
                    mime = type;
                    break;
                }
            }
            if (format == null) return List.of();
            int rotate = format.containsKey(MediaFormat.KEY_ROTATION) ? format.getInteger(MediaFormat.KEY_ROTATION) : 0;
            rotate = Math.floorMod(rotate, 360);
            format.setInteger(MediaFormat.KEY_ROTATION, 0);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(format, null, null, 0);
            decoder.start();
            return decodePath(extractor, decoder, rotate, cancelled, progress, rolling);
        } finally {
            if (decoder != null) decoder.release();
            extractor.release();
        }
    }

    private static List<Point> decodePath(MediaExtractor extractor, MediaCodec decoder, int rotate, BooleanSupplier cancelled,
            LongConsumer progress, KonoRollingShutter.Tracker rolling)
            throws IOException {
        List<Point> path = new ArrayList<>();
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean inputEnded = false;
        long firstTime = 0, lastSample = Long.MIN_VALUE;
        long lastRolling = Long.MIN_VALUE;
        long lastOutput = SystemClock.elapsedRealtime();
        byte[] previous = null, current = null;
        byte[] rollingPrevious = null, rollingCurrent = null;
        LumaSampler sampler = null, rollingSampler = null;
        int width = 0, height = 0, segment = 0;
        float x = 0, y = 0;
        for (;;) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            if (!inputEnded) {
                int index = decoder.dequeueInputBuffer(2_000);
                if (index >= 0) {
                    int size = extractor.readSampleData(decoder.getInputBuffer(index), 0);
                    inputEnded = size < 0;
                    decoder.queueInputBuffer(index, 0, Math.max(0, size),
                        inputEnded ? 0 : extractor.getSampleTime(), inputEnded ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                    if (!inputEnded) extractor.advance();
                }
            }
            int index = decoder.dequeueOutputBuffer(info, 4_000);
            if (index < 0) {
                if (SystemClock.elapsedRealtime() - lastOutput > 3_000) throw new IOException("Video analysis decoder stalled");
                continue;
            }
            lastOutput = SystemClock.elapsedRealtime();
            try {
                boolean sample = lastSample == Long.MIN_VALUE || info.presentationTimeUs - lastSample >= INTERVAL_US;
                boolean sampleRolling = rolling != null
                    && (lastRolling == Long.MIN_VALUE || info.presentationTimeUs - lastRolling >= 15_000);
                if (info.size > 0 && (sample || sampleRolling)) {
                    try (Image image = decoder.getOutputImage(index)) {
                        if (image == null) throw new IOException("Decoder did not provide luma for stabilization");
                        if (current == null) {
                            sampler = new LumaSampler(image, rotate, SAMPLE_EDGE);
                            width = sampler.width;
                            height = sampler.height;
                            if (Math.min(width, height) < 36) return List.of();
                            current = new byte[width * height];
                            previous = new byte[current.length];
                            firstTime = info.presentationTimeUs;
                            if (rolling != null) {
                                rollingSampler = new LumaSampler(image, rotate, KonoRollingShutter.SAMPLE_EDGE);
                                rollingCurrent = new byte[rollingSampler.width * rollingSampler.height];
                                rollingPrevious = new byte[rollingCurrent.length];
                            }
                        }
                        if (sample) {
                            sampler.sample(image, current);
                            if (!path.isEmpty()) {
                                Shift shift = estimate(previous, current, width, height);
                                if (shift == null || info.presentationTimeUs - lastSample > WINDOW_US) {
                                    segment++;
                                    x = 0;
                                    y = 0;
                                } else {
                                    x += shift.x / width;
                                    y += shift.y / height;
                                }
                            }
                            path.add(new Point(info.presentationTimeUs - firstTime, x, y, segment));
                            progress.accept(info.presentationTimeUs - firstTime);
                            byte[] swap = previous; previous = current; current = swap;
                            lastSample = info.presentationTimeUs;
                        }
                        if (sampleRolling) {
                            rollingSampler.sample(image, rollingCurrent);
                            if (lastRolling != Long.MIN_VALUE) rolling.sample(rollingPrevious, rollingCurrent,
                                rollingSampler.width, rollingSampler.height, info.presentationTimeUs - firstTime,
                                info.presentationTimeUs - lastRolling);
                            byte[] swap = rollingPrevious; rollingPrevious = rollingCurrent; rollingCurrent = swap;
                            lastRolling = info.presentationTimeUs;
                        }
                    }
                }
            } finally {
                decoder.releaseOutputBuffer(index, false);
            }
            if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return path;
        }
    }

    private static final class LumaSampler {
        final int width, height, rotate;
        private final int[] xs, ys;
        private Rect crop;
        private int rowStride, pixelStride;

        LumaSampler(Image image, int rotate, int sampleEdge) {
            Rect crop = image.getCropRect();
            this.rotate = rotate;
            boolean sideways = rotate == 90 || rotate == 270;
            int w = sideways ? crop.height() : crop.width(), h = sideways ? crop.width() : crop.height();
            width = Math.max(1, Math.round(w * (float) sampleEdge / Math.max(w, h)));
            height = Math.max(1, Math.round(h * (float) sampleEdge / Math.max(w, h)));
            xs = new int[width]; ys = new int[height];
        }

        void sample(Image image, byte[] output) {
            Rect bounds = image.getCropRect();
            Image.Plane plane = image.getPlanes()[0];
            if (!bounds.equals(crop) || plane.getRowStride() != rowStride || plane.getPixelStride() != pixelStride) {
                crop = bounds; rowStride = plane.getRowStride(); pixelStride = plane.getPixelStride();
                for (int x = 0; x < width; x++) {
                    double u = (x + .5) / width;
                    xs[x] = switch (rotate) {
                        case 90 -> (crop.top + (int)((1 - u) * crop.height())) * rowStride;
                        case 180 -> (crop.left + (int)((1 - u) * crop.width())) * pixelStride;
                        case 270 -> (crop.top + (int)(u * crop.height())) * rowStride;
                        default -> (crop.left + (int)(u * crop.width())) * pixelStride;
                    };
                }
                for (int y = 0; y < height; y++) {
                    double v = (y + .5) / height;
                    ys[y] = switch (rotate) {
                        case 90 -> (crop.left + (int)(v * crop.width())) * pixelStride;
                        case 180 -> (crop.top + (int)((1 - v) * crop.height())) * rowStride;
                        case 270 -> (crop.left + (int)((1 - v) * crop.width())) * pixelStride;
                        default -> (crop.top + (int)(v * crop.height())) * rowStride;
                    };
                }
            }
            ByteBuffer pixels = plane.getBuffer();
            int base = pixels.position(), dest = 0;
            for (int offset : ys) for (int x : xs) output[dest++] = pixels.get(base + offset + x);
        }
    }

    static Shift estimate(byte[] last, byte[] current, int width, int height) {
        float[] xs = new float[12], ys = new float[12];
        int count = 0, side = 2 * SEARCH + 1;
        int[] costs = new int[side * side];
        for (int row = 1; row <= 3; row++) for (int column = 1; column <= 4; column++) {
            int px = column * width / 5, py = row * height / 4;
            if (px < SEARCH + 5 || py < SEARCH + 5 || px >= width - SEARCH - 5 || py >= height - SEARCH - 5) continue;
            int texture = 0;
            for (int j = -4; j <= 4; j += 2) for (int i = -4; i <= 4; i += 2) {
                int k = (py + j) * width + px + i;
                texture += Math.abs((last[k] & 255) - (last[k + 1] & 255))
                    + Math.abs((last[k] & 255) - (last[k + width] & 255));
            }
            if (texture < 165) continue;
            int best = Integer.MAX_VALUE, bestX = 0, bestY = 0;
            for (int dy = -SEARCH; dy <= SEARCH; dy++) for (int dx = -SEARCH; dx <= SEARCH; dx++) {
                int sad = 0;
                for (int j = -4; j <= 4; j += 2) for (int i = -4; i <= 4; i += 2) {
                    int k = (py + j) * width + px + i;
                    sad += Math.abs((last[k] & 255) - (current[k + dy * width + dx] & 255));
                }
                costs[(dy + SEARCH) * side + dx + SEARCH] = sad;
                if (sad < best) { best = sad; bestX = dx; bestY = dy; }
            }
            if (best > 25 * 22 || Math.abs(bestX) == SEARCH || Math.abs(bestY) == SEARCH) continue;
            int alternative = Integer.MAX_VALUE;
            for (int dy = -SEARCH; dy <= SEARCH; dy++) for (int dx = -SEARCH; dx <= SEARCH; dx++) {
                if (Math.abs(dx - bestX) > 1 || Math.abs(dy - bestY) > 1)
                    alternative = Math.min(alternative, costs[(dy + SEARCH) * side + dx + SEARCH]);
            }
            if (alternative <= best * 1.16f + 24) continue;
            int index = (bestY + SEARCH) * side + bestX + SEARCH;
            xs[count] = bestX + refine(costs[index - 1], best, costs[index + 1]);
            ys[count] = bestY + refine(costs[index - side], best, costs[index + side]);
            count++;
        }
        if (count < 3) return null;
        float[] sortedX = Arrays.copyOf(xs, count), sortedY = Arrays.copyOf(ys, count);
        Arrays.sort(sortedX); Arrays.sort(sortedY);
        float medianX = sortedX[count / 2], medianY = sortedY[count / 2], x = 0, y = 0;
        int good = 0;
        for (int i = 0; i < count; i++) {
            if (Math.abs(xs[i] - medianX) > 1.4f || Math.abs(ys[i] - medianY) > 1.4f) continue;
            x += xs[i]; y += ys[i]; good++;
        }
        return good >= 3 && good * 5 >= count * 3 ? new Shift(x / good, y / good) : null;
    }

    private static float refine(int left, int center, int right) {
        int curvature = left + right - 2 * center;
        return curvature > 0 ? Math.max(-.5f, Math.min(.5f, (left - right) / (2f * curvature))) : 0;
    }

    static List<Point> smooth(List<Point> path) {
        return smooth(path, 1);
    }

    static List<Point> smooth(List<Point> path, float strength) {
        long windowUs = Math.round(WINDOW_US * strength);
        float limit = LIMIT * strength;
        List<Point> result = new ArrayList<>(path.size());
        for (int i = 0; i < path.size(); i++) {
            Point center = path.get(i);
            float sx = center.x, sy = center.y, weights = 1;
            // Use both sides equally; a constant-speed intentional pan should not be corrected.
            for (int step = 1; i >= step && i + step < path.size(); step++) {
                Point left = path.get(i - step), right = path.get(i + step);
                long before = center.timeUs - left.timeUs, after = right.timeUs - center.timeUs;
                if (left.segment != center.segment || right.segment != center.segment || Math.max(before, after) >= windowUs) break;
                float weight = 1 - Math.max(before, after) / (float) windowUs;
                sx += weight * 2 * (left.x * after + right.x * before) / (before + after);
                sy += weight * 2 * (left.y * after + right.y * before) / (before + after);
                weights += weight * 2;
            }
            result.add(new Point(center.timeUs, limit(sx / weights - center.x, limit), limit(sy / weights - center.y, limit), center.segment));
        }
        return result;
    }

    private static float limit(float value, float limit) { return Math.max(-limit, Math.min(limit, value * .85f)); }

    static Shift interpolate(List<Point> track, long timeUs) {
        if (track.isEmpty()) return new Shift(0, 0);
        int lo = 0, hi = track.size() - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) / 2;
            if (track.get(mid).timeUs > timeUs) hi = mid; else lo = mid;
        }
        Point a = track.get(lo), b = track.get(hi);
        if (timeUs <= a.timeUs) return new Shift(a.x, a.y);
        if (timeUs >= b.timeUs) return new Shift(b.x, b.y);
        float mix = (timeUs - a.timeUs) / (float) (b.timeUs - a.timeUs);
        return new Shift(a.x + (b.x - a.x) * mix, a.y + (b.y - a.y) * mix);
    }

    private KonoVideoStabilizer() {}
}

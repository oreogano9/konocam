package com.konocam.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.os.Build;
import android.os.SystemClock;

import com.getcapacitor.JSObject;
import com.bumptech.glide.gifencoder.AnimatedGifEncoder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class KonoMovingCapture {
    static final int MAX_GIF_FRAMES = 60;
    static final long MAX_VIDEO_DURATION_MS = 30_000;

    static final class Config {
        final byte[] lut;
        final double intensity;
        final int width;
        final int height;
        final int fps;
        final double durationSeconds;
        final boolean boomerang;
        final JSObject effects;
        final JSObject filter;
        final JSObject overlaySelections;

        Config(byte[] lut, double intensity, int width, int height, int fps, double durationSeconds, boolean boomerang,
               JSObject effects, JSObject filter, JSObject overlaySelections) {
            this.lut = lut;
            this.intensity = intensity;
            this.width = width;
            this.height = height;
            this.fps = Math.max(2, Math.min(30, fps));
            this.durationSeconds = Math.max(0.5, Math.min(10, durationSeconds));
            this.boomerang = boomerang;
            this.effects = effects;
            this.filter = filter;
            this.overlaySelections = overlaySelections;
        }
    }

    static final class GifResult {
        final byte[] data;
        final byte[] normalData;
        final byte[] boomerangData;
        final int width;
        final int height;
        final int frameCount;
        final int outputFrameCount;
        final int fps;
        final long elapsedMs;
        final String orientation;

        GifResult(byte[] data, byte[] normalData, byte[] boomerangData, int width, int height, int frameCount, int outputFrameCount,
                  int fps, long elapsedMs, String orientation) {
            this.data = data;
            this.normalData = normalData;
            this.boomerangData = boomerangData;
            this.width = width;
            this.height = height;
            this.frameCount = frameCount;
            this.outputFrameCount = outputFrameCount;
            this.fps = fps;
            this.elapsedMs = elapsedMs;
            this.orientation = orientation;
        }
    }

    static final class VideoResult {
        final File file;
        final int width;
        final int height;
        final int frameCount;
        final int uniqueFrameCount;
        final int fps;
        final long durationMs;
        final long processingMs;
        final String orientation;

        VideoResult(File file, int width, int height, int frameCount, int uniqueFrameCount, int fps, long durationMs, long processingMs, String orientation) {
            this.file = file;
            this.width = width;
            this.height = height;
            this.frameCount = frameCount;
            this.uniqueFrameCount = uniqueFrameCount;
            this.fps = fps;
            this.durationMs = durationMs;
            this.processingMs = processingMs;
            this.orientation = orientation;
        }
    }

    interface GifCallback {
        void complete(GifResult result, Exception error);
    }

    interface VideoCallback {
        void complete(VideoResult result, Exception error);
    }

    private final KonoCameraController camera;
    private final KonoImageProcessor processor;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    KonoMovingCapture(KonoCameraController camera, KonoImageProcessor processor) {
        this.camera = camera;
        this.processor = processor;
    }

    void captureGif(Config config, GifCallback callback) {
        int targetCount = Math.min(MAX_GIF_FRAMES, Math.max(1, (int)Math.round(config.durationSeconds * config.fps)));
        long startedAt = SystemClock.elapsedRealtime();
        long deadline = startedAt + Math.round(config.durationSeconds * 1000) + 1_500;
        List<byte[]> frames = new ArrayList<>(targetCount);
        AtomicBoolean finished = new AtomicBoolean(false);
        captureGifFrame(config, callback, frames, targetCount, startedAt, deadline, finished);
    }

    private void captureGifFrame(Config config, GifCallback callback, List<byte[]> frames, int targetCount,
                                 long startedAt, long deadline, AtomicBoolean finished) {
        if (frames.size() >= targetCount || SystemClock.elapsedRealtime() >= deadline) {
            finishGif(config, callback, frames, startedAt, finished);
            return;
        }
        camera.capturePreviewFrame((bitmap, orientation, error) -> worker.execute(() -> {
            if (error != null || bitmap == null) {
                finishGif(config, callback, frames, startedAt, finished,
                    error == null ? new IllegalStateException("Viewfinder frame is unavailable") : error);
                return;
            }
            try {
                KonoImageProcessor.BitmapResult rendered = processor.processBitmap(
                    bitmap, config.lut, config.intensity, config.width, config.height, 1.0, false,
                    config.effects, config.filter, config.overlaySelections
                );
                bitmap.recycle();
                ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                if (!rendered.bitmap.compress(Bitmap.CompressFormat.JPEG, 90, jpeg)) {
                    throw new IllegalStateException("Unable to compress GIF frame");
                }
                rendered.bitmap.recycle();
                frames.add(jpeg.toByteArray());
                long nextAt = startedAt + Math.round(frames.size() * (1000.0 / config.fps));
                scheduler.schedule(
                    () -> captureGifFrame(config, callback, frames, targetCount, startedAt, deadline, finished),
                    Math.max(0, nextAt - SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS
                );
            } catch (Exception frameError) {
                if (!bitmap.isRecycled()) bitmap.recycle();
                finishGif(config, callback, frames, startedAt, finished, frameError);
            }
        }));
    }

    private void finishGif(Config config, GifCallback callback, List<byte[]> frames, long startedAt, AtomicBoolean finished) {
        finishGif(config, callback, frames, startedAt, finished, null);
    }

    private void finishGif(Config config, GifCallback callback, List<byte[]> frames, long startedAt,
                           AtomicBoolean finished, Exception captureError) {
        if (!finished.compareAndSet(false, true)) return;
        worker.execute(() -> {
            try {
                if (frames.isEmpty()) throw captureError == null ? new IllegalStateException("No GIF frames captured") : captureError;
                byte[] normal = encodeGif(frames, config.fps, false);
                byte[] boomerang = encodeGif(frames, config.fps, true);
                byte[] output = config.boomerang ? boomerang : normal;
                Bitmap first = BitmapFactory.decodeByteArray(frames.get(0), 0, frames.get(0).length);
                if (first == null) throw new IllegalStateException("Unable to inspect GIF frame");
                int width = first.getWidth();
                int height = first.getHeight();
                first.recycle();
                callback.complete(new GifResult(
                    output, normal, boomerang, width, height, frames.size(),
                    config.boomerang && frames.size() > 1 ? frames.size() * 2 - 2 : frames.size(),
                    config.fps, SystemClock.elapsedRealtime() - startedAt,
                    width > height ? "landscape" : "portrait"
                ), null);
            } catch (Exception error) {
                callback.complete(null, error);
            }
        });
    }

    static byte[] encodeGif(List<byte[]> frames, int fps, boolean boomerang) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AnimatedGifEncoder encoder = new AnimatedGifEncoder();
        if (!encoder.start(output)) throw new IllegalStateException("Unable to start GIF encoder");
        encoder.setRepeat(0);
        encoder.setDelay(Math.max(100, Math.round(1000f / fps)));
        encoder.setQuality(5);
        for (byte[] frame : frames) addGifFrame(encoder, frame);
        if (boomerang && frames.size() > 1) {
            for (int index = frames.size() - 2; index > 0; index--) addGifFrame(encoder, frames.get(index));
        }
        if (!encoder.finish()) throw new IllegalStateException("Unable to finish GIF encoder");
        return output.toByteArray();
    }

    private static void addGifFrame(AnimatedGifEncoder encoder, byte[] data) throws Exception {
        Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
        if (bitmap == null) throw new IllegalStateException("Unable to decode GIF frame");
        try {
            if (!encoder.addFrame(bitmap)) throw new IllegalStateException("Unable to encode GIF frame");
        } finally {
            bitmap.recycle();
        }
    }

    void processRecordedVideo(File input, Config config, File output, long recordedDurationMs, VideoCallback callback) {
        processor.beginReusableAssets();
        worker.execute(() -> {
            long processingStartedAt = SystemClock.elapsedRealtime();
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            FilteredVideoEncoder encoder = null;
            Bitmap reusableRendered = null;
            try {
                retriever.setDataSource(input.getAbsolutePath());
                long durationMs = metadataLong(retriever, MediaMetadataRetriever.METADATA_KEY_DURATION, recordedDurationMs);
                int sourceFrameCount = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? (int)metadataLong(retriever, MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT, 0)
                    : 0;
                int fps = Math.max(2, Math.min(30, config.fps));
                int targetFrameCount = Math.max(1, (int)Math.round(durationMs * fps / 1000.0));
                int lastSourceIndex = -1;
                int uniqueFrameCount = 0;

                for (int outputIndex = 0; outputIndex < targetFrameCount; outputIndex += 1) {
                    int sourceIndex = sourceFrameCount > 1 && targetFrameCount > 1
                        ? Math.min(sourceFrameCount - 1, Math.round(outputIndex * (sourceFrameCount - 1f) / (targetFrameCount - 1f)))
                        : outputIndex;
                    if (sourceIndex != lastSourceIndex || reusableRendered == null) {
                        Bitmap frame = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && sourceFrameCount > 0
                            ? retriever.getFrameAtIndex(sourceIndex)
                            : retriever.getFrameAtTime(outputIndex * 1_000_000L / fps, MediaMetadataRetriever.OPTION_CLOSEST);
                        if (frame != null) {
                            if (reusableRendered != null && !reusableRendered.isRecycled()) reusableRendered.recycle();
                            int sourceMax = Math.max(frame.getWidth(), frame.getHeight());
                            int requestedMax = Math.max(config.width, config.height);
                            double scale = Math.min(1.0, requestedMax / (double)Math.max(1, sourceMax));
                            int requestedWidth = Math.max(2, (int)Math.round(frame.getWidth() * scale));
                            int requestedHeight = Math.max(2, (int)Math.round(frame.getHeight() * scale));
                            KonoImageProcessor.BitmapResult rendered = processor.processBitmap(
                                frame, config.lut, config.intensity, requestedWidth, requestedHeight, 1.0, false,
                                config.effects, config.filter, config.overlaySelections
                            );
                            if (rendered.bitmap != frame && !frame.isRecycled()) frame.recycle();
                            reusableRendered = rendered.bitmap;
                            lastSourceIndex = sourceIndex;
                            uniqueFrameCount += 1;
                        }
                    }
                    if (reusableRendered == null) continue;
                    if (encoder == null) {
                        encoder = new FilteredVideoEncoder(output, reusableRendered.getWidth(), reusableRendered.getHeight(), fps);
                    }
                    encoder.addFrame(reusableRendered, outputIndex * 1_000_000L / fps);
                }

                if (encoder == null || encoder.outputFrameCount == 0) {
                    throw new IllegalStateException("No native video frames could be developed");
                }
                encoder.finish();
                int width = encoder.width;
                int height = encoder.height;
                callback.complete(new VideoResult(
                    output, width, height, encoder.outputFrameCount, uniqueFrameCount, fps, durationMs,
                    SystemClock.elapsedRealtime() - processingStartedAt,
                    width > height ? "landscape" : "portrait"
                ), null);
            } catch (Exception error) {
                if (output.exists()) output.delete();
                callback.complete(null, error);
            } finally {
                if (reusableRendered != null && !reusableRendered.isRecycled()) reusableRendered.recycle();
                try {
                    retriever.release();
                } catch (Exception ignored) { }
                processor.endReusableAssets();
            }
        });
    }

    private static long metadataLong(MediaMetadataRetriever retriever, int key, long fallback) {
        try {
            String value = retriever.extractMetadata(key);
            return value == null ? fallback : Long.parseLong(value);
        } catch (Exception ignored) {
            return fallback;
        }
    }

    void shutdown() {
        scheduler.shutdownNow();
        worker.shutdown();
    }

    static final class FilteredVideoEncoder {
        private static final String MIME = "video/avc";
        final int width;
        final int height;
        private final MediaCodec codec;
        private final MediaMuxer muxer;
        private final boolean planar;
        private final MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
        private int trackIndex = -1;
        private boolean muxerStarted;
        private long lastPresentationUs;
        private byte[] lastFrameYuv;
        int outputFrameCount;

        FilteredVideoEncoder(File output, int requestedWidth, int requestedHeight, int fps) throws Exception {
            width = Math.max(2, requestedWidth & ~1);
            height = Math.max(2, requestedHeight & ~1);
            codec = MediaCodec.createEncoderByType(MIME);
            int colorFormat = chooseColorFormat(codec.getCodecInfo());
            planar = colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar;
            MediaFormat format = MediaFormat.createVideoFormat(MIME, width, height);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat);
            format.setInteger(MediaFormat.KEY_BIT_RATE, Math.max(2_500_000, width * height * Math.max(12, fps) / 3));
            format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            codec.start();
        }

        void addFrame(Bitmap bitmap, long presentationUs) throws Exception {
            byte[] yuv = bitmapToYuv420(bitmap, width, height, planar);
            queueFrame(yuv, presentationUs);
            lastFrameYuv = yuv;
        }

        void repeatLastFrameUntil(int targetFrameIndex, int fps) throws Exception {
            if (lastFrameYuv == null) return;
            while (outputFrameCount < targetFrameIndex) {
                queueFrame(lastFrameYuv, outputFrameCount * 1_000_000L / fps);
            }
        }

        private void queueFrame(byte[] yuv, long presentationUs) throws Exception {
            int inputIndex = codec.dequeueInputBuffer(25_000);
            if (inputIndex < 0) {
                drain(false);
                inputIndex = codec.dequeueInputBuffer(25_000);
            }
            if (inputIndex < 0) return;
            ByteBuffer input = codec.getInputBuffer(inputIndex);
            if (input == null) return;
            input.clear();
            input.put(yuv);
            lastPresentationUs = Math.max(lastPresentationUs + 1, presentationUs);
            codec.queueInputBuffer(inputIndex, 0, yuv.length, lastPresentationUs, 0);
            outputFrameCount += 1;
            drain(false);
        }

        void finish() throws Exception {
            int inputIndex;
            do {
                drain(false);
                inputIndex = codec.dequeueInputBuffer(25_000);
            } while (inputIndex < 0);
            codec.queueInputBuffer(inputIndex, 0, 0, lastPresentationUs + 1, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            drain(true);
            codec.stop();
            codec.release();
            if (muxerStarted) muxer.stop();
            muxer.release();
        }

        private void drain(boolean endOfStream) throws Exception {
            int idleCount = 0;
            while (true) {
                int outputIndex = codec.dequeueOutputBuffer(bufferInfo, endOfStream ? 25_000 : 0);
                if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!endOfStream || ++idleCount > 80) return;
                    continue;
                }
                if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (muxerStarted) throw new IllegalStateException("Video encoder format changed twice");
                    trackIndex = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                    continue;
                }
                if (outputIndex < 0) continue;
                ByteBuffer output = codec.getOutputBuffer(outputIndex);
                if (output != null && bufferInfo.size > 0 && muxerStarted) {
                    output.position(bufferInfo.offset);
                    output.limit(bufferInfo.offset + bufferInfo.size);
                    muxer.writeSampleData(trackIndex, output, bufferInfo);
                }
                boolean eos = (bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                codec.releaseOutputBuffer(outputIndex, false);
                if (eos || !endOfStream) return;
            }
        }

        private static int chooseColorFormat(MediaCodecInfo info) {
            int fallback = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible;
            for (int format : info.getCapabilitiesForType(MIME).colorFormats) {
                if (format == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) return format;
                if (format == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) fallback = format;
            }
            return fallback;
        }

        private static byte[] bitmapToYuv420(Bitmap bitmap, int width, int height, boolean planar) {
            Bitmap source = bitmap;
            if (bitmap.getWidth() != width || bitmap.getHeight() != height) {
                source = Bitmap.createScaledBitmap(bitmap, width, height, true);
            }
            int[] pixels = new int[width * height];
            source.getPixels(pixels, 0, width, 0, 0, width, height);
            if (source != bitmap) source.recycle();
            byte[] output = new byte[width * height * 3 / 2];
            int ySize = width * height;
            int uOffset = ySize;
            int vOffset = planar ? ySize + ySize / 4 : ySize + 1;
            int uvIndex = 0;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int color = pixels[y * width + x];
                    int r = (color >> 16) & 0xff;
                    int g = (color >> 8) & 0xff;
                    int b = color & 0xff;
                    output[y * width + x] = (byte)clamp(((66 * r + 129 * g + 25 * b + 128) >> 8) + 16);
                    if ((y & 1) == 0 && (x & 1) == 0) {
                        int u = clamp(((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128);
                        int v = clamp(((112 * r - 94 * g - 18 * b + 128) >> 8) + 128);
                        if (planar) {
                            output[uOffset + uvIndex] = (byte)u;
                            output[vOffset + uvIndex] = (byte)v;
                        } else {
                            output[uOffset + uvIndex * 2] = (byte)u;
                            output[vOffset + uvIndex * 2] = (byte)v;
                        }
                        uvIndex += 1;
                    }
                }
            }
            return output;
        }

        private static int clamp(int value) {
            return Math.max(0, Math.min(255, value));
        }
    }
}

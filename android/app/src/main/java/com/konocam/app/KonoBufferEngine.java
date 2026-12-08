package com.konocam.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.DngCreator;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.view.Surface;
import android.view.TextureView;

import androidx.exifinterface.media.ExifInterface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongConsumer;

/**
 * Speed "Buffer" engine: raw Camera2 for the back camera while Speed mode runs with engine "buffer".
 * The camera streams full-resolution YUV (and RAW when the File setting wants it) into small rings of the newest
 * frames; a shutter tap takes the frame exposed at the moment of the press, so there is no request-to-exposure
 * wait. Idle it streams the preview only (same cost as CameraX); a finger on the shutter "arms" the full-rate
 * streams, which disarm 3 s after the last shot. It writes the same files as the CameraX path (JPEG at the
 * capture file with EXIF orientation, DNG next to it via DngCreator), so the develop pipeline is unchanged.
 * Any failure is reported once through Listener.onFailure so the controller can fall back to CameraX.
 */
final class KonoBufferEngine {
    static final String TAG = "KonoBuffer";
    private static final long DISARM_AFTER_MS = 3000;
    private static final long FRAME_WAIT_MS = 1500;
    private static final long RAW_TWIN_WAIT_MS = 250;
    private static final int YUV_MAX_IMAGES = 6;   // ring of 4 + one being copied + one in flight
    private static final int RAW_MAX_IMAGES = 4;   // ring of 2
    private static final int MAX_QUEUED_WRITES = 10;

    interface Listener {
        void onStreaming();
        void onFailure(String reason, Exception error);
    }

    private final Activity activity;
    private final Listener listener;
    private final CameraCaptureSession.CaptureCallback resultForwarder;
    private final HandlerThread thread = new HandlerThread("KonoBuffer");
    private final Handler handler;
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    final TextureView view;

    private CameraManager manager;
    private String cameraId;
    private CameraCharacteristics chars;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader yuvReader;
    private ImageReader rawReader;
    private Size previewSize, yuvSize, rawSize;
    private Surface previewSurface;
    private boolean wantRaw;
    private boolean closed;
    private boolean failed;
    private boolean streamingReported;
    private boolean realtimeTimestamps;
    private int sensorOrientation = 90;

    private final KonoBufferRing<Image> yuvRing = new KonoBufferRing<>(YUV_MAX_IMAGES - 2, Image::close);
    private final KonoBufferRing<Image> rawRing = new KonoBufferRing<>(RAW_MAX_IMAGES - 2, Image::close);
    private final Map<Long, TotalCaptureResult> results = new LinkedHashMap<Long, TotalCaptureResult>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, TotalCaptureResult> eldest) { return size() > 40; }
    };
    private final List<Shot> pending = new ArrayList<>();
    private int queuedWrites;

    private boolean armed;
    private long armedAtSensorNs = Long.MIN_VALUE;
    private long lastSensorNs, lastSensorAtElapsedNs; // clock mapping when timestamps are not REALTIME

    // Controls (mirrors of the CameraX path).
    private float zoomRatio = 1f;
    private Float focusDiopters;
    private float exposureEv;

    private static final class Shot {
        final File jpeg; final long targetNs; final long notBeforeNs; final long deadlineMs; final int displayDegrees;
        final LongConsumer started; final KonoCameraController.CaptureCallback callback; final boolean raw; final long requestedAt;
        Shot(File jpeg, long targetNs, long notBeforeNs, int displayDegrees, LongConsumer started,
                KonoCameraController.CaptureCallback callback, boolean raw) {
            this.jpeg = jpeg; this.targetNs = targetNs; this.notBeforeNs = notBeforeNs; this.displayDegrees = displayDegrees;
            this.started = started; this.callback = callback; this.raw = raw;
            this.requestedAt = SystemClock.elapsedRealtime(); this.deadlineMs = requestedAt + FRAME_WAIT_MS;
        }
    }

    KonoBufferEngine(Activity activity, Listener listener, CameraCaptureSession.CaptureCallback resultForwarder) {
        this.activity = activity;
        this.listener = listener;
        this.resultForwarder = resultForwarder;
        thread.start();
        handler = new Handler(thread.getLooper());
        view = new TextureView(activity);
        view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateTransform());
    }

    // ---------------------------------------------------------------------------------------------- lifecycle

    /** Opens the back camera (CameraX must already be unbound). Reports onStreaming or onFailure. */
    void open(boolean raw, float zoom, Float diopters, float ev) {
        handler.post(() -> {
            wantRaw = raw; zoomRatio = zoom; focusDiopters = diopters; exposureEv = ev;
            try { openOnThread(); } catch (Exception error) { fail("open", error); }
        });
    }

    void close() {
        handler.post(() -> {
            closed = true;
            for (Shot shot : pending) shot.callback.complete(null, 0, new IllegalStateException("Camera stopped before the shot"));
            pending.clear();
            try { if (session != null) session.close(); } catch (Exception ignored) { }
            try { if (device != null) device.close(); } catch (Exception ignored) { }
            yuvRing.clear(); rawRing.clear();
            if (yuvReader != null) yuvReader.close();
            if (rawReader != null) rawReader.close();
            if (previewSurface != null) previewSurface.release();
            session = null; device = null; yuvReader = null; rawReader = null; previewSurface = null;
            writer.shutdown();
            thread.quitSafely();
        });
    }

    boolean streaming() { return streamingReported && !failed && !closed; }

    Float minimumFocusDistance() {
        return chars == null ? null : chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
    }

    float exposureStep() {
        Rational step = chars == null ? null : chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
        return step == null ? 0f : step.floatValue();
    }

    Range<Integer> exposureRange() {
        return chars == null ? null : chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
    }

    /** Zoom ratio, focus lock in dioptres (null = continuous AF) and the wanted exposure bias in stops. */
    void setControls(float zoom, Float diopters, float ev) {
        handler.post(() -> {
            zoomRatio = zoom; focusDiopters = diopters; exposureEv = ev;
            repeat();
        });
    }

    /** Finger on the shutter: start the full-rate streams so the press moment is buffered. */
    void arm() {
        handler.post(this::armOnThread);
    }

    @SuppressLint("MissingPermission")
    private void openOnThread() throws Exception {
        manager = (CameraManager) activity.getSystemService(Context.CAMERA_SERVICE);
        for (String id : manager.getCameraIdList()) {
            CameraCharacteristics c = manager.getCameraCharacteristics(id);
            Integer facing = c.get(CameraCharacteristics.LENS_FACING);
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) { cameraId = id; chars = c; break; }
        }
        if (chars == null) throw new IllegalStateException("No back camera");
        Integer orientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
        sensorOrientation = orientation == null ? 90 : orientation;
        Integer source = chars.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
        realtimeTimestamps = source != null && source == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME;
        StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map == null) throw new IllegalStateException("No stream map");
        yuvSize = largest43(map, ImageFormat.YUV_420_888, 13_000_000, 50_000_000L);
        if (yuvSize == null) yuvSize = largest43(map, ImageFormat.YUV_420_888, 13_000_000, Long.MAX_VALUE);
        if (yuvSize == null) throw new IllegalStateException("No 4:3 YUV size");
        previewSize = previewSize(map);
        rawSize = wantRaw && hasCapability(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW)
            ? largest43(map, ImageFormat.RAW_SENSOR, 13_000_000, Long.MAX_VALUE) : null;
        writeProbe(map);
        manager.openCamera(cameraId, new CameraDevice.StateCallback() {
            @Override public void onOpened(CameraDevice camera) {
                if (closed) { camera.close(); return; }
                device = camera;
                whenPreviewSurfaceReady(() -> createSession(rawSize != null));
            }
            @Override public void onDisconnected(CameraDevice camera) { camera.close(); fail("disconnected", null); }
            @Override public void onError(CameraDevice camera, int error) { camera.close(); fail("device error " + error, null); }
        }, handler);
    }

    private void whenPreviewSurfaceReady(Runnable next) {
        activity.runOnUiThread(() -> {
            if (view.isAvailable()) { handler.post(next); return; }
            view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int w, int h) { handler.post(next); }
                @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int w, int h) { updateTransform(); }
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) { return true; }
                @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) { }
            });
        });
    }

    private void createSession(boolean withRaw) {
        if (closed || device == null) return;
        try {
            SurfaceTexture texture = view.getSurfaceTexture();
            if (texture == null) throw new IllegalStateException("Preview surface gone");
            texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            activity.runOnUiThread(this::updateTransform);
            if (previewSurface == null) previewSurface = new Surface(texture);
            if (yuvReader == null) {
                yuvReader = ImageReader.newInstance(yuvSize.getWidth(), yuvSize.getHeight(), ImageFormat.YUV_420_888, YUV_MAX_IMAGES);
                yuvReader.setOnImageAvailableListener(this::onYuv, handler);
            }
            if (rawReader != null && !withRaw) { rawReader.close(); rawReader = null; }
            if (withRaw && rawReader == null) {
                rawReader = ImageReader.newInstance(rawSize.getWidth(), rawSize.getHeight(), ImageFormat.RAW_SENSOR, RAW_MAX_IMAGES);
                rawReader.setOnImageAvailableListener(this::onRaw, handler);
            }
            List<OutputConfiguration> outputs = new ArrayList<>();
            outputs.add(new OutputConfiguration(previewSurface));
            outputs.add(new OutputConfiguration(yuvReader.getSurface()));
            if (rawReader != null) outputs.add(new OutputConfiguration(rawReader.getSurface()));
            SessionConfiguration config = new SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs,
                command -> handler.post(command), new CameraCaptureSession.StateCallback() {
                    @Override public void onConfigured(CameraCaptureSession configured) {
                        if (closed) { configured.close(); return; }
                        session = configured;
                        Log.i(TAG, "session ready: preview " + previewSize + ", yuv " + yuvSize + ", raw " + (rawReader != null ? rawSize : "off"));
                        repeat();
                    }
                    @Override public void onConfigureFailed(CameraCaptureSession failedSession) {
                        if (withRaw) {
                            // Preview + YUV + RAW at full size may not fit this camera: keep the fast JPEG path.
                            Log.w(TAG, "session with RAW refused; retrying without RAW");
                            handler.post(() -> createSession(false));
                        } else fail("session refused", null);
                    }
                });
            if (Build.VERSION.SDK_INT >= 29 && withRaw && !device.isSessionConfigurationSupported(config)) {
                Log.w(TAG, "preview + YUV + RAW not supported; using preview + YUV");
                createSession(false);
                return;
            }
            device.createCaptureSession(config);
        } catch (Exception error) {
            fail("session", error);
        }
    }

    // ------------------------------------------------------------------------------------------- requests

    private void armOnThread() {
        if (closed || session == null) return;
        handler.removeCallbacks(disarm);
        if (!armed) {
            armed = true;
            armedAtSensorNs = sensorNow();
            repeat();
        }
        handler.postDelayed(disarm, DISARM_AFTER_MS);
    }

    private final Runnable disarm = this::disarmOnThread;

    private void disarmOnThread() {
        if (!pending.isEmpty() || queuedWrites > 0) { handler.postDelayed(disarm, 500); return; }
        armed = false;
        repeat();
        yuvRing.clear();
        rawRing.clear();
    }

    private void repeat() {
        if (closed || session == null || device == null) return;
        try {
            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(previewSurface);
            if (armed) {
                b.addTarget(yuvReader.getSurface());
                if (rawReader != null) {
                    b.addTarget(rawReader.getSurface());
                    // DngCreator writes the lens-shading GainMaps only when the result carries the shading map.
                    b.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE, CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON);
                }
            }
            b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON);
            Range<Integer> range = exposureRange();
            float step = exposureStep();
            if (range != null && step > 0f) b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, range.clamp(Math.round(exposureEv / step)));
            if (focusDiopters != null && hasCapability(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)) {
                b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF);
                b.set(CaptureRequest.LENS_FOCUS_DISTANCE, focusDiopters);
            } else {
                b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            }
            applyZoom(b);
            session.setRepeatingRequest(b.build(), frameCallback, handler);
        } catch (Exception error) {
            fail("request", error);
        }
    }

    private void applyZoom(CaptureRequest.Builder b) {
        if (Build.VERSION.SDK_INT >= 30) {
            Range<Float> zoom = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if (zoom != null) { b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom.clamp(zoomRatio)); return; }
        }
        Rect active = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        Float max = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
        if (active == null) return;
        float ratio = Math.max(1f, Math.min(zoomRatio, max == null ? 1f : max));
        int w = Math.round(active.width() / ratio), h = Math.round(active.height() / ratio);
        int x = (active.width() - w) / 2, y = (active.height() - h) / 2;
        b.set(CaptureRequest.SCALER_CROP_REGION, new Rect(x, y, x + w, y + h));
    }

    private final CameraCaptureSession.CaptureCallback frameCallback = new CameraCaptureSession.CaptureCallback() {
        @Override public void onCaptureStarted(CameraCaptureSession s, CaptureRequest request, long timestamp, long frameNumber) {
            lastSensorNs = timestamp;
            lastSensorAtElapsedNs = SystemClock.elapsedRealtimeNanos();
        }
        @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest request, TotalCaptureResult result) {
            Long ts = result.get(android.hardware.camera2.CaptureResult.SENSOR_TIMESTAMP);
            if (ts != null) results.put(ts, result);
            if (!streamingReported) {
                streamingReported = true;
                Log.i(TAG, "streaming");
                listener.onStreaming();
            }
            if (resultForwarder != null) resultForwarder.onCaptureCompleted(s, request, result);
        }
    };

    private long sensorNow() {
        if (realtimeTimestamps || lastSensorAtElapsedNs == 0) return SystemClock.elapsedRealtimeNanos();
        return lastSensorNs + (SystemClock.elapsedRealtimeNanos() - lastSensorAtElapsedNs);
    }

    // ---------------------------------------------------------------------------------------------- frames

    private void onYuv(ImageReader reader) {
        Image image;
        try { image = reader.acquireNextImage(); } catch (IllegalStateException full) { return; }
        if (image == null) return;
        if (!armed || closed) { image.close(); return; }
        yuvRing.add(image.getTimestamp(), image);
        serve();
    }

    private void onRaw(ImageReader reader) {
        Image image;
        try { image = reader.acquireNextImage(); } catch (IllegalStateException full) { return; }
        if (image == null) return;
        if (!armed || closed) { image.close(); return; }
        rawRing.add(image.getTimestamp(), image);
    }

    /**
     * Takes a shot. shutterWallMs is the press time from JS (System.currentTimeMillis); the frame closest to it
     * (never one from before the arm) becomes the photo. Feedback fires with that frame's exposure wall time.
     */
    void capture(File jpeg, long shutterWallMs, int displayDegrees, boolean raw, LongConsumer started,
            KonoCameraController.CaptureCallback callback) {
        handler.post(() -> {
            if (closed || failed || session == null) {
                callback.complete(null, 0, new IllegalStateException("Buffer engine is not running"));
                return;
            }
            if (queuedWrites >= MAX_QUEUED_WRITES) {
                callback.complete(null, 0, new IllegalStateException("Still saving the last shots"));
                return;
            }
            boolean wasArmed = armed;
            armOnThread();
            long now = sensorNow();
            long target = shutterWallMs > 0 ? KonoBufferRing.pressToSensorNs(shutterWallMs, System.currentTimeMillis(), now) : now;
            long notBefore = wasArmed ? armedAtSensorNs : now;
            pending.add(new Shot(jpeg, Math.max(target, notBefore), notBefore, displayDegrees, started, callback, raw && rawReader != null));
            serve();
            handler.postDelayed(this::serve, FRAME_WAIT_MS + 50);
        });
    }

    private void serve() {
        for (Iterator<Shot> it = pending.iterator(); it.hasNext(); ) {
            Shot shot = it.next();
            boolean ready = yuvRing.hasFrameAtOrAfter(shot.targetNs);
            boolean late = SystemClock.elapsedRealtime() >= shot.deadlineMs;
            if (!ready && !late) continue;
            // A RAW shot never picks a frame whose RAW twin has already left the (shorter) RAW ring.
            long notBefore = shot.raw ? Math.max(shot.notBeforeNs, rawRing.oldestTimestamp()) : shot.notBeforeNs;
            KonoBufferRing.Frame<Image> frame = yuvRing.takeClosest(shot.targetNs, notBefore);
            it.remove();
            if (frame == null) {
                shot.callback.complete(null, SystemClock.elapsedRealtime() - shot.requestedAt,
                    new IllegalStateException("No buffered frame arrived"));
                continue;
            }
            deliver(shot, frame);
        }
    }

    private void deliver(Shot shot, KonoBufferRing.Frame<Image> frame) {
        long exposureWall = System.currentTimeMillis() - Math.max(0, sensorNow() - frame.timestampNs) / 1_000_000L;
        Log.i(TAG, "shot: frame " + (frame.timestampNs - shot.targetNs) / 1_000_000L + " ms from press, picked after "
            + (SystemClock.elapsedRealtime() - shot.requestedAt) + " ms");
        shot.started.accept(exposureWall);
        Image yuv = frame.item;
        int width = yuv.getWidth(), height = yuv.getHeight();
        byte[] nv21;
        try {
            Image.Plane[] p = yuv.getPlanes();
            nv21 = KonoYuv.toNv21(width, height, p[0].getBuffer(), p[0].getRowStride(), p[0].getPixelStride(),
                p[1].getBuffer(), p[2].getBuffer(), p[1].getRowStride(), p[1].getPixelStride());
        } catch (Exception error) {
            yuv.close();
            shot.callback.complete(null, 0, error);
            return;
        }
        yuv.close();
        queuedWrites++; // reserved now so a burst can't outrun the writer while the RAW twin is awaited
        finishShot(shot, nv21, width, height, frame.timestampNs, null, SystemClock.elapsedRealtime() + RAW_TWIN_WAIT_MS);
    }

    /**
     * The RAW twin (its sensor stall makes it land after the YUV frame) and the capture result (often delivered
     * after the image) can both trail the picked frame, so a RAW shot waits briefly for them before writing.
     */
    private void finishShot(Shot shot, byte[] nv21, int width, int height, long timestampNs, Image rawImage, long waitUntilMs) {
        if (shot.raw && rawImage == null) {
            KonoBufferRing.Frame<Image> twin = rawRing.takeExact(timestampNs);
            if (twin != null) rawImage = twin.item;
        }
        TotalCaptureResult result = results.get(timestampNs);
        if (shot.raw && (rawImage == null || result == null) && !closed && SystemClock.elapsedRealtime() < waitUntilMs) {
            final Image held = rawImage;
            handler.postDelayed(() -> finishShot(shot, nv21, width, height, timestampNs, held, waitUntilMs), 10);
            return;
        }
        ByteBuffer rawPixels = null;
        Size rawPixelsSize = null;
        if (rawImage != null) {
            try {
                rawPixelsSize = new Size(rawImage.getWidth(), rawImage.getHeight());
                rawPixels = packRaw(rawImage);
            } catch (Exception error) {
                Log.w(TAG, "RAW copy failed", error);
            } finally {
                rawImage.close();
            }
        }
        if (shot.raw && (rawPixels == null || result == null)) {
            Log.w(TAG, "no " + (rawPixels == null ? "RAW frame" : "capture result") + " for this shot; saving JPEG only");
        }
        int exif = KonoYuv.exifOrientation(sensorOrientation, shot.displayDegrees, false);
        File dng = KonoRawDeveloper.dngFor(shot.jpeg);
        boolean writeDng = rawPixels != null && result != null;
        if (writeDng) KonoRawDeveloper.expectDng(dng);
        final ByteBuffer rawBuffer = rawPixels;
        final Size rawBufferSize = rawPixelsSize;
        writer.execute(() -> {
            long started = SystemClock.elapsedRealtime();
            try {
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(shot.jpeg))) {
                    new YuvImage(nv21, ImageFormat.NV21, width, height, null).compressToJpeg(new Rect(0, 0, width, height), 96, out);
                }
                ExifInterface tags = new ExifInterface(shot.jpeg);
                tags.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(exif));
                tags.saveAttributes();
                shot.callback.complete(shot.jpeg, SystemClock.elapsedRealtime() - started, null);
            } catch (Exception error) {
                if (writeDng) KonoRawDeveloper.dngReady(dng);
                shot.callback.complete(null, SystemClock.elapsedRealtime() - started, error);
                handler.post(() -> queuedWrites--);
                return;
            }
            if (writeDng) {
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(dng))) {
                    new DngCreator(chars, result).setOrientation(exif).writeByteBuffer(out, rawBufferSize, rawBuffer, 0);
                } catch (Exception error) {
                    Log.w(TAG, "DNG write failed", error);
                    dng.delete();
                } finally {
                    KonoRawDeveloper.dngReady(dng);
                }
            }
            Log.i(TAG, "saved in " + (SystemClock.elapsedRealtime() - started) + " ms" + (writeDng ? " (+DNG)" : ""));
            handler.post(() -> queuedWrites--);
        });
    }

    /** RAW_SENSOR plane copied tightly packed (DngCreator.writeByteBuffer reads width*2 bytes per row). */
    private static ByteBuffer packRaw(Image raw) {
        Image.Plane plane = raw.getPlanes()[0];
        int width = raw.getWidth(), height = raw.getHeight(), rowBytes = width * 2;
        ByteBuffer source = plane.getBuffer().duplicate();
        ByteBuffer packed = ByteBuffer.allocateDirect(rowBytes * height);
        int stride = plane.getRowStride();
        for (int row = 0; row < height; row++) {
            source.limit(row * stride + rowBytes).position(row * stride);
            packed.put(source);
            source.limit(source.capacity());
        }
        packed.flip();
        return packed;
    }

    // ---------------------------------------------------------------------------------------------- helpers

    private void fail(String reason, Exception error) {
        if (failed || closed) return;
        failed = true;
        Log.e(TAG, "buffer engine failed: " + reason, error);
        for (Shot shot : pending) shot.callback.complete(null, 0, new IllegalStateException("Buffer engine failed: " + reason));
        pending.clear();
        listener.onFailure(reason, error);
    }

    private boolean hasCapability(int capability) {
        int[] caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        if (caps == null) return false;
        for (int c : caps) if (c == capability) return true;
        return false;
    }

    /** Largest 4:3 size up to maxPixels whose min frame duration is at most maxFrameNs (20 fps = 50 ms). */
    private static Size largest43(StreamConfigurationMap map, int format, int maxPixels, long maxFrameNs) {
        Size[] sizes = map.getOutputSizes(format);
        if (sizes == null) return null;
        Size best = null;
        for (Size s : sizes) {
            if (Math.abs(s.getWidth() * 3 - s.getHeight() * 4) > s.getWidth() / 50) continue;
            if ((long) s.getWidth() * s.getHeight() > maxPixels) continue;
            if (map.getOutputMinFrameDuration(format, s) > maxFrameNs) continue;
            if (best == null || (long) s.getWidth() * s.getHeight() > (long) best.getWidth() * best.getHeight()) best = s;
        }
        return best;
    }

    private static Size previewSize(StreamConfigurationMap map) {
        Size best = null;
        for (Size s : map.getOutputSizes(SurfaceTexture.class)) {
            if (Math.abs(s.getWidth() * 3 - s.getHeight() * 4) > s.getWidth() / 50) continue;
            // The screen is ~480x854: 1280x960 is still over 2x what it shows, at ~45% of 1920x1440's pixels.
            if (s.getWidth() > 1280) continue;
            if (best == null || s.getWidth() > best.getWidth()) best = s;
        }
        return best == null ? new Size(1440, 1080) : best;
    }

    /** FILL_CENTER for the 4:3 buffer shown upright in the portrait-locked UI. */
    private void updateTransform() {
        if (previewSize == null) return;
        int vw = view.getWidth(), vh = view.getHeight();
        if (vw <= 0 || vh <= 0) return;
        float aspect = (float) previewSize.getHeight() / previewSize.getWidth(); // upright width / height
        float sx = 1f, sy = 1f;
        if ((float) vw / vh > aspect) sy = (vw / aspect) / vh; else sx = (vh * aspect) / vw;
        Matrix m = new Matrix();
        m.setScale(sx, sy, vw / 2f, vh / 2f);
        view.setTransform(m);
    }

    /** Saves what this camera can do, so later tuning needs no phone attached. */
    private void writeProbe(StreamConfigurationMap map) {
        try {
            JSONObject caps = new JSONObject();
            caps.put("cameraId", cameraId);
            caps.put("hardwareLevel", chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL));
            caps.put("capabilities", new JSONArray(Arrays.toString(chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES))));
            caps.put("timestampRealtime", realtimeTimestamps);
            caps.put("sensorOrientation", sensorOrientation);
            caps.put("yuv", sizes(map, ImageFormat.YUV_420_888));
            caps.put("raw", sizes(map, ImageFormat.RAW_SENSOR));
            caps.put("lensShadingModes", Arrays.toString(chars.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_LENS_SHADING_MAP_MODES)));
            caps.put("chosen", new JSONObject().put("preview", String.valueOf(previewSize)).put("yuv", String.valueOf(yuvSize))
                .put("raw", String.valueOf(rawSize)));
            if (Build.VERSION.SDK_INT >= 30) caps.put("zoomRange", String.valueOf(chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)));
            // App-specific external storage: adb can pull it from a release build (Android/data/<app>/files).
            File base = activity.getExternalFilesDir(null);
            File dir = new File(base != null ? base : activity.getFilesDir(), "KonoBuffer");
            if (!dir.isDirectory()) dir.mkdirs();
            try (FileOutputStream out = new FileOutputStream(new File(dir, "caps.json"))) {
                out.write(caps.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            Log.i(TAG, "caps " + caps);
        } catch (Exception error) {
            Log.w(TAG, "probe failed", error);
        }
    }

    private static JSONArray sizes(StreamConfigurationMap map, int format) {
        JSONArray list = new JSONArray();
        Size[] sizes = map.getOutputSizes(format);
        if (sizes == null) return list;
        for (Size s : sizes) {
            list.put(s + " min " + map.getOutputMinFrameDuration(format, s) / 1_000_000.0 + "ms stall "
                + map.getOutputStallDuration(format, s) / 1_000_000.0 + "ms");
        }
        return list;
    }
}

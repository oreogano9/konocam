package com.konocam.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Matrix;
import android.graphics.drawable.ColorDrawable;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.CaptureResult;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.os.Trace;
import android.util.Size;
import android.view.Surface;
import android.view.Gravity;
import android.view.OrientationEventListener;
import android.view.View;
import android.view.ViewGroup;
import android.view.TextureView;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.camera.camera2.interop.Camera2CameraControl;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.CaptureRequestOptions;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalZeroShutterLag;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.Preview;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FallbackStrategy;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.view.PreviewView;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleOwner;

import com.getcapacitor.JSObject;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

final class KonoCameraController {
    private static final int PREVIEW_ROTATION = Surface.ROTATION_0;
    private static final long FLASH_READY_TIMEOUT_MS = 750;

    interface StateCallback {
        void complete(JSObject state, Exception error);
    }

    interface CaptureCallback {
        void complete(File file, long captureMs, Exception error);
    }

    interface FrameCallback {
        void complete(Bitmap bitmap, String orientation, Exception error);
    }

    interface VideoFileCallback {
        void complete(File file, long durationMs, Exception error);
    }

    private final Activity activity;
    private final WebView webView;
    private final ExecutorService cameraExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService callbackExecutor = Executors.newSingleThreadExecutor();
    private final float density;
    private final OrientationEventListener orientationListener;

    private ProcessCameraProvider cameraProvider;
    private ListenableFuture<ProcessCameraProvider> providerFuture;
    private Camera camera;
    private Preview preview;
    private ImageCapture imageCapture;
    private ImageAnalysis imageAnalysis;
    private VideoCapture<Recorder> videoCapture;
    private Recording activeVideoRecording;
    private boolean videoExposureLocked;
    private File activeVideoFile;
    private long activeVideoStartedAt;
    private VideoFileCallback pendingVideoStopCallback;
    private long finalizedVideoDurationMs;
    private Exception finalizedVideoError;
    private boolean videoFinalized;

    private FrameLayout previewShell;
    private PreviewView previewView;
    private boolean monochromePreview;
    private boolean expandedPreview;
    private boolean squarePreview;
    private boolean edgeAlignedPreview;
    private boolean videoPreview;
    private double previewAspect;

    void setPreviewAspect(double aspect, boolean edgeAligned, boolean videoPreview) {
        previewAspect = Double.isFinite(aspect) && aspect > 0 ? aspect : 0;
        edgeAlignedPreview = edgeAligned;
        this.videoPreview = videoPreview;
    }
    private boolean visualLevelEnabled;
    private KonoVisualLevelView visualLevelView;
    private boolean highlightPriority;
    private String exposurePriority = "normal";
    private boolean photoProcessing;
    private Bitmap meteringBitmap;
    private final int[] meteringPixels = new int[KonoHighlightMetering.WIDTH * KonoHighlightMetering.HEIGHT];
    private int lastMeteringCell = -2;
    private final Runnable highlightMeteringTick = this::updateHighlightMetering;
    private View flashView;
    private ColorDrawable captureFeedback;
    private ValueAnimator captureFeedbackFade;
    private ImageView overlayView;
    private View cornerMaskView;
    private boolean active;
    private boolean startRequested;
    private boolean hardwareShutterEnabled;
    private int sessionGeneration;
    private int captureRotation = Surface.ROTATION_0;
    private boolean flashEnabled;
    // TTL: a short torch pre-flash is metered off the preview, then the shot fires at a computed manual exposure.
    private volatile boolean flashTtl;
    private boolean ttlAeLock;
    private long ttlExposureNs;
    private int ttlIso;
    private float cropFactor = 1f;
    private String facingMode = "environment";
    private boolean highestQuality;
    private boolean boundHighestQuality;

    void setHighestQuality(boolean enabled) { highestQuality = enabled; }
    /** Full resolution: ask CameraX for the sensor's largest still size (e.g. 48 MP), whatever the quality mode. */
    void setFullResolution(boolean enabled) { fullResolution = enabled; }
    private boolean fullResolution;
    private boolean boundFullResolution;
    /** RAW mode: bind RAW+JPEG and save a DNG next to every photo (developed later by KonoRawDeveloper). */
    private boolean rawMode;
    private boolean boundRawMode;
    private boolean boundRawCapture;
    void setRawMode(boolean enabled) { rawMode = enabled; }
    boolean isRawCaptureBound() { return boundRawCapture; }
    private JSObject previewRect;
    private JSObject shellRect;
    private String overlayPath;
    private String loadedOverlayPath;
    private String loadingOverlayPath;
    private Bitmap loadedOverlayBitmap;
    private int overlayLoadGeneration;
    private boolean previewGeometryUpdateScheduled;
    private boolean customFocusLocked;
    /** Focus distance held by the focus lock, or -1. Shares one Camera2 option set with manual exposure. */
    private float focusLockDiopters = -1f;
    /**
     * Standing focus lock, applied with every request so the shutter never waits for focus:
     * "snap" = 2.5 m (Ricoh-style, sharp from a couple of metres to infinity), "defocus" = closest focus
     * (everything else soft), "off" = autofocus.
     */
    private volatile String standingFocus = "off";

    void setStandingFocus(String mode) {
        String next = "snap".equals(mode) || "defocus".equals(mode) ? mode : "off";
        activity.runOnUiThread(() -> {
            if (next.equals(standingFocus)) return;
            standingFocus = next;
            if ("off".equals(next) && camera != null) camera.getCameraControl().cancelFocusAndMetering();
            applyCamera2Options();
        });
    }

    /**
     * Snap focus position. This lens reports UNCALIBRATED focus units (0..10), which track dioptres only
     * roughly. 0.4 (~2.5 m) left near subjects soft, so ~1.4 m: sharp from ~1 m to far with this DOF.
     */
    private static final float SNAP_FOCUS = 0.7f;

    private float standingDiopters() {
        if ("off".equals(standingFocus) || "user".equals(facingMode)) return -1f;
        if (camera == null && buffer == null) return -1f;
        try {
            Float max = camera != null ? Camera2CameraInfo.from(camera.getCameraInfo())
                .getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) : buffer.minimumFocusDistance();
            if (max == null || max <= 0f) return -1f;
            return "snap".equals(standingFocus) ? Math.min(SNAP_FOCUS, max) : max;
        } catch (RuntimeException error) {
            return -1f;
        }
    }
    // Manual shutter for stops past the camera's compensation range (-4/-5): auto exposure hands over
    // its last metered shutter/ISO, then KONO shortens them and keeps the preview level steady itself.
    private boolean manualExposureCapable;
    private android.util.Range<Long> manualExposureTimeRange;
    private android.util.Range<Integer> manualIsoRange;
    private volatile long autoExposureNs;
    private volatile int autoIso;
    // Last frame auto exposure had settled on at the requested compensation: the takeover starting point.
    private volatile long settledExposureNs;
    private volatile int settledIso;
    private volatile int expectedCompensationIndex = Integer.MIN_VALUE;
    private long manualExposureNs;
    private int manualIso;
    private float manualExtraEv;
    private float manualTargetLuma = -1f;
    private boolean manualExposurePending;
    private volatile long lastFocusLogAt;
    private final CameraCaptureSession.CaptureCallback exposureResultCallback = new CameraCaptureSession.CaptureCallback() {
        @Override
        public void onCaptureCompleted(@NonNull CameraCaptureSession session, @NonNull CaptureRequest request, @NonNull TotalCaptureResult result) {
            long nowMs = SystemClock.elapsedRealtime();
            if (nowMs - lastFocusLogAt > 1000) {
                // The lens is uncalibrated (arbitrary 0..max units), so log where AF lands to map snap distances.
                lastFocusLogAt = nowMs;
                android.util.Log.d("KonoFocus", "focus " + result.get(CaptureResult.LENS_FOCUS_DISTANCE)
                    + " afState " + result.get(CaptureResult.CONTROL_AF_STATE) + " afMode " + result.get(CaptureResult.CONTROL_AF_MODE));
            }
            Integer aeMode = result.get(CaptureResult.CONTROL_AE_MODE);
            Long time = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            Integer iso = result.get(CaptureResult.SENSOR_SENSITIVITY);
            if (aeMode == null || aeMode == CaptureResult.CONTROL_AE_MODE_OFF || time == null || iso == null || time <= 0 || iso <= 0) return;
            autoExposureNs = time;
            autoIso = iso;
            Integer compensation = result.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION);
            Integer aeState = result.get(CaptureResult.CONTROL_AE_STATE);
            boolean settled = aeState == null || aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED
                || aeState == CaptureResult.CONTROL_AE_STATE_LOCKED || aeState == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED;
            if (!settled || compensation == null) return;
            Float aperture = result.get(CaptureResult.LENS_APERTURE);
            if (aperture != null && aperture > 0) lastAperture = aperture;
            boolean matches = buffer != null || compensation == expectedCompensationIndex;
            if (!matches && expectedCompensationIndex != Integer.MIN_VALUE && nowMs - lastCompensationRepairAt > 700) {
                // CameraX drops a compensation request sent while the camera is still opening (after any rebind),
                // so the camera can sit at another value than we asked for. Waiting for a match froze the whole
                // exposure loop until the user nudged exposure by hand: re-send it instead.
                lastCompensationRepairAt = nowMs;
                final int wanted = expectedCompensationIndex;
                android.util.Log.d("KonoExposure", "camera at comp " + compensation + ", wanted " + wanted + ": re-sending");
                activity.runOnUiThread(() -> {
                    if (camera != null && buffer == null && expectedCompensationIndex == wanted)
                        camera.getCameraControl().setExposureCompensationIndex(wanted);
                });
            }
            if (matches) {
                settledExposureNs = time;
                settledIso = iso;
                if (manualExposurePending) activity.runOnUiThread(KonoCameraController.this::syncManualExposure);
            }
            // The scene key uses the compensation the camera really applied, so it never needs the match.
            updateSceneKey(time, iso, compensation, nowMs);
        }
    };
    // Scene key: the camera's AE pulls every scene to mid-grey, so a night street comes out like daylight.
    // Measure how bright the scene really is (EV100 from the settled shutter, ISO and aperture, with our own
    // compensation added back so the loop can't chase itself) and let dark scenes stay darker, bright sun a
    // touch brighter. It moves one small step at a time so the viewfinder glides instead of jumping.
    private volatile float sceneKeyEv;
    private long sceneKeyUpdatedAt;
    private double sceneEv100Smoothed = Double.NaN;

    static float sceneKeyFor(double ev100) {
        if (ev100 <= 2) return -1.0f;
        if (ev100 < 7) return (float) (-1.0 + (ev100 - 2) / 5.0 * 0.7);
        if (ev100 < 9) return (float) (-0.3 + (ev100 - 7) / 2.0 * 0.3);
        if (ev100 < 12) return 0f;
        if (ev100 < 15) return (float) ((ev100 - 12) / 3.0 * 0.3);
        return 0.3f;
    }

    private volatile float lastAperture = 2f;
    private long lastCompensationRepairAt;

    private double compensationStep() {
        KonoBufferEngine engine = buffer;
        if (camera != null) return camera.getCameraInfo().getExposureState().getExposureCompensationStep().doubleValue();
        return engine != null ? engine.exposureStep() : 0;
    }

    private void updateSceneKey(long timeNs, int iso, int compensationIndex, long nowMs) {
        double n = lastAperture;
        double ev100 = Math.log(n * n / (timeNs / 1e9)) / Math.log(2) - Math.log(iso / 100.0) / Math.log(2)
            + compensationIndex * compensationStep();
        updateSceneKeyEv(ev100, timeNs, iso, compensationIndex, nowMs);
    }

    private void updateSceneKeyEv(double ev100, long timeNs, int iso, int compensationIndex, long nowMs) {
        KonoBufferEngine engine = buffer;
        if ((camera == null && engine == null) || nowMs - sceneKeyUpdatedAt < 400) return;
        sceneKeyUpdatedAt = nowMs;
        double n = lastAperture;
        double step = compensationStep();
        sceneEv100Smoothed = Double.isNaN(sceneEv100Smoothed) ? ev100 : sceneEv100Smoothed * 0.7 + ev100 * 0.3;
        float target = sceneKeyFor(sceneEv100Smoothed);
        float next = sceneKeyEv + Math.max(-0.1f, Math.min(0.1f, target - sceneKeyEv));
        if (Math.abs(next - sceneKeyEv) < 0.005f) return;
        int before = step > 0 ? Math.round((KonoHighlightMetering.bias(exposurePriority) + sceneKeyEv) / (float) step) : 0;
        sceneKeyEv = next;
        int after = step > 0 ? Math.round((KonoHighlightMetering.bias(exposurePriority) + next) / (float) step) : 0;
        if (nowMs - lastSceneLogAt > 2000) {
            lastSceneLogAt = nowMs;
            android.util.Log.d("KonoExposure", String.format(java.util.Locale.ROOT,
                "scene EV100 %.1f key %.2f (target %.2f) t=%.1fms iso=%d f/%.1f comp=%d", sceneEv100Smoothed, next, target, timeNs / 1e6, iso, n, compensationIndex));
        }
        if (before != after) activity.runOnUiThread(this::applyHighlightExposureBias);
    }
    private long lastSceneLogAt;

    /** The stops we ask the camera for: the exposure-priority mode plus the scene key. */
    private float wantedExposureEv() {
        return KonoHighlightMetering.bias(exposurePriority) + sceneKeyEv;
    }

    private final Object analysisFrameLock = new Object();
    private FrameCallback pendingAnalysisFrame;
    private boolean analysisBinding;
    private boolean sceneVisible=true;
    private boolean meteringForeground = true;
    void setMeteringForeground(boolean foreground) {
        activity.runOnUiThread(() -> {meteringForeground = foreground;scheduleHighlightMetering(0);});
    }
    void setSceneVisible(boolean visible) {
        sceneVisible=visible;
        activity.runOnUiThread(()->{if(previewShell!=null)previewShell.setAlpha(visible?1f:0f);scheduleHighlightMetering(0);});
    }
    private java.util.function.IntConsumer pageOrientationListener;
    private java.util.function.BiConsumer<Long, Integer> manualExposureListener;
    void setManualExposureListener(java.util.function.BiConsumer<Long, Integer> listener) { manualExposureListener = listener; }
    private void reportManualExposure() {
        if (manualExposureListener != null) manualExposureListener.accept(manualExposureNs, manualIso);
    }

    void setPageOrientationListener(java.util.function.IntConsumer listener) { pageOrientationListener = listener; }
    /** Track the physical orientation whenever the app is in front, camera running or not. */
    void setOrientationTracking(boolean foreground) {
        activity.runOnUiThread(() -> {
            if (foreground && orientationListener.canDetectOrientation()) orientationListener.enable();
            else if (!foreground) orientationListener.disable();
        });
    }

    int pageOrientationDegrees() {
        return switch (captureRotation) {
            case Surface.ROTATION_90 -> 90;
            case Surface.ROTATION_180 -> 180;
            case Surface.ROTATION_270 -> 270;
            default -> 0;
        };
    }

    KonoCameraController(Activity activity, WebView webView) {
        this.activity = activity;
        this.webView = webView;
        this.density = activity.getResources().getDisplayMetrics().density;
        this.captureRotation = displayRotation();
        this.orientationListener = new OrientationEventListener(activity) {
            @Override
            public void onOrientationChanged(int orientation) {
                if (orientation == ORIENTATION_UNKNOWN) return;
                int nextRotation;
                if (orientation >= 315 || orientation < 45) nextRotation = Surface.ROTATION_0;
                else if (orientation < 135) nextRotation = Surface.ROTATION_270;
                else if (orientation < 225) nextRotation = Surface.ROTATION_180;
                else nextRotation = Surface.ROTATION_90;
                if (nextRotation == captureRotation) return;
                captureRotation = nextRotation;
                if (pageOrientationListener != null) pageOrientationListener.accept(pageOrientationDegrees());
                if (imageCapture != null) imageCapture.setTargetRotation(captureRotation);
                if (videoCapture != null && activeVideoRecording == null) videoCapture.setTargetRotation(captureRotation);
            }
        };
        // Warm CameraX metadata while the UI loads; only bindToLifecycle opens the camera.
        getProvider((provider, error) -> {});
    }

    void start(String requestedFacingMode, boolean flash, double crop, JSObject previewRect, JSObject shellRect, String overlayPath, StateCallback callback) {
        facingMode = normalizeFacing(requestedFacingMode);
        flashEnabled = flash;
        cropFactor = Math.max(1f, (float)crop);
        bufferFailed = false; // a new camera session may try the Buffer engine again
        this.previewRect = previewRect;
        this.shellRect = shellRect;
        this.overlayPath = overlayPath;
        activity.runOnUiThread(() -> {
            int generation = ++sessionGeneration;
            beginAsyncTrace("KonoCameraReady", generation);
            startRequested = true;
            if (orientationListener.canDetectOrientation()) orientationListener.enable();
            ensurePreviewHost();
            updatePreviewGeometry(previewRect, shellRect, overlayPath);
            previewShell.setVisibility(View.VISIBLE);
            previewShell.setAlpha(sceneVisible?1f:0f);
            Runnable openCamera = () -> getProvider((provider, error) -> {
                if (!startRequested || generation != sessionGeneration) {
                    endAsyncTrace("KonoCameraReady", generation);
                    callback.complete(new JSObject().put("native", true).put("cancelled", true), null);
                    return;
                }
                if (error != null) {
                    startRequested = false;
                    endAsyncTrace("KonoCameraReady", generation);
                    callback.complete(null, error);
                    return;
                }
                try {
                    bindStillUseCases();
                    active = true;
                    previewView.postDelayed(() -> awaitPreviewStreaming(generation,
                        SystemClock.elapsedRealtime() + 8000, callback), 50);
                } catch (Exception bindError) {
                    active = false;
                    startRequested = false;
                    previewShell.setVisibility(View.GONE);
                    endAsyncTrace("KonoCameraReady", generation);
                    callback.complete(null, bindError);
                }
            });
            openCamera.run();
        });
    }

    private void awaitPreviewStreaming(int generation, long deadline, StateCallback callback) {
        if (!startRequested || generation != sessionGeneration) {
            endAsyncTrace("KonoCameraReady", generation);
            callback.complete(new JSObject().put("native", true).put("cancelled", true), null);
            return;
        }
        if (buffer != null ? buffer.streaming() : previewView.getPreviewStreamState().getValue() == PreviewView.StreamState.STREAMING) {
            scheduleHighlightMetering(0);
            previewShell.setContentDescription("KONO camera ready");
            endAsyncTrace("KonoCameraReady", generation);
            callback.complete(cameraState(), null);
            return;
        }
        if (SystemClock.elapsedRealtime() >= deadline) {
            active = false;
            startRequested = false;
            unbindCameraUseCases();
            previewShell.setVisibility(View.GONE);
            endAsyncTrace("KonoCameraReady", generation);
            callback.complete(null, new IllegalStateException("Camera preview did not start. Please retry."));
            return;
        }
        previewView.postDelayed(() -> awaitPreviewStreaming(generation, deadline, callback), 16);
    }

    void stop(Runnable complete) {
        activity.runOnUiThread(() -> {
            sessionGeneration += 1;
            startRequested = false;
            active = false;
            hardwareShutterEnabled = false;
            // The orientation listener stays on while the app is in front (setOrientationTracking): the gallery
            // needs a fresh sensor angle even when the camera is released.
            unbindCameraUseCases();
            if (previewShell != null) previewShell.setVisibility(View.GONE);
            complete.run();
        });
    }

    void switchCamera(String requestedFacingMode, double crop, StateCallback callback) {
        String previousFacing = facingMode;
        facingMode = normalizeFacing(requestedFacingMode == null ? ("user".equals(facingMode) ? "environment" : "user") : requestedFacingMode);
        cropFactor = Math.max(1f, (float)crop);
        activity.runOnUiThread(() -> {
            if (!active || !startRequested) {
                facingMode = previousFacing;
                callback.complete(null, new IllegalStateException("Camera is not ready"));
                return;
            }
            try {
                bindStillUseCases();
                callback.complete(cameraState(), null);
            } catch (Exception error) {
                facingMode = previousFacing;
                try { bindStillUseCases(); } catch (Exception ignored) { }
                callback.complete(null, error);
            }
        });
    }

    void setPreviewGeometry(JSObject previewRect, JSObject shellRect, String overlayPath) {
        synchronized (this) {
            this.previewRect = previewRect;
            this.shellRect = shellRect;
            this.overlayPath = overlayPath;
            if (previewGeometryUpdateScheduled) return;
            previewGeometryUpdateScheduled = true;
        }
        activity.runOnUiThread(() -> {
            JSObject latestPreviewRect;
            JSObject latestShellRect;
            String latestOverlayPath;
            synchronized (KonoCameraController.this) {
                previewGeometryUpdateScheduled = false;
                latestPreviewRect = KonoCameraController.this.previewRect;
                latestShellRect = KonoCameraController.this.shellRect;
                latestOverlayPath = KonoCameraController.this.overlayPath;
            }
            updatePreviewGeometry(latestPreviewRect, latestShellRect, latestOverlayPath);
        });
    }

    void setPreviewOffset(double y) {
        setPreviewOffset(0,y);
    }
    void setPreviewOffset(double x,double y) {
        activity.runOnUiThread(() -> {
            if (previewShell != null) {
                // A direct position (finger-following) always wins over a running slide.
                previewShell.animate().cancel();
                previewShell.setTranslationX((float)x*density);previewShell.setTranslationY((float)y * density);
            }
        });
    }

    interface SnapshotCallback { void complete(java.io.File file, Exception error); }

    /**
     * Writes a small JPEG of what the preview currently shows (as displayed, cropped by the view) so the
     * web camera body can slide with a still image that is always in sync with it.
     */
    void previewSnapshot(java.io.File target, int maxSide, SnapshotCallback callback) {
        activity.runOnUiThread(() -> {
            try {
                if (previewView == null || !active) throw new IllegalStateException("Camera preview is not running");
                Bitmap frame = previewView.getBitmap();
                if (frame == null) throw new IllegalStateException("Preview frame unavailable");
                float scale = Math.min(1f, maxSide / (float) Math.max(frame.getWidth(), frame.getHeight()));
                Bitmap small = scale < 1f ? Bitmap.createScaledBitmap(frame, Math.max(1, Math.round(frame.getWidth() * scale)),
                    Math.max(1, Math.round(frame.getHeight() * scale)), true) : frame;
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(target)) {
                    small.compress(Bitmap.CompressFormat.JPEG, 82, out);
                } finally {
                    if (small != frame) small.recycle();
                    frame.recycle();
                }
                callback.complete(target, null);
            } catch (Exception error) {
                callback.complete(null, error);
            }
        });
    }

    /**
     * Slides the native preview in one animation with the same duration and cubic-bezier easing as the
     * web camera body, instead of per-frame bridge updates that lag a frame or two behind the page.
     */
    void animatePreviewOffset(double x, double y, long durationMs, long delayMs, float[] bezier) {
        activity.runOnUiThread(() -> {
            if (previewShell == null) return;
            previewShell.animate().cancel();
            android.view.ViewPropertyAnimator animator = previewShell.animate()
                .translationX((float) x * density).translationY((float) y * density)
                .setDuration(Math.max(0, durationMs)).setStartDelay(Math.max(0, delayMs));
            if (bezier != null && bezier.length == 4) {
                animator.setInterpolator(new android.view.animation.PathInterpolator(bezier[0], bezier[1], bezier[2], bezier[3]));
            }
            animator.start();
        });
    }

    void setPreviewMonochrome(boolean enabled) {
        activity.runOnUiThread(() -> {
            monochromePreview = enabled;
            applyPreviewMonochrome();
        });
    }

    /**
     * Exposure the camera could not apply because its compensation range ended (e.g. -4/-5 on a
     * -2 EV camera). Negative EV, or 0. Photos get the same amount in processing (captureEffectsState).
     */
    private float digitalExposureEv() {
        return manualExposureCapable ? 0f : exposureShortfallEv();
    }

    float currentDigitalExposureEv() {
        return digitalExposureEv();
    }

    /** Stops the compensation range cannot reach (negative, or 0). */
    private float exposureShortfallEv() {
        if (camera == null) return 0f;
        var exposure = camera.getCameraInfo().getExposureState();
        float step = exposure.getExposureCompensationStep().floatValue();
        float wanted = wantedExposureEv();
        if (!exposure.isExposureCompensationSupported() || step <= 0f) return Math.min(0f, wanted);
        int applied = exposure.getExposureCompensationRange().clamp(Math.round(wanted / step));
        return Math.min(0f, wanted - applied * step);
    }

    /** Live look on the viewfinder (a RenderEffect from KonoPreviewLook), or null for the plain preview. */
    private Object previewLookEffect;

    void setPreviewLook(Object effect) {
        activity.runOnUiThread(() -> {
            previewLookEffect = effect;
            KonoPreviewLook.apply(previewView, effect);
            if (buffer != null) KonoPreviewLook.apply(buffer.view, effect);
        });
    }

    private void applyPreviewMonochrome() {
        if (previewView == null) return;
        KonoPreviewLook.apply(previewView, previewLookEffect);
        if (buffer != null) KonoPreviewLook.apply(buffer.view, previewLookEffect);
        float digitalEv = digitalExposureEv();
        if (!monochromePreview && digitalEv > -0.05f) {
            previewView.setLayerType(View.LAYER_TYPE_NONE, null);
            if (buffer != null) buffer.view.setLayerType(View.LAYER_TYPE_NONE, null);
            return;
        }
        // Compatible CameraX uses a TextureView; desaturate / dim only its display layer.
        ColorMatrix matrix = new ColorMatrix();
        if (monochromePreview) matrix.setSaturation(0f);
        if (digitalEv <= -0.05f) {
            // Same math as the photo: KonoImageProcessor multiplies the encoded values by 2^ev.
            float gain = (float) Math.pow(2.0, digitalEv);
            ColorMatrix dim = new ColorMatrix();
            dim.setScale(gain, gain, gain, 1f);
            matrix.postConcat(dim);
        }
        Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(matrix));
        previewView.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
        if (buffer != null) buffer.view.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
    }

    void setExpandedPreview(boolean enabled) {
        activity.runOnUiThread(() -> {
            expandedPreview = enabled;
            updateVisualLevelVisibility();
            if (previewShell != null) updatePreviewGeometry(previewRect, shellRect, overlayPath);
        });
    }

    void setSquarePreview(boolean enabled) {
        activity.runOnUiThread(() -> {
            if (squarePreview == enabled) return;
            squarePreview = enabled;
            if (previewShell != null) updatePreviewGeometry(previewRect, shellRect, overlayPath);
        });
    }

    void setPhotoProcessing(boolean processing) {
        activity.runOnUiThread(() -> {
            photoProcessing = processing;
            scheduleHighlightMetering(0);
            if (previewShell != null) {
                previewShell.setContentDescription(processing ? "KONO photo processing" : "KONO camera ready");
            }
        });
    }

    void setVisualLevelEnabled(boolean enabled) {
        activity.runOnUiThread(() -> {
            visualLevelEnabled = enabled;
            updateVisualLevelVisibility();
        });
    }

    void updateVisualLevel(double orientation, double tilt, boolean red, boolean bubble, double bubbleX, double bubbleY) {
        activity.runOnUiThread(() -> {
            if (visualLevelView != null && expandedPreview && visualLevelEnabled) {
                visualLevelView.update(orientation, tilt, red, bubble, bubbleX, bubbleY);
            }
        });
    }

    private void updateVisualLevelVisibility() {
        if (visualLevelView != null) {
            visualLevelView.setVisibility(expandedPreview && visualLevelEnabled ? View.VISIBLE : View.GONE);
        }
    }

    void setHighlightPriorityMetering(boolean enabled) {
        setExposurePriority(enabled ? "highlight" : "normal");
    }

    void setExposurePriority(String mode) {
        setExposurePriority(mode, null);
    }

    void setExposurePriority(String mode, java.util.function.Consumer<Float> applied) {
        String requested = KonoHighlightMetering.bias(mode) != 0 ? mode : "normal";
        activity.runOnUiThread(() -> {
            if (exposurePriority.equals(requested)) {
                if (applied != null) applied.accept(digitalExposureEv());
                return;
            }
            String previous = exposurePriority;
            exposurePriority = requested;
            boolean nextHighlight = requested.startsWith("highlight");
            boolean resetZone = "normal".equals(requested) || "normal".equals(previous) || nextHighlight != highlightPriority;
            highlightPriority = nextHighlight;
            if (resetZone) lastMeteringCell = -2;
            applyHighlightExposureBias();
            if (resetZone && camera != null && !customFocusLocked) camera.getCameraControl().cancelFocusAndMetering();
            scheduleHighlightMetering(0);
            if (applied != null) applied.accept(digitalExposureEv());
        });
    }

    private void applyHighlightExposureBias() {
        if (buffer != null) { pushBufferControls(); return; }
        if (camera == null) return;
        var exposure = camera.getCameraInfo().getExposureState();
        float step = exposure.getExposureCompensationStep().floatValue();
        if (!exposure.isExposureCompensationSupported() || step <= 0f) return;
        int index = Math.round(wantedExposureEv() / step);
        int compensation = exposure.getExposureCompensationRange().clamp(index);
        if (compensation != expectedCompensationIndex) {
            expectedCompensationIndex = compensation;
            settledExposureNs = 0;
            settledIso = 0;
        }
        camera.getCameraControl().setExposureCompensationIndex(compensation);
        syncManualExposure();
        applyPreviewMonochrome(); // dims the viewfinder for stops past the camera's limit (no manual sensor)
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private void readManualExposureSupport() {
        manualExposureCapable = false;
        if (camera == null) return;
        try {
            Camera2CameraInfo info = Camera2CameraInfo.from(camera.getCameraInfo());
            int[] caps = info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            manualExposureTimeRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            manualIsoRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            if (caps == null || manualExposureTimeRange == null || manualIsoRange == null) return;
            for (int cap : caps) {
                if (cap == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) manualExposureCapable = true;
            }
        } catch (RuntimeException ignored) {
            manualExposureCapable = false;
        }
    }

    /** Engage, retune or release the manual shutter to match the selected stop. Main thread. */
    private void syncManualExposure() {
        float extra = camera == null ? 0f : exposureShortfallEv();
        if (!manualExposureCapable || extra > -0.05f) {
            manualExposurePending = false;
            if (manualExposureNs != 0) {
                android.util.Log.d("KonoManualExposure", "released to auto exposure");
                manualExposureNs = 0;
                manualIso = 0;
                manualTargetLuma = -1f;
                applyCamera2Options();
                reportManualExposure();
            }
            return;
        }
        double product;
        if (manualExposureNs != 0) {
            if (Math.abs(extra - manualExtraEv) < 0.01f) return;
            product = (double) manualExposureNs * manualIso * Math.pow(2.0, extra - manualExtraEv);
            if (manualTargetLuma > 0f) manualTargetLuma *= (float) Math.pow(2.0, (extra - manualExtraEv) / 2.2);
        } else {
            long time = settledExposureNs;
            int iso = settledIso;
            if (time <= 0 || iso <= 0) {
                manualExposurePending = true; // the next metered frame finishes the takeover
                return;
            }
            product = (double) time * iso * Math.pow(2.0, extra);
            manualTargetLuma = -1f;
        }
        manualExposurePending = false;
        manualExtraEv = extra;
        setManualExposureProduct(product, manualExposureNs != 0 ? manualExposureNs : settledExposureNs);
    }

    /** Split shutter x ISO: lower ISO first (cleaner), then shorten the shutter. */
    private void setManualExposureProduct(double product, long shutterCeiling) {
        int isoMin = manualIsoRange.getLower();
        int isoMax = manualIsoRange.getUpper();
        long ceiling = Math.max(manualExposureTimeRange.getLower(), Math.min(shutterCeiling, 33_000_000L));
        int iso = (int) Math.round(Math.max(isoMin, Math.min(isoMax, product / ceiling)));
        long time = Math.round(product / iso);
        time = Math.max(manualExposureTimeRange.getLower(), Math.min(ceiling, time));
        if (time == manualExposureNs && iso == manualIso) return;
        manualExposureNs = time;
        manualIso = iso;
        applyCamera2Options();
        android.util.Log.d("KonoManualExposure", "shutter " + time / 1000 + "us iso " + iso + " extra " + manualExtraEv);
        reportManualExposure();
    }

    /** One Camera2 option set: CameraX replaces it wholesale, so focus lock and manual shutter share it. */
    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private ListenableFuture<Void> applyCamera2Options() {
        if (buffer != null) { pushBufferControls(); return null; }
        if (camera == null) return null;
        CaptureRequestOptions.Builder options = new CaptureRequestOptions.Builder();
        float lockDiopters = focusLockDiopters >= 0f ? focusLockDiopters : standingDiopters();
        if (lockDiopters >= 0f) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, lockDiopters);
        }
        if (ttlExposureNs > 0 && ttlIso > 0) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, ttlExposureNs)
                .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, ttlIso)
                .setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(33_333_333L, ttlExposureNs))
                .setCaptureRequestOption(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH);
        } else if (videoExposureLocked || ttlAeLock) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true);
        } else if (manualExposureNs > 0 && manualIso > 0) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, manualExposureNs)
                .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, manualIso)
                .setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(33_333_333L, manualExposureNs));
        }
        // Softer JPEG: switch the phone's sharpening off where the camera offers it (RAW data is untouched by it).
        if (edgeOffSupported()) {
            options.setCaptureRequestOption(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_OFF);
        }
        return Camera2CameraControl.from(camera.getCameraControl()).setCaptureRequestOptions(options.build());
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private boolean edgeOffSupported() {
        try {
            int[] modes = Camera2CameraInfo.from(camera.getCameraInfo())
                .getCameraCharacteristic(android.hardware.camera2.CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES);
            if (modes == null) return false;
            for (int mode : modes) if (mode == CaptureRequest.EDGE_MODE_OFF) return true;
        } catch (RuntimeException ignored) { }
        return false;
    }

    private void resetManualExposureState() {
        manualExposureNs = 0;
        manualIso = 0;
        manualTargetLuma = -1f;
        manualExposurePending = false;
        autoExposureNs = 0;
        autoIso = 0;
        settledExposureNs = 0;
        settledIso = 0;
        expectedCompensationIndex = Integer.MIN_VALUE;
        focusLockDiopters = -1f;
    }

    /** Auto exposure is off at -4/-5: hold the preview level from the takeover, so a scene change still adapts. */
    private void trackManualExposure() {
        long sum = 0;
        for (int pixel : meteringPixels) {
            sum += ((pixel >> 16) & 0xff) * 54L + ((pixel >> 8) & 0xff) * 183L + (pixel & 0xff) * 19L;
        }
        float luma = Math.max(1f, sum / 256f / meteringPixels.length);
        if (manualTargetLuma <= 0f) {
            manualTargetLuma = luma;
            return;
        }
        double stops = Math.log(manualTargetLuma / luma) / Math.log(2.0) * 2.2;
        // Auto exposure is off here, so the camera reports no metering: estimate the scene's EV100 from our own
        // shutter/ISO and how far the preview sits from its target, and keep the scene key moving. Without this
        // the key froze at its night value and auto exposure never came back in brighter light.
        if (manualExposureNs > 0 && manualIso > 0) {
            double n = lastAperture;
            double ev100 = Math.log(n * n / (manualExposureNs / 1e9)) / Math.log(2) - Math.log(manualIso / 100.0) / Math.log(2)
                + manualExtraEv - stops;
            var exposure = camera.getCameraInfo().getExposureState();
            double step = compensationStep();
            int applied = exposure.getExposureCompensationIndex();
            updateSceneKeyEv(ev100 + applied * step, manualExposureNs, manualIso, applied, SystemClock.elapsedRealtime());
        }
        // Small, frequent corrections read as a smooth glide; the old 0.25 dead band and 1-stop jumps stepped visibly.
        if (Math.abs(stops) < 0.12) return;
        stops = Math.max(-0.35, Math.min(0.35, stops * 0.3));
        setManualExposureProduct((double) manualExposureNs * manualIso * Math.pow(2.0, stops),
            Math.max(manualExposureNs, settledExposureNs));
    }

    /** Elapsed time a still capture started, 0 when none is in flight. */
    private volatile long stillInFlightSince;

    /** True while a shot is being taken; a stuck flag gives up after 5 s so metering can never freeze. */
    private boolean meteringPaused() {
        long since = stillInFlightSince;
        return since != 0 && SystemClock.elapsedRealtime() - since < 5000;
    }

    private int meteringCandidate = Integer.MIN_VALUE;
    private int meteringCandidateTicks;

    private void scheduleHighlightMetering(int delayMs) {
        if (previewView == null) return;
        previewView.removeCallbacks(highlightMeteringTick);
        if (!"normal".equals(exposurePriority) && active && startRequested && sceneVisible && meteringForeground)
            previewView.postDelayed(highlightMeteringTick, meteringPaused() ? Math.max(delayMs, 300) : delayMs);
    }

    private void updateHighlightMetering() {
        if ("normal".equals(exposurePriority) || !active || !startRequested || !sceneVisible || !meteringForeground || camera == null) return;
        try {
            TextureView texture = buffer != null ? buffer.view : findPreviewTexture(previewView);
            if (manualExposureNs != 0) {
                if (!meteringPaused() && texture != null && texture.isAvailable()
                        && previewView.getPreviewStreamState().getValue() == PreviewView.StreamState.STREAMING) {
                    if (meteringBitmap == null) meteringBitmap = Bitmap.createBitmap(
                        KonoHighlightMetering.WIDTH, KonoHighlightMetering.HEIGHT, Bitmap.Config.ARGB_8888);
                    if (texture.getBitmap(meteringBitmap) != null) {
                        meteringBitmap.getPixels(meteringPixels, 0, KonoHighlightMetering.WIDTH, 0, 0,
                            KonoHighlightMetering.WIDTH, KonoHighlightMetering.HEIGHT);
                        trackManualExposure();
                    }
                }
            } else if (!meteringPaused() && !customFocusLocked && activeVideoRecording == null
                    && texture != null && texture.isAvailable()
                    && previewView.getPreviewStreamState().getValue() == PreviewView.StreamState.STREAMING) {
                if (meteringBitmap == null) meteringBitmap = Bitmap.createBitmap(
                    KonoHighlightMetering.WIDTH, KonoHighlightMetering.HEIGHT, Bitmap.Config.ARGB_8888);
                if (texture.getBitmap(meteringBitmap) != null) {
                    meteringBitmap.getPixels(meteringPixels, 0, KonoHighlightMetering.WIDTH, 0, 0,
                        KonoHighlightMetering.WIDTH, KonoHighlightMetering.HEIGHT);
                    int cell = KonoHighlightMetering.priorityCell(meteringPixels, highlightPriority, lastMeteringCell);
                    // Debounce: switch only after the same new choice on 3 ticks in a row (~1 s). Every switch
                    // restarts the camera's AE search, so flip-flopping reads as exposure pumping.
                    if (cell == lastMeteringCell) { meteringCandidate = Integer.MIN_VALUE; meteringCandidateTicks = 0; }
                    else if (cell != meteringCandidate) { meteringCandidate = cell; meteringCandidateTicks = 1; }
                    else meteringCandidateTicks++;
                    boolean first = lastMeteringCell == -2;
                    if (cell != lastMeteringCell && (first || meteringCandidateTicks >= 3)) {
                        meteringCandidate = Integer.MIN_VALUE;
                        meteringCandidateTicks = 0;
                        if (cell < 0) {
                            // No clear highlight/shadow: give exposure back to the camera's whole-frame meter
                            // (the bias still applies) instead of pinning it to a small centre spot.
                            camera.getCameraControl().cancelFocusAndMetering();
                            lastMeteringCell = cell;
                        } else {
                            MeteringPoint point = previewView.getMeteringPointFactory().createPoint(
                                KonoHighlightMetering.x(cell) * previewView.getWidth(),
                                KonoHighlightMetering.y(cell) * previewView.getHeight(), 0.4f);
                            FocusMeteringAction action = new FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AE)
                                .disableAutoCancel().build();
                            if (camera.getCameraInfo().isFocusMeteringSupported(action)) {
                                camera.getCameraControl().startFocusAndMetering(action);
                                lastMeteringCell = cell;
                            }
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Some devices cannot read back the preview; retain the protective EV bias.
        } finally {
            scheduleHighlightMetering(300);
        }
    }

    private static TextureView findPreviewTexture(View view) {
        if (view instanceof TextureView texture) return texture;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextureView texture = findPreviewTexture(group.getChildAt(i));
                if (texture != null) return texture;
            }
        }
        return null;
    }

    void setFlashOverlay(boolean tintVisible, boolean pulse) {
        activity.runOnUiThread(() -> {
            if (flashView == null) return;
            flashView.animate().cancel();
            flashView.setAlpha(tintVisible ? 0.2f : 0f);
            if (pulse) {
                flashView.setAlpha(0.95f);
                flashView.animate().alpha(tintVisible ? 0.2f : 0f).setDuration(220).start();
            }
        });
    }

    private void pulseCaptureFeedback() {
        activity.runOnUiThread(() -> {
            if (captureFeedback == null) return;
            if (captureFeedbackFade != null) captureFeedbackFade.cancel();
            captureFeedback.setAlpha(255);
            captureFeedbackFade = ValueAnimator.ofInt(255, 0);
            captureFeedbackFade.setStartDelay(45);
            captureFeedbackFade.setDuration(65);
            captureFeedbackFade.addUpdateListener(fade -> captureFeedback.setAlpha((int) fade.getAnimatedValue()));
            captureFeedbackFade.start();
        });
    }

    /** Switch JPEG/RAW from the quality toggle, rebinding now so the next shot is not slowed by it. */
    JSObject applyRawMode(boolean enabled) {
        rawMode = enabled;
        if (active && (imageCapture != null || buffer != null) && boundRawMode != rawMode) bindStillUseCases();
        return cameraState().put("rawCapture", boundRawCapture);
    }

    JSObject setFlashEnabled(boolean enabled) {
        if (flashEnabled == enabled) return cameraState();
        boolean previous = flashEnabled;
        flashEnabled = enabled;
        if (active && (buffer != null || (imageCapture != null && camera != null && camera.getCameraInfo().hasFlashUnit()))) {
            try {
                bindStillUseCases();
            } catch (RuntimeException error) {
                flashEnabled = previous;
                try { bindStillUseCases(); } catch (RuntimeException restoreError) { error.addSuppressed(restoreError); }
                throw error;
            }
        }
        return cameraState();
    }

    /** TTL is a way of firing the same flash: no rebind needed. */
    void setFlashTtl(boolean ttl) { flashTtl = ttl; }

    float setCropFactor(double factor) {
        cropFactor = Math.max(1f, (float)factor);
        applyZoom();
        return cropFactor;
    }

    void capture(File output, java.util.function.LongConsumer captureStartedFeedback, CaptureCallback callback) {
        capture(output,captureStartedFeedback,callback,false,"closest");
    }

    void capture(File output, java.util.function.LongConsumer captureStartedFeedback, CaptureCallback original, boolean defocus, String distance) {
        long startedAt = SystemClock.elapsedRealtime();
        // Pause metering only while this shot is being taken (not while photos develop: that took seconds
        // per photo and froze exposure on its last spot during heavy shooting).
        stillInFlightSince = startedAt;
        CaptureCallback callback = (file, elapsed, error) -> {
            stillInFlightSince = 0;
            activity.runOnUiThread(() -> scheduleHighlightMetering(0));
            original.complete(file, elapsed, error);
        };
        // Resolve the use case and submit on the same thread as lifecycle binding.
        activity.runOnUiThread(() -> captureOnMain(output, captureStartedFeedback, callback, startedAt, defocus, distance));
    }

    private void captureOnMain(File output, java.util.function.LongConsumer captureStartedFeedback, CaptureCallback callback, long startedAt, boolean defocus, String distance) {
        KonoBufferEngine engine = buffer;
        // A setting changed since the engine started (RAW, flash, 48 MP...): the rebind below restarts or leaves it.
        if (engine != null && active && (!bufferEligible() || rawMode != boundRawMode)) engine = null;
        if (engine != null && active) {
            // Speed "Buffer" engine: the frame from the moment of the press, no camera request at the shutter.
            long shutterWall = nextShutterWallMs;
            nextShutterWallMs = 0;
            engine.capture(output, shutterWall, captureRotation * 90, rawMode, capturedAt -> {
                if (captureStartedFeedback != null) captureStartedFeedback.accept(capturedAt);
                pulseCaptureFeedback();
            }, (file, elapsed, error) -> callbackExecutor.execute(() -> callback.complete(file, elapsed, error)));
            return;
        }
        // RAW binds the same (binned) stream whatever the JPEG quality, so a quality change alone must not
        // trigger a slow rebind at the shutter.
        boolean qualityChanged = highestQuality != boundHighestQuality || fullResolution != boundFullResolution;
        if (active && (buffer != null || rawMode != boundRawMode || (qualityChanged && !(rawMode && boundRawCapture)))) {
            android.util.Log.i("KonoShutter", "rebinding at shutter (raw " + boundRawMode + "->" + rawMode + ", quality changed " + qualityChanged + ")");
            try { bindStillUseCases(); }
            catch (Exception error) {
                callbackExecutor.execute(() -> callback.complete(null, SystemClock.elapsedRealtime() - startedAt, error));
                return;
            }
        }
        if (defocus) {
            setFocusLock(distance, (focus,error) -> {
                if(error != null || focus == null || !focus.optBoolean("customLensPositionSupported",false)) {
                    // Fixed-focus lens (e.g. the selfie camera): take the photo anyway instead of failing it.
                    resetFocus();
                    takePictureOnMain(output,captureStartedFeedback,callback,startedAt);
                    return;
                }
                previewView.postDelayed(() -> takePictureOnMain(output,captureStartedFeedback,callback,startedAt),100);
            });
            return;
        }
        takePictureOnMain(output,captureStartedFeedback,callback,startedAt);
    }

    private void takePictureOnMain(File output, java.util.function.LongConsumer captureStartedFeedback, CaptureCallback callback, long startedAt) {
        ImageCapture capture = imageCapture;
        if (!active || capture == null) {
            callbackExecutor.execute(() -> callback.complete(null, SystemClock.elapsedRealtime() - startedAt,
                new IllegalStateException("Camera is not ready")));
            return;
        }
        if (capture.getTargetRotation() != captureRotation) capture.setTargetRotation(captureRotation);
        Camera shotCamera = camera;
        if (!flashEnabled || shotCamera == null || !shotCamera.getCameraInfo().hasFlashUnit()) {
            submitStill(capture, output, captureStartedFeedback, callback, startedAt);
            return;
        }

        android.util.Log.i("KonoTTL", "flash shot, ttl=" + flashTtl);
        if (flashTtl && ttlReady()) {
            takeTtlPicture(shotCamera, capture, output, captureStartedFeedback, callback, startedAt);
            return;
        }

        // Use the first confirmed lit frame, not a metering preflash or a buffered dark ZSL frame.
        var control = shotCamera.getCameraControl();
        ListenableFuture<Void> lit = control.enableTorch(true);
        var mainExecutor = ContextCompat.getMainExecutor(activity);
        boolean[] settled = {false};
        Runnable finish = () -> {
            if (settled[0]) return;
            settled[0] = true;
            CaptureCallback complete = (file, elapsed, error) -> mainExecutor.execute(() -> {
                control.enableTorch(false);
                callbackExecutor.execute(() -> callback.complete(file, elapsed, error));
            });
            try {
                if (!active || capture != imageCapture) throw new IllegalStateException("Camera changed before exposure");
                if (!lit.isDone()) throw new IllegalStateException("Flash did not turn on; no photo was taken");
                lit.get();
                submitStill(capture, output, captureStartedFeedback, complete, startedAt);
            } catch (Exception error) {
                complete.complete(null, SystemClock.elapsedRealtime() - startedAt, error);
            }
        };
        previewView.postDelayed(finish, FLASH_READY_TIMEOUT_MS);
        lit.addListener(() -> {
            previewView.removeCallbacks(finish);
            finish.run();
        }, mainExecutor);
    }

    // ---- TTL flash: speed over accuracy ----
    private static final long TTL_PREFLASH_MAX_MS = 260;
    private static final float TTL_TARGET = 0.18f;   // mean linear luma (mid grey)
    private static final float TTL_PEAK = 0.92f;      // keep the brightest 2% of the frame below clipping
    private static final long TTL_SHUTTER_MAX_NS = 16_666_666L; // 1/60 s: the torch is continuous light
    private static final float[] SRGB_TO_LINEAR = new float[256];
    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            SRGB_TO_LINEAR[i] = (float) (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
        }
    }

    private boolean ttlReady() {
        TextureView texture = findPreviewTexture(previewView);
        boolean ready = manualExposureCapable && manualIsoRange != null && manualExposureTimeRange != null
            && autoExposureNs > 0 && autoIso > 0 && texture != null && texture.isAvailable();
        if (!ready) android.util.Log.w("KonoTTL", "not ready, plain flash: manual=" + manualExposureCapable
            + " auto=" + autoExposureNs + "/" + autoIso + " texture=" + (texture != null && texture.isAvailable()));
        return ready;
    }

    /** {mean, 98th percentile} of linear luma over the 48x36 preview read-back; null when it can't be read. */
    private float[] previewLinearStats() {
        TextureView texture = findPreviewTexture(previewView);
        if (texture == null || !texture.isAvailable()) return null;
        if (meteringBitmap == null) meteringBitmap = Bitmap.createBitmap(
            KonoHighlightMetering.WIDTH, KonoHighlightMetering.HEIGHT, Bitmap.Config.ARGB_8888);
        if (texture.getBitmap(meteringBitmap) == null) return null;
        int[] px = new int[KonoHighlightMetering.WIDTH * KonoHighlightMetering.HEIGHT];
        meteringBitmap.getPixels(px, 0, KonoHighlightMetering.WIDTH, 0, 0, KonoHighlightMetering.WIDTH, KonoHighlightMetering.HEIGHT);
        int[] hist = new int[256];
        double sum = 0;
        for (int c : px) {
            float y = 0.2126f * SRGB_TO_LINEAR[(c >> 16) & 255] + 0.7152f * SRGB_TO_LINEAR[(c >> 8) & 255]
                + 0.0722f * SRGB_TO_LINEAR[c & 255];
            sum += y;
            hist[Math.min(255, (int) (y * 255f + 0.5f))]++;
        }
        int limit = Math.round(px.length * 0.98f), seen = 0, p98 = 255;
        for (int i = 0; i < 256; i++) { seen += hist[i]; if (seen >= limit) { p98 = i; break; } }
        return new float[] {(float) (sum / px.length), Math.max(1, p98) / 255f};
    }

    /**
     * Through-the-lens flash, built for speed: meter the ambient preview, lock AE, light the torch and meter the
     * first lit preview frames, then expose the shot so ambient + flash lands on mid grey without clipping the
     * nearest subject. No AE precapture sequence (that costs ~1 s on this phone). Any failure falls back to the
     * plain torch shot at auto exposure.
     */
    private void takeTtlPicture(Camera shotCamera, ImageCapture capture, File output,
            java.util.function.LongConsumer captureStartedFeedback, CaptureCallback callback, long startedAt) {
        var control = shotCamera.getCameraControl();
        float[] ambient = previewLinearStats();
        final long t0 = autoExposureNs;
        final int iso0 = autoIso;
        if (ambient == null) { fallbackTorchShot(shotCamera, capture, output, captureStartedFeedback, callback, startedAt, "no preview"); return; }
        ttlAeLock = true;
        applyCamera2Options();
        long preflashAt = SystemClock.elapsedRealtime();
        long[] torchAt = {0};
        control.enableTorch(true).addListener(() -> torchAt[0] = SystemClock.elapsedRealtime() - preflashAt,
            ContextCompat.getMainExecutor(activity));
        float[][] best = {null};
        final int[] litSamples = {0};
        Runnable poll = new Runnable() {
            @Override public void run() {
                if (!active || capture != imageCapture || camera != shotCamera) {
                    endTtl(control);
                    callbackExecutor.execute(() -> callback.complete(null, SystemClock.elapsedRealtime() - startedAt,
                        new IllegalStateException("Camera changed before exposure")));
                    return;
                }
                float[] lit = previewLinearStats();
                long waited = SystemClock.elapsedRealtime() - preflashAt;
                if (lit != null && lit[0] > ambient[0] * 1.04f + 0.002f) {
                    if (best[0] == null || lit[0] >= best[0][0]) best[0] = lit;
                    litSamples[0]++;
                }
                // Two lit samples (the torch ramps over a frame) or the time budget: whatever comes first.
                boolean clearlyLit = best[0] != null && best[0][0] > ambient[0] * 1.3f + 0.01f;
                if (!clearlyLit && litSamples[0] < 2 && waited < TTL_PREFLASH_MAX_MS) { previewView.postDelayed(this, 12); return; }
                float[] flash = best[0] != null ? best[0] : (lit != null ? lit : ambient);
                // Linear: the shot scales ambient and torch light alike, so one gain fixes both.
                double gain = Math.min(TTL_TARGET / Math.max(1e-4, flash[0]), TTL_PEAK / Math.max(1e-3, flash[1]));
                gain = Math.max(1.0 / 64, Math.min(64, gain));
                double product = (double) t0 * iso0 * gain;
                int isoMin = manualIsoRange.getLower(), isoMax = manualIsoRange.getUpper();
                long tMin = manualExposureTimeRange.getLower();
                // Short shutter first (hand shake), then ISO; only past max ISO does the shutter lengthen.
                long time = Math.max(tMin, Math.min(TTL_SHUTTER_MAX_NS, t0));
                int iso = (int) Math.round(product / time);
                if (iso > isoMax) { iso = isoMax; time = Math.min(66_666_666L, Math.round(product / iso)); }
                if (iso < isoMin) { iso = isoMin; time = Math.max(tMin, Math.round(product / iso)); }
                ttlExposureNs = time;
                ttlIso = iso;
                android.util.Log.i("KonoTTL", String.format(java.util.Locale.ROOT,
                    "ambient %.3f/%.3f lit %.3f/%.3f (%d lit, %dms, torch ack %dms) gain %.2f  t0=%.2fms iso0=%d -> %.2fms iso %d",
                    ambient[0], ambient[1], flash[0], flash[1], litSamples[0], waited, torchAt[0], gain, t0 / 1e6, iso0, time / 1e6, iso));
                ttlAeLock = false;
                applyCamera2Options();
                final long submitAt = SystemClock.elapsedRealtime();
                Runnable shoot = () -> {
                    CaptureCallback done = (file, elapsed, error) -> ContextCompat.getMainExecutor(activity).execute(() -> {
                        endTtl(control);
                        callbackExecutor.execute(() -> callback.complete(file, elapsed, error));
                    });
                    try {
                        if (!active || capture != imageCapture) throw new IllegalStateException("Camera changed before exposure");
                        submitStill(capture, output, ms -> {
                            android.util.Log.i("KonoTTL", "exposed " + (SystemClock.elapsedRealtime() - submitAt) + "ms after submit");
                            if (captureStartedFeedback != null) captureStartedFeedback.accept(ms);
                        }, done, startedAt);
                    } catch (Exception error) {
                        done.complete(null, SystemClock.elapsedRealtime() - startedAt, error);
                    }
                };
                // Don't wait for the options future (it resolves frames later): the still request is built from
                // the options already set, so firing now saves ~4 frames.
                shoot.run();
            }
        };
        previewView.postDelayed(poll, 30);
    }

    private void endTtl(androidx.camera.core.CameraControl control) {
        ttlAeLock = false;
        ttlExposureNs = 0;
        ttlIso = 0;
        applyCamera2Options();
        control.enableTorch(false);
    }

    private void fallbackTorchShot(Camera shotCamera, ImageCapture capture, File output,
            java.util.function.LongConsumer captureStartedFeedback, CaptureCallback callback, long startedAt, String why) {
        android.util.Log.w("KonoTTL", "fallback to torch flash: " + why);
        boolean ttl = flashTtl;
        flashTtl = false;
        try { takePictureOnMain(output, captureStartedFeedback, callback, startedAt); } finally { flashTtl = ttl; }
    }

    private void submitStill(ImageCapture capture, File output, java.util.function.LongConsumer captureStartedFeedback, CaptureCallback callback, long startedAt) {
        if (boundRawCapture && capture.getOutputFormat() == ImageCapture.OUTPUT_FORMAT_RAW_JPEG) {
            submitRawStill(capture, output, captureStartedFeedback, callback, startedAt);
            return;
        }
        ImageCapture.OutputFileOptions options = new ImageCapture.OutputFileOptions.Builder(output).build();
        capture.takePicture(options, cameraExecutor, new ImageCapture.OnImageSavedCallback() {
            @Override
            public void onCaptureStarted() {
                long capturedAt = System.currentTimeMillis();
                if (captureStartedFeedback != null) captureStartedFeedback.accept(capturedAt);
                pulseCaptureFeedback();
            }

            @Override
            public void onImageSaved(@NonNull ImageCapture.OutputFileResults result) {
                callbackExecutor.execute(() -> callback.complete(output, SystemClock.elapsedRealtime() - startedAt, null));
            }

            @Override
            public void onError(@NonNull ImageCaptureException error) {
                if (output.exists()) output.delete();
                callbackExecutor.execute(() -> callback.complete(null, SystemClock.elapsedRealtime() - startedAt, error));
            }
        });
    }

    /** RAW+JPEG: one exposure, two files. The callback fires once per file, so finish after both (or the first error). */
    private void submitRawStill(ImageCapture capture, File output, java.util.function.LongConsumer captureStartedFeedback, CaptureCallback callback, long startedAt) {
        File dng = KonoRawDeveloper.dngFor(output);
        // The shot is durable once the JPEG is saved; the 24 MB DNG may still be writing. The developer waits for it.
        KonoRawDeveloper.expectDng(dng);
        capture.takePicture(
            new ImageCapture.OutputFileOptions.Builder(dng).build(),
            new ImageCapture.OutputFileOptions.Builder(output).build(),
            cameraExecutor, new ImageCapture.OnImageSavedCallback() {
                private int saved;
                private boolean started, finished;

                @Override
                public void onCaptureStarted() {
                    if (started) return;
                    started = true;
                    long capturedAt = System.currentTimeMillis();
                    if (captureStartedFeedback != null) captureStartedFeedback.accept(capturedAt);
                    pulseCaptureFeedback();
                }

                @Override
                public void onImageSaved(@NonNull ImageCapture.OutputFileResults result) {
                    android.net.Uri uri = result.getSavedUri();
                    if (uri == null) {
                        // Unknown which file this is: fall back to waiting for both.
                        if (++saved < 2) return;
                        KonoRawDeveloper.dngReady(dng);
                    } else if (dng.getName().equals(uri.getLastPathSegment())
                            || (uri.getPath() != null && uri.getPath().endsWith(".dng"))) {
                        android.util.Log.i("KonoShutter", "dng saved +" + (SystemClock.elapsedRealtime() - startedAt) + " ms");
                        KonoRawDeveloper.dngReady(dng);
                        return;
                    }
                    android.util.Log.i("KonoShutter", "jpeg saved +" + (SystemClock.elapsedRealtime() - startedAt) + " ms");
                    if (finished) return;
                    finished = true;
                    callbackExecutor.execute(() -> callback.complete(output, SystemClock.elapsedRealtime() - startedAt, null));
                }

                @Override
                public void onError(@NonNull ImageCaptureException error) {
                    KonoRawDeveloper.dngReady(dng);
                    dng.delete();
                    if (finished) return;
                    finished = true;
                    if (output.exists()) output.delete();
                    callbackExecutor.execute(() -> callback.complete(null, SystemClock.elapsedRealtime() - startedAt, error));
                }
            });
    }

    void capturePreviewFrame(FrameCallback callback) {
        boolean bindAnalysis = false;
        synchronized (analysisFrameLock) {
            if (!active) {
                callbackExecutor.execute(() -> callback.complete(null, "portrait", new IllegalStateException("Camera is not ready")));
                return;
            }
            if (pendingAnalysisFrame != null) {
                callbackExecutor.execute(() -> callback.complete(null, "portrait", new IllegalStateException("A video frame is already pending")));
                return;
            }
            pendingAnalysisFrame = callback;
            bindAnalysis = imageAnalysis == null && !analysisBinding;
            if (bindAnalysis) analysisBinding = true;
        }
        if (bindAnalysis) activity.runOnUiThread(this::bindAnalysisUseCase);
    }

    void releaseAnalysisUseCase() {
        activity.runOnUiThread(() -> {
            ImageAnalysis analysis = imageAnalysis;
            if (analysis != null && cameraProvider != null) cameraProvider.unbind(analysis);
            imageAnalysis = null;
            analysisBinding = false;
        });
    }

    private StateCallback pendingVideoStartCallback;
    private long lastVideoStatusAt;
    private java.util.function.Consumer<JSObject> videoStateListener;
    void setVideoStateListener(java.util.function.Consumer<JSObject> listener) {videoStateListener=listener;}

    // The bridge requests RECORD_AUDIO and only passes audio=true once it is granted.
    @android.annotation.SuppressLint("MissingPermission")
    void startVideoRecording(File output, boolean audio, double aspect, StateCallback callback) {
        activity.runOnUiThread(() -> {
            if (!active || !startRequested || cameraProvider == null || activeVideoRecording != null) {
                callback.complete(null, new IllegalStateException("Camera is not ready for video"));
                return;
            }
            try {
                Recorder recorder = bindVideoForAspect(aspect);
                resetManualExposureState();
                manualExposureCapable = false; // video keeps auto exposure; -4/-5 use the dimmed fallback
                applyCamera2Options();
                applyHighlightExposureBias();
                applyPreviewMonochrome();
                applyZoom();
                if(camera.getCameraInfo().hasFlashUnit())camera.getCameraControl().enableTorch(flashEnabled);

                activeVideoFile = output;
                activeVideoStartedAt = SystemClock.elapsedRealtime();
                pendingVideoStopCallback = null;
                finalizedVideoDurationMs = 0;
                finalizedVideoError = null;
                videoFinalized = false;
                lastVideoStatusAt=0;
                FileOutputOptions options = new FileOutputOptions.Builder(output)
                    .setFileSizeLimit(Math.max(1,output.getParentFile().getUsableSpace()-128L*1024*1024)).build();
                androidx.camera.video.PendingRecording pending=recorder.prepareRecording(activity,options);
                if(audio)pending=pending.withAudioEnabled();
                pendingVideoStartCallback=callback;
                activeVideoRecording=pending.start(androidx.core.content.ContextCompat.getMainExecutor(activity),this::handleVideoRecordEvent);
            } catch (Exception error) {
                activeVideoRecording = null;
                pendingVideoStartCallback = null;
                activeVideoFile = null;
                videoCapture = null;
                try { bindStillUseCases(); } catch (Exception ignored) { }
                callback.complete(null, error);
            }
        });
    }

    private Recorder bindVideoForAspect(double aspect) {
        if (Double.isFinite(aspect) && aspect >= 1 && aspect < 1.6) {
            try {
                return bindVideoUseCases(androidx.camera.core.AspectRatio.RATIO_4_3, true);
            } catch (IllegalArgumentException unsupported) {
                android.util.Log.i("KonoVideo", "4:3 recording unavailable; cropping the wide recording instead");
            }
        }
        return bindVideoUseCases(androidx.camera.core.AspectRatio.RATIO_16_9, false);
    }

    private Recorder bindVideoUseCases(int aspect, boolean forceAspect) {
        stopBuffer(); // video is CameraX only; the Buffer engine must release the camera first
        cameraProvider.unbindAll();
        imageCapture = null;
        preview = new Preview.Builder().setTargetRotation(PREVIEW_ROTATION)
            .setTargetAspectRatio(aspect).build();
        Recorder.Builder builder = new Recorder.Builder()
            .setTargetVideoEncodingBitRate(16_000_000)
            .setQualitySelector(QualitySelector.fromOrderedList(
                java.util.List.of(Quality.FHD,Quality.HD,Quality.SD),
                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
            ));
        if (forceAspect) builder.setAspectRatio(aspect);
        Recorder recorder = builder.build();
        videoCapture = new VideoCapture.Builder<>(recorder)
            .setTargetFrameRate(new android.util.Range<>(30,30))
            .setMirrorMode(androidx.camera.core.MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build();
        videoCapture.setTargetRotation(captureRotation);
        preview.setSurfaceProvider(previewView.getSurfaceProvider());
        camera = cameraProvider.bindToLifecycle((LifecycleOwner)activity, selector(), preview, videoCapture);
        return recorder;
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private void lockVideoExposure() {
        if (camera == null) return;
        try {
            videoExposureLocked = Boolean.TRUE.equals(Camera2CameraInfo.from(camera.getCameraInfo())
                .getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE));
            if (!videoExposureLocked) return;
            ListenableFuture<Void> lock = applyCamera2Options();
            lock.addListener(() -> {
                try {
                    lock.get();
                    android.util.Log.i("KonoVideo", "Recording exposure locked");
                } catch (Exception error) {
                    android.util.Log.w("KonoVideo", "Could not lock recording exposure", error);
                }
            }, ContextCompat.getMainExecutor(activity));
        } catch (RuntimeException error) {
            videoExposureLocked = false;
            android.util.Log.w("KonoVideo", "Recording exposure lock unavailable", error);
        }
    }

    void pauseVideoRecording(boolean paused, StateCallback callback) {
        activity.runOnUiThread(()->{
            if(activeVideoRecording==null){callback.complete(null,new IllegalStateException("No recording"));return;}
            try {
                if(paused)activeVideoRecording.pause();else activeVideoRecording.resume();
                callback.complete(new JSObject().put("requested",true),null);
            }catch(Exception error){callback.complete(null,error);}
        });
    }

    void stopVideoRecording(VideoFileCallback callback) {
        activity.runOnUiThread(() -> {
            if (videoFinalized) {
                pendingVideoStopCallback = callback;
                deliverFinalizedVideo();
                return;
            }
            Recording recording = activeVideoRecording;
            if (recording == null) {
                callback.complete(null, 0, new IllegalStateException("A video recording is not active"));
                return;
            }
            pendingVideoStopCallback = callback;
            recording.stop();
        });
    }

    private void handleVideoRecordEvent(VideoRecordEvent event) {
        if(event instanceof VideoRecordEvent.Start && pendingVideoStartCallback!=null) {
            lockVideoExposure();
            StateCallback callback=pendingVideoStartCallback;pendingVideoStartCallback=null;
            callback.complete(cameraState().put("recording",true).put("quality","FHD"),null);
        }
        if(event instanceof VideoRecordEvent.Status && SystemClock.elapsedRealtime()-lastVideoStatusAt<250)return;
        lastVideoStatusAt=SystemClock.elapsedRealtime();
        if(videoStateListener!=null && !(event instanceof VideoRecordEvent.Finalize)) {
            String state=event instanceof VideoRecordEvent.Start?"recording":event instanceof VideoRecordEvent.Pause?"paused":event instanceof VideoRecordEvent.Resume?"recording":"status";
            videoStateListener.accept(new JSObject().put("state",state)
                .put("durationMs",event.getRecordingStats().getRecordedDurationNanos()/1_000_000L));
        }
        if (!(event instanceof VideoRecordEvent.Finalize finalized)) return;
        if(pendingVideoStartCallback!=null) {
            StateCallback callback=pendingVideoStartCallback;pendingVideoStartCallback=null;
            callback.complete(null,new IllegalStateException("Recording could not start: "+finalized.getError()));
        }
        activeVideoRecording = null;
        videoExposureLocked = false;
        finalizedVideoDurationMs = Math.max(
            0,
            finalized.getRecordingStats().getRecordedDurationNanos() / 1_000_000L
        );
        if (finalizedVideoDurationMs == 0) {
            finalizedVideoDurationMs = Math.max(0, SystemClock.elapsedRealtime() - activeVideoStartedAt);
        }
        finalizedVideoError = finalized.hasError() && finalized.getError()!=VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED
            && finalized.getError()!=VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
            ? new IllegalStateException("Native video recording failed with code " + finalized.getError())
            : null;
        videoFinalized = true;
        activity.runOnUiThread(() -> {
            videoCapture = null;
            if(camera!=null && camera.getCameraInfo().hasFlashUnit())camera.getCameraControl().enableTorch(false);
            if (active && startRequested) {
                try {
                    bindStillUseCases();
                } catch (Exception error) {
                    if (finalizedVideoError == null) finalizedVideoError = error;
                }
            }
            deliverFinalizedVideo();
            if(videoStateListener!=null)videoStateListener.accept(new JSObject().put("state","finalized"));
        });
    }

    private void deliverFinalizedVideo() {
        if (!videoFinalized || pendingVideoStopCallback == null) return;
        VideoFileCallback callback = pendingVideoStopCallback;
        File file = activeVideoFile;
        long durationMs = finalizedVideoDurationMs;
        Exception error = finalizedVideoError;
        pendingVideoStopCallback = null;
        activeVideoFile = null;
        videoFinalized = false;
        callbackExecutor.execute(() -> callback.complete(file, durationMs, error));
    }

    String captureOrientation() {
        return captureRotation == Surface.ROTATION_90 || captureRotation == Surface.ROTATION_270 ? "landscape" : "portrait";
    }

    int galleryEntryOrientation() {
        return switch (captureRotation) {
            case Surface.ROTATION_90 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
            case Surface.ROTATION_270 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
            case Surface.ROTATION_180 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT;
            default -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        };
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    void setFocusLock(String distance, StateCallback callback) {
        activity.runOnUiThread(() -> {
            if (camera == null || previewView == null) {
                callback.complete(null, new IllegalStateException("Camera is not ready"));
                return;
            }
            Float maximumDiopters = Camera2CameraInfo.from(camera.getCameraInfo())
                .getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            if (maximumDiopters != null && maximumDiopters > 0f) {
                // snap: ~1.4 m (SNAP_FOCUS), Ricoh-style snap focus; far: infinity; else the closest focus.
                float targetDiopters = "far".equals(distance) ? 0f
                    : "snap".equals(distance) ? Math.min(SNAP_FOCUS, maximumDiopters) : maximumDiopters;
                focusLockDiopters = targetDiopters;
                ListenableFuture<Void> future = applyCamera2Options();
                future.addListener(() -> {
                    try {
                        future.get();
                        customFocusLocked = true;
                        callback.complete(new JSObject()
                            .put("locked", true)
                            .put("distance", distance)
                            .put("lensPosition", targetDiopters)
                            .put("targetLensPosition", targetDiopters)
                            .put("actualLensPosition", targetDiopters)
                            .put("customLensPositionSupported", true), null);
                    } catch (Exception error) {
                        callback.complete(null, error);
                    }
                }, ContextCompat.getMainExecutor(activity));
                return;
            }
            MeteringPoint point = previewView.getMeteringPointFactory().createPoint(previewView.getWidth() * 0.5f, previewView.getHeight() * 0.5f);
            FocusMeteringAction action = new FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF | FocusMeteringAction.FLAG_AE)
                .setAutoCancelDuration("closest".equals(distance) ? 8 : 3, TimeUnit.SECONDS)
                .build();
            camera.getCameraControl().startFocusAndMetering(action);
            callback.complete(new JSObject()
                .put("locked", true)
                .put("distance", distance)
                .put("customLensPositionSupported", false), null);
        });
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    void resetFocus() {
        activity.runOnUiThread(() -> {
            if (camera == null) return;
            if (customFocusLocked) {
                focusLockDiopters = -1f;
                applyCamera2Options();
                customFocusLocked = false;
            }
            camera.getCameraControl().cancelFocusAndMetering();
            lastMeteringCell = -2;
            scheduleHighlightMetering(0);
        });
    }

    void setHardwareShutterEnabled(boolean enabled) {
        hardwareShutterEnabled = enabled;
    }

    boolean isHardwareShutterEnabled() {
        return active && hardwareShutterEnabled;
    }

    boolean isActive() {
        return active;
    }

    boolean isZoomAppliedToCapture() {
        return camera != null;
    }

    String getFacingMode() {
        return facingMode;
    }

    private void getProvider(ProviderCallback callback) {
        if (cameraProvider != null) {
            callback.complete(cameraProvider, null);
            return;
        }
        try {
            if (providerFuture == null) providerFuture = ProcessCameraProvider.getInstance(activity.getApplicationContext());
        } catch (RuntimeException error) {
            callback.complete(null, error);
            return;
        }
        ListenableFuture<ProcessCameraProvider> future = providerFuture;
        future.addListener(() -> {
            ProcessCameraProvider provider;
            try {
                provider = future.get();
            } catch (Exception error) {
                // A failed speculative warmup must not poison a later explicit start.
                if (providerFuture == future) providerFuture = null;
                callback.complete(null, error);
                return;
            }
            cameraProvider = provider;
            callback.complete(provider, null);
        }, ContextCompat.getMainExecutor(activity));
    }

    // ---- Speed "Buffer" engine (Camera2 frame ring, KonoBufferEngine) ----------------------------------------
    private KonoBufferEngine buffer;
    private volatile boolean bufferWanted;
    private boolean bufferFailed; // this camera session fell back to CameraX; cleared on the next start()
    private volatile long nextShutterWallMs;
    private java.util.function.Consumer<String> bufferFallbackListener;

    void setBufferFallbackListener(java.util.function.Consumer<String> listener) { bufferFallbackListener = listener; }

    /** Press time (wall clock, from JS) of the shot about to be requested, so Buffer picks that moment's frame. */
    void setNextShutterWallMs(long wallMs) { nextShutterWallMs = wallMs; }

    boolean bufferEngineActive() { return buffer != null; }

    /** Speed mode with engine "buffer": use the Camera2 frame ring for stills whenever the shot allows it. */
    void setBufferEngineWanted(boolean wanted) {
        activity.runOnUiThread(() -> {
            if (bufferWanted == wanted) return;
            bufferWanted = wanted;
            if (wanted) bufferFailed = false;
            if (active && startRequested && cameraProvider != null && activeVideoRecording == null && !videoPreview) {
                try { bindStillUseCases(); } catch (Exception error) { android.util.Log.e(KonoBufferEngine.TAG, "switch failed", error); }
            }
        });
    }

    void armBuffer() {
        KonoBufferEngine engine = buffer;
        if (engine != null) engine.arm();
    }

    private boolean bufferEligible() {
        return bufferWanted && !bufferFailed && !"user".equals(facingMode) && !flashEnabled && !fullResolution
            && !videoPreview && activeVideoRecording == null && !"force".equals(systemProperty("debug.kono.speedengine-off"));
    }

    private static String systemProperty(String key) {
        try {
            return String.valueOf(Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, key));
        } catch (Exception ignored) { return ""; }
    }

    private void startBuffer() {
        ensurePreviewHost();
        KonoBufferEngine engine = new KonoBufferEngine(activity, new KonoBufferEngine.Listener() {
            @Override public void onStreaming() { }
            @Override public void onFailure(String reason, Exception error) {
                activity.runOnUiThread(() -> fallBackFromBuffer(reason));
            }
        }, exposureResultCallback);
        buffer = engine;
        ViewGroup.LayoutParams params = previewView.getLayoutParams();
        previewShell.addView(engine.view, 1, params instanceof FrameLayout.LayoutParams
            ? new FrameLayout.LayoutParams((FrameLayout.LayoutParams) params)
            : new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        previewView.setVisibility(View.INVISIBLE);
        boundRawMode = rawMode;
        boundRawCapture = rawMode;
        boundHighestQuality = highestQuality;
        boundFullResolution = fullResolution;
        lastMeteringCell = -2;
        resetManualExposureState();
        applyPreviewMonochrome();
        if ("broken".equals(systemProperty("debug.kono.speedengine"))) {
            previewView.post(() -> fallBackFromBuffer("forced by debug.kono.speedengine=broken"));
            return;
        }
        float diopters = focusLockDiopters >= 0f ? focusLockDiopters : -1f;
        engine.open(rawMode, cropFactor, diopters >= 0f ? Float.valueOf(diopters) : null, wantedExposureEv());
        android.util.Log.i(KonoBufferEngine.TAG, "Speed buffer engine started (raw " + rawMode + ")");
    }

    private void stopBuffer() {
        KonoBufferEngine engine = buffer;
        if (engine == null) return;
        buffer = null;
        engine.close();
        if (previewShell != null) previewShell.removeView(engine.view);
        if (previewView != null) previewView.setVisibility(View.VISIBLE);
    }

    private void pushBufferControls() {
        KonoBufferEngine engine = buffer;
        if (engine == null) return;
        float diopters = focusLockDiopters >= 0f ? focusLockDiopters : standingDiopters();
        engine.setControls(cropFactor, diopters >= 0f ? Float.valueOf(diopters) : null, wantedExposureEv());
    }

    /** Any engine failure: CameraX for the rest of this camera session, and tell the app once. */
    private void fallBackFromBuffer(String reason) {
        if (buffer == null) return;
        android.util.Log.w(KonoBufferEngine.TAG, "falling back to CameraX: " + reason);
        bufferFailed = true;
        stopBuffer();
        if (active && startRequested && cameraProvider != null) {
            try { bindStillUseCases(); } catch (Exception error) { android.util.Log.e(KonoBufferEngine.TAG, "CameraX rebind failed", error); }
        }
        if (bufferFallbackListener != null) bufferFallbackListener.accept(reason);
    }

    /**
     * RAW: MAXIMIZE_QUALITY made CameraX wait for 3A to settle (up to ~1 s) before every exposure.
     * MINIMIZE_LATENCY exposes at once. `adb shell setprop debug.kono.rawmode quality` restores the old mode.
     */
    static int rawCaptureMode() {
        String mode = "";
        try {
            mode = String.valueOf(Class.forName("android.os.SystemProperties")
                .getMethod("get", String.class).invoke(null, "debug.kono.rawmode"));
        } catch (Exception ignored) { }
        android.util.Log.i("KonoShutter", "raw capture mode " + ("quality".equals(mode) ? "quality" : "latency"));
        return "quality".equals(mode) ? ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY : ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY;
    }

    @OptIn(markerClass = ExperimentalZeroShutterLag.class)
    static int stillCaptureMode(boolean highestQuality, boolean fastFlash) {
        if (fastFlash) return ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY;
        return highestQuality ? ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY : ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG;
    }

    @OptIn(markerClass = ExperimentalZeroShutterLag.class)
    private void bindStillUseCasesWithoutBuffer() {
        boolean wanted = bufferWanted;
        bufferWanted = false;
        try { bindStillUseCases(); } finally { bufferWanted = wanted; }
    }

    private void bindStillUseCases() {
        if (cameraProvider == null) throw new IllegalStateException("Camera provider is unavailable");
        if (bufferEligible()) {
            if (buffer != null && boundRawMode == rawMode) { pushBufferControls(); return; }
            cameraProvider.unbindAll();
            camera = null;
            imageCapture = null;
            stopBuffer();
            startBuffer();
            return;
        }
        stopBuffer();
        cameraProvider.unbindAll();
        // Live view and photo must see the same sensor area: pin both to 4:3, otherwise a device may pick a
        // differently shaped stream for one of them and the saved photo loses part of what was framed.
        Preview.Builder previewBuilder = new Preview.Builder().setTargetRotation(PREVIEW_ROTATION)
            .setResolutionSelector(new ResolutionSelector.Builder()
                .setAspectRatioStrategy(androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build());
        attachExposureResultCallback(previewBuilder);
        preview = previewBuilder.build();
        boolean fastFlash = flashEnabled && cameraProvider.getCameraInfo(selector()).hasFlashUnit();
        boolean useRaw = rawMode && supportsRawJpeg();
        ImageCapture.Builder captureBuilder = new ImageCapture.Builder()
            .setCaptureMode(useRaw && !fastFlash ? rawCaptureMode() : stillCaptureMode(highestQuality, fastFlash))
            .setJpegQuality(highestQuality ? 100 : 96)
            .setTargetRotation(captureRotation)
            .setFlashMode(ImageCapture.FLASH_MODE_OFF);
        ResolutionSelector.Builder captureResolution = new ResolutionSelector.Builder()
            .setAspectRatioStrategy(androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY);
        // RAW+JPEG keeps the default (sensor-binned) size: the RAW stream and a 48 MP JPEG don't fit one session.
        if (useRaw) captureBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG);
        else if (highestQuality || fullResolution) captureResolution
            .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
            .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY);
        captureBuilder.setResolutionSelector(captureResolution.build());
        imageCapture = captureBuilder.build();
        imageAnalysis = null;
        analysisBinding = false;
        preview.setSurfaceProvider(previewView.getSurfaceProvider());
        camera = cameraProvider.bindToLifecycle((LifecycleOwner)activity, selector(), preview, imageCapture);
        boundHighestQuality = highestQuality;
        boundFullResolution = fullResolution;
        boundRawMode = rawMode;
        boundRawCapture = useRaw;
        applyZoom();
        lastMeteringCell = -2;
        resetManualExposureState();
        readManualExposureSupport();
        applyCamera2Options(); // drop options left on this camera by an earlier binding
        applyHighlightExposureBias();
    }

    private boolean supportsRawJpeg() {
        try {
            return ImageCapture.getImageCaptureCapabilities(cameraProvider.getCameraInfo(selector()))
                .getSupportedOutputFormats().contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG);
        } catch (RuntimeException error) {
            return false;
        }
    }

    // TEMP-RAWTEST: unedited comparison at one locked exposure. Shot 1: the 48 MP JPEG stream KONO uses.
    // Shot 2: RAW+JPEG (sensor-binned 12 MP). Files go straight from CameraX to disk; then the normal binding returns.
    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    void captureRawTest(File dir, java.util.function.Consumer<String> done) {
        final long ns = settledExposureNs > 0 ? settledExposureNs : 30_000_000L;
        final int iso = settledIso > 0 ? settledIso : 443;
        final long stamp = System.currentTimeMillis();
        final String info = "exposureNs=" + ns + " iso=" + iso + " stamp=" + stamp;
        java.util.function.Consumer<String> restore = message -> activity.runOnUiThread(() -> {
            try { bindStillUseCases(); done.accept(message + " " + info); }
            catch (Exception e) { done.accept(message + " " + info + "; rebind failed " + e); }
        });
        activity.runOnUiThread(() -> {
            try {
                ImageCapture.Builder jpegBuilder = new ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setJpegQuality(100)
                    .setTargetRotation(captureRotation)
                    .setResolutionSelector(new ResolutionSelector.Builder()
                        .setAspectRatioStrategy(androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
                        .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY).build());
                lockExposure(new Camera2Interop.Extender<>(jpegBuilder), ns, iso);
                ImageCapture jpeg48 = jpegBuilder.build();
                cameraProvider.unbindAll();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());
                camera = cameraProvider.bindToLifecycle((LifecycleOwner)activity, selector(), preview, jpeg48);
                applyZoom();
                previewView.postDelayed(() -> jpeg48.takePicture(
                    new ImageCapture.OutputFileOptions.Builder(new File(dir, "u1-48mp-" + stamp + ".jpg")).build(),
                    cameraExecutor, new ImageCapture.OnImageSavedCallback() {
                        @Override public void onImageSaved(@NonNull ImageCapture.OutputFileResults r) { activity.runOnUiThread(() -> shootRaw(dir, stamp, ns, iso, restore)); }
                        @Override public void onError(@NonNull ImageCaptureException e) { restore.accept("error 48mp " + e.getMessage()); }
                    }), 1500);
            } catch (Exception error) { restore.accept("error " + error); }
        });
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private void shootRaw(File dir, long stamp, long ns, int iso, java.util.function.Consumer<String> restore) {
        try {
            java.util.Set<Integer> formats = ImageCapture.getImageCaptureCapabilities(cameraProvider.getCameraInfo(selector())).getSupportedOutputFormats();
            if (!formats.contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)) { restore.accept("raw unsupported " + formats); return; }
            ImageCapture.Builder rawBuilder = new ImageCapture.Builder()
                .setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG).setJpegQuality(100).setTargetRotation(captureRotation);
            lockExposure(new Camera2Interop.Extender<>(rawBuilder), ns, iso);
            ImageCapture raw = rawBuilder.build();
            cameraProvider.unbindAll();
            preview.setSurfaceProvider(previewView.getSurfaceProvider());
            camera = cameraProvider.bindToLifecycle((LifecycleOwner)activity, selector(), preview, raw);
            applyZoom();
            previewView.postDelayed(() -> raw.takePicture(
                new ImageCapture.OutputFileOptions.Builder(new File(dir, "u3-raw-" + stamp + ".dng")).build(),
                new ImageCapture.OutputFileOptions.Builder(new File(dir, "u4-phone12-" + stamp + ".jpg")).build(),
                cameraExecutor, new ImageCapture.OnImageSavedCallback() {
                    private int saved;
                    // Called once per output: rebinding after the first one cuts the DNG short.
                    @Override public void onImageSaved(@NonNull ImageCapture.OutputFileResults r) { if (++saved == 2) restore.accept("ok"); }
                    @Override public void onError(@NonNull ImageCaptureException e) { restore.accept("error raw " + e.getMessage()); }
                }), 1500);
        } catch (Exception error) { restore.accept("error raw " + error); }
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private static void lockExposure(Camera2Interop.Extender<?> extender, long ns, int iso) {
        extender.setCaptureRequestOption(android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE, android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE_OFF)
            .setCaptureRequestOption(android.hardware.camera2.CaptureRequest.SENSOR_EXPOSURE_TIME, ns)
            .setCaptureRequestOption(android.hardware.camera2.CaptureRequest.SENSOR_SENSITIVITY, iso)
            .setCaptureRequestOption(android.hardware.camera2.CaptureRequest.SENSOR_FRAME_DURATION, Math.max(ns, 33_333_333L));
    }

    private void bindAnalysisUseCase() {
        if (buffer != null) {
            // GIF / moving frames need CameraX's analysis stream: hand the camera back for them.
            stopBuffer();
            try { bindStillUseCasesWithoutBuffer(); } catch (Exception error) { android.util.Log.e(KonoBufferEngine.TAG, "CameraX bind for frames failed", error); }
        }
        FrameCallback failedFrame = null;
        Exception bindError = null;
        try {
            if (!active || cameraProvider == null) throw new IllegalStateException("Camera is not ready");
            if (imageAnalysis != null) return;
            ImageAnalysis analysis = new ImageAnalysis.Builder()
                .setTargetResolution(new Size(1280, 720))
                .setTargetRotation(PREVIEW_ROTATION)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build();
            analysis.setAnalyzer(cameraExecutor, this::deliverAnalysisFrameIfRequested);
            cameraProvider.bindToLifecycle((LifecycleOwner)activity, selector(), analysis);
            imageAnalysis = analysis;
        } catch (Exception error) {
            bindError = error;
            synchronized (analysisFrameLock) {
                failedFrame = pendingAnalysisFrame;
                pendingAnalysisFrame = null;
            }
        } finally {
            analysisBinding = false;
        }
        if (failedFrame != null) {
            FrameCallback callback = failedFrame;
            Exception error = bindError == null ? new IllegalStateException("Unable to start moving capture") : bindError;
            callbackExecutor.execute(() -> callback.complete(null, captureOrientation(), error));
        }
    }

    private void deliverAnalysisFrameIfRequested(@NonNull ImageProxy image) {
        FrameCallback callback;
        synchronized (analysisFrameLock) {
            callback = pendingAnalysisFrame;
            pendingAnalysisFrame = null;
        }
        if (callback == null) {
            image.close();
            return;
        }
        try {
            Bitmap frame = image.toBitmap();
            int degrees = switch (captureRotation) {
                case Surface.ROTATION_90 -> 90;
                case Surface.ROTATION_180 -> 180;
                case Surface.ROTATION_270 -> 270;
                default -> 0;
            };
            Bitmap oriented = frame;
            if (degrees != 0) {
                Matrix matrix = new Matrix();
                matrix.postRotate(degrees);
                oriented = Bitmap.createBitmap(frame, 0, 0, frame.getWidth(), frame.getHeight(), matrix, true);
                frame.recycle();
            }
            Bitmap result = oriented;
            String orientation = result.getWidth() > result.getHeight() ? "landscape" : "portrait";
            callbackExecutor.execute(() -> callback.complete(result, orientation, null));
        } catch (Exception error) {
            callbackExecutor.execute(() -> callback.complete(null, captureOrientation(), error));
        } finally {
            image.close();
        }
    }

    private void unbindCameraUseCases() {
        if (previewView != null) previewView.removeCallbacks(highlightMeteringTick);
        if (meteringBitmap != null) { meteringBitmap.recycle(); meteringBitmap = null; }
        if (activeVideoRecording != null) {
            activeVideoRecording.stop();
            activeVideoRecording = null;
        }
        FrameCallback abandonedFrame;
        synchronized (analysisFrameLock) {
            abandonedFrame = pendingAnalysisFrame;
            pendingAnalysisFrame = null;
        }
        if (abandonedFrame != null) {
            callbackExecutor.execute(() -> abandonedFrame.complete(null, "portrait", new IllegalStateException("Camera stopped before the video frame arrived")));
        }
        stopBuffer();
        if (cameraProvider != null) cameraProvider.unbindAll();
        camera = null;
        preview = null;
        imageCapture = null;
        imageAnalysis = null;
        videoCapture = null;
        analysisBinding = false;
        customFocusLocked = false;
        resetManualExposureState();
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private void attachExposureResultCallback(Preview.Builder builder) {
        new Camera2Interop.Extender<>(builder).setSessionCaptureCallback(exposureResultCallback);
    }

    private void applyZoom() {
        if (buffer != null) { pushBufferControls(); return; }
        if (camera == null) return;
        Float max = camera.getCameraInfo().getZoomState().getValue() == null ? null : camera.getCameraInfo().getZoomState().getValue().getMaxZoomRatio();
        camera.getCameraControl().setZoomRatio(Math.min(cropFactor, max == null ? cropFactor : max));
        lastMeteringCell = -2;
    }

    private CameraSelector selector() {
        return "user".equals(facingMode) ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA;
    }

    private void ensurePreviewHost() {
        if (previewShell != null) return;
        ViewGroup parent = (ViewGroup)webView.getParent();
        parent.setBackgroundColor(Color.BLACK);
        previewShell = new FrameLayout(activity);
        previewShell.setBackgroundColor(Color.BLACK);
        previewShell.setClipChildren(false);
        previewShell.setClipToPadding(false);
        previewShell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        previewShell.setContentDescription("KONO camera starting");

        previewView = new PreviewView(activity);
        previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        previewView.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        previewView.setBackgroundColor(Color.BLACK);
        // FILL_CENTER scales the camera surface past the view; the shell does not clip children,
        // so without this the full 4:3 frame shows through whatever ratio the view is sized to.
        previewView.setOutlineProvider(android.view.ViewOutlineProvider.BOUNDS);
        previewView.setClipToOutline(true);
        previewView.setClipChildren(true);
        applyPreviewMonochrome();
        previewShell.addView(previewView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        flashView = new View(activity);
        flashView.setBackgroundColor(Color.WHITE);
        flashView.setAlpha(0f);
        previewShell.addView(flashView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        captureFeedback = new ColorDrawable(Color.BLACK);
        captureFeedback.setAlpha(0);
        previewView.setForegroundGravity(Gravity.FILL);
        previewView.setForeground(captureFeedback);

        overlayView = new ImageView(activity);
        overlayView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        overlayView.setBackgroundColor(Color.TRANSPARENT);
        previewShell.addView(overlayView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        cornerMaskView = new CameraCornerMaskView(activity);
        previewShell.addView(cornerMaskView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        visualLevelView = new KonoVisualLevelView(activity);
        previewShell.addView(visualLevelView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        updateVisualLevelVisibility();

        CoordinatorLayout.LayoutParams params = new CoordinatorLayout.LayoutParams(1, 1);
        parent.addView(previewShell, 0, params);
        webView.setBackgroundColor(Color.TRANSPARENT);
    }

    private void updatePreviewGeometry(JSObject previewRect, JSObject shellRect, String overlayPath) {
        if (previewShell == null) return;
        Rect shell = Rect.from(shellRect, webView.getWidth(), webView.getHeight());
        Rect preview = Rect.from(previewRect, shell.width, shell.height);
        if (shellRect != null) {
            preview.x -= shell.x;
            preview.y -= shell.y;
        } else {
            shell = new Rect(0, 0, webView.getWidth(), webView.getHeight());
        }
        CoordinatorLayout.LayoutParams shellParams = new CoordinatorLayout.LayoutParams(Math.max(1, shell.width), Math.max(1, shell.height));
        // The DOM already lays out the still viewfinder and button rail in the same space.
        if (expandedPreview && (!edgeAlignedPreview || previewRect == null || shellRect == null)) {
            shell = new Rect(0, 0, webView.getWidth(), webView.getHeight());
            preview = new Rect(0, 0, shell.width, shell.height);
            if (!videoPreview) {
                preview = centeredStillPreview(shell.width, shell.height, Math.round(48 * density),
                    squarePreview ? 1.0 : previewAspect);
            } else if (squarePreview) {
                int side = Math.min(shell.width, shell.height);
                preview = new Rect((shell.width-side)/2, (shell.height-side)/2, side, side);
            } else if (previewAspect > 0) {
                int width = Math.min(shell.width, (int)Math.round(shell.height * previewAspect));
                int height = (int)Math.round(width / previewAspect);
                preview = new Rect((shell.width-width)/2, (shell.height-height)/2, width, height);
            }
            shellParams = new CoordinatorLayout.LayoutParams(shell.width, shell.height);
        }
        previewView.setScaleType(expandedPreview && !squarePreview && previewAspect == 0 ? PreviewView.ScaleType.FIT_CENTER : PreviewView.ScaleType.FILL_CENTER);
        overlayView.setVisibility(expandedPreview ? View.GONE : View.VISIBLE);
        cornerMaskView.setVisibility(expandedPreview ? View.GONE : View.VISIBLE);
        shellParams.leftMargin = shell.x;
        shellParams.topMargin = shell.y;
        previewShell.setLayoutParams(shellParams);
        previewShell.setTranslationY(0);

        FrameLayout.LayoutParams previewParams = new FrameLayout.LayoutParams(Math.max(1, preview.width), Math.max(1, preview.height));
        previewParams.leftMargin = preview.x;
        previewParams.topMargin = preview.y;
        previewView.setLayoutParams(previewParams);
        if (buffer != null) buffer.view.setLayoutParams(new FrameLayout.LayoutParams(previewParams));
        flashView.setLayoutParams(new FrameLayout.LayoutParams(previewParams));
        overlayView.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        cornerMaskView.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        loadOverlay(overlayPath);
    }

    static Rect centeredStillPreview(int screenWidth, int screenHeight, int reserve, double portraitAspect) {
        boolean landscape = screenWidth > screenHeight;
        double aspect = portraitAspect > 0 ? portraitAspect : .75;
        double frameLong = Math.max(1, Math.min((landscape ? screenWidth : screenHeight) - reserve,
            (landscape ? screenHeight : screenWidth) / .75));
        double frameShort = frameLong * .75;
        double imageLong = Math.min(frameLong, frameShort / aspect);
        int width = Math.max(1, (int) Math.round(landscape ? imageLong : imageLong * aspect));
        int height = Math.max(1, (int) Math.round(landscape ? imageLong * aspect : imageLong));
        return new Rect((screenWidth - width) / 2, (screenHeight - height) / 2, width, height);
    }

    private void loadOverlay(String path) {
        if (path == null || path.isBlank()) {
            overlayLoadGeneration += 1;
            loadingOverlayPath = null;
            loadedOverlayPath = null;
            overlayView.setImageDrawable(new ColorDrawable(Color.TRANSPARENT));
            recycleLoadedOverlay();
            return;
        }
        String cleaned = path.replace("capacitor://localhost/", "").replace("./", "");
        while (cleaned.startsWith("/")) cleaned = cleaned.substring(1);
        if (!cleaned.startsWith("public/")) cleaned = "public/" + cleaned;
        if (cleaned.equals(loadedOverlayPath) || cleaned.equals(loadingOverlayPath)) return;
        String assetPath = cleaned;
        int generation = ++overlayLoadGeneration;
        loadingOverlayPath = assetPath;
        callbackExecutor.execute(() -> {
            Bitmap decoded = null;
            try (InputStream stream = activity.getAssets().open(assetPath)) {
                decoded = BitmapFactory.decodeStream(stream);
            } catch (Exception ignored) { }
            Bitmap result = decoded;
            activity.runOnUiThread(() -> {
                if (generation != overlayLoadGeneration || !assetPath.equals(loadingOverlayPath)) {
                    if (result != null) result.recycle();
                    return;
                }
                loadingOverlayPath = null;
                if (result == null) {
                    loadedOverlayPath = null;
                    overlayView.setImageDrawable(new ColorDrawable(Color.TRANSPARENT));
                    recycleLoadedOverlay();
                    return;
                }
                Bitmap previous = loadedOverlayBitmap;
                loadedOverlayBitmap = result;
                loadedOverlayPath = assetPath;
                overlayView.setImageBitmap(result);
                if (previous != null && previous != result && !previous.isRecycled()) previous.recycle();
            });
        });
    }

    private void recycleLoadedOverlay() {
        Bitmap previous = loadedOverlayBitmap;
        loadedOverlayBitmap = null;
        if (previous != null && !previous.isRecycled()) previous.recycle();
    }

    private static void beginAsyncTrace(String name, int cookie) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Trace.beginAsyncSection(name, cookie);
    }

    private static void endAsyncTrace(String name, int cookie) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Trace.endAsyncSection(name, cookie);
    }

    @OptIn(markerClass = ExperimentalZeroShutterLag.class)
    private JSObject cameraState() {
        boolean flashSupported = camera != null && camera.getCameraInfo().hasFlashUnit();
        android.util.Size resolution = imageCapture == null || imageCapture.getResolutionInfo() == null
            ? null
            : imageCapture.getResolutionInfo().getResolution();
        int memoryClassMb = memoryClassMb();
        return new JSObject()
            .put("native", true)
            .put("platform", "android")
            .put("active", active)
            .put("facingMode", facingMode)
            .put("flashSupported", flashSupported)
            .put("zeroShutterLagSupported", camera != null && camera.getCameraInfo().isZslSupported())
            .put("analysisActive", imageAnalysis != null)
            .put("width", resolution == null ? 3000 : resolution.getWidth())
            .put("height", resolution == null ? 4000 : resolution.getHeight())
            .put("memoryClassMb", memoryClassMb)
            .put("highestQuality", highestQuality)
            .put("photoMaxSide", highestQuality ? 4032 : photoMaxSideForMemoryClass(memoryClassMb));
    }

    private int memoryClassMb() {
        ActivityManager manager = (ActivityManager)activity.getSystemService(Activity.ACTIVITY_SERVICE);
        return manager == null ? 256 : manager.getMemoryClass();
    }

    /**
     * Default develop size. Bitmap pixels live in native memory on every supported Android (minSdk 28), so the
     * Java memory class only matters for very small phones: 256 MB phones (e.g. Jelly Star) develop at 12 MP.
     * Measured on the Jelly Star: a 48 MP develop fits; 12 MP takes ~0.9 s.
     */
    static int photoMaxSideForMemoryClass(int memoryClassMb) {
        if (memoryClassMb <= 128) return 2200;
        if (memoryClassMb <= 192) return 2800;
        return 4032;
    }

    private int displayRotation() {
        if (Build.VERSION.SDK_INT >= 30 && activity.getDisplay() != null) return activity.getDisplay().getRotation();
        return activity.getWindowManager().getDefaultDisplay().getRotation();
    }

    private String orientationName() {
        return switch (captureRotation) {
            case Surface.ROTATION_90 -> "landscapeRight";
            case Surface.ROTATION_270 -> "landscapeLeft";
            case Surface.ROTATION_180 -> "portraitUpsideDown";
            default -> "portrait";
        };
    }

    private static String normalizeFacing(String facing) {
        return "user".equals(facing) ? "user" : "environment";
    }

    void destroy() {
        stop(() -> {});
        overlayLoadGeneration += 1;
        if (overlayView != null) overlayView.setImageDrawable(new ColorDrawable(Color.TRANSPARENT));
        recycleLoadedOverlay();
        cameraExecutor.shutdown();
        callbackExecutor.shutdown();
    }

    private interface ProviderCallback {
        void complete(ProcessCameraProvider provider, Exception error);
    }

    private static final class CameraCornerMaskView extends View {
        private final Paint maskPaint = new Paint();
        private final Path maskPath = new Path();
        private final float density;

        CameraCornerMaskView(Activity activity) {
            super(activity);
            density = activity.getResources().getDisplayMetrics().density;
            maskPaint.setColor(Color.BLACK);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float width = getWidth();
            float height = getHeight();
            if (width <= 0 || height <= 0) return;
            float cut = Math.max(10f * density, Math.min(width, height) * 0.08f);
            maskPath.reset();
            addCorner(maskPath, 0, 0, cut, 0, 0, cut);
            addCorner(maskPath, width, 0, width - cut, 0, width, cut);
            addCorner(maskPath, 0, height, 0, height - cut, cut, height);
            addCorner(maskPath, width, height, width - cut, height, width, height - cut);
            canvas.drawPath(maskPath, maskPaint);
        }

        private static void addCorner(Path path, float x1, float y1, float x2, float y2, float x3, float y3) {
            path.moveTo(x1, y1);
            path.lineTo(x2, y2);
            path.lineTo(x3, y3);
            path.close();
        }
    }

    static final class Rect {
        int x;
        int y;
        int width;
        int height;

        Rect(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        static Rect from(JSObject value, int fallbackWidth, int fallbackHeight) {
            if (value == null) return new Rect(0, 0, Math.max(1, fallbackWidth), Math.max(1, fallbackHeight));
            return new Rect(
                value.optInt("x", 0),
                value.optInt("y", 0),
                Math.max(1, value.optInt("width", fallbackWidth)),
                Math.max(1, value.optInt("height", fallbackHeight))
            );
        }
    }
}

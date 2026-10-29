package com.konocam.app;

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
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.os.Trace;
import android.util.Size;
import android.view.Surface;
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
    private double previewAspect;

    void setPreviewAspect(double aspect) {
        previewAspect = Double.isFinite(aspect) && aspect > 0 ? aspect : 0;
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
    private View captureFeedbackView;
    private ImageView overlayView;
    private View cornerMaskView;
    private boolean active;
    private boolean startRequested;
    private boolean hardwareShutterEnabled;
    private int sessionGeneration;
    private int captureRotation = Surface.ROTATION_0;
    private boolean flashEnabled;
    private float cropFactor = 1f;
    private String facingMode = "environment";
    private boolean highestQuality;
    private boolean boundHighestQuality;

    void setHighestQuality(boolean enabled) { highestQuality = enabled; }
    private JSObject previewRect;
    private JSObject shellRect;
    private String overlayPath;
    private String loadedOverlayPath;
    private String loadingOverlayPath;
    private Bitmap loadedOverlayBitmap;
    private int overlayLoadGeneration;
    private boolean previewGeometryUpdateScheduled;
    private boolean customFocusLocked;
    private final Object analysisFrameLock = new Object();
    private FrameCallback pendingAnalysisFrame;
    private boolean analysisBinding;
    private boolean sceneVisible=true;
    void setSceneVisible(boolean visible) {
        sceneVisible=visible;
        activity.runOnUiThread(()->{if(previewShell!=null)previewShell.setAlpha(visible?1f:0f);});
    }
    private java.util.function.IntConsumer pageOrientationListener;

    void setPageOrientationListener(java.util.function.IntConsumer listener) { pageOrientationListener = listener; }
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
        if (previewView.getPreviewStreamState().getValue() == PreviewView.StreamState.STREAMING) {
            scheduleHighlightMetering();
            previewShell.setContentDescription("KONO camera ready");
            endAsyncTrace("KonoCameraReady", generation);
            callback.complete(cameraState(), null);
            return;
        }
        if (SystemClock.elapsedRealtime() >= deadline) {
            active = false;
            startRequested = false;
            orientationListener.disable();
            unbindCameraUseCases();
            previewShell.setVisibility(View.GONE);
            endAsyncTrace("KonoCameraReady", generation);
            callback.complete(null, new IllegalStateException("Camera preview did not start. Please retry."));
            return;
        }
        previewView.postDelayed(() -> awaitPreviewStreaming(generation, deadline, callback), 50);
    }

    void stop(Runnable complete) {
        activity.runOnUiThread(() -> {
            sessionGeneration += 1;
            startRequested = false;
            active = false;
            hardwareShutterEnabled = false;
            orientationListener.disable();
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
            if (previewShell != null) {previewShell.setTranslationX((float)x*density);previewShell.setTranslationY((float)y * density);}
        });
    }

    void setPreviewMonochrome(boolean enabled) {
        activity.runOnUiThread(() -> {
            monochromePreview = enabled;
            applyPreviewMonochrome();
        });
    }

    private void applyPreviewMonochrome() {
        if (previewView == null) return;
        if (!monochromePreview) {
            previewView.setLayerType(View.LAYER_TYPE_NONE, null);
            return;
        }
        // Compatible CameraX uses a TextureView; desaturate only its display layer.
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(0f);
        Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(matrix));
        previewView.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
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
        String requested = "shadow".equals(mode) || "highlight".equals(mode) ? mode : "normal";
        activity.runOnUiThread(() -> {
            if (exposurePriority.equals(requested)) return;
            exposurePriority = requested;
            highlightPriority = "highlight".equals(requested);
            lastMeteringCell = -2;
            applyHighlightExposureBias();
            if (camera != null) camera.getCameraControl().cancelFocusAndMetering();
            scheduleHighlightMetering();
        });
    }

    private void applyHighlightExposureBias() {
        if (camera == null) return;
        var exposure = camera.getCameraInfo().getExposureState();
        float step = exposure.getExposureCompensationStep().floatValue();
        if (!exposure.isExposureCompensationSupported() || step <= 0f) return;
        int index = "normal".equals(exposurePriority) ? 0 : Math.round((highlightPriority ? -0.7f : 0.7f) / step);
        camera.getCameraControl().setExposureCompensationIndex(exposure.getExposureCompensationRange().clamp(index));
    }

    private void scheduleHighlightMetering() {
        if (previewView == null) return;
        previewView.removeCallbacks(highlightMeteringTick);
        if (!"normal".equals(exposurePriority) && active && startRequested) previewView.postDelayed(highlightMeteringTick, 1000);
    }

    private void updateHighlightMetering() {
        if ("normal".equals(exposurePriority) || !active || !startRequested || camera == null) return;
        try {
            TextureView texture = findPreviewTexture(previewView);
            if (!photoProcessing && !customFocusLocked && activeVideoRecording == null
                    && texture != null && texture.isAvailable()
                    && previewView.getPreviewStreamState().getValue() == PreviewView.StreamState.STREAMING) {
                if (meteringBitmap == null) meteringBitmap = Bitmap.createBitmap(
                    KonoHighlightMetering.WIDTH, KonoHighlightMetering.HEIGHT, Bitmap.Config.ARGB_8888);
                if (texture.getBitmap(meteringBitmap) != null) {
                    meteringBitmap.getPixels(meteringPixels, 0, KonoHighlightMetering.WIDTH, 0, 0,
                        KonoHighlightMetering.WIDTH, KonoHighlightMetering.HEIGHT);
                    int cell = highlightPriority ? KonoHighlightMetering.brightestCell(meteringPixels) : KonoHighlightMetering.darkestCell(meteringPixels);
                    if (cell != lastMeteringCell) {
                        float x = cell < 0 ? 0.5f : KonoHighlightMetering.x(cell);
                        float y = cell < 0 ? 0.5f : KonoHighlightMetering.y(cell);
                        MeteringPoint point = previewView.getMeteringPointFactory().createPoint(
                            x * previewView.getWidth(), y * previewView.getHeight(), 0.2f);
                        FocusMeteringAction action = new FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AE)
                            .disableAutoCancel().build();
                        if (camera.getCameraInfo().isFocusMeteringSupported(action)) {
                            camera.getCameraControl().startFocusAndMetering(action);
                            lastMeteringCell = cell;
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Some devices cannot read back the preview; retain the protective EV bias.
        } finally {
            scheduleHighlightMetering();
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

    void pulseCaptureFeedback(Runnable synchronizedFeedback) {
        activity.runOnUiThread(() -> {
            if (captureFeedbackView != null) {
                captureFeedbackView.animate().cancel();
                captureFeedbackView.setAlpha(1f);
                captureFeedbackView.postDelayed(() -> captureFeedbackView.animate()
                    .alpha(0f)
                    .setDuration(65)
                    .start(), 45);
            }
            if (synchronizedFeedback != null) synchronizedFeedback.run();
        });
    }

    JSObject setFlashEnabled(boolean enabled) {
        flashEnabled = enabled;
        if (imageCapture != null) applyFlashMode(imageCapture, enabled);
        return cameraState();
    }

    static void applyFlashMode(ImageCapture capture, boolean enabled) {
        int mode = enabled ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF;
        if (capture.getFlashMode() != mode) capture.setFlashMode(mode);
    }

    float setCropFactor(double factor) {
        cropFactor = Math.max(1f, (float)factor);
        applyZoom();
        return cropFactor;
    }

    void capture(File output, java.util.function.LongConsumer captureStartedFeedback, CaptureCallback callback) {
        capture(output,captureStartedFeedback,callback,false,"closest");
    }

    void capture(File output, java.util.function.LongConsumer captureStartedFeedback, CaptureCallback callback, boolean defocus, String distance) {
        long startedAt = SystemClock.elapsedRealtime();
        // Resolve the use case and submit on the same thread as lifecycle binding.
        activity.runOnUiThread(() -> captureOnMain(output, captureStartedFeedback, callback, startedAt, defocus, distance));
    }

    private void captureOnMain(File output, java.util.function.LongConsumer captureStartedFeedback, CaptureCallback callback, long startedAt, boolean defocus, String distance) {
        if (active && highestQuality != boundHighestQuality) {
            try { bindStillUseCases(); }
            catch (Exception error) {
                callbackExecutor.execute(() -> callback.complete(null, SystemClock.elapsedRealtime() - startedAt, error));
                return;
            }
        }
        if (defocus) {
            setFocusLock(distance, (focus,error) -> {
                if(error != null || focus == null || !focus.optBoolean("customLensPositionSupported",false)) {
                    resetFocus();
                    callbackExecutor.execute(() -> callback.complete(null,SystemClock.elapsedRealtime()-startedAt,
                        error != null ? error : new IllegalStateException("This camera cannot deliberately defocus its lens")));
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
        applyFlashMode(capture, flashEnabled);
        ImageCapture.OutputFileOptions options = new ImageCapture.OutputFileOptions.Builder(output).build();
        capture.takePicture(options, cameraExecutor, new ImageCapture.OnImageSavedCallback() {
            @Override
            public void onCaptureStarted() {
                long capturedAt = System.currentTimeMillis();
                if (captureStartedFeedback != null) captureStartedFeedback.accept(capturedAt);
                pulseCaptureFeedback(null);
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
    void startVideoRecording(File output, boolean audio, StateCallback callback) {
        activity.runOnUiThread(() -> {
            if (!active || !startRequested || cameraProvider == null || activeVideoRecording != null) {
                callback.complete(null, new IllegalStateException("Camera is not ready for video"));
                return;
            }
            try {
                cameraProvider.unbindAll();
                preview = new Preview.Builder().setTargetRotation(PREVIEW_ROTATION)
                    .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_16_9).build();
                Recorder recorder = new Recorder.Builder()
                    .setTargetVideoEncodingBitRate(16_000_000)
                    .setQualitySelector(QualitySelector.fromOrderedList(
                        java.util.List.of(Quality.FHD,Quality.HD,Quality.SD),
                        FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                    ))
                    .build();
                videoCapture = new VideoCapture.Builder<>(recorder)
                    .setTargetFrameRate(new android.util.Range<>(30,30))
                    .setMirrorMode(androidx.camera.core.MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build();
                videoCapture.setTargetRotation(captureRotation);
                preview.setSurfaceProvider(previewView.getSurfaceProvider());
                camera = cameraProvider.bindToLifecycle((LifecycleOwner)activity, selector(), preview, videoCapture);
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
                float targetDiopters = "far".equals(distance) ? 0f : maximumDiopters;
                CaptureRequestOptions options = new CaptureRequestOptions.Builder()
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                    .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, targetDiopters)
                    .build();
                ListenableFuture<Void> future = Camera2CameraControl.from(camera.getCameraControl()).setCaptureRequestOptions(options);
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
                Camera2CameraControl.from(camera.getCameraControl()).clearCaptureRequestOptions();
                customFocusLocked = false;
            }
            camera.getCameraControl().cancelFocusAndMetering();
            lastMeteringCell = -2;
            scheduleHighlightMetering();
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

    @OptIn(markerClass = ExperimentalZeroShutterLag.class)
    private void bindStillUseCases() {
        if (cameraProvider == null) throw new IllegalStateException("Camera provider is unavailable");
        cameraProvider.unbindAll();
        preview = new Preview.Builder().setTargetRotation(PREVIEW_ROTATION).build();
        ImageCapture.Builder captureBuilder = new ImageCapture.Builder()
            .setCaptureMode(highestQuality ? ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY : ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG)
            .setJpegQuality(highestQuality ? 100 : 96)
            .setTargetRotation(captureRotation)
            .setFlashMode(flashEnabled ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF);
        if (highestQuality) captureBuilder.setResolutionSelector(new ResolutionSelector.Builder()
            .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
            .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY).build());
        imageCapture = captureBuilder.build();
        imageAnalysis = null;
        analysisBinding = false;
        preview.setSurfaceProvider(previewView.getSurfaceProvider());
        camera = cameraProvider.bindToLifecycle((LifecycleOwner)activity, selector(), preview, imageCapture);
        boundHighestQuality = highestQuality;
        applyZoom();
        lastMeteringCell = -2;
        applyHighlightExposureBias();
    }

    private void bindAnalysisUseCase() {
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
        if (cameraProvider != null) cameraProvider.unbindAll();
        camera = null;
        preview = null;
        imageCapture = null;
        imageAnalysis = null;
        videoCapture = null;
        analysisBinding = false;
        customFocusLocked = false;
    }

    private void applyZoom() {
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
        applyPreviewMonochrome();
        previewShell.addView(previewView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        flashView = new View(activity);
        flashView.setBackgroundColor(Color.WHITE);
        flashView.setAlpha(0f);
        previewShell.addView(flashView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        captureFeedbackView = new View(activity);
        captureFeedbackView.setBackgroundColor(Color.BLACK);
        captureFeedbackView.setAlpha(0f);
        previewShell.addView(captureFeedbackView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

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
        if (expandedPreview) {
            shell = new Rect(0, 0, webView.getWidth(), webView.getHeight());
            preview = new Rect(0, 0, shell.width, shell.height);
            if (squarePreview) {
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
        flashView.setLayoutParams(new FrameLayout.LayoutParams(previewParams));
        captureFeedbackView.setLayoutParams(new FrameLayout.LayoutParams(previewParams));
        overlayView.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        cornerMaskView.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        loadOverlay(overlayPath);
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

    static int photoMaxSideForMemoryClass(int memoryClassMb) {
        if (memoryClassMb <= 192) return 2200;
        if (memoryClassMb <= 256) return 2800;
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

    private static final class Rect {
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

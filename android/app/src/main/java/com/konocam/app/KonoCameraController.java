package com.konocam.app;

import android.app.Activity;
import android.app.ActivityManager;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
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
                if (imageCapture != null) imageCapture.setTargetRotation(captureRotation);
                if (videoCapture != null) videoCapture.setTargetRotation(captureRotation);
            }
        };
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
        activity.runOnUiThread(() -> {
            if (previewShell != null) previewShell.setTranslationY((float)y * density);
        });
    }

    void setPhotoProcessing(boolean processing) {
        activity.runOnUiThread(() -> {
            if (previewShell != null) {
                previewShell.setContentDescription(processing ? "KONO photo processing" : "KONO camera ready");
            }
        });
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
        if (imageCapture != null) imageCapture.setFlashMode(enabled ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF);
        return cameraState();
    }

    float setCropFactor(double factor) {
        cropFactor = Math.max(1f, (float)factor);
        applyZoom();
        return cropFactor;
    }

    void capture(File output, Runnable captureStartedFeedback, CaptureCallback callback) {
        ImageCapture capture = imageCapture;
        if (!active || capture == null) {
            callback.complete(null, 0, new IllegalStateException("Camera is not ready"));
            return;
        }
        long startedAt = SystemClock.elapsedRealtime();
        capture.setTargetRotation(captureRotation);
        capture.setFlashMode(flashEnabled ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF);
        ImageCapture.OutputFileOptions options = new ImageCapture.OutputFileOptions.Builder(output).build();
        capture.takePicture(options, cameraExecutor, new ImageCapture.OnImageSavedCallback() {
            @Override
            public void onCaptureStarted() {
                pulseCaptureFeedback(captureStartedFeedback);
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

    void startVideoRecording(File output, StateCallback callback) {
        activity.runOnUiThread(() -> {
            if (!active || !startRequested || cameraProvider == null || activeVideoRecording != null) {
                callback.complete(null, new IllegalStateException("Camera is not ready for video"));
                return;
            }
            try {
                cameraProvider.unbindAll();
                preview = new Preview.Builder().setTargetRotation(PREVIEW_ROTATION).build();
                Recorder recorder = new Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(
                        Quality.FHD,
                        FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)
                    ))
                    .build();
                videoCapture = VideoCapture.withOutput(recorder);
                videoCapture.setTargetRotation(captureRotation);
                preview.setSurfaceProvider(previewView.getSurfaceProvider());
                camera = cameraProvider.bindToLifecycle((LifecycleOwner)activity, selector(), preview, videoCapture);
                applyZoom();

                activeVideoFile = output;
                activeVideoStartedAt = SystemClock.elapsedRealtime();
                pendingVideoStopCallback = null;
                finalizedVideoDurationMs = 0;
                finalizedVideoError = null;
                videoFinalized = false;
                FileOutputOptions options = new FileOutputOptions.Builder(output)
                    .setDurationLimitMillis(KonoMovingCapture.MAX_VIDEO_DURATION_MS)
                    .build();
                activeVideoRecording = recorder.prepareRecording(activity, options)
                    .start(callbackExecutor, this::handleVideoRecordEvent);
                callback.complete(cameraState().put("recording", true).put("quality", "FHD"), null);
            } catch (Exception error) {
                activeVideoRecording = null;
                activeVideoFile = null;
                videoCapture = null;
                try { bindStillUseCases(); } catch (Exception ignored) { }
                callback.complete(null, error);
            }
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
        if (!(event instanceof VideoRecordEvent.Finalize finalized)) return;
        activeVideoRecording = null;
        finalizedVideoDurationMs = Math.max(
            0,
            finalized.getRecordingStats().getRecordedDurationNanos() / 1_000_000L
        );
        if (finalizedVideoDurationMs == 0) {
            finalizedVideoDurationMs = Math.max(0, SystemClock.elapsedRealtime() - activeVideoStartedAt);
        }
        finalizedVideoError = finalized.hasError()
            ? new IllegalStateException("Native video recording failed with code " + finalized.getError())
            : null;
        videoFinalized = true;
        activity.runOnUiThread(() -> {
            videoCapture = null;
            if (active && startRequested) {
                try {
                    bindStillUseCases();
                } catch (Exception error) {
                    if (finalizedVideoError == null) finalizedVideoError = error;
                }
            }
            deliverFinalizedVideo();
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
        if (providerFuture == null) providerFuture = ProcessCameraProvider.getInstance(activity);
        providerFuture.addListener(() -> {
            try {
                cameraProvider = providerFuture.get();
                callback.complete(cameraProvider, null);
            } catch (Exception error) {
                callback.complete(null, error);
            }
        }, ContextCompat.getMainExecutor(activity));
    }

    @OptIn(markerClass = ExperimentalZeroShutterLag.class)
    private void bindStillUseCases() {
        if (cameraProvider == null) throw new IllegalStateException("Camera provider is unavailable");
        cameraProvider.unbindAll();
        preview = new Preview.Builder().setTargetRotation(PREVIEW_ROTATION).build();
        imageCapture = new ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG)
            .setJpegQuality(96)
            .setTargetRotation(captureRotation)
            .setFlashMode(flashEnabled ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF)
            .build();
        imageAnalysis = null;
        analysisBinding = false;
        preview.setSurfaceProvider(previewView.getSurfaceProvider());
        camera = cameraProvider.bindToLifecycle((LifecycleOwner)activity, selector(), preview, imageCapture);
        applyZoom();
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
            .put("photoMaxSide", photoMaxSideForMemoryClass(memoryClassMb));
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

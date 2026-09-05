package com.konocam.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Trace;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.Base64;
import android.view.KeyEvent;
import android.view.WindowManager;

import androidx.core.app.ActivityCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import org.json.JSONObject;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@CapacitorPlugin(
    name = "KonoNativeBridge",
    permissions = {
        @Permission(alias = "camera", strings = { Manifest.permission.CAMERA }),
        @Permission(alias = "storage", strings = { Manifest.permission.WRITE_EXTERNAL_STORAGE })
    }
)
public class KonoNativeBridgePlugin extends Plugin implements SensorEventListener {
    private static final int MAX_PENDING_CAPTURES = 6;
    private static final long HARDWARE_SHUTTER_REQUEST_TTL_MS = 15_000;
    private static final int HARDWARE_SHUTTER_DEBUG_LIMIT = 32;
    private static final int MAX_PRE_READY_SHUTTERS = 10;
    private static final boolean VIDEO_CAPTURE_ENABLED = false;
    private final ExecutorService processingExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService galleryExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean recoveryScheduled = new AtomicBoolean();
    private volatile boolean appForeground = true;
    private final Runnable recoveryKick = () -> {
        if (!appForeground || processingExecutor.isShutdown()) {
            recoveryScheduled.set(false);
            return;
        }
        processingExecutor.execute(this::recoverPendingCaptures);
    };
    private final AtomicBoolean recoveryComplete = new AtomicBoolean();
    private final AtomicInteger pendingCaptures = new AtomicInteger();

    private KonoCameraController cameraController;
    private KonoGalleryStore galleryStore;
    private KonoCloudSyncManager cloudSyncManager;
    private KonoPendingCaptureStore pendingCaptureStore;
    private KonoImageProcessor imageProcessor;
    private KonoMovingCapture movingCapture;
    private KonoMovingCapture.Config activeVideoConfig;
    private File activeVideoRawFile;
    private String activeVideoFilename;
    private String activeVideoCameraName;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private boolean levelGuideActive;
    private boolean levelGuideRequested;
    private long lastLevelHapticAt;
    private final KonoLevelGuide levelGuide = new KonoLevelGuide();
    private final ArrayDeque<PendingHardwareShutter> pendingHardwareShutters = new ArrayDeque<>();
    private final ArrayList<JSObject> hardwareShutterDebugEvents = new ArrayList<>();
    private final KonoHardwareShutterGate hardwareShutterGate = new KonoHardwareShutterGate();
    private int hardwareShutterRequestCount;
    private int hardwareShutterDeliveredCount;
    private int hardwareShutterQueuedCount;
    private int hardwareShutterExpiredCount;
    private int hardwareShutterDeduplicatedCount;
    private boolean hardwareShutterRequested;
    private final Handler lifecycleHandler = new Handler(Looper.getMainLooper());
    private final Runnable backgroundCameraStop = () -> {
        levelGuideRequested = false;
        stopLevelGuideInternal();
        if (cameraController != null) cameraController.stop(() -> {});
    };

    @Override
    public void load() {
        try {
            Activity activity = getActivity();
            cameraController = new KonoCameraController(activity, bridge.getWebView());
            galleryStore = new KonoGalleryStore(getContext());
            cloudSyncManager = new KonoCloudSyncManager(getContext());
            cloudSyncManager.setStateListener(this::updateSyncScreenAwake);
            galleryStore.setItemWriteListener(cloudSyncManager::enqueue);
            pendingCaptureStore = new KonoPendingCaptureStore(getContext());
            imageProcessor = new KonoImageProcessor(getContext());
            movingCapture = new KonoMovingCapture(cameraController, imageProcessor);
            cleanupStaleProcessingFiles();
            sensorManager = (SensorManager)getContext().getSystemService(Context.SENSOR_SERVICE);
            accelerometer = sensorManager == null ? null : sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        } catch (Exception error) {
            throw new IllegalStateException("Unable to initialize KONO CAM Android bridge", error);
        }
    }

    @PluginMethod
    public void startCamera(PluginCall call) {
        if (getPermissionState("camera") != PermissionState.GRANTED) {
            requestPermissionForAlias("camera", call, "cameraPermissionResult");
            return;
        }
        startCameraAfterPermission(call);
    }

    @PermissionCallback
    private void cameraPermissionResult(PluginCall call) {
        if (getPermissionState("camera") != PermissionState.GRANTED) {
            call.reject("Camera permission denied");
            return;
        }
        startCameraAfterPermission(call);
    }

    private void startCameraAfterPermission(PluginCall call) {
        cameraController.start(
            call.getString("facingMode", "environment"),
            call.getBoolean("flashEnabled", false),
            call.getDouble("cropFactor", 1.0),
            call.getObject("previewRect"),
            call.getObject("shellRect"),
            call.getString("overlayPath"),
            (state, error) -> {
                if (error != null) call.reject(error.getMessage(), error);
                else {
                    cameraController.setHardwareShutterEnabled(hardwareShutterRequested);
                    call.resolve(state);
                    drainPendingHardwareShutter();
                    schedulePendingCaptureRecovery();
                }
            }
        );
    }

    @PluginMethod
    public void stopCamera(PluginCall call) {
        levelGuideRequested = false;
        stopLevelGuideInternal();
        cameraController.stop(() -> call.resolve(new JSObject().put("stopped", true)));
    }

    @PluginMethod
    public void switchCamera(PluginCall call) {
        cameraController.switchCamera(
            call.getString("facingMode"),
            call.getDouble("cropFactor", 1.0),
            (state, error) -> {
                if (error != null) call.reject(error.getMessage(), error);
                else call.resolve(state);
            }
        );
    }

    @PluginMethod
    public void setPreviewRect(PluginCall call) {
        cameraController.setPreviewGeometry(call.getObject("previewRect"), call.getObject("shellRect"), call.getString("overlayPath"));
        call.resolve(new JSObject().put("updated", true));
    }

    @PluginMethod
    public void setPreviewOffset(PluginCall call) {
        cameraController.setPreviewOffset(call.getDouble("y", 0.0));
        call.resolve(new JSObject().put("updated", true));
    }

    @PluginMethod
    public void setPreviewFlashOverlay(PluginCall call) {
        cameraController.setFlashOverlay(call.getBoolean("tintVisible", false), call.getBoolean("pulse", false));
        call.resolve(new JSObject().put("updated", true));
    }

    @PluginMethod
    public void hideStartupSplash(PluginCall call) {
        call.resolve(new JSObject().put("hidden", true));
    }

    @PluginMethod
    public void setFlashEnabled(PluginCall call) {
        call.resolve(cameraController.setFlashEnabled(call.getBoolean("enabled", false)));
    }

    @PluginMethod
    public void setCropFactor(PluginCall call) {
        float factor = cameraController.setCropFactor(call.getDouble("factor", 1.0));
        call.resolve(new JSObject().put("factor", factor));
    }

    @PluginMethod
    public void setScreenBrightness(PluginCall call) {
        float brightness = Math.max(0f, Math.min(1f, call.getDouble("brightness", 1.0).floatValue()));
        getActivity().runOnUiThread(() -> {
            WindowManager.LayoutParams attributes = getActivity().getWindow().getAttributes();
            attributes.screenBrightness = brightness;
            getActivity().getWindow().setAttributes(attributes);
            call.resolve(new JSObject().put("brightness", brightness));
        });
    }

    @PluginMethod
    public void hapticImpact(PluginCall call) {
        String style = call.getString("style", "medium");
        long suppressLevelMs = Math.max(0, Math.round(call.getDouble("suppressLevelMs", 0.0)));
        if (suppressLevelMs > 0) lastLevelHapticAt = SystemClock.elapsedRealtime() + suppressLevelMs;
        vibrate(style);
        call.resolve();
    }

    @PluginMethod
    public void startHardwareShutter(PluginCall call) {
        hardwareShutterRequested = true;
        cameraController.setHardwareShutterEnabled(true);
        recordHardwareShutterDebug("listener-ready", new JSObject().put("cameraActive", cameraController.isActive()));
        call.resolve(new JSObject().put("enabled", true).put("mode", "volumeDown+camera+programmableKey;volumeUp=zoom"));
        drainPendingHardwareShutter();
    }

    @PluginMethod
    public void getHardwareShutterDebug(PluginCall call) {
        call.resolve(hardwareShutterDebugSnapshot());
    }

    boolean onHardwareShutter() {
        return requestHardwareShutter("volumeKeys");
    }

    synchronized boolean requestHardwareShutter(String source) {
        return requestHardwareShutterEvent(source, "press", true);
    }

    boolean isHardwareShutterReady() {
        return cameraController != null && cameraController.isHardwareShutterEnabled();
    }

    synchronized boolean requestHardwareShutterGesture(String source, String phase) {
        String normalizedPhase = "up".equals(phase) || "cancel".equals(phase) ? phase : "down";
        return requestHardwareShutterEvent(source, normalizedPhase, "down".equals(normalizedPhase));
    }

    private boolean requestHardwareShutterEvent(String source, String phase, boolean gatePress) {
        hardwareShutterRequestCount += 1;
        if (gatePress && !hardwareShutterGate.shouldAccept(source, SystemClock.elapsedRealtime())) {
            hardwareShutterDeduplicatedCount += 1;
            recordHardwareShutterDebug("shutter-deduplicated", new JSObject()
                .put("source", source)
                .put("phase", phase)
                .put("deduplicated", hardwareShutterDeduplicatedCount));
            return true;
        }
        boolean cameraReady = cameraController != null && cameraController.isHardwareShutterEnabled();
        recordHardwareShutterDebug("shutter-request", new JSObject()
            .put("source", source)
            .put("phase", phase)
            .put("cameraReady", cameraReady));
        if (cameraReady) {
            hardwareShutterDeliveredCount += 1;
            JSObject event = new JSObject()
                .put("source", source)
                .put("phase", phase)
                .put("nativeDelivered", true);
            notifyListeners("hardwareShutter", event);
            recordHardwareShutterDebug("native-event-emitted", event);
            return true;
        }
        if (pendingHardwareShutters.size() >= MAX_PRE_READY_SHUTTERS) {
            recordHardwareShutterDebug("shutter-queue-full", new JSObject().put("source", source).put("pending", pendingHardwareShutters.size()));
            return false;
        }
        pendingHardwareShutters.addLast(new PendingHardwareShutter(source, phase, System.currentTimeMillis()));
        hardwareShutterQueuedCount += 1;
        recordHardwareShutterDebug("shutter-queued", new JSObject()
            .put("source", source)
            .put("phase", phase)
            .put("pending", pendingHardwareShutters.size()));
        return true;
    }

    boolean requestHardwareZoom(String source) {
        boolean cameraReady = cameraController != null && cameraController.isHardwareShutterEnabled();
        recordHardwareShutterDebug("zoom-request", new JSObject().put("source", source).put("cameraReady", cameraReady));
        if (!cameraReady) return false;
        notifyListeners("hardwareZoom", new JSObject().put("source", source).put("nativeDelivered", true));
        recordHardwareShutterDebug("native-zoom-event-emitted", new JSObject().put("source", source));
        return true;
    }

    private synchronized void drainPendingHardwareShutter() {
        if (cameraController == null || !cameraController.isHardwareShutterEnabled()) return;
        while (!pendingHardwareShutters.isEmpty()) {
            PendingHardwareShutter pending = pendingHardwareShutters.removeFirst();
            long age = System.currentTimeMillis() - pending.at;
            if (age <= HARDWARE_SHUTTER_REQUEST_TTL_MS) {
                hardwareShutterDeliveredCount += 1;
                JSObject event = new JSObject()
                    .put("source", pending.source)
                    .put("phase", pending.phase)
                    .put("queued", true)
                    .put("queueAgeMs", age)
                    .put("nativeDelivered", true);
                notifyListeners("hardwareShutter", event);
                recordHardwareShutterDebug("native-event-emitted", event);
            } else {
                hardwareShutterExpiredCount += 1;
                recordHardwareShutterDebug("shutter-expired", new JSObject().put("source", pending.source).put("queueAgeMs", age));
            }
        }
    }

    void recordHardwareKeyEvent(
        KeyEvent event,
        boolean recognizedShutterKey,
        boolean shutterRequested,
        boolean recognizedZoomKey,
        boolean zoomRequested
    ) {
        recordHardwareShutterDebug("key-event", new JSObject()
            .put("keyCode", event.getKeyCode())
            .put("keyName", KeyEvent.keyCodeToString(event.getKeyCode()))
            .put("action", event.getAction())
            .put("actionName", event.getAction() == KeyEvent.ACTION_DOWN ? "down" : event.getAction() == KeyEvent.ACTION_UP ? "up" : "multiple")
            .put("repeatCount", event.getRepeatCount())
            .put("deviceId", event.getDeviceId())
            .put("scanCode", event.getScanCode())
            .put("recognizedShutterKey", recognizedShutterKey)
            .put("shutterRequested", shutterRequested)
            .put("recognizedZoomKey", recognizedZoomKey)
            .put("zoomRequested", zoomRequested));
    }

    void recordLaunchIntent(
        android.content.Intent intent,
        boolean quickShotAlias,
        boolean cameraReady,
        boolean captureRequested,
        String trigger
    ) {
        recordHardwareShutterDebug("launch-intent", new JSObject()
            .put("quickShot", quickShotAlias)
            .put("quickShotAlias", quickShotAlias)
            .put("cameraReady", cameraReady)
            .put("captureRequested", captureRequested)
            .put("trigger", trigger)
            .put("component", intent.getComponent() == null ? "" : intent.getComponent().flattenToShortString())
            .put("action", intent.getAction() == null ? "" : intent.getAction())
            .put("flags", intent.getFlags()));
    }

    private synchronized void recordHardwareShutterDebug(String type, JSObject details) {
        JSObject entry = new JSObject()
            .put("at", System.currentTimeMillis())
            .put("type", type)
            .put("details", details == null ? new JSObject() : details);
        hardwareShutterDebugEvents.add(entry);
        while (hardwareShutterDebugEvents.size() > HARDWARE_SHUTTER_DEBUG_LIMIT) {
            hardwareShutterDebugEvents.remove(0);
        }
        notifyListeners("hardwareShutterDebug", entry);
    }

    private synchronized JSObject hardwareShutterDebugSnapshot() {
        JSArray events = new JSArray();
        for (JSObject event : hardwareShutterDebugEvents) events.put(event);
        PendingHardwareShutter oldest = pendingHardwareShutters.peekFirst();
        long pendingAgeMs = oldest == null ? 0 : System.currentTimeMillis() - oldest.at;
        return new JSObject()
            .put("requests", hardwareShutterRequestCount)
            .put("delivered", hardwareShutterDeliveredCount)
            .put("queued", hardwareShutterQueuedCount)
            .put("expired", hardwareShutterExpiredCount)
            .put("deduplicated", hardwareShutterDeduplicatedCount)
            .put("pendingSource", oldest == null ? "" : oldest.source)
            .put("pendingCount", pendingHardwareShutters.size())
            .put("pendingAgeMs", pendingAgeMs)
            .put("cameraActive", cameraController != null && cameraController.isActive())
            .put("hardwareShutterEnabled", cameraController != null && cameraController.isHardwareShutterEnabled())
            .put("events", events);
    }

    private static final class PendingHardwareShutter {
        final String source;
        final String phase;
        final long at;

        PendingHardwareShutter(String source, String phase, long at) {
            this.source = source;
            this.phase = phase;
            this.at = at;
        }
    }

    @PluginMethod
    public void startLevelGuide(PluginCall call) {
        if (sensorManager == null || accelerometer == null) {
            call.reject("Device motion is unavailable");
            return;
        }
        levelGuideRequested = true;
        stopLevelGuideInternal();
        levelGuideActive = registerLevelGuideListener();
        if (!levelGuideActive) {
            levelGuideRequested = false;
            call.reject("Unable to start level guide");
            return;
        }
        call.resolve(new JSObject().put("enabled", true));
    }

    @PluginMethod
    public void stopLevelGuide(PluginCall call) {
        levelGuideRequested = false;
        stopLevelGuideInternal();
        call.resolve(new JSObject().put("enabled", false));
    }

    @PluginMethod
    public void capturePhoto(PluginCall call) {
        captureRaw(call, (data, captureMs) -> call.resolve(new JSObject()
            .put("dataUrl", dataUrl(data, "image/jpeg"))
            .put("filename", "native-capture-" + System.currentTimeMillis() + ".jpg")
            .put("metrics", new JSObject().put("captureMs", captureMs))));
    }

    @PluginMethod
    public void captureAndSavePhotoStack(PluginCall call) {
        if (deferLegacyStoragePermission(call, "capturePhotoStack")) return;
        if (!reserveCapture(call)) return;
        JSObject payload;
        try {
            payload = new JSObject(call.getData().toString());
            payload.put("cropAlreadyApplied", cameraController.isZoomAppliedToCapture());
            if (decodeBase64(payload.optString("lutBase64", null)) == null) throw new IOException("Missing LUT data");
        } catch (Exception error) {
            pendingCaptures.decrementAndGet();
            call.reject(error.getMessage(), error);
            return;
        }
        long startedAt = now();
        KonoPendingCaptureStore.PendingCapture pendingCapture;
        try {
            pendingCapture = pendingCaptureStore.create(payload);
        } catch (IOException error) {
            pendingCaptures.decrementAndGet();
            call.reject(error.getMessage(), error);
            return;
        }
        int traceCookie = pendingCapture.id.hashCode();
        beginAsyncTrace("KonoCaptureDurable", traceCookie);
        beginAsyncTrace("KonoCaptureProcessed", traceCookie);
        cameraController.setPhotoProcessing(true);
        long captureRequestedAt = SystemClock.elapsedRealtime();
        cameraController.capture(
            pendingCapture.rawFile,
            () -> emitNativeExposureFeedback("photo-stack", captureRequestedAt),
            (file, captureMs, captureError) -> {
            if (captureError != null) {
                endAsyncTrace("KonoCaptureDurable", traceCookie);
                endAsyncTrace("KonoCaptureProcessed", traceCookie);
                cameraController.resetFocus();
                pendingCaptureStore.discard(pendingCapture);
                if (pendingCaptures.decrementAndGet() == 0) cameraController.setPhotoProcessing(false);
                call.reject(captureError.getMessage(), captureError);
                return;
            }
            emitNativeCaptureSaved(captureMs, "photo-stack");
            try {
                pendingCaptureStore.markCaptured(pendingCapture);
                endAsyncTrace("KonoCaptureDurable", traceCookie);
            } catch (Exception journalError) {
                endAsyncTrace("KonoCaptureDurable", traceCookie);
                endAsyncTrace("KonoCaptureProcessed", traceCookie);
                cameraController.resetFocus();
                if (pendingCaptures.decrementAndGet() == 0) cameraController.setPhotoProcessing(false);
                call.reject(journalError.getMessage(), journalError);
                return;
            }
            processingExecutor.execute(() -> {
                try {
                    try {
                        call.resolve(processPendingCapture(pendingCapture, captureMs, startedAt));
                    } catch (Exception processingError) {
                        call.resolve(savePendingCaptureRawFallback(pendingCapture, captureMs, startedAt, processingError));
                    }
                } catch (Exception error) {
                    pendingCaptureStore.markFailed(pendingCapture, error);
                    call.reject(error.getMessage(), error);
                } finally {
                    endAsyncTrace("KonoCaptureProcessed", traceCookie);
                    cameraController.resetFocus();
                    if (pendingCaptures.decrementAndGet() == 0) cameraController.setPhotoProcessing(false);
                }
            });
            }
        );
    }

    private JSObject processPendingCapture(
        KonoPendingCaptureStore.PendingCapture pendingCapture,
        long captureMs,
        long startedAt
    ) throws Exception {
        JSObject payload = pendingCapture.payload();
        JSObject existing = galleryStore.findByCaptureId(pendingCapture.id);
        if (existing != null) {
            boolean saved = exportGalleryFileIfAllowed(existing.optString("fileUrl", ""));
            pendingCaptureStore.complete(pendingCapture);
            return completedCaptureResponse(existing, saved, captureMs, startedAt, null, null, false);
        }

        byte[] original = readFile(pendingCapture.rawFile);
        byte[] lut = decodeBase64(payload.optString("lutBase64", null));
        if (lut == null) throw new IOException("Missing LUT data");
        KonoImageProcessor.Result result = processPayload(payload, original, lut, true);
        JSObject extras = new JSObject()
            .put("captureId", pendingCapture.id)
            .put("orientation", result.orientation)
            .put("filterFilename", filterFilename(payload.getJSObject("filter", new JSObject())))
            .put("editRecipe", cloudEditRecipe(payload));
        long galleryStart = now();
        JSObject item = galleryStore.write(
            result.data,
            original,
            payload.optString("filename", "kono-cam-" + System.currentTimeMillis() + ".jpg"),
            payload.optString("cameraName", "camera"),
            extras
        );
        long galleryWriteMs = now() - galleryStart;
        pendingCaptureStore.markGalleryWritten(pendingCapture, item);

        long photoStart = now();
        boolean saved = false;
        String photosSaveError = null;
        try {
            saved = exportToPhotosIfAllowed(result.data, payload.optString("filename", item.optString("filename")));
        } catch (Exception exportError) {
            photosSaveError = errorMessage(exportError);
        }
        JSObject metrics = processingMetrics(startedAt, captureMs, original.length, result)
            .put("photosSaveMs", now() - photoStart)
            .put("photosSaveError", photosSaveError)
            .put("galleryWriteMs", galleryWriteMs)
            .put("spektraApplied", false)
            .put("spektraBackend", "")
            .put("spektraFullPipelineApplied", false)
            .put("platform", "android");
        pendingCaptureStore.complete(pendingCapture);
        return completedCaptureResponse(item, saved, captureMs, startedAt, result, metrics, false);
    }

    private JSObject savePendingCaptureRawFallback(
        KonoPendingCaptureStore.PendingCapture pendingCapture,
        long captureMs,
        long startedAt,
        Exception processingError
    ) throws Exception {
        JSObject payload = pendingCapture.payload();
        byte[] original = readFile(pendingCapture.rawFile);
        JSObject item = galleryStore.findByCaptureId(pendingCapture.id);
        long galleryStart = now();
        if (item == null) {
            JSObject extras = new JSObject()
                .put("captureId", pendingCapture.id)
                .put("filterFilename", filterFilename(payload.getJSObject("filter", new JSObject())))
                .put("editRecipe", cloudEditRecipe(payload))
                .put("processingFallback", true)
                .put("processingError", errorMessage(processingError));
            item = galleryStore.write(
                original,
                original,
                payload.optString("filename", "kono-cam-recovered-" + System.currentTimeMillis() + ".jpg"),
                payload.optString("cameraName", "camera"),
                extras
            );
            pendingCaptureStore.markGalleryWritten(pendingCapture, item);
        }

        long photoStart = now();
        boolean saved = false;
        String photosSaveError = null;
        try {
            saved = exportToPhotosIfAllowed(original, payload.optString("filename", item.optString("filename")));
        } catch (Exception exportError) {
            photosSaveError = errorMessage(exportError);
        }
        JSObject metrics = new JSObject()
            .put("captureMs", captureMs)
            .put("inputBytes", original.length)
            .put("jpegBytes", original.length)
            .put("normalizedBytes", original.length)
            .put("galleryWriteMs", now() - galleryStart)
            .put("photosSaveMs", now() - photoStart)
            .put("photosSaveError", photosSaveError)
            .put("processingError", errorMessage(processingError))
            .put("processingBackend", "raw-fallback")
            .put("totalMs", Math.max(0, now() - startedAt))
            .put("platform", "android");
        pendingCaptureStore.complete(pendingCapture);
        return completedCaptureResponse(item, saved, captureMs, startedAt, null, metrics, true);
    }

    private JSObject completedCaptureResponse(
        JSObject item,
        boolean saved,
        long captureMs,
        long startedAt,
        KonoImageProcessor.Result result,
        JSObject metrics,
        boolean rawFallback
    ) {
        int width = result == null ? item.optInt("width", 0) : result.width;
        int height = result == null ? item.optInt("height", 0) : result.height;
        String orientation = result == null
            ? item.optString("orientation", width > height ? "landscape" : "portrait")
            : result.orientation;
        return new JSObject()
            .put("item", item)
            .put("filename", item.optString("filename"))
            .put("saved", saved)
            .put("photosSavePending", false)
            .put("rawFallback", rawFallback)
            .put("width", width)
            .put("height", height)
            .put("orientation", orientation)
            .put("metrics", metrics == null
                ? new JSObject().put("captureMs", captureMs).put("totalMs", Math.max(0, now() - startedAt)).put("platform", "android")
                : metrics);
    }

    private void schedulePendingCaptureRecovery() {
        if (!appForeground || recoveryComplete.get() || !recoveryScheduled.compareAndSet(false, true)) return;
        lifecycleHandler.postDelayed(recoveryKick, 2500);
    }

    private void recoverPendingCaptures() {
        try {
        if (!appForeground || pendingCaptures.get() > 0) return;
        for (KonoPendingCaptureStore.PendingCapture capture : pendingCaptureStore.listRecoverable()) {
            if (!appForeground || pendingCaptures.get() > 0) return;
            try {
                JSObject response;
                try {
                    response = processPendingCapture(capture, 0, now());
                } catch (Exception processingError) {
                    response = savePendingCaptureRawFallback(capture, 0, now(), processingError);
                }
                notifyListeners("nativePhotoRecoveryComplete", response);
            } catch (Exception recoveryError) {
                pendingCaptureStore.markFailed(capture, recoveryError);
            }
            // Yield between photos so new captures get the processing executor first.
            return;
        }
        recoveryComplete.set(true);
        } finally {
            recoveryScheduled.set(false);
            lifecycleHandler.post(this::schedulePendingCaptureRecovery);
        }
    }

    private static String errorMessage(Exception error) {
        if (error == null) return "Unknown error";
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    @PluginMethod
    public void setFocusLock(PluginCall call) {
        cameraController.setFocusLock(call.getString("distance", "closest"), (state, error) -> {
            if (error != null) call.reject(error.getMessage(), error);
            else call.resolve(state);
        });
    }

    @PluginMethod
    public void resetFocus(PluginCall call) {
        cameraController.resetFocus();
        call.resolve(new JSObject().put("reset", true));
    }

    @PluginMethod
    public void processPhoto(PluginCall call) {
        processPhotoInternal(call, false, false);
    }

    @PluginMethod
    public void processAndSavePhoto(PluginCall call) {
        if (deferLegacyStoragePermission(call, "processAndSavePhoto")) return;
        processPhotoInternal(call, true, false);
    }

    @PluginMethod
    public void processPhotoStack(PluginCall call) {
        processPhotoInternal(call, false, true);
    }

    @PluginMethod
    public void processAndSavePhotoStack(PluginCall call) {
        if (deferLegacyStoragePermission(call, "processAndSavePhotoStack")) return;
        processPhotoInternal(call, true, true);
    }

    private void processPhotoInternal(PluginCall call, boolean save, boolean fullStack) {
        processingExecutor.execute(() -> {
            long startedAt = now();
            try {
                byte[] input = decodeDataUrl(call.getString("dataUrl"));
                byte[] lut = decodeBase64(call.getString("lutBase64"));
                if (input == null || lut == null) throw new IOException("Missing photo or LUT data");
                KonoImageProcessor.Result result = processPayload(call, input, lut, fullStack);
                boolean saved = save && exportToPhotosIfAllowed(result.data, call.getString("filename"));
                JSObject response = new JSObject()
                    .put("dataUrl", dataUrl(result.data, "image/jpeg"))
                    .put("filename", call.getString("filename", "kono-native-" + System.currentTimeMillis() + ".jpg"))
                    .put("saved", saved)
                    .put("editRecipe", cloudEditRecipe(call.getData()))
                    .put("width", result.width)
                    .put("height", result.height)
                    .put("orientation", result.orientation)
                    .put("metrics", processingMetrics(startedAt, 0, input.length, result));
                if (save && fullStack) {
                    JSObject item = galleryStore.write(
                        result.data, input, call.getString("filename"), call.getString("cameraName", "camera"),
                        new JSObject()
                            .put("filterFilename", filterFilename(call.getObject("filter")))
                            .put("editRecipe", cloudEditRecipe(call.getData()))
                    );
                    response.put("item", item);
                }
                call.resolve(response);
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    @PluginMethod
    public void listGalleryItems(PluginCall call) {
        galleryExecutor.execute(() -> {
            try {
                call.resolve(galleryStore.list(call.getInt("offset", 0), call.getInt("limit", 30)));
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    private void updateSyncScreenAwake() {
        getActivity().runOnUiThread(() -> bridge.getWebView().setKeepScreenOn(
            appForeground && cloudSyncManager != null && cloudSyncManager.isUploadActive()));
    }

    @PluginMethod
    public void configureCloudSync(PluginCall call) {
        try {
            call.resolve(cloudSyncManager.configure(call.getData()));
        } catch (Exception error) {
            call.reject(error.getMessage(), error);
        }
    }

    @PluginMethod
    public void getCloudSyncStatus(PluginCall call) {
        call.resolve(cloudSyncManager.status());
    }

    @PluginMethod
    public void setCloudSyncMode(PluginCall call) {
        cloudSyncManager.setMode(call.getString("mode", KonoCloudSyncManager.MODE_CAMERA));
        call.resolve(cloudSyncManager.status());
    }

    @PluginMethod
    public void writeGalleryItem(PluginCall call) {
        galleryExecutor.execute(() -> {
            try {
                byte[] data = decodeDataUrl(call.getString("dataUrl"));
                if (data == null) throw new IOException("Missing gallery image");
                byte[] original = decodeDataUrl(call.getString("originalDataUrl"));
                JSObject item = galleryStore.write(data, original, call.getString("filename"), call.getString("cameraName", "camera"), null);
                call.resolve(new JSObject().put("item", item));
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    @PluginMethod
    public void deleteGalleryItem(PluginCall call) {
        galleryExecutor.execute(() -> {
            try {
                call.resolve(new JSObject().put("deleted", galleryStore.delete(call.getString("fileUrl"))));
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    @PluginMethod
    public void saveGalleryItemToPhotos(PluginCall call) {
        if (deferLegacyStoragePermission(call, "saveGalleryItem")) return;
        galleryExecutor.execute(() -> {
            try {
                call.resolve(new JSObject().put("saved", exportGalleryFileIfAllowed(call.getString("fileUrl"))));
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    @PluginMethod
    public void savePhoto(PluginCall call) {
        if (deferLegacyStoragePermission(call, "savePhoto")) return;
        galleryExecutor.execute(() -> {
            try {
                byte[] data = decodeDataUrl(call.getString("dataUrl"));
                if (data == null) throw new IOException("Missing photo data");
                call.resolve(new JSObject().put("saved", exportToPhotosIfAllowed(data, call.getString("filename"))));
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    @PluginMethod
    public void replaceGalleryItemData(PluginCall call) {
        galleryExecutor.execute(() -> {
            try {
                byte[] data = decodeDataUrl(call.getString("dataUrl"));
                if (data == null) throw new IOException("Missing replacement image");
                JSObject item = galleryStore.replace(
                    call.getString("fileUrl"),
                    call.getString("originalFileUrl"),
                    data,
                    call.getString("filename"),
                    call.getString("cameraName"),
                    replacementExtras(call)
                );
                call.resolve(new JSObject().put("item", item));
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    @PluginMethod
    public void reprocessGalleryItem(PluginCall call) {
        processingExecutor.execute(() -> {
            long startedAt = now();
            try {
                String sourceUrl = call.getString("originalFileUrl", call.getString("fileUrl"));
                byte[] input = galleryStore.readGalleryFile(sourceUrl);
                byte[] lut = decodeBase64(call.getString("lutBase64"));
                KonoImageProcessor.Result result = processPayload(call, input, lut, true);
                JSObject item = galleryStore.replace(
                    call.getString("fileUrl"), sourceUrl, result.data,
                    call.getString("filename"), call.getString("cameraName"),
                    new JSObject()
                        .put("filterFilename", filterFilename(call.getObject("filter")))
                        .put("editRecipe", cloudEditRecipe(call.getData()))
                );
                call.resolve(new JSObject().put("item", item).put("metrics", processingMetrics(startedAt, 0, input.length, result)));
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    @PluginMethod
    public void captureAndSaveGifStack(PluginCall call) {
        if (deferLegacyStoragePermission(call, "captureGifStack")) return;
        byte[] lut;
        try {
            lut = decodeBase64(call.getString("lutBase64"));
            if (lut == null) throw new IOException("Missing LUT data");
        } catch (Exception error) {
            call.reject(error.getMessage(), error);
            return;
        }
        cameraController.resetFocus();
        long startedAt = now();
        KonoMovingCapture.Config config = movingConfig(call, lut, true);
        movingCapture.captureGif(config, (result, error) -> {
            cameraController.releaseAnalysisUseCase();
            if (error != null) {
                call.reject(error.getMessage(), error);
                return;
            }
            try {
                String filename = normalizeExtension(call.getString("filename", "kono-cam.gif"), ".gif");
                JSObject extras = new JSObject()
                    .put("orientation", result.orientation)
                    .put("filterFilename", filterFilename(call.getObject("filter")))
                    .put("mediaType", "gif")
                    .put("gifBoomerang", config.boomerang)
                    .put("gifFrameCount", result.frameCount)
                    .put("gifBoomerangFrameCount", result.frameCount > 1 ? result.frameCount * 2 - 2 : result.frameCount)
                    .put("gifOutputFrameCount", result.outputFrameCount);
                JSObject item = galleryStore.write(
                    result.data, result.normalData, filename,
                    call.getString("cameraName", "camera"), extras
                );
                item = galleryStore.attachGifVariants(item, result.boomerangData);
                boolean saved = false;
                String photosSaveError = null;
                try {
                    saved = exportToPhotosIfAllowed(result.data, filename);
                } catch (Exception exportError) {
                    photosSaveError = exportError.getMessage();
                }
                JSObject metrics = new JSObject()
                    .put("fps", result.fps)
                    .put("frameCount", result.frameCount)
                    .put("outputFrameCount", result.outputFrameCount)
                    .put("targetFrameCount", Math.min(KonoMovingCapture.MAX_GIF_FRAMES, Math.max(1, (int)Math.round(config.durationSeconds * config.fps))))
                    .put("gifBytes", result.data.length)
                    .put("normalGifBytes", result.normalData.length)
                    .put("boomerangGifBytes", result.boomerangData.length)
                    .put("loopMode", config.boomerang ? "boomerang" : "normal")
                    .put("photosSaveError", photosSaveError)
                    .put("spektraApplied", false)
                    .put("spektraBackend", "")
                    .put("totalMs", now() - startedAt)
                    .put("platform", "android");
                call.resolve(new JSObject()
                    .put("item", item)
                    .put("saved", saved)
                    .put("boomerang", config.boomerang)
                    .put("frameCount", result.frameCount)
                    .put("outputFrameCount", result.outputFrameCount)
                    .put("width", result.width)
                    .put("height", result.height)
                    .put("orientation", result.orientation)
                    .put("metrics", metrics));
            } catch (Exception saveError) {
                call.reject(saveError.getMessage(), saveError);
            }
        });
    }

    @PluginMethod
    public void setGalleryGifBoomerang(PluginCall call) {
        galleryExecutor.execute(() -> {
            try {
                boolean enabled = call.getBoolean("boomerang", false);
                JSObject item = galleryStore.setGifBoomerang(call.getString("fileUrl"), enabled);
                call.resolve(new JSObject()
                    .put("item", item)
                    .put("boomerang", enabled)
                    .put("outputFrameCount", item.optInt("gifOutputFrameCount", item.optInt("gifFrameCount", 0)))
                    .put("normalGifBytes", galleryStore.readGalleryFile(item.optString("originalFileUrl")).length)
                    .put("loopMode", enabled ? "boomerang" : "normal"));
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    @PluginMethod
    public synchronized void startVideoRecording(PluginCall call) {
        if (!VIDEO_CAPTURE_ENABLED) {
            call.reject("Video capture is temporarily disabled");
            return;
        }
        if (activeVideoConfig != null) {
            call.reject("A video recording is already active");
            return;
        }
        try {
            byte[] lut = decodeBase64(call.getString("lutBase64"));
            if (lut == null) throw new IOException("Missing LUT data");
            cameraController.resetFocus();
            activeVideoFilename = normalizeExtension(call.getString("filename", "kono-cam.mp4"), ".mp4");
            activeVideoCameraName = call.getString("cameraName", "camera");
            activeVideoConfig = movingConfig(call, lut, false);
            activeVideoRawFile = File.createTempFile("kono-native-video-", ".mp4", getContext().getCacheDir());
            cameraController.startVideoRecording(activeVideoRawFile, (state, error) -> {
                if (error != null) {
                    synchronized (KonoNativeBridgePlugin.this) {
                        if (activeVideoRawFile != null) activeVideoRawFile.delete();
                        activeVideoRawFile = null;
                        activeVideoConfig = null;
                        activeVideoFilename = null;
                        activeVideoCameraName = null;
                    }
                    call.reject(error.getMessage(), error);
                    return;
                }
                call.resolve(new JSObject()
                    .put("recording", true)
                    .put("nativeRecording", true)
                    .put("quality", state == null ? "FHD" : state.optString("quality", "FHD"))
                    .put("orientation", cameraController.captureOrientation())
                    .put("orientationSource", "camera-orientation"));
            });
        } catch (Exception error) {
            if (activeVideoRawFile != null) activeVideoRawFile.delete();
            activeVideoRawFile = null;
            activeVideoConfig = null;
            activeVideoFilename = null;
            activeVideoCameraName = null;
            call.reject(error.getMessage(), error);
        }
    }

    @PluginMethod
    public synchronized void stopVideoRecording(PluginCall call) {
        KonoMovingCapture.Config config = activeVideoConfig;
        File rawFile = activeVideoRawFile;
        if (config == null || rawFile == null) {
            call.resolve(new JSObject().put("recording", false).put("saved", false));
            return;
        }
        activeVideoConfig = null;
        activeVideoRawFile = null;
        String filename = activeVideoFilename;
        String cameraName = activeVideoCameraName;
        activeVideoFilename = null;
        activeVideoCameraName = null;
        cameraController.stopVideoRecording((recordedFile, recordedDurationMs, error) -> {
            if (error != null) {
                rawFile.delete();
                call.reject(error.getMessage(), error);
                return;
            }
            try {
                File developedFile = File.createTempFile("kono-filtered-video-", ".mp4", getContext().getCacheDir());
                movingCapture.processRecordedVideo(recordedFile, config, developedFile, recordedDurationMs, (result, processingError) -> {
                    rawFile.delete();
                    if (processingError != null) {
                        developedFile.delete();
                        call.reject(processingError.getMessage(), processingError);
                        return;
                    }
                    try {
                        JSObject extras = new JSObject()
                            .put("orientation", result.orientation)
                            .put("mediaType", "video")
                            .put("videoFiltered", true)
                            .put("videoNativeRecording", true)
                            .put("videoFrameCount", result.frameCount)
                            .put("videoUniqueFrameCount", result.uniqueFrameCount)
                            .put("videoFps", result.fps)
                            .put("videoDurationMs", result.durationMs);
                        JSObject item = galleryStore.writeFile(result.file, filename, cameraName, extras);
                        boolean saved = false;
                        String photosSaveError = null;
                        try {
                            saved = exportGalleryFileIfAllowed(item.optString("fileUrl"));
                        } catch (Exception exportError) {
                            photosSaveError = exportError.getMessage();
                        }
                        result.file.delete();
                        JSObject metrics = new JSObject()
                            .put("durationMs", result.durationMs)
                            .put("nativeRecordingMs", recordedDurationMs)
                            .put("processingMs", result.processingMs)
                            .put("frameCount", result.frameCount)
                            .put("uniqueFrameCount", result.uniqueFrameCount)
                            .put("fps", result.fps)
                            .put("videoFiltered", true)
                            .put("videoNativeRecording", true)
                            .put("photosSaveError", photosSaveError)
                            .put("spektraApplied", false)
                            .put("platform", "android");
                        call.resolve(new JSObject()
                            .put("recording", false)
                            .put("saved", saved)
                            .put("item", item)
                            .put("durationMs", result.durationMs)
                            .put("width", result.width)
                            .put("height", result.height)
                            .put("orientation", result.orientation)
                            .put("metrics", metrics));
                    } catch (Exception saveError) {
                        result.file.delete();
                        call.reject(saveError.getMessage(), saveError);
                    }
                });
            } catch (Exception processingStartError) {
                rawFile.delete();
                call.reject(processingStartError.getMessage(), processingStartError);
            }
        });
    }

    private KonoMovingCapture.Config movingConfig(PluginCall call, byte[] lut, boolean gif) {
        return new KonoMovingCapture.Config(
            lut,
            call.getDouble("intensity", 1.0),
            Math.max(2, call.getInt("width", 720)),
            Math.max(2, call.getInt("height", 960)),
            call.getInt("fps", gif ? 8 : 8),
            gif ? call.getDouble("durationSeconds", 2.0) : KonoMovingCapture.MAX_VIDEO_DURATION_MS / 1000.0,
            gif && call.getBoolean("boomerang", false),
            call.getObject("effects", new JSObject()),
            call.getObject("filter", new JSObject()),
            call.getObject("overlaySelections", new JSObject())
        );
    }

    private static String normalizeExtension(String filename, String extension) {
        String safe = filename == null ? "" : filename.replaceAll("(?i)\\.(mov|mp4|m4v|gif)$", "");
        return (safe.isBlank() ? "kono-cam-" + System.currentTimeMillis() : safe) + extension;
    }

    private KonoImageProcessor.Result processPayload(PluginCall call, byte[] input, byte[] lut, boolean fullStack) throws Exception {
        return processPayload(new JSObject(call.getData().toString()), input, lut, fullStack);
    }

    private KonoImageProcessor.Result processPayload(JSObject payload, byte[] input, byte[] lut, boolean fullStack) throws Exception {
        if (lut == null) throw new IOException("Missing LUT data");
        double requestedCrop = payload.optDouble("cropFactor", 1.0);
        double processingCrop = payload.optBoolean("cropAlreadyApplied", false) ? 1.0 : requestedCrop;
        return imageProcessor.process(
            input,
            lut,
            payload.optDouble("intensity", 1.0),
            payload.optInt("width", 2688),
            payload.optInt("height", 4032),
            processingCrop,
            payload.optBoolean("mirrored", false),
            payload.getJSObject("effects", new JSObject()),
            fullStack ? payload.getJSObject("filter", new JSObject()) : new JSObject(),
            payload.getJSObject("overlaySelections", new JSObject())
        );
    }

    private interface RawCaptureConsumer {
        void complete(byte[] data, long captureMs) throws Exception;
    }

    private void captureRaw(PluginCall call, RawCaptureConsumer consumer) {
        if (!reserveCapture(call)) return;
        try {
            File temporary = File.createTempFile("kono-raw-", ".jpg", getContext().getCacheDir());
            long captureRequestedAt = SystemClock.elapsedRealtime();
            cameraController.capture(temporary, () -> emitNativeExposureFeedback("raw-photo", captureRequestedAt), (file, captureMs, error) -> {
                if (error == null) emitNativeCaptureSaved(captureMs, "raw-photo");
                processingExecutor.execute(() -> {
                    try {
                        if (error != null) throw error;
                        consumer.complete(readFile(file), captureMs);
                    } catch (Exception captureError) {
                        call.reject(captureError.getMessage(), captureError);
                    } finally {
                        cameraController.resetFocus();
                        if (file != null) file.delete();
                        pendingCaptures.decrementAndGet();
                    }
                });
            });
        } catch (Exception error) {
            pendingCaptures.decrementAndGet();
            call.reject(error.getMessage(), error);
        }
    }

    private boolean reserveCapture(PluginCall call) {
        int count = pendingCaptures.incrementAndGet();
        if (count <= MAX_PENDING_CAPTURES) return true;
        pendingCaptures.decrementAndGet();
        call.reject("Capture queue is full. Wait for a photo to finish.");
        return false;
    }

    private boolean deferLegacyStoragePermission(PluginCall call, String action) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || getPermissionState("storage") == PermissionState.GRANTED) return false;
        JSObject data = call.getData();
        if (data.optBoolean("_konoStoragePermissionHandled", false)) return false;
        data.put("_konoStoragePermissionAction", action);
        requestPermissionForAlias("storage", call, "legacyStoragePermissionResult");
        return true;
    }

    @PermissionCallback
    private void legacyStoragePermissionResult(PluginCall call) {
        String action = call.getData().optString("_konoStoragePermissionAction", "");
        call.getData().put("_konoStoragePermissionHandled", true);
        switch (action) {
            case "capturePhotoStack" -> captureAndSavePhotoStack(call);
            case "captureGifStack" -> captureAndSaveGifStack(call);
            case "processAndSavePhoto" -> processPhotoInternal(call, true, false);
            case "processAndSavePhotoStack" -> processPhotoInternal(call, true, true);
            case "saveGalleryItem" -> saveGalleryItemToPhotos(call);
            case "savePhoto" -> savePhoto(call);
            default -> call.reject("Unable to resume save after permission request");
        }
    }

    private boolean canExportToSharedGallery() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            || ActivityCompat.checkSelfPermission(getContext(), Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean exportToPhotosIfAllowed(byte[] data, String filename) throws Exception {
        return canExportToSharedGallery() && galleryStore.exportToPhotos(data, filename);
    }

    private boolean exportGalleryFileIfAllowed(String fileUrl) throws Exception {
        return canExportToSharedGallery() && galleryStore.exportFileToPhotos(fileUrl);
    }

    private JSObject processingMetrics(long startedAt, long captureMs, int inputBytes, KonoImageProcessor.Result result) {
        return new JSObject()
            .put("captureMs", captureMs)
            .put("normalizeMs", result.decodeMs)
            .put("coreImageMs", result.lutMs)
            .put("overlayMs", result.overlayMs)
            .put("inputBytes", inputBytes)
            .put("jpegBytes", result.data.length)
            .put("normalizedBytes", result.data.length)
            .put("processingBackend", result.backend)
            .put("totalMs", Math.max(0, now() - startedAt))
            .put("platform", "android");
    }

    private void vibrate(String style) {
        Vibrator vibrator = systemVibrator();
        if (vibrator == null || !vibrator.hasVibrator()) return;
        long duration = "heavy".equals(style) || "rigid".equals(style) ? 42 : 24;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            int effect = switch (style == null ? "medium" : style.toLowerCase(Locale.ROOT)) {
                case "heavy", "rigid" -> VibrationEffect.EFFECT_HEAVY_CLICK;
                case "light", "soft" -> VibrationEffect.EFFECT_TICK;
                default -> VibrationEffect.EFFECT_CLICK;
            };
            vibrator.vibrate(VibrationEffect.createPredefined(effect));
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE));
        } else {
            vibrator.vibrate(duration);
        }
    }

    private Vibrator systemVibrator() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager manager = (VibratorManager)getContext().getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return manager == null ? null : manager.getDefaultVibrator();
        }
        return (Vibrator)getContext().getSystemService(Context.VIBRATOR_SERVICE);
    }

    private void vibrateLevelTick() {
        Vibrator vibrator = systemVibrator();
        if (vibrator == null || !vibrator.hasVibrator()) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK));
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(14, 145));
        } else {
            vibrator.vibrate(14);
        }
    }

    private void emitNativeExposureFeedback(String source, long requestedAtElapsedMs) {
        long now = SystemClock.elapsedRealtime();
        lastLevelHapticAt = now + 900;
        vibrate("heavy");
        JSObject event = new JSObject()
            .put("source", source)
            .put("requestToExposureMs", Math.max(0, now - requestedAtElapsedMs))
            .put("exposureAtElapsedMs", now);
        notifyListeners("nativePhotoExposureStarted", event);
        recordHardwareShutterDebug("photo-exposed", event);
    }

    private void emitNativeCaptureSaved(long captureMs, String source) {
        long now = SystemClock.elapsedRealtime();
        JSObject event = new JSObject()
            .put("source", source)
            .put("captureMs", captureMs)
            .put("confirmedAtElapsedMs", now);
        notifyListeners("nativePhotoCaptured", event);
        recordHardwareShutterDebug("photo-captured", event);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!levelGuideActive || event.values.length < 3) return;
        float x = event.values[0] / SensorManager.GRAVITY_EARTH;
        float y = event.values[1] / SensorManager.GRAVITY_EARTH;
        float z = event.values[2] / SensorManager.GRAVITY_EARTH;
        long now = SystemClock.elapsedRealtime();
        long hapticIntervalMs = levelGuide.update(x, y, z);
        if (hapticIntervalMs >= 0 && now >= lastLevelHapticAt) {
            vibrateLevelTick();
            lastLevelHapticAt = now + hapticIntervalMs;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    private void stopLevelGuideInternal() {
        if (sensorManager != null) sensorManager.unregisterListener(this);
        levelGuideActive = false;
        levelGuide.reset();
    }

    private boolean registerLevelGuideListener() {
        if (sensorManager == null || accelerometer == null) return false;
        return sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME);
    }

    private static byte[] decodeDataUrl(String value) {
        if (value == null || value.isBlank()) return null;
        int comma = value.indexOf(',');
        String payload = comma >= 0 ? value.substring(comma + 1) : value;
        return Base64.decode(payload, Base64.DEFAULT);
    }

    private static byte[] decodeBase64(String value) {
        if (value == null || value.isBlank()) return null;
        return Base64.decode(value, Base64.DEFAULT);
    }

    private static String dataUrl(byte[] data, String mime) {
        return "data:" + mime + ";base64," + Base64.encodeToString(data, Base64.NO_WRAP);
    }

    private static byte[] readFile(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) output.write(buffer, 0, read);
            return output.toByteArray();
        }
    }

    private static String filterFilename(JSObject filter) {
        return filter == null ? "" : filter.optString("filename", "");
    }

    private static JSObject replacementExtras(PluginCall call) {
        JSObject extras = new JSObject().put("filterFilename", call.getString("filterFilename", ""));
        JSObject recipe = call.getObject("editRecipe");
        if (recipe != null) extras.put("editRecipe", recipe);
        return extras;
    }

    private static JSObject cloudEditRecipe(JSObject payload) {
        JSONObject filter = payload == null ? null : payload.optJSONObject("filter");
        JSONObject effects = payload == null ? null : payload.optJSONObject("effects");
        JSONObject selections = payload == null ? null : payload.optJSONObject("overlaySelections");
        String filterName = filter == null ? "" : filter.optString("filename", "");
        JSObject adjustments = new JSObject()
            .put("exposure", effectValue(effects, "exposure"))
            .put("contrast", effectValue(effects, "contrast"))
            .put("highlights", effectValue(effects, "highlight"))
            .put("shadows", effectValue(effects, "shadow"))
            .put("whites", 0)
            .put("blacks", 0)
            .put("saturation", effectValue(effects, "saturation"))
            .put("temperature", effectValue(effects, "temperature"))
            .put("tint", effectValue(effects, "tint"))
            .put("fade", effectValue(effects, "fade"))
            .put("clarity", 0)
            .put("dehaze", 0)
            .put("sharpen", effectValue(effects, "sharpen"))
            .put("vignette", 0)
            .put("enhance", 0);
        JSObject konoEffects = new JSObject()
            .put("nomoGrain", effectValue(effects, "nomoGrain"))
            .put("dust", effectValue(effects, "dust"))
            .put("lightLeak", effectValue(effects, "lightLeak"))
            .put("vignette", effectValue(effects, "vignette"))
            .put("disposableSoftness", effectValue(effects, "disposableSoftness"));
        return new JSObject()
            .put("schemaVersion", 2)
            .put("filterFilename", filterName)
            .put("filterIntensity", payload == null ? 1 : payload.optDouble("intensity", 1))
            .put("rotationQuarterTurns", 0)
            .put("overlaySeed", selections == null ? filterName.hashCode() : selections.optInt("stackTransform", filterName.hashCode()))
            .put("overlaySelections", selections == null ? new JSObject() : selections)
            .put("includesCameraDefaults", true)
            .put("konoEffects", konoEffects)
            .put("crop", JSONObject.NULL)
            .put("adjustments", adjustments);
    }

    private static double effectValue(JSONObject effects, String name) {
        JSONObject effect = effects == null ? null : effects.optJSONObject(name);
        if (effect == null || !effect.optBoolean("enabled", false)) return 0;
        return effect.optDouble("value", 0);
    }

    private static long now() {
        return android.os.SystemClock.elapsedRealtime();
    }

    private void cleanupStaleProcessingFiles() {
        File[] files = getContext().getCacheDir().listFiles((directory, name) ->
            name.startsWith("kono-capture-")
                || name.startsWith("kono-raw-")
                || name.startsWith("kono-filtered-")
        );
        if (files == null) return;
        for (File file : files) {
            if (file.isFile()) file.delete();
        }
    }

    @Override
    protected void handleOnPause() {
        appForeground = false;
        updateSyncScreenAwake();
        lifecycleHandler.removeCallbacks(recoveryKick);
        recoveryScheduled.set(false);
        stopLevelGuideInternal();
        if (cloudSyncManager != null) cloudSyncManager.setMode(KonoCloudSyncManager.MODE_CAMERA);
        lifecycleHandler.removeCallbacks(backgroundCameraStop);
        lifecycleHandler.postDelayed(backgroundCameraStop, 500);
    }

    @Override
    protected void handleOnResume() {
        appForeground = true;
        schedulePendingCaptureRecovery();
        lifecycleHandler.removeCallbacks(backgroundCameraStop);
        if (cloudSyncManager != null) cloudSyncManager.setMode(KonoCloudSyncManager.MODE_CAMERA);
        if (levelGuideRequested && !levelGuideActive) {
            levelGuideActive = registerLevelGuideListener();
            levelGuide.reset();
        }
        notifyListeners("nativeAppResumed", new JSObject()
            .put("source", "activity")
            .put("cameraActive", cameraController != null && cameraController.isActive())
            .put("at", System.currentTimeMillis()));
        drainPendingHardwareShutter();
    }

    @Override
    protected void handleOnDestroy() {
        appForeground = false;
        if (cloudSyncManager != null) cloudSyncManager.setStateListener(null);
        updateSyncScreenAwake();
        lifecycleHandler.removeCallbacks(recoveryKick);
        lifecycleHandler.removeCallbacks(backgroundCameraStop);
        levelGuideRequested = false;
        stopLevelGuideInternal();
        if (cameraController != null) cameraController.destroy();
        if (movingCapture != null) movingCapture.shutdown();
        if (imageProcessor != null) processingExecutor.execute(imageProcessor::release);
        processingExecutor.shutdown();
        galleryExecutor.shutdown();
    }

    private static void beginAsyncTrace(String name, int cookie) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Trace.beginAsyncSection(name, cookie);
    }

    private static void endAsyncTrace(String name, int cookie) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Trace.endAsyncSection(name, cookie);
    }
}

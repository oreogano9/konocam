package com.konocam.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import androidx.activity.result.ActivityResult;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.Trace;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.Base64;
import android.util.Log;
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
import com.getcapacitor.annotation.ActivityCallback;

import org.json.JSONObject;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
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
        @Permission(alias = "microphone", strings = { Manifest.permission.RECORD_AUDIO }),
        @Permission(alias = "storage", strings = { Manifest.permission.WRITE_EXTERNAL_STORAGE })
    }
)
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class KonoNativeBridgePlugin extends Plugin implements SensorEventListener {
    private static final int MAX_PENDING_CAPTURES = 24;
    private static final long HARDWARE_SHUTTER_REQUEST_TTL_MS = 15_000;
    private static final int HARDWARE_SHUTTER_DEBUG_LIMIT = 32;
    private static final int MAX_PRE_READY_SHUTTERS = 10;
    private KonoVideoDeveloper videoDeveloper;
    private boolean videoStopping;
    private boolean videoAudioPermissionPending;
    private final ExecutorService processingExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService galleryExecutor = Executors.newSingleThreadExecutor();
    private KonoSdPhotos sdPhotos;

    private KonoSdPhotos sdPhotos() {
        if(sdPhotos==null)sdPhotos=new KonoSdPhotos(getContext());
        return sdPhotos;
    }

    @PluginMethod public void chooseSdPhotoFolder(PluginCall call) {
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try {startActivityForResult(call,intent,"sdPhotoFolderChosen");}
        catch(Exception error){call.reject("Android's folder picker is unavailable.",error);}
    }

    @ActivityCallback private void sdPhotoFolderChosen(PluginCall call,ActivityResult result) {
        if(call==null)return;
        if(result.getResultCode()!=Activity.RESULT_OK || result.getData()==null || result.getData().getData()==null) {
            call.resolve(new JSObject().put("cancelled",true));return;
        }
        try {
            Uri uri=result.getData().getData();
            getContext().getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getContext().getSharedPreferences("kono-sd-card",Context.MODE_PRIVATE).edit().putString("tree",uri.toString()).apply();
            call.resolve(new JSObject().put("selected",true));
        } catch(Exception error){call.reject("Cannot retain access to this folder.",error);}
    }

    @PluginMethod public void listSdPhotos(PluginCall call) {
        galleryExecutor.execute(()->{
            try {call.resolve(sdPhotos().list(call.getString("folder"),Math.max(0,call.getInt("offset",0))));}
            catch(Exception error){call.reject("Cannot read card: "+error.getMessage(),error);}
        });
    }

    @PluginMethod public void sdPhotoThumbnail(PluginCall call) {
        galleryExecutor.execute(()->{
            try {call.resolve(sdPhotos().thumbnail(call.getString("id")));}
            catch(Exception error){call.reject(error.getMessage(),error);}
            catch(OutOfMemoryError error){call.reject("Not enough memory for card preview.");}
        });
    }

    @PluginMethod public void readSdPhoto(PluginCall call) {
        galleryExecutor.execute(()->{
            try {
                KonoSdPhotos.Source source=sdPhotos().read(call.getString("id"));
                byte[] bytes=source.bytes;
                call.resolve(new JSObject().put("capturedAt",source.capturedAt).put("dataUrl",dataUrl(bytes,bytes.length>8 && bytes[0]==(byte)0x89 && bytes[1]==0x50?"image/png":"image/jpeg")));
            } catch(Exception error){call.reject(error.getMessage(),error);}
            catch(OutOfMemoryError error){call.reject("Not enough memory to open this photo. Try the paired JPEG.");}
        });
    }
    private final AtomicBoolean recoveryScheduled = new AtomicBoolean();
    private volatile boolean appForeground = true;
    private int galleryOrientationToken;
    private boolean batteryWatchRequested;
    private boolean batteryWatchRegistered;
    private final BroadcastReceiver batteryReceiver=new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            if(appForeground && batteryWatchRequested)notifyListeners("nativeBatteryChanged",batteryStatus(intent));
        }
    };

    private JSObject batteryStatus(Intent intent) {
        int level=intent==null?-1:intent.getIntExtra(BatteryManager.EXTRA_LEVEL,-1);
        int scale=intent==null?-1:intent.getIntExtra(BatteryManager.EXTRA_SCALE,-1);
        return new JSObject().put("percent",level>=0 && scale>0?Math.max(0,Math.min(100,(int)Math.round(level*100.0/scale))):JSONObject.NULL)
            .put("charging",intent!=null && intent.getIntExtra(BatteryManager.EXTRA_STATUS,-1)==BatteryManager.BATTERY_STATUS_CHARGING);
    }

    private void updateBatteryWatch() {
        boolean enabled=appForeground && batteryWatchRequested;
        if(enabled && !batteryWatchRegistered) {
            IntentFilter filter=new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            if(Build.VERSION.SDK_INT>=33)getContext().registerReceiver(batteryReceiver,filter,Context.RECEIVER_NOT_EXPORTED);
            else getContext().registerReceiver(batteryReceiver,filter);
            batteryWatchRegistered=true;
        } else if(!enabled && batteryWatchRegistered) {
            getContext().unregisterReceiver(batteryReceiver);batteryWatchRegistered=false;
        }
    }

    @PluginMethod
    public void watchBattery(PluginCall call) {
        getActivity().runOnUiThread(()->{
            batteryWatchRequested=call.getBoolean("enabled",false);
            updateBatteryWatch();
            call.resolve(batteryStatus(getContext().registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED))));
        });
    }
    private final Runnable recoveryKick = () -> {
        if (!appForeground || processingExecutor.isShutdown()) {
            recoveryScheduled.set(false);
            return;
        }
        processingExecutor.execute(this::recoverPendingCaptures);
    };
    private final AtomicBoolean recoveryComplete = new AtomicBoolean();
    private final AtomicInteger pendingCaptures = new AtomicInteger();
    private final ArrayDeque<Runnable> developmentQueue = new ArrayDeque<>();
    private volatile long lastShotAt = SystemClock.elapsedRealtime();
    private volatile boolean developmentGallery;
    private boolean developmentRunning;

    private long developmentDelayMs() {
        return KonoDevelopmentPolicy.delayMs(appForeground, developmentGallery, lastShotAt, SystemClock.elapsedRealtime());
    }

    private final Runnable developmentKick = this::drainDevelopmentQueue;

    private void drainDevelopmentQueue() {
        lifecycleHandler.removeCallbacks(developmentKick);
        if (developmentRunning || developmentQueue.isEmpty() || !appForeground) return;
        long delay = developmentDelayMs();
        if (delay > 0) {
            lifecycleHandler.postDelayed(developmentKick, delay);
            return;
        }
        developmentRunning = true;
        Runnable job = developmentQueue.removeFirst();
        processingExecutor.execute(() -> {
            boolean postponed = developmentDelayMs() > 0;
            try {
                if (!postponed) {
                    cameraController.setPhotoProcessing(true);
                    job.run();
                }
            }
            finally { lifecycleHandler.post(() -> {
                if (!postponed) cameraController.setPhotoProcessing(false);
                if (postponed) developmentQueue.addFirst(job);
                developmentRunning = false;
                drainDevelopmentQueue();
            }); }
        });
    }

    private void enqueueDevelopment(Runnable job, boolean doubleExposure) {
        // The first-exposure guide must be ready before the second shot.
        if (doubleExposure) { processingExecutor.execute(job); return; }
        lifecycleHandler.post(() -> { developmentQueue.addLast(job); drainDevelopmentQueue(); });
    }

    private KonoCameraController cameraController;
    private KonoGalleryStore galleryStore;
    private KonoCloudSyncManager cloudSyncManager;
    private KonoGithubUpdates githubUpdates;
    private KonoNearbySync nearbySync;
    private KonoCameraSamples cameraSamples;
    private volatile boolean cameraSampleWorkAllowed;
    private volatile boolean stylePreviewWorkAllowed;
    private KonoStylePreviewSessions stylePreviewSessions;
    private final ExecutorService sampleSyncExecutor = Executors.newSingleThreadExecutor();
    private KonoPendingCaptureStore pendingCaptureStore;
    private KonoDoubleExposureStore doubleExposureStore;
    private KonoImageProcessor imageProcessor;
    private KonoMovingCapture movingCapture;
    private volatile byte[] singleUseLabLut;
    private KonoMovingCapture.Config activeVideoConfig;
    private File activeVideoRawFile;
    private String activeVideoFilename;
    private String activeVideoCameraName;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private Sensor ambientLight;
    private boolean ambientLightActive;
    private boolean shootingBrightnessRequested;
    private long lastAmbientLightAt;
    private float smoothedLux = -1;
    private boolean levelGuideActive;
    private boolean levelGuideRequested;
    private boolean levelHapticsEnabled = true;
    private boolean visualLevelEnabled;
    private boolean visualLevelClickEnabled;
    private long lastVisualLevelAt;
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
            githubUpdates = new KonoGithubUpdates(getContext(), () -> pendingCaptures.get()>0);
            cloudSyncManager.setStateListener(this::updateSyncScreenAwake);
            galleryStore.setItemWriteListener(cloudSyncManager::enqueue);
            nearbySync = new KonoNearbySync(getContext(),galleryStore,event -> {notifyListeners("nativeNearbySync",event);updateSyncScreenAwake();},
                () -> pendingCaptures.get()>0 || !appForeground);
            galleryStore.setChangeListener(nearbySync::galleryChanged);
            pendingCaptureStore = new KonoPendingCaptureStore(getContext());
            doubleExposureStore = new KonoDoubleExposureStore(getContext());
            imageProcessor = new KonoImageProcessor(getContext());
            movingCapture = new KonoMovingCapture(cameraController, imageProcessor);
            videoDeveloper=new KonoVideoDeveloper(getContext(),galleryStore,
                item->exportGalleryFileIfAllowed(item.optString("fileUrl")),
                event->notifyListeners("nativeVideoDevelopment",event,true));
            cameraController.setVideoStateListener(event->{
                notifyListeners("nativeVideoState",event,true);
                if("finalized".equals(event.optString("state")))finishActiveVideo(null);
            });
            cleanupStaleProcessingFiles();
            sensorManager = (SensorManager)getContext().getSystemService(Context.SENSOR_SERVICE);
            accelerometer = sensorManager == null ? null : sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        } catch (Exception error) {
            throw new IllegalStateException("Unable to initialize KONO CAM Android bridge", error);
        }
    }

    @PluginMethod
    public void startCamera(PluginCall call) {
        cameraController.setPageOrientationListener(angle -> notifyListeners("nativePageOrientation", new JSObject().put("angle", angle)));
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
        cameraController.setHighestQuality(call.getBoolean("highestQuality", false));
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
                    signalCameraWake();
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
        cameraController.setPreviewAspect(call.getDouble("previewAspect", 0.0));
        cameraController.setSquarePreview(call.getBoolean("squarePreview", false));
        cameraController.setPreviewGeometry(call.getObject("previewRect"), call.getObject("shellRect"), call.getString("overlayPath"));
        call.resolve(new JSObject().put("updated", true));
    }

    @PluginMethod
    public void setPreviewOffset(PluginCall call) {
        cameraController.setPreviewOffset(call.getDouble("x",0.0),call.getDouble("y", 0.0));
        call.resolve(new JSObject().put("updated", true));
    }

    @PluginMethod
    public void setPreviewMonochrome(PluginCall call) {
        cameraController.setPreviewMonochrome(call.getBoolean("enabled", false));
        call.resolve(new JSObject().put("updated", true));
    }

    @PluginMethod
    public void setHighlightPriorityMetering(PluginCall call) {
        cameraController.setExposurePriority(call.getString("mode",call.getBoolean("enabled", false)?"highlight":"normal"));
        call.resolve(new JSObject().put("updated", true));
    }

    @PluginMethod
    public void setExpandedPreview(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            cameraController.setExpandedPreview(call.getBoolean("enabled", false));
            call.resolve();
        });
    }

    @PluginMethod
    public void setGalleryOrientation(PluginCall call) {
        boolean enabled = call.getBoolean("enabled", false);
        getActivity().runOnUiThread(() -> {
            Log.i("KonoOrientation", "page=" + (enabled ? "gallery" : "camera")
                + " size=" + getBridge().getWebView().getWidth() + "x" + getBridge().getWebView().getHeight());
            final int token=++galleryOrientationToken;
            int angle=call.getInt("entryAngle",cameraController.pageOrientationDegrees());
            boolean landscape=enabled && (angle==90 || angle==270);
            int target=!enabled?ActivityInfo.SCREEN_ORIENTATION_PORTRAIT:switch(angle) {
                case 90 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
                case 270 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
                case 180 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT;
                default -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
            };
            getActivity().setRequestedOrientation(target);
            long started=SystemClock.elapsedRealtime();
            lifecycleHandler.post(new Runnable() {
                @Override public void run() {
                    if(token!=galleryOrientationToken || !appForeground) {call.resolve(new JSObject().put("cancelled",true));return;}
                    int width=bridge.getWebView().getWidth(),height=bridge.getWebView().getHeight();
                    boolean ready=width>0 && height>0 && (width>height)==landscape;
                    boolean timedOut=SystemClock.elapsedRealtime()-started>=1200;
                    if(!ready && !timedOut) {lifecycleHandler.postDelayed(this,32);return;}
                    if(enabled)getActivity().setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
                    call.resolve(new JSObject().put("landscape",width>height).put("confirmed",ready));
                }
            });
        });
    }

    @PluginMethod
    public void setCameraSceneVisible(PluginCall call) {cameraController.setSceneVisible(call.getBoolean("visible",true));call.resolve();}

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
        float requested = call.getDouble("brightness", -1.0).floatValue();
        float brightness = requested < 0 ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            : Math.max(0f, Math.min(1f, requested));
        getActivity().runOnUiThread(() -> {
            WindowManager.LayoutParams attributes = getActivity().getWindow().getAttributes();
            float previousBrightness = attributes.screenBrightness;
            attributes.screenBrightness = brightness;
            getActivity().getWindow().setAttributes(attributes);
            shootingBrightnessRequested = brightness >= 0.99f;
            updateAmbientLightListener();
            call.resolve(new JSObject().put("brightness", brightness).put("previousBrightness", previousBrightness));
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

    void requestHardwareCameraReturn(String source) {
        if (hardwareShutterRequested) notifyListeners("hardwareShutter",
            new JSObject().put("source", source).put("phase", "navigate").put("nativeDelivered", true));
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
        boolean navigationButton = hardwareShutterRequested
            && ("programmableKey".equals(source) || "jellyProgrammableButtonIntent".equals(source));
        if (cameraReady || navigationButton) {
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
        if ("launch-intent".equals(type) || "shutter-request".equals(type)
            || "photo-exposed".equals(type) || "photo-captured".equals(type)) {
            android.util.Log.i("KonoShutter", entry.toString());
        }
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
        levelHapticsEnabled = call.getBoolean("hapticEnabled", true);
        visualLevelEnabled = call.getBoolean("visualEnabled", false);
        visualLevelClickEnabled = call.getBoolean("visualClickEnabled", false);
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
        if (cameraController != null) cameraController.setVisualLevelEnabled(visualLevelEnabled);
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
        if(call.getBoolean("doubleExposure",false) && hasUnfinishedExposure()) {
            call.reject("Previous double exposure is still being recovered");return;
        }
        if (!reserveCapture(call)) return;
        cameraController.setHighestQuality(call.getBoolean("highestQuality", false));
        JSObject payload;
        try {
            payload = new JSObject(call.getData().toString());
            payload.put("doubleExposureAngle",cameraController.pageOrientationDegrees());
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
            capturedAt -> {
                pendingCapture.exposureAt = capturedAt;
                lastShotAt = SystemClock.elapsedRealtime();
                emitNativeExposureFeedback("photo-stack", captureRequestedAt);
            },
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
                cameraController.resetFocus();
                cameraController.setPhotoProcessing(false);
                notifyListeners("nativePhotoDurable", new JSObject()
                    .put("requestId", payload.optString("requestId"))
                    .put("captureId", pendingCapture.id)
                    .put("capturedAt", pendingCapture.exposureAt));
            } catch (Exception journalError) {
                endAsyncTrace("KonoCaptureDurable", traceCookie);
                endAsyncTrace("KonoCaptureProcessed", traceCookie);
                cameraController.resetFocus();
                if (pendingCaptures.decrementAndGet() == 0) cameraController.setPhotoProcessing(false);
                call.reject(journalError.getMessage(), journalError);
                return;
            }
            enqueueDevelopment(() -> {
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
                    if (pendingCaptures.decrementAndGet() == 0) {
                        cameraController.setPhotoProcessing(false);
                        if(nearbySync!=null)nearbySync.requestSync();
                    }
                }
            }, payload.optBoolean("doubleExposure", false));
            },call.getBoolean("defocus",false),call.getString("focusDistance","closest")
        );
    }

    @PluginMethod
    public void getDoubleExposureState(PluginCall call) {
        processingExecutor.execute(() -> {
            try {
                JSObject pair=doubleExposureStore.read();
                if(pair!=null && pair.optInt("guideVersion",1)<2){
                    JSObject first=galleryStore.findByCaptureId(pair.optString("firstId"));
                    if(first!=null)doubleExposureStore.updateGuide(pair,imageProcessor.exposureSensorLayer(doubleExposureStore.firstOriginal(first),pair.getJSObject("payload",new JSObject()),true));
                }
                call.resolve(doubleExposureStore.state().put("blocked",hasUnfinishedExposure()));
            }
            catch(Exception error){call.reject(error.getMessage(),error);}
        });
    }

    @PluginMethod
    public void resetDoubleExposure(PluginCall call) {
        processingExecutor.execute(() -> {
            try {
                JSObject pair=doubleExposureStore.read();
                if(pair!=null && galleryStore.findByCaptureId(pair.optString("firstId"))!=null)developFirstExposure(pair);
                for(KonoPendingCaptureStore.PendingCapture capture:pendingCaptureStore.listRecoverable()) {
                    if(capture.payload().optBoolean("doubleExposure",false) && galleryStore.findByCaptureId(capture.id)!=null)pendingCaptureStore.complete(capture);
                }
                doubleExposureStore.clear();call.resolve(new JSObject().put("pending",false));
            } catch(Exception error){call.reject(error.getMessage(),error);}
        });
    }

    private boolean hasUnfinishedExposure() {
        for(KonoPendingCaptureStore.PendingCapture capture:pendingCaptureStore.listRecoverable()) {
            try {if(capture.payload().optBoolean("doubleExposure",false))return true;}catch(Exception ignored){}
        }
        return false;
    }

    private byte[] exposureLayer(JSObject payload, byte[] original, byte[] lut) throws Exception {
        JSObject copy = new JSObject(payload.toString());
        JSObject filter = KonoDoubleExposure.filter(payload.getJSObject("filter",new JSObject()),false);
        filter.put("exposureLossless",true);
        // Single Use Lab has no structural frame; retain its normal processing route.
        filter.put("singleUseLab",payload.getJSObject("filter",new JSObject()).optBoolean("singleUseLab",false));
        copy.put("filter",filter);
        return processPayload(copy,original,lut,true).data;
    }

    private JSObject developFirstExposure(JSObject pair) throws Exception {
        JSObject first=galleryStore.findByCaptureId(pair.optString("firstId"));
        if(first==null)throw new IOException("First exposure was deleted; cancel the pair to start again");
        if(!first.optBoolean("processing",false))return first;
        JSObject payload=pair.getJSObject("payload",new JSObject());
        KonoImageProcessor.Result result=processPayload(payload,doubleExposureStore.firstOriginal(first),decodeBase64(payload.optString("lutBase64")),true);
        first=galleryStore.replace(first.getString("fileUrl"),first.getString("originalFileUrl"),result.data,
            first.optString("filename"),first.optString("cameraName"),new JSObject().put("orientation",result.orientation),result.transparentData);
        try {exportProcessedPhoto(result,first.optString("filename"),first.getLong("createdAt"));}catch(Exception error){android.util.Log.w("KonoDoubleExposure","First photo export pending",error);}
        notifyListeners("nativePhotoRecoveryComplete",new JSObject().put("item",first).put("saved",true));
        return first;
    }

    private JSObject deferFirstExposure(KonoPendingCaptureStore.PendingCapture capture, JSObject payload, JSObject existing, long captureMs, long startedAt) throws Exception {
        if(!payload.optBoolean("doubleExposure",false))return null;
        if(galleryStore.findByCaptureId("double-"+capture.id)!=null)return null;
        JSObject pair=doubleExposureStore.read();
        int stage=KonoDoubleExposure.stage(pair==null?null:pair.optString("camera"),pair==null?null:pair.optString("firstId"),payload.optString("doubleExposureCamera"),capture.id);
        if(stage==2)return null;
        if(stage==0 && pair!=null){
            if(galleryStore.findByCaptureId(pair.optString("firstId"))!=null)developFirstExposure(pair);
            doubleExposureStore.clear();
        }
        byte[] original=readFile(capture.rawFile);
        byte[] guide=stage==0?imageProcessor.exposureSensorLayer(original,payload,true):null;
        JSObject item=existing;
        if(item==null){
            android.graphics.Bitmap preview=android.graphics.BitmapFactory.decodeByteArray(guide,0,guide.length);
            if(preview==null)throw new IOException("Unable to create first-shot preview");
            byte[] previewJpeg;
            try {previewJpeg=KonoDoubleExposure.encode(preview,android.graphics.Bitmap.CompressFormat.JPEG);}finally{preview.recycle();}
            item=galleryStore.write(previewJpeg,original,payload.optString("filename"),payload.optString("cameraName"),
                new JSObject().put("captureId",capture.id).put("processing",true)
                    .put("capturedAt",payload.getLong("capturedAt"))
                    .put("processingLabel","Waiting for second exposure")
                    .put("filterFilename",filterFilename(payload.getJSObject("filter",new JSObject())))
                    .put("editRecipe",cloudEditRecipe(payload)));
            pendingCaptureStore.markGalleryWritten(capture,item);
        }
        if(stage==0)doubleExposureStore.first(original,item,payload,guide);
        pendingCaptureStore.complete(capture);
        return completedCaptureResponse(item,false,captureMs,startedAt,null,null,false)
            .put("doubleExposure",doubleExposureStore.state()).put("deferredDevelopment",true);
    }

    private JSObject finishExposurePair(JSObject payload, byte[] original, JSObject item) throws Exception {
        if(!payload.optBoolean("doubleExposure",false) || item.optBoolean("processingFallback",false))return null;
        String id = item.optString("captureId"), combinedId = "double-"+id;
        JSObject existing = galleryStore.findByCaptureId(combinedId);
        if(existing!=null){doubleExposureStore.clear();return new JSObject().put("item",existing).put("pending",false);}
        JSObject pair = doubleExposureStore.read();
        String camera = payload.optString("doubleExposureCamera");
        if(pair==null || !camera.equals(pair.optString("camera")))throw new IOException("Missing first exposure");
        if(id.equals(pair.optString("firstId")))return doubleExposureStore.state();
        JSObject firstPayload = pair.getJSObject("payload",new JSObject());
        JSObject firstItem=developFirstExposure(pair);
        byte[] firstOriginal=doubleExposureStore.firstOriginal(firstItem);
        boolean mixed="minilux-gr".equals(camera);
        byte[] a=mixed?exposureLayer(firstPayload,firstOriginal,decodeBase64(firstPayload.optString("lutBase64"))):imageProcessor.exposureSensorLayer(firstOriginal,firstPayload,false);
        byte[] b=mixed?exposureLayer(payload,original,decodeBase64(payload.optString("lutBase64"))):imageProcessor.exposureSensorLayer(original,payload,false);
        android.graphics.Bitmap combined = KonoDoubleExposure.blend(a,b,
            payload.optInt("doubleExposureAngle")-firstPayload.optInt("doubleExposureAngle"));
        byte[] combinedOriginal;
        try {combinedOriginal = KonoDoubleExposure.encode(combined,android.graphics.Bitmap.CompressFormat.PNG);}
        catch(Exception error){combined.recycle();throw error;}
        KonoImageProcessor.Result result;
        if(mixed)result=imageProcessor.finishDoubleExposure(combined,firstPayload.getJSObject("filter",new JSObject()),firstPayload.getJSObject("overlaySelections",new JSObject()));
        else {
            combined.recycle();
            JSObject mergedPayload=new JSObject(firstPayload.toString());
            mergedPayload.put("cropAlreadyApplied",true).put("cropFactor",1).put("mirrored",false);
            result=processPayload(mergedPayload,combinedOriginal,decodeBase64(firstPayload.optString("lutBase64")),true);
        }
        String filename = "kono-double-exposure-"+System.currentTimeMillis()+".jpg";
        JSObject saved = galleryStore.write(result.data,combinedOriginal,filename,
            "minilux-gr".equals(camera)?"Minilux GR":payload.optString("cameraName")+" Double Exposure",
            new JSObject().put("captureId",combinedId).put("filterFilename",camera).put("doubleExposure",true)
                .put("capturedAt",item.getLong("createdAt"))
                .put("orientation",result.orientation)
                .put("firstExposureId",pair.optString("firstItemId")).put("secondExposureId",item.optString("id")),result.transparentData);
        boolean exported = false;
        try {exported=exportProcessedPhoto(result,filename,saved.getLong("createdAt"));}catch(Exception error){android.util.Log.w("KonoDoubleExposure","Photos export pending",error);}
        doubleExposureStore.clear();
        return new JSObject().put("item",saved).put("pending",false).put("saved",exported);
    }

    private JSObject completeExposureCapture(KonoPendingCaptureStore.PendingCapture capture, JSObject payload, byte[] original, JSObject item, JSObject response) {
        try {
            JSObject pair = finishExposurePair(payload,original,item);
            if(pair!=null)response.put("doubleExposure",pair);
            pendingCaptureStore.complete(capture);
        } catch(Exception error) {
            pendingCaptureStore.markFailed(capture,error);
            pendingCaptureStore.queueRecovery(capture);
            recoveryComplete.set(false);
            response.put("doubleExposureError",errorMessage(error));
            schedulePendingCaptureRecovery();
        }
        return response;
    }

    private JSObject processPendingCapture(
        KonoPendingCaptureStore.PendingCapture pendingCapture,
        long captureMs,
        long startedAt
    ) throws Exception {
        JSObject payload = pendingCapture.payload();
        JSObject existing = galleryStore.findByCaptureId(pendingCapture.id);
        JSObject deferred=deferFirstExposure(pendingCapture,payload,existing,captureMs,startedAt);
        if(deferred!=null)return deferred;
        if (existing != null) {
            boolean saved = false;
            try {saved=exportGalleryFileIfAllowed(existing.optString("fileUrl", ""));}
            catch(Exception error){android.util.Log.w("KonoCapture","Photos export pending",error);}
            return completeExposureCapture(pendingCapture,payload,readFile(pendingCapture.rawFile),existing,
                completedCaptureResponse(existing, saved, captureMs, startedAt, null, null, false));
        }

        byte[] original = readFile(pendingCapture.rawFile);
        byte[] lut = decodeBase64(payload.optString("lutBase64", null));
        if (lut == null) throw new IOException("Missing LUT data");
        KonoImageProcessor.Result result = processPayload(payload, original, lut, true);
        JSObject extras = new JSObject()
            .put("captureId", pendingCapture.id)
            .put("capturedAt", payload.getLong("capturedAt"))
            .put("orientation", result.orientation)
            .put("filterFilename", filterFilename(payload.getJSObject("filter", new JSObject())))
            .put("editRecipe", cloudEditRecipe(payload));
        long galleryStart = now();
        JSObject item = galleryStore.write(
            result.data,
            original,
            payload.optString("filename", "kono-cam-" + System.currentTimeMillis() + ".jpg"),
            payload.optString("cameraName", "camera"),
            extras, result.transparentData
        );
        long galleryWriteMs = now() - galleryStart;
        pendingCaptureStore.markGalleryWritten(pendingCapture, item);

        long photoStart = now();
        boolean saved = false;
        String photosSaveError = null;
        try {
            saved = exportProcessedPhoto(result, payload.optString("filename", item.optString("filename")), item.getLong("createdAt"));
        } catch (Exception exportError) {
            photosSaveError = errorMessage(exportError);
        }
        JSObject metrics = processingMetrics(startedAt, captureMs, original.length, result)
            .put("photosSaveMs", now() - photoStart)
            .put("photosSaveError", photosSaveError)
            .put("galleryWriteMs", galleryWriteMs)
            .put("platform", "android");
        return completeExposureCapture(pendingCapture,payload,original,item,
            completedCaptureResponse(item, saved, captureMs, startedAt, result, metrics, false));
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
                .put("capturedAt", payload.getLong("capturedAt"))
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

        if(item.optBoolean("processing",false)) {
            item=galleryStore.replace(item.getString("fileUrl"),item.getString("originalFileUrl"),original,
                item.optString("filename"),item.optString("cameraName"),
                new JSObject().put("processingFallback",true).put("processingError",errorMessage(processingError)));
        }

        long photoStart = now();
        boolean saved = false;
        String photosSaveError = null;
        try {
            saved = canExportToSharedGallery() && galleryStore.exportToPhotos(original, payload.optString("filename", item.optString("filename")), item.getLong("createdAt"));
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
        lifecycleHandler.postDelayed(recoveryKick, Math.max(2500, developmentDelayMs()));
    }

    private void recoverPendingCaptures() {
        try {
        if (!appForeground || pendingCaptures.get() > 0 || developmentDelayMs() > 0) return;
        for (KonoPendingCaptureStore.PendingCapture capture : pendingCaptureStore.listRecoverable()) {
            if (!appForeground || pendingCaptures.get() > 0 || developmentDelayMs() > 0) return;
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

    private synchronized KonoCameraSamples cameraSamples() throws Exception {
        if (cameraSamples == null) cameraSamples = new KonoCameraSamples(getContext());
        return cameraSamples;
    }

    private synchronized KonoStylePreviewSessions stylePreviewSessions() throws Exception {
        if(stylePreviewSessions==null)stylePreviewSessions=new KonoStylePreviewSessions(getContext());
        return stylePreviewSessions;
    }

    @PluginMethod
    public void createStylePreviewSession(PluginCall call) {
        galleryExecutor.execute(()->{
            try {
                stylePreviewSessions().cleanupExpired(System.currentTimeMillis());
                byte[] source=null;boolean originalAvailable=call.getBoolean("originalAvailable",true);
                String original=call.getString("originalFileUrl");
                if(original!=null && !original.isBlank()) {
                    try {source=galleryStore.readGalleryFile(original);}catch(Exception missing){originalAvailable=false;}
                } else originalAvailable=false;
                if(source==null && call.getString("fileUrl")!=null)source=galleryStore.readGalleryFile(call.getString("fileUrl"));
                if(source==null){source=decodeDataUrl(call.getString("dataUrl"));originalAvailable=call.getBoolean("originalAvailable",false);}
                if(source==null)throw new IOException("Photo source is unavailable");
                android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
                bounds.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeByteArray(source,0,source.length,bounds);
                int width=bounds.outWidth,height=bounds.outHeight;
                try {
                    var exif=new androidx.exifinterface.media.ExifInterface(new java.io.ByteArrayInputStream(source));
                    int orientation=exif.getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,1);
                    if(orientation>=5 && orientation<=8){int swap=width;width=height;height=swap;}
                } catch(IOException ignored) { }
                call.resolve(stylePreviewSessions().create(source,call.getString("sourceKey","")).put("originalAvailable",originalAvailable).put("width",width).put("height",height));
            } catch(Exception error){call.reject(error.getMessage(),error);}
            catch(OutOfMemoryError error){call.reject("Not enough memory for temporary previews");}
        });
    }

    @PluginMethod
    public void getStylePreview(PluginCall call) {
        galleryExecutor.execute(()->{
            try {call.resolve(stylePreviewSessions().get(call.getString("sessionId"),call.getString("key")));}
            catch(Exception error){call.reject(error.getMessage(),error);}
        });
    }

    @PluginMethod
    public void setStylePreviewActivity(PluginCall call) {
        stylePreviewWorkAllowed=call.getBoolean("enabled",false);call.resolve();
    }

    @PluginMethod
    public void cleanupStylePreviewSessions(PluginCall call) {
        galleryExecutor.execute(()->{
            try {if(appForeground)stylePreviewSessions().cleanupExpired(System.currentTimeMillis());call.resolve();}
            catch(Exception error){call.reject(error.getMessage(),error);}
        });
    }

    @PluginMethod
    public void renderStylePreview(PluginCall call) {
        processingExecutor.execute(()->{
            try {
                if(!appForeground || !stylePreviewWorkAllowed || pendingCaptures.get()>0)throw new IOException("Temporary preview paused");
                byte[] input=stylePreviewSessions().readSource(call.getString("sessionId"));
                JSObject payload=call.getObject("payload");
                if(payload==null || payload.optInt("width")<=0 || payload.optInt("height")<=0 || Math.max(payload.optInt("width"),payload.optInt("height"))>1024)throw new IOException("Invalid preview size");
                byte[] lut=decodeBase64(payload.getString("lutBase64"));
                if(lut==null)throw new IOException("Missing preview LUT");
                KonoImageProcessor.setSampleCancellation(()->!appForeground || !stylePreviewWorkAllowed || pendingCaptures.get()>0);
                byte[] main=limitCameraSample(processPayload(payload,input,lut,true));
                byte[] frame=null;
                JSObject frameFilter=call.getObject("frameFilter");
                if(frameFilter!=null)frame=limitCameraSample(processPayload(imageProcessor.framePreviewPayload(payload,frameFilter,1024),input,lut,true));
                if(!appForeground || !stylePreviewWorkAllowed || pendingCaptures.get()>0)throw new IOException("Temporary preview paused");
                call.resolve(stylePreviewSessions().put(call.getString("sessionId"),call.getString("key"),main,frame));
            } catch(Exception error){call.reject(error.getMessage(),error);}
            catch(OutOfMemoryError error){call.reject("Not enough memory for temporary preview");}
            finally {KonoImageProcessor.setSampleCancellation(null);}
        });
    }

    @PluginMethod
    public void getCameraPageOrientation(PluginCall call) {
        call.resolve(new JSObject().put("angle", cameraController.pageOrientationDegrees()));
    }

    @PluginMethod
    public void getCameraSample(PluginCall call) {
        galleryExecutor.execute(() -> {
            try { call.resolve(cameraSamples().get(call.getString("key"))); }
            catch (Exception error) { call.reject(error.getMessage(), error); }
        });
    }

    @PluginMethod
    public void setCameraSampleActivity(PluginCall call) {
        cameraSampleWorkAllowed=call.getBoolean("active",false);
        if(!cameraSampleWorkAllowed)KonoCloudSyncManager.cancelCameraSampleTransfers();
        call.resolve();
    }

    @PluginMethod
    public void storeCameraSampleSource(PluginCall call) {
        galleryExecutor.execute(() -> {
            try {
                byte[] data = decodeDataUrl(call.getString("dataUrl"));
                if (data == null) throw new IOException("Missing sample source");
                call.resolve(cameraSamples().storeSource(data));
            } catch (Exception error) { call.reject(error.getMessage(), error); }
        });
    }

    @PluginMethod
    public void syncCameraSample(PluginCall call) {
        sampleSyncExecutor.execute(() -> {
            try {
                if (!cameraSampleWorkAllowed || !appForeground || pendingCaptures.get() > 0) throw new IOException("Sample sync paused for capture");
                KonoCameraSamples samples=cameraSamples();
                JSObject result=samples.cloudSyncSample(call.getString("key"), call.getString("sourceHash"));
                if(result.optBoolean("missing",true)) samples.syncSource(call.getString("sourceHash"));
                call.resolve(result);
            } catch (Exception error) { call.reject(error.getMessage(), error); }
        });
    }

    @PluginMethod
    public void renderCameraSample(PluginCall call) {
        processingExecutor.execute(() -> {
            try {
                if (!cameraSampleWorkAllowed || !appForeground || pendingCaptures.get() > 0) throw new IOException("Sample rendering paused for capture");
                KonoCameraSamples samples = cameraSamples();
                JSObject cached = samples.get(call.getString("key"));
                if (!cached.optBoolean("missing", true)) { call.resolve(cached); return; }
                String hash = call.getString("sourceHash");
                byte[] input = samples.readSource(hash);
                JSObject payload = call.getObject("payload");
                byte[] lut = decodeBase64(payload.getString("lutBase64"));
                if (lut == null) throw new IOException("Missing sample LUT");
                if (payload.optInt("width") <= 0 || payload.optInt("height") <= 0 || Math.max(payload.optInt("width"), payload.optInt("height")) > 1024) throw new IOException("Invalid sample thumbnail dimensions");
                KonoImageProcessor.setSampleCancellation(() -> !cameraSampleWorkAllowed || !appForeground || pendingCaptures.get()>0);
                KonoImageProcessor.Result main = processPayload(payload, input, lut, true);
                byte[] frame = null;
                JSObject frameFilter = call.getObject("frameFilter");
                if (frameFilter != null) {
                    if (!cameraSampleWorkAllowed || !appForeground || pendingCaptures.get() > 0) throw new IOException("Sample rendering paused for capture");
                    JSObject framedPayload = new JSObject(payload.toString());
                    framedPayload=imageProcessor.framePreviewPayload(framedPayload,frameFilter,1024);
                    frame = limitCameraSample(processPayload(framedPayload, input, lut, true));
                }
                if (!cameraSampleWorkAllowed || !appForeground || pendingCaptures.get()>0) throw new IOException("Sample paused");
                call.resolve(samples.put(call.getString("key"), limitCameraSample(main), frame, hash));
            } catch (Exception error) { call.reject(error.getMessage(), error); }
            catch (OutOfMemoryError error) { call.reject("Not enough memory for camera sample"); }
            finally { KonoImageProcessor.setSampleCancellation(null); }
        });
    }

    private byte[] limitCameraSample(KonoImageProcessor.Result result) throws IOException {
        int max=Math.max(result.width,result.height);
        if(max<=1024)return result.data;
        android.graphics.Bitmap decoded=android.graphics.BitmapFactory.decodeByteArray(result.data,0,result.data.length);
        if(decoded==null)throw new IOException("Cannot resize sample");
        android.graphics.Bitmap resized=null;
        try {
            double factor=1024.0/max;
            resized=android.graphics.Bitmap.createScaledBitmap(decoded,Math.max(1,(int)Math.round(result.width*factor)),Math.max(1,(int)Math.round(result.height*factor)),true);
            ByteArrayOutputStream output=new ByteArrayOutputStream();
            if(!resized.compress(android.graphics.Bitmap.CompressFormat.JPEG,96,output))throw new IOException("Cannot encode sample");
            return output.toByteArray();
        } finally {if(resized!=null && resized!=decoded)resized.recycle();decoded.recycle();}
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
                JSObject payload=call.getData();
                if(!save && fullStack && call.getBoolean("previewFrameGeometry",false))payload=imageProcessor.framePreviewPayload(payload,call.getObject("filter"),call.getInt("maxSide",2800));
                KonoImageProcessor.Result result = processPayload(payload, input, lut, fullStack);
                boolean saved = save
                    && !call.getBoolean("skipPhotosExport", false)
                    && exportProcessedPhoto(result, call.getString("filename"), KonoGalleryStore.photoDate(input, System.currentTimeMillis()));
                JSObject response = new JSObject()
                    .put("dataUrl", dataUrl(result.data, "image/jpeg"))
                    .put("transparentDataUrl", result.transparentData == null ? JSONObject.NULL : dataUrl(result.transparentData, "image/png"))
                    .put("filename", call.getString("filename", "kono-native-" + System.currentTimeMillis() + ".jpg"))
                    .put("saved", saved)
                    .put("editRecipe", cloudEditRecipe(payload))
                    .put("width", result.width)
                    .put("height", result.height)
                    .put("orientation", result.orientation)
                    .put("metrics", processingMetrics(startedAt, 0, input.length, result));
                if (save && fullStack) {
                    JSObject item = galleryStore.write(
                        result.data, input, call.getString("filename"), call.getString("cameraName", "camera"),
                        new JSObject()
                            .put("filterFilename", filterFilename(call.getObject("filter")))
                            .put("importSource", call.getBoolean("importSource", false))
                            .put("editRecipe", cloudEditRecipe(call.getData())), result.transparentData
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
            appForeground && ((cloudSyncManager != null && cloudSyncManager.isUploadActive()) || (nearbySync != null && nearbySync.isActive()))));
    }

    @PluginMethod
    public void configureCloudSync(PluginCall call) {
        try {
            call.resolve(cloudSyncManager.configure(call.getData()));
            if(nearbySync!=null)nearbySync.credentialsChanged();
        } catch (Exception error) {
            call.reject(error.getMessage(), error);
        }
    }

    @PluginMethod
    public void getCloudSyncStatus(PluginCall call) {
        call.resolve(combinedSyncStatus());
    }
    private JSObject combinedSyncStatus(){
        if(githubUpdates!=null)githubUpdates.check(false);
        return cloudSyncManager.status().put("nearby",nearbySync==null?new JSObject():nearbySync.status());
    }

    @PluginMethod
    public void getGithubUpdateSettings(PluginCall call) { call.resolve(githubUpdates.status()); }

    @PluginMethod
    public void configureGithubUpdates(PluginCall call) {
        sampleSyncExecutor.execute(() -> {
            try { call.resolve(githubUpdates.configure(call.getData())); }
            catch(Exception error) { call.reject(error.getMessage(), error); }
        });
    }

    @PluginMethod
    public void checkGithubUpdates(PluginCall call) { githubUpdates.check(true); call.resolve(githubUpdates.status()); }

    @PluginMethod
    public void configureNearbySync(PluginCall call) {
        sampleSyncExecutor.execute(() -> {
            try {call.resolve(nearbySync.configure(call.getData()));}
            catch(Exception error){call.reject(error.getMessage(),error);}
        });
    }

    @PluginMethod
    public void getNearbySyncStatus(PluginCall call) {
        call.resolve(nearbySync.status());
    }

    @PluginMethod
    public void setCloudSyncMode(PluginCall call) {
        developmentGallery = KonoCloudSyncManager.MODE_GALLERY.equals(call.getString("mode", KonoCloudSyncManager.MODE_CAMERA));
        lifecycleHandler.post(() -> {
            drainDevelopmentQueue();
            if (developmentGallery && !recoveryComplete.get()) {
                lifecycleHandler.removeCallbacks(recoveryKick);
                recoveryScheduled.set(false);
                if (appForeground && recoveryScheduled.compareAndSet(false, true)) lifecycleHandler.post(recoveryKick);
            }
        });
        cloudSyncManager.setMode(appForeground ? call.getString("mode", KonoCloudSyncManager.MODE_CAMERA) : KonoCloudSyncManager.MODE_BACKGROUND);
        call.resolve(combinedSyncStatus());
    }

    @PluginMethod
    public void writeGalleryItem(PluginCall call) {
        galleryExecutor.execute(() -> {
            try {
                byte[] data = decodeDataUrl(call.getString("dataUrl"));
                if (data == null) throw new IOException("Missing gallery image");
                byte[] original = decodeDataUrl(call.getString("originalDataUrl"));
                JSObject extras=replacementExtras(call);
                long capturedAt=call.getData().optLong("capturedAt");
                if(capturedAt>0)extras.put("capturedAt",capturedAt);
                if(call.getBoolean("importSource",false))extras.put("importSource",true);
                byte[] transparent=decodeDataUrl(call.getString("transparentDataUrl"));
                JSObject item = galleryStore.write(data, original, call.getString("filename"), call.getString("cameraName", "camera"), extras,transparent);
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
                cloudSyncManager.queueDeletion(call.getString("fileUrl"));
                call.resolve(new JSObject().put("deleted", galleryStore.delete(call.getString("fileUrl"))));
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    @PluginMethod
    public void installLatestCloudUpdate(PluginCall call) {
        if (Build.VERSION.SDK_INT >= 26 && !getContext().getPackageManager().canRequestPackageInstalls()) {
            getActivity().startActivity(new android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:" + getContext().getPackageName())));
            call.reject("Allow KONO CAM to install updates, then retry from the gallery.");
            return;
        }
        galleryExecutor.execute(() -> {
            try {
                File apk = cloudSyncManager.prepareLatestUpdate();
                android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(getContext(),
                    getContext().getPackageName() + ".fileprovider", apk);
                getActivity().runOnUiThread(() -> {
                    try {
                        getActivity().startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW)
                            .setDataAndType(uri, "application/vnd.android.package-archive")
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION));
                        call.resolve(new JSObject().put("installerOpened", true));
                    } catch (Exception error) { call.reject(error.getMessage(), error); }
                });
            } catch (Exception error) { call.reject(error.getMessage(), error); }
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
    public void decodeRawPhoto(PluginCall call) {
        processingExecutor.execute(() -> {
            try {
                if (!appForeground) throw new IOException("Open the app to import a RAW photo.");
                String dataUrl=call.getString("dataUrl");
                if (dataUrl == null || dataUrl.length() > 90_000_000) throw new IOException("RAW file exceeds the 64 MB import limit.");
                byte[] png=KonoRawDecoder.decode(getContext(),decodeDataUrl(dataUrl));
                call.resolve(new JSObject().put("dataUrl","data:image/png;base64,"+Base64.encodeToString(png,Base64.NO_WRAP)));
            } catch (Exception error) {
                call.reject(error.getMessage(),error);
            } catch (LinkageError error) {
                call.reject("Native RAW decoder is unavailable on this device.");
            } catch (OutOfMemoryError error) {
                call.reject("Not enough memory to import this RAW photo. Try a smaller file.");
            }
        });
    }

    @PluginMethod
    public void setGalleryFavorite(PluginCall call) {
        galleryExecutor.execute(() -> {
            try {
                JSObject item = galleryStore.setFavorite(call.getString("fileUrl"), call.getBoolean("favorite", false));
                cloudSyncManager.scheduleFavoriteSync();
                call.resolve(new JSObject().put("item", item));
            } catch (Exception error) { call.reject(error.getMessage(), error); }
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
                    replacementExtras(call), decodeDataUrl(call.getString("transparentDataUrl"))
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
                        .put("editRecipe", cloudEditRecipe(call.getData())), result.transparentData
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
        if(getPermissionState("microphone")!=PermissionState.GRANTED && !call.getData().optBoolean("_audioHandled")) {
            videoAudioPermissionPending=true;
            requestPermissionForAlias("microphone",call,"videoAudioPermissionResult");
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
            JSObject recipe=new JSObject(call.getData().toString());
            recipe.put("filename",activeVideoFilename);
            if(recipe.getJSObject("filter",new JSObject()).optBoolean("singleUseLab")) {
                recipe.put("lutBase64",Base64.encodeToString(getSingleUseLabLut(),Base64.NO_WRAP))
                    .put("effects",singleUseLabEffects());
                JSObject filter=recipe.getJSObject("filter");filter.put("name","SPK - PRO 400H");
            }
            activeVideoRawFile = videoDeveloper.prepare(recipe);
            videoDeveloper.recording(true);
            boolean audio=getPermissionState("microphone")==PermissionState.GRANTED;
            cameraController.startVideoRecording(activeVideoRawFile,audio, (state, error) -> {
                if (error != null) {
                    synchronized (KonoNativeBridgePlugin.this) {
                        activeVideoRawFile = null;
                        activeVideoConfig = null;
                        activeVideoFilename = null;
                        activeVideoCameraName = null;
                    }
                    videoDeveloper.recording(false);
                    call.reject(error.getMessage(), error);
                    return;
                }
                call.resolve(new JSObject()
                    .put("recording", true)
                    .put("nativeRecording", true)
                    .put("audio",audio)
                    .put("quality", state == null ? "FHD" : state.optString("quality", "FHD"))
                    .put("orientation", cameraController.captureOrientation())
                    .put("orientationSource", "camera-orientation"));
            });
        } catch (Exception error) {
            activeVideoRawFile = null;
            activeVideoConfig = null;
            activeVideoFilename = null;
            activeVideoCameraName = null;
            videoDeveloper.recording(false);
            call.reject(error.getMessage(), error);
        }
    }

    @PermissionCallback
    private void videoAudioPermissionResult(PluginCall call) {
        videoAudioPermissionPending=false;
        call.getData().put("_audioHandled",true);
        startVideoRecording(call);
    }

    @PluginMethod
    public void pauseVideoRecording(PluginCall call) {
        cameraController.pauseVideoRecording(call.getBoolean("paused",true),(state,error)->{
            if(error!=null)call.reject(error.getMessage(),error);else call.resolve(state);
        });
    }

    @PluginMethod
    public synchronized void stopVideoRecording(PluginCall call) {
        finishActiveVideo(call);
    }

    private synchronized void finishActiveVideo(PluginCall call) {
        File rawFile = activeVideoRawFile;
        if (videoStopping || rawFile == null) {
            if(call!=null)call.resolve(new JSObject().put("recording", false).put("saved", false));
            return;
        }
        videoStopping=true;
        cameraController.stopVideoRecording((recordedFile, recordedDurationMs, error) -> {
            synchronized(KonoNativeBridgePlugin.this) {
                activeVideoRawFile=null;activeVideoConfig=null;activeVideoFilename=null;activeVideoCameraName=null;videoStopping=false;
            }
            try {
                // Even an interrupted recording can contain a valid, recoverable MP4.
                videoDeveloper.ready(recordedFile==null?rawFile:recordedFile);
                if(call!=null)call.resolve(new JSObject().put("recording",false).put("developing",true).put("durationMs",recordedDurationMs));
            } catch (Exception processingStartError) {
                if(call!=null)call.reject(processingStartError.getMessage(),processingStartError);
                notifyListeners("nativeVideoDevelopment",new JSObject().put("state","error").put("originalRetained",true)
                    .put("message",processingStartError.getMessage()),true);
            } finally {videoDeveloper.recording(false);}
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
        JSObject secondary=payload.getJSObject("doubleExposureRecipe");
        if(secondary!=null){
            JSObject first=new JSObject(payload.toString());first.remove("doubleExposureRecipe");
            byte[] a=exposureLayer(first,input,lut);
            byte[] b=exposureLayer(secondary,input,decodeBase64(secondary.optString("lutBase64")));
            return imageProcessor.finishDoubleExposure(KonoDoubleExposure.blend(a,b,0),first.getJSObject("filter",new JSObject()),first.getJSObject("overlaySelections",new JSObject()));
        }
        double requestedCrop = payload.optDouble("cropFactor", 1.0);
        double processingCrop = payload.optBoolean("cropAlreadyApplied", false) ? 1.0 : requestedCrop;
        JSObject filter = payload.getJSObject("filter", new JSObject());
        JSObject effects = payload.getJSObject("effects", new JSObject());
        double intensity = payload.optDouble("intensity", 1.0);
        if (fullStack && filter.optBoolean("singleUseLab", false)) {
            lut = getSingleUseLabLut();
            intensity = 1.0;
            filter = new JSObject()
                .put("name", "SPK - PRO 400H")
                .put("filename", "spk-pro-400h")
                .put("singleUseLab", true)
                .put("focusSoftness", filter.optBoolean("focusSoftness", false))
                .put("focusSoftnessPercent", filter.optDouble("focusSoftnessPercent", .06))
                .put("darkGrain", filter.optBoolean("darkGrain", false))
                .put("exposureLossless", filter.optBoolean("exposureLossless",false))
                .put("overlayAssets", new JSObject())
                .put("filters", new JSArray());
            effects = singleUseLabEffects();
        }
        filter.put("highestQuality", payload.optBoolean("highestQuality", false));
        return imageProcessor.process(
            input,
            lut,
            intensity,
            payload.optInt("width", 2688),
            payload.optInt("height", 4032),
            processingCrop,
            payload.optBoolean("mirrored", false),
            effects,
            fullStack ? filter : new JSObject().put("focusSoftness", filter.optBoolean("focusSoftness", false))
                .put("focusSoftnessPercent", filter.optDouble("focusSoftnessPercent", .06))
                .put("darkGrain", filter.optBoolean("darkGrain", false)),
            payload.getJSObject("overlaySelections", new JSObject())
        );
    }

    private byte[] getSingleUseLabLut() throws IOException {
        byte[] cached = singleUseLabLut;
        if (cached != null) return cached;
        synchronized (this) {
            if (singleUseLabLut != null) return singleUseLabLut;
            try (InputStream input = getContext().getAssets().open("single-use-lab/pro-400h-32.rgb");
                 ByteArrayOutputStream output = new ByteArrayOutputStream(98_304)) {
                byte[] buffer = new byte[16_384];
                int count;
                while ((count = input.read(buffer)) >= 0) output.write(buffer, 0, count);
                byte[] data = output.toByteArray();
                if (data.length != 32 * 32 * 32 * 3) throw new IOException("Single Use Lab LUT is invalid");
                singleUseLabLut = data;
                return data;
            }
        }
    }

    private static JSObject singleUseLabEffects() {
        return new JSObject()
            .put("disposableSoftness", enabledEffect(0.15))
            .put("nomoGrain", enabledEffect(10.0));
    }

    private static JSObject enabledEffect(double value) {
        return new JSObject().put("enabled", true).put("value", value);
    }

    private interface RawCaptureConsumer {
        void complete(byte[] data, long captureMs) throws Exception;
    }

    private void captureRaw(PluginCall call, RawCaptureConsumer consumer) {
        if (!reserveCapture(call)) return;
        cameraController.setHighestQuality(call.getBoolean("highestQuality", false));
        try {
            File temporary = File.createTempFile("kono-raw-", ".jpg", getContext().getCacheDir());
            java.util.concurrent.atomic.AtomicLong rawExposureAt = new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());
            long captureRequestedAt = SystemClock.elapsedRealtime();
            cameraController.capture(temporary, capturedAt -> {
                rawExposureAt.set(capturedAt);
                emitNativeExposureFeedback("raw-photo", captureRequestedAt);
            }, (file, captureMs, error) -> {
                if (error == null) emitNativeCaptureSaved(captureMs, "raw-photo");
                processingExecutor.execute(() -> {
                    try {
                        if (error != null) throw error;
                        KonoGalleryStore.writePhotoDate(file, rawExposureAt.get());
                        consumer.complete(readFile(file), captureMs);
                    } catch (Exception captureError) {
                        call.reject(captureError.getMessage(), captureError);
                    } finally {
                        cameraController.resetFocus();
                        if (file != null) file.delete();
                        if(pendingCaptures.decrementAndGet()==0 && nearbySync!=null)nearbySync.requestSync();
                    }
                });
            },call.getBoolean("defocus",false),call.getString("focusDistance","closest"));
        } catch (Exception error) {
            pendingCaptures.decrementAndGet();
            call.reject(error.getMessage(), error);
        }
    }

    private boolean reserveCapture(PluginCall call) {
        KonoCloudSyncManager.cancelCameraSampleTransfers();
        int count = pendingCaptures.incrementAndGet();
        if (count <= MAX_PENDING_CAPTURES) {
            lastShotAt = SystemClock.elapsedRealtime();
            lifecycleHandler.post(this::drainDevelopmentQueue);
            return true;
        }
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

    private boolean exportProcessedPhoto(KonoImageProcessor.Result result, String filename, long capturedAt) throws Exception {
        boolean saved = canExportToSharedGallery() && galleryStore.exportToPhotos(result.data, filename, capturedAt);
        if (saved && result.transparentData != null) {
            String pngName = (filename == null ? "kono-ins70" : filename.replaceFirst("(?i)\\.jpe?g$", "")) + ".png";
            saved = canExportToSharedGallery() && galleryStore.exportToPhotos(result.transparentData, pngName, capturedAt);
        }
        return saved;
    }

    private boolean exportToPhotosIfAllowed(byte[] data, String filename) throws Exception {
        return canExportToSharedGallery() && galleryStore.exportToPhotos(data, filename);
    }

    private boolean exportGalleryFileIfAllowed(String fileUrl) throws Exception {
        if (!canExportToSharedGallery()) return false;
        boolean saved = galleryStore.exportFileToPhotos(fileUrl);
        String companion = galleryStore.transparentCompanionUrl(fileUrl);
        if (saved && !companion.isBlank()) saved = galleryStore.exportFileToPhotos(companion);
        return saved;
    }

    private JSObject processingMetrics(long startedAt, long captureMs, int inputBytes, KonoImageProcessor.Result result) {
        return new JSObject()
            .put("captureMs", captureMs)
            .put("normalizeMs", result.decodeMs)
            .put("jpegDecodeMs", result.jpegDecodeMs)
            .put("transformMs", result.transformMs)
            .put("coreImageMs", result.lutMs)
            .put("overlayMs", result.overlayMs)
            .put("inputBytes", inputBytes)
            .put("jpegBytes", result.data.length)
            .put("transparentPngBytes", result.transparentData == null ? 0 : result.transparentData.length)
            .put("normalizedBytes", result.data.length)
            .put("processingBackend", result.backend)
            .put("totalMs", Math.max(0, now() - startedAt))
            .put("platform", "android");
    }

    private boolean cameraWakeFeedbackPending = true;

    private void signalCameraWake() {
        if (!appForeground || !cameraWakeFeedbackPending) return;
        cameraWakeFeedbackPending = false;
        notifyListeners("hardwareZoom", new JSObject().put("source", "cameraWake").put("announce", true), true);
    }

    private void vibrate(String style) {
        Vibrator vibrator = systemVibrator();
        if (vibrator == null || !vibrator.hasVibrator()) return;
        if ("zoom".equals(style)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) vibrator.vibrate(VibrationEffect.createOneShot(65, 255));
            else vibrator.vibrate(65);
            return;
        }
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
        if (event.sensor.getType() == Sensor.TYPE_LIGHT) {
            if (!ambientLightActive || event.values.length == 0) return;
            float lux = Math.max(0, event.values[0]);
            smoothedLux = smoothedLux < 0 ? lux : smoothedLux * 0.8f + lux * 0.2f;
            long at = SystemClock.elapsedRealtime();
            if (at - lastAmbientLightAt >= 250) {
                lastAmbientLightAt = at;
                notifyListeners("nativeAmbientLight", new JSObject().put("lux", smoothedLux));
            }
            return;
        }
        if (!levelGuideActive || event.values.length < 3) return;
        float x = event.values[0] / SensorManager.GRAVITY_EARTH;
        float y = event.values[1] / SensorManager.GRAVITY_EARTH;
        float z = event.values[2] / SensorManager.GRAVITY_EARTH;
        long now = SystemClock.elapsedRealtime();
        long hapticIntervalMs = levelGuide.update(x, y, z);
        if (visualLevelEnabled && (levelGuide.enteredRed() || now - lastVisualLevelAt >= 50)) {
            lastVisualLevelAt = now;
            if (cameraController != null) cameraController.updateVisualLevel(
                levelGuide.orientationDegrees(), levelGuide.tiltDegrees(), levelGuide.isRed(),
                levelGuide.bubbleMode(), levelGuide.bubbleX(), levelGuide.bubbleY());
            notifyListeners("nativeLevelGuide", new JSObject()
                .put("nativeRendered", true)
                .put("valid", levelGuide.visualValid())
                .put("orientation", levelGuide.orientationDegrees())
                .put("tilt", levelGuide.tiltDegrees())
                .put("red", levelGuide.isRed()));
        }
        if (visualLevelEnabled && visualLevelClickEnabled) {
            if (levelGuide.enteredRed() && now >= lastLevelHapticAt) vibrateLevelTick();
        } else if (levelHapticsEnabled && hapticIntervalMs >= 0 && now >= lastLevelHapticAt) {
            vibrateLevelTick();
            lastLevelHapticAt = now + hapticIntervalMs;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    private void updateAmbientLightListener() {
        if (sensorManager == null) return;
        boolean wanted = appForeground && shootingBrightnessRequested;
        if (wanted && !ambientLightActive) {
            ambientLight = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
            if (ambientLight != null) ambientLightActive = sensorManager.registerListener(
                this, ambientLight, SensorManager.SENSOR_DELAY_NORMAL);
        } else if (!wanted && ambientLightActive) {
            sensorManager.unregisterListener(this, ambientLight);
            ambientLightActive = false;
            smoothedLux = -1;
        }
    }

    private void stopLevelGuideInternal() {
        if (cameraController != null) cameraController.setVisualLevelEnabled(false);
        if (sensorManager != null && accelerometer != null) sensorManager.unregisterListener(this, accelerometer);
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
            .put("nativeStack", new JSObject()
                .put("filter", filter == null ? new JSObject() : filter)
                .put("effects", effects == null ? new JSObject() : effects)
                .put("intensity", payload == null ? 1 : payload.optDouble("intensity", 1))
                .put("overlaySelections", selections == null ? new JSObject() : selections))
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
        cameraWakeFeedbackPending = true;
        appForeground = false;
        if(videoDeveloper!=null)videoDeveloper.foreground(false);
        if(activeVideoRawFile!=null)finishActiveVideo(null);
        if(githubUpdates!=null)githubUpdates.foreground(false);
        if(nearbySync!=null)nearbySync.foreground(false);
        updateBatteryWatch();
        updateAmbientLightListener();
        updateSyncScreenAwake();
        lifecycleHandler.removeCallbacks(recoveryKick);
        recoveryScheduled.set(false);
        lifecycleHandler.removeCallbacks(developmentKick);
        stopLevelGuideInternal();
        if (cloudSyncManager != null) cloudSyncManager.setMode(KonoCloudSyncManager.MODE_BACKGROUND);
        lifecycleHandler.removeCallbacks(backgroundCameraStop);
        if(!videoAudioPermissionPending)lifecycleHandler.postDelayed(backgroundCameraStop, 500);
    }

    @Override
    protected void handleOnResume() {
        boolean fromBackground=!appForeground;
        appForeground = true;
        if(videoDeveloper!=null)videoDeveloper.foreground(true);
        if(githubUpdates!=null)githubUpdates.foreground(true);
        lifecycleHandler.post(this::drainDevelopmentQueue);
        if(nearbySync!=null)nearbySync.foreground(true);
        updateBatteryWatch();
        if (cameraController != null && cameraController.isActive()) signalCameraWake();
        updateAmbientLightListener();
        schedulePendingCaptureRecovery();
        lifecycleHandler.removeCallbacks(backgroundCameraStop);
        if (cloudSyncManager != null) cloudSyncManager.setMode(KonoCloudSyncManager.MODE_CAMERA);
        if (levelGuideRequested && !levelGuideActive) {
            levelGuideActive = registerLevelGuideListener();
            levelGuide.reset();
            if (cameraController != null) cameraController.setVisualLevelEnabled(levelGuideActive && visualLevelEnabled);
        }
        notifyListeners("nativeAppResumed", new JSObject()
            .put("source", "activity")
            .put("fromBackground",fromBackground)
            .put("cameraActive", cameraController != null && cameraController.isActive())
            .put("at", System.currentTimeMillis()));
        drainPendingHardwareShutter();
    }

    @Override
    protected void handleOnDestroy() {
        if(videoDeveloper!=null)videoDeveloper.close();
        if(githubUpdates!=null)githubUpdates.close();
        if(nearbySync!=null)nearbySync.close();
        sampleSyncExecutor.shutdownNow();
        appForeground = false;
        batteryWatchRequested=false;updateBatteryWatch();
        updateAmbientLightListener();
        if (cloudSyncManager != null) cloudSyncManager.setStateListener(null);
        updateSyncScreenAwake();
        lifecycleHandler.removeCallbacks(recoveryKick);
        lifecycleHandler.removeCallbacks(backgroundCameraStop);
        lifecycleHandler.removeCallbacks(developmentKick);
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

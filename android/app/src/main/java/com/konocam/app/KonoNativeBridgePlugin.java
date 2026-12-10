package com.konocam.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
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
    private static final boolean DOUBLE_EXPOSURE_AVAILABLE = false;
    private static final long HARDWARE_SHUTTER_REQUEST_TTL_MS = 15_000;
    private static final int HARDWARE_SHUTTER_DEBUG_LIMIT = 32;
    private static final int MAX_PRE_READY_SHUTTERS = 10;
    private KonoVideoDeveloper videoDeveloper;
    private boolean videoStopping;
    private boolean videoAudioPermissionPending;
    private final ExecutorService processingExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService galleryExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService previewLookExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService sdReadExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbnailExecutor = Executors.newSingleThreadExecutor();
    // Low-priority one-off sweep that gives old photos their missing grid thumbnails.
    private final ExecutorService thumbnailBackfillExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            runnable.run();
        }, "kono-thumb-backfill");
        thread.setDaemon(true);
        return thread;
    });
    private KonoSdPhotos sdPhotos;

    private synchronized KonoSdPhotos sdPhotos() {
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

    @PluginMethod public void sdCardStatus(PluginCall call) {
        sdReadExecutor.execute(()->{
            try {call.resolve(sdPhotos().status());}catch(Exception error){call.reject(error.getMessage(),error);}
        });
    }

    @PluginMethod public void exportSdPhoto(PluginCall call) {
        galleryExecutor.execute(()->{
            try {
                String hash=call.getString("sourceHash");sdPhotos().requireReadHash(hash);
                String captureId=call.getString("captureId","sd-"+hash);
                if(!captureId.equals("sd-"+hash) && !captureId.startsWith("sd-"+hash+"-v"))throw new IOException("Photo does not belong to this card source.");
                JSObject item=galleryStore.findByCaptureId(captureId);
                if(item==null)throw new IOException("Imported photo is no longer in KONO.");
                if(!canExportToSharedGallery())throw new IOException("Allow photo storage access and retry.");
                File source=galleryStore.requireGalleryFile(item.optString("fileUrl"));
                long date=item.optLong("capturedAt",item.optLong("createdAt"));
                // Each saved SD revision gets its own idempotent Photos name; earlier copies are left alone.
                int revision=item.optInt("sdRevision",0);
                String name=item.optString("sdExportName","kono-sd-"+hash+(revision>0?"-r"+revision:""));
                galleryStore.exportSyncedFileToPhotos(source,name+".jpg",date,true);
                String png=item.optString("transparentFileUrl","");
                if(!png.isBlank())galleryStore.exportSyncedFileToPhotos(galleryStore.requireGalleryFile(png),name+".png",date,true);
                sdPhotos().remember(hash,true);
                call.resolve(new JSObject().put("saved",true));
            }catch(Exception error){call.reject(error.getMessage(),error);}
        });
    }

    @PluginMethod public void listSdPhotos(PluginCall call) {
        sdReadExecutor.execute(()->{
            try {call.resolve(sdPhotos().list(call.getString("folder"),Math.max(0,call.getInt("offset",0)),call.getString("kind","all")));}
            catch(Exception error){call.reject("Cannot read card: "+error.getMessage(),error);}
        });
    }

    @PluginMethod public void sdPhotoThumbnail(PluginCall call) {
        thumbnailExecutor.execute(()->{
            try {call.resolve(sdPhotos().thumbnail(call.getString("id")));}
            catch(Exception error){call.reject(error.getMessage(),error);}
            catch(OutOfMemoryError error){call.reject("Not enough memory for card preview.");}
        });
    }

    @PluginMethod public void readSdPhoto(PluginCall call) {
        sdReadExecutor.execute(()->{
            try {
                KonoSdPhotos.Source source=sdPhotos().read(call.getString("id"));
                File sourceFile=sdPhotos().cacheSource(source);
                java.util.List<JSObject> versions=galleryStore.sdVersions(source.hash);
                JSObject existing=versions.isEmpty()?null:versions.get(0);
                call.resolve(new JSObject().put("capturedAt",source.capturedAt).put("sourceHash",source.hash)
                    .put("imported",existing!=null || sdPhotos().imported(source.hash)).put("photosSaved",sdPhotos().exported(source.hash))
                    .put("savedItem",existing==null?JSONObject.NULL:existing)
                    .put("fileUrl",Uri.fromFile(sourceFile).toString()));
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

    // Speed shooting: hold every develop until the phone is on USB (a PC) or the setting is turned off. Held shots
    // stay journalled in the pending store, so they survive the app closing and develop through recovery later.
    private volatile boolean holdDevelopmentSetting;
    private volatile boolean developmentWasHeld;

    private static String systemProperty(String key) {
        try {
            return String.valueOf(Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, key)).trim();
        } catch (Exception ignored) { return ""; }
    }

    private static final String USB_STATE = "android.hardware.usb.action.USB_STATE";

    /** Plugged into a computer: a USB data link to a host. A Mac's USB-C port charges as "AC", so the battery's
     *  plugged type alone misses it; the sticky USB_STATE broadcast's "connected" flag does not. */
    private boolean usbConnected() {
        Intent usb = getContext().registerReceiver(null, new IntentFilter(USB_STATE));
        if (usb != null && usb.getBooleanExtra("connected", false)) return true;
        Intent battery = getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return battery != null && battery.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) == android.os.BatteryManager.BATTERY_PLUGGED_USB;
    }

    /** debug.kono.hold=force holds even on USB (for testing over adb). */
    private boolean developmentHeld() {
        if ("force".equals(systemProperty("debug.kono.hold"))) return true;
        return holdDevelopmentSetting && !usbConnected();
    }

    private void refreshDevelopmentHold() {
        boolean held = developmentHeld();
        if (developmentWasHeld && !held) {
            Log.i("KonoHold", "released: developing held shots");
            recoveryComplete.set(false);
            lifecycleHandler.post(() -> { schedulePendingCaptureRecovery(); drainDevelopmentQueue(); });
        }
        developmentWasHeld = held;
    }

    private final BroadcastReceiver holdPowerReceiver = new BroadcastReceiver() {
        // The sticky battery state can lag the power broadcast: check again a moment later.
        @Override public void onReceive(Context context, Intent intent) {
            refreshDevelopmentHold();
            lifecycleHandler.postDelayed(KonoNativeBridgePlugin.this::refreshDevelopmentHold, 2000);
        }
    };

    // Speed engine: "classic" (CameraX, develop later) or "buffer" (Camera2 frame ring, KonoBufferEngine).
    private volatile String speedEngine = "classic";

    private void applySpeedEngine() {
        String debugEngine = systemProperty("debug.kono.speedengine");
        boolean forced = "buffer".equals(debugEngine) || "broken".equals(debugEngine);
        if (cameraController != null) cameraController.setBufferEngineWanted(forced || (holdDevelopmentSetting && "buffer".equals(speedEngine)));
    }

    private JSObject holdState() {
        return new JSObject().put("enabled", holdDevelopmentSetting).put("held", developmentHeld())
            .put("waiting", pendingCaptureStore.recoverableCount()).put("engine", speedEngine)
            .put("bufferActive", cameraController != null && cameraController.bufferEngineActive());
    }

    @PluginMethod public void setHoldDevelopment(PluginCall call) {
        holdDevelopmentSetting = Boolean.TRUE.equals(call.getBoolean("enabled", false));
        getContext().getSharedPreferences("kono-hold", Context.MODE_PRIVATE).edit().putBoolean("enabled", holdDevelopmentSetting).apply();
        refreshDevelopmentHold();
        applySpeedEngine();
        call.resolve(holdState());
    }

    @PluginMethod public void setSpeedEngine(PluginCall call) {
        speedEngine = "buffer".equals(call.getString("engine")) ? "buffer" : "classic";
        getContext().getSharedPreferences("kono-hold", Context.MODE_PRIVATE).edit().putString("engine", speedEngine).apply();
        applySpeedEngine();
        call.resolve(holdState());
    }

    /** Finger on the shutter: the Buffer engine starts its full-rate streams so the press moment is buffered. */
    @PluginMethod public void armBufferShutter(PluginCall call) {
        if (cameraController != null) cameraController.armBuffer();
        call.resolve();
    }

    @PluginMethod public void getHoldDevelopment(PluginCall call) {
        call.resolve(holdState());
    }

    private long developmentDelayMs() {
        if (developmentHeld()) return Long.MAX_VALUE;
        // Heavy shooting: past a third of the 24-shot cap, develop between shots instead of waiting for a
        // 5 s pause that never comes (the queue would fill and block the shutter).
        if (developmentQueue.size() >= 8) return 0;
        return KonoDevelopmentPolicy.delayMs(appForeground, developmentGallery, lastShotAt, SystemClock.elapsedRealtime());
    }

    private final Runnable developmentKick = this::drainDevelopmentQueue;

    private void drainDevelopmentQueue() {
        lifecycleHandler.removeCallbacks(developmentKick);
        if (developmentRunning || developmentQueue.isEmpty() || !appForeground) return;
        long delay = developmentDelayMs();
        if (delay == Long.MAX_VALUE) return; // Held: refreshDevelopmentHold kicks the queue again.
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
                    long jobStart = SystemClock.elapsedRealtime();
                    job.run();
                    Log.i("KonoCapture", "development job " + (SystemClock.elapsedRealtime() - jobStart) + " ms, queued " + developmentQueue.size());
                }
            } catch (Throwable error) {
                // Never let one photo (e.g. out of memory) kill the worker and strand every queued shot.
                Log.e("KonoCapture", "Development job failed", error);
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
    private final AtomicBoolean doubleExposureCaptureRunning = new AtomicBoolean();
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
    private volatile boolean silentMode;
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
            cameraController.setOrientationTracking(true);
            cameraController.setBufferFallbackListener(reason ->
                notifyListeners("nativeSpeedEngineFallback", new JSObject().put("reason", reason), true)); // kept until JS listens
            galleryStore = new KonoGalleryStore(getContext());
            cloudSyncManager = new KonoCloudSyncManager(getContext());
            githubUpdates = new KonoGithubUpdates(getContext(), () -> pendingCaptures.get()>0);
            cloudSyncManager.setStateListener(this::updateSyncScreenAwake);
            galleryStore.setItemWriteListener(cloudSyncManager::enqueue);
            nearbySync = new KonoNearbySync(getContext(),galleryStore,event -> {notifyListeners("nativeNearbySync",event);updateSyncScreenAwake();},
                () -> pendingCaptures.get()>0 || !appForeground);
            galleryStore.setChangeListener(nearbySync::galleryChanged);
            // Read all photo metadata now, in the background, instead of on the first gallery open (~1.2 s at 5.6k photos).
            galleryExecutor.execute(() -> { try { galleryStore.warmIndex(); } catch (Exception ignored) {} });
            scheduleThumbnailBackfill();
            pendingCaptureStore = new KonoPendingCaptureStore(getContext());
            holdDevelopmentSetting = getContext().getSharedPreferences("kono-hold", Context.MODE_PRIVATE).getBoolean("enabled", false);
            speedEngine = "buffer".equals(getContext().getSharedPreferences("kono-hold", Context.MODE_PRIVATE).getString("engine", "classic")) ? "buffer" : "classic";
            applySpeedEngine();
            developmentWasHeld = developmentHeld();
            IntentFilter powerFilter = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
            powerFilter.addAction(Intent.ACTION_POWER_DISCONNECTED);
            powerFilter.addAction(USB_STATE);
            if (Build.VERSION.SDK_INT >= 33) getContext().registerReceiver(holdPowerReceiver, powerFilter, Context.RECEIVER_NOT_EXPORTED);
            else getContext().registerReceiver(holdPowerReceiver, powerFilter);
            doubleExposureStore = new KonoDoubleExposureStore(getContext());
            imageProcessor = new KonoImageProcessor(getContext());
            movingCapture = new KonoMovingCapture(cameraController, imageProcessor);
            videoDeveloper=new KonoVideoDeveloper(getContext(),galleryStore,
                item->exportGalleryFileIfAllowed(item.optString("fileUrl")),
                event->notifyListeners("nativeVideoDevelopment",event,!"progress".equals(event.optString("state"))));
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
        cameraController.setManualExposureListener((exposureNs, iso) -> notifyListeners("nativeManualExposure",
            new JSObject().put("exposureNs", exposureNs).put("iso", iso)));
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
        cameraController.setRawMode(call.getBoolean("raw", false));
        cameraController.setStandingFocus(call.getString("standingFocus", "off"));
        cameraController.setFullResolution(call.getBoolean("fullResolution", false));
        cameraController.setFlashTtl(call.getBoolean("flashTtl", false));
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
        cameraController.setPreviewAspect(call.getDouble("previewAspect", 0.0), call.getBoolean("edgeAligned", false),
            call.getBoolean("videoPreview", false));
        cameraController.setSquarePreview(call.getBoolean("squarePreview", false));
        cameraController.setPreviewGeometry(call.getObject("previewRect"), call.getObject("shellRect"), call.getString("overlayPath"));
        call.resolve(new JSObject().put("updated", true));
    }

    private int previewSnapshotSequence;

    @PluginMethod
    public void previewSnapshot(PluginCall call) {
        File directory = new File(getContext().getCacheDir(), "preview-snapshots");
        if (!directory.isDirectory() && !directory.mkdirs()) { call.reject("Cannot create snapshot cache"); return; }
        // Two alternating files: the one on screen is never overwritten while the next is written.
        File target = new File(directory, "slide-" + (previewSnapshotSequence++ % 2) + ".jpg");
        cameraController.previewSnapshot(target, Math.max(64, Math.min(1600, call.getInt("maxSide", 720))), (file, error) -> {
            if (error != null) call.reject(error.getMessage(), error);
            else call.resolve(new JSObject().put("fileUrl", Uri.fromFile(file).toString()).put("at", System.currentTimeMillis()));
        });
    }

    @PluginMethod
    public void animatePreviewOffset(PluginCall call) {
        float[] bezier = null;
        org.json.JSONArray easing = call.getArray("easing");
        if (easing != null && easing.length() == 4) {
            bezier = new float[4];
            for (int i = 0; i < 4; i++) bezier[i] = (float) easing.optDouble(i, i < 2 ? 0 : 1);
        }
        cameraController.animatePreviewOffset(call.getDouble("x", 0.0), call.getDouble("y", 0.0),
            call.getInt("durationMs", 150), call.getInt("delayMs", 0), bezier);
        call.resolve(new JSObject().put("animating", true));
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
        cameraController.setExposurePriority(call.getString("mode",call.getBoolean("enabled", false)?"highlight":"normal"),
            digitalEv -> call.resolve(new JSObject().put("updated", true).put("digitalExposureEv", digitalEv)));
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
        boolean locked = call.getBoolean("locked", false);
        getActivity().runOnUiThread(() -> {
            Log.i("KonoOrientation", "page=" + (enabled ? "gallery" : "camera")
                + " size=" + getBridge().getWebView().getWidth() + "x" + getBridge().getWebView().getHeight());
            final int token=++galleryOrientationToken;
            // Freeze the actual display, not the latest sensor angle. Cancel any pending unlock.
            if (locked || (enabled && getActivity().getRequestedOrientation() == ActivityInfo.SCREEN_ORIENTATION_LOCKED)) {
                getActivity().setRequestedOrientation(locked
                    ? ActivityInfo.SCREEN_ORIENTATION_LOCKED : ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
                call.resolve();
                return;
            }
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
                    // The web side hides the gallery until the turn lands; 800 ms is ample for a real turn.
                    boolean timedOut=SystemClock.elapsedRealtime()-started>=800;
                    if(!ready && !timedOut) {lifecycleHandler.postDelayed(this,32);return;}
                    if(enabled)getActivity().setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
                    call.resolve(new JSObject().put("landscape",width>height).put("confirmed",ready));
                }
            });
        });
    }

    @PluginMethod
    public void setCameraSceneVisible(PluginCall call) {
        boolean visible=call.getBoolean("visible",true);
        if(videoDeveloper!=null)videoDeveloper.cameraVisible(visible);
        cameraController.setSceneVisible(visible);
        call.resolve();
    }

    @PluginMethod
    public void setGalleryVideoPlaybackVisible(PluginCall call) {
        if(videoDeveloper!=null)videoDeveloper.playbackVisible(call.getBoolean("visible",false));
        call.resolve();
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
    public void setStandingFocus(PluginCall call) {
        String mode = call.getString("mode", "off");
        cameraController.setStandingFocus(mode);
        call.resolve(new JSObject().put("mode", mode));
    }

    @PluginMethod
    public void setRawCapture(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            try { call.resolve(cameraController.applyRawMode(call.getBoolean("enabled", false))); }
            catch (RuntimeException error) { call.reject("Unable to switch RAW capture", error); }
        });
    }

    @PluginMethod
    public void setFlashEnabled(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            try {
                cameraController.setFlashTtl(call.getBoolean("ttl", false));
                call.resolve(cameraController.setFlashEnabled(call.getBoolean("enabled", false)));
            }
            catch (RuntimeException error) { call.reject("Unable to change flash mode", error); }
        });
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
    public void setSilentMode(PluginCall call) {
        silentMode = call.getBoolean("enabled", false);
        if (silentMode) {
            Vibrator vibrator = systemVibrator();
            if (vibrator != null) vibrator.cancel();
        }
        call.resolve();
    }

    @PluginMethod
    public void startHardwareShutter(PluginCall call) {
        hardwareShutterRequested = true;
        cameraController.setHardwareShutterEnabled(true);
        recordHardwareShutterDebug("listener-ready", new JSObject().put("cameraActive", cameraController.isActive()));
        call.resolve(new JSObject().put("enabled", true).put("mode", "camera+programmableKey=shutter;volumeDown=aspect;volumeUp=zoom"));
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
        final long receivedWall = System.currentTimeMillis();
        final long shutterWall = call.getData().optLong("shutterAt", 0);
        boolean pair=call.getBoolean("doubleExposure",false);
        if (pair && !DOUBLE_EXPOSURE_AVAILABLE) {
            call.reject("Double exposure is currently disabled");
            return;
        }
        if (deferLegacyStoragePermission(call, "capturePhotoStack")) return;
        if(pair && !doubleExposureCaptureRunning.compareAndSet(false,true)) {
            call.reject("Wait for the previous exposure to finish");return;
        }
        if (!reserveCapture(call)) {
            if(pair)doubleExposureCaptureRunning.set(false);
            return;
        }
        cameraController.setHighestQuality(call.getBoolean("highestQuality", false));
        cameraController.setFullResolution(call.getBoolean("fullResolution", false));
        cameraController.setRawMode(!pair && call.getBoolean("raw", false));
        JSObject payload;
        try {
            payload = new JSObject(call.getData().toString());
            payload.put("doubleExposureAngle",cameraController.pageOrientationDegrees());
            payload.put("cropAlreadyApplied", cameraController.isZoomAppliedToCapture());
            if(pair) {
                if(hasUnfinishedExposure())throw new IOException("Previous double exposure is still being recovered");
                JSObject previous=doubleExposureStore.read();
                String expected=previous!=null && previous.optString("camera").equals(payload.optString("doubleExposureCamera"))
                    ? previous.optString("firstId") : "";
                if(payload.has("doubleExposureFirstId") && !expected.equals(payload.optString("doubleExposureFirstId"))) {
                    throw new IOException("The double-exposure pair changed. Try the shutter again.");
                }
            }
            if (decodeBase64(payload.optString("lutBase64", null)) == null) throw new IOException("Missing LUT data");
        } catch (Exception error) {
            if(pair)doubleExposureCaptureRunning.set(false);
            pendingCaptures.decrementAndGet();
            call.reject(error.getMessage(), error);
            return;
        }
        long startedAt = now();
        // adb test runs: `setprop debug.kono.testshot 1` tags every shot (and its JPEG/clean twins, which copy
        // the payload) so `debug.kono.deleterange tagged` can remove them all in one native pass.
        if ("1".equals(systemProperty("debug.kono.testshot"))) payload.put("testShot", true);
        KonoPendingCaptureStore.PendingCapture pendingCapture;
        try {
            pendingCapture = pendingCaptureStore.create(payload);
        } catch (IOException error) {
            if(pair)doubleExposureCaptureRunning.set(false);
            pendingCaptures.decrementAndGet();
            call.reject(error.getMessage(), error);
            return;
        }
        int traceCookie = pendingCapture.id.hashCode();
        beginAsyncTrace("KonoCaptureDurable", traceCookie);
        beginAsyncTrace("KonoCaptureProcessed", traceCookie);
        cameraController.setPhotoProcessing(true);
        long captureRequestedAt = SystemClock.elapsedRealtime();
        final long requestWall = System.currentTimeMillis();
        cameraController.setNextShutterWallMs(shutterWall);
        cameraController.capture(
            pendingCapture.rawFile,
            capturedAt -> {
                pendingCapture.exposureAt = capturedAt;
                android.util.Log.i("KonoShutter", "press->exposure " + (shutterWall > 0 ? capturedAt - shutterWall : -1)
                    + " ms (js->native " + (shutterWall > 0 ? receivedWall - shutterWall : -1)
                    + ", native prep " + (requestWall - receivedWall) + ", camera " + (capturedAt - requestWall)
                    + ") raw=" + cameraController.isRawCaptureBound());
                if(pair)payload.put("doubleExposureAngle",cameraController.pageOrientationDegrees());
                lastShotAt = SystemClock.elapsedRealtime();
                emitNativeExposureFeedback("photo-stack", captureRequestedAt,payload.optString("requestId"));
            },
            (file, captureMs, captureError) -> {
            if (captureError != null) {
                if(pair)doubleExposureCaptureRunning.set(false);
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
                if(pair)doubleExposureCaptureRunning.set(false);
                endAsyncTrace("KonoCaptureDurable", traceCookie);
                endAsyncTrace("KonoCaptureProcessed", traceCookie);
                cameraController.resetFocus();
                if (pendingCaptures.decrementAndGet() == 0) cameraController.setPhotoProcessing(false);
                call.reject(journalError.getMessage(), journalError);
                return;
            }
            KonoPendingCaptureStore.PendingCapture jpegTwin = createJpegTwin(pendingCapture, payload);
            if (!pair && developmentHeld()) {
                // Speed shooting: leave the shot journalled for recovery and answer the shutter right away.
                pendingCaptureStore.queueRecovery(pendingCapture);
                if (jpegTwin != null) pendingCaptureStore.queueRecovery(jpegTwin);
                developmentWasHeld = true;
                endAsyncTrace("KonoCaptureProcessed", traceCookie);
                if (pendingCaptures.decrementAndGet() == 0) cameraController.setPhotoProcessing(false);
                int waiting = pendingCaptureStore.recoverableCount();
                Log.i("KonoHold", "held shot " + pendingCapture.id + ", waiting " + waiting);
                call.resolve(new JSObject().put("held", true).put("captureId", pendingCapture.id).put("waiting", waiting));
                return;
            }
            if (!payload.optBoolean("doubleExposure", false) && !payload.optString("requestId").isEmpty()) {
                try { thumbnailExecutor.execute(() -> emitDevelopingPreview(pendingCapture, payload)); }
                catch (java.util.concurrent.RejectedExecutionException ignored) { /* Preview work is optional. */ }
            }
            enqueueDevelopment(() -> replyToPhotoStackCapture(call, pendingCapture, captureMs, startedAt, pair, traceCookie), pair);
            if (jpegTwin != null) enqueueDevelopment(() -> developJpegTwin(jpegTwin), false);
            },call.getBoolean("defocus",false),call.getString("focusDistance","closest")
        );
    }

    /**
     * JPG+RAW: the camera JPEG of the same exposure becomes its own photo next to the developed RAW.
     * It is journalled like any capture, so a crash before it develops still recovers it.
     */
    private KonoPendingCaptureStore.PendingCapture createJpegTwin(KonoPendingCaptureStore.PendingCapture source, JSObject payload) {
        if (!payload.optBoolean("rawKeepJpeg", false) || !KonoRawDeveloper.hasDng(source.rawFile)) return null;
        try {
            JSObject twinPayload = new JSObject(payload.toString());
            twinPayload.remove("rawKeepJpeg");
            twinPayload.put("requestId", "");
            twinPayload.put("filename", payload.optString("filename", "photo.jpg").replaceFirst("(\\.[^.]+)?$", "-jpg$1"));
            KonoPendingCaptureStore.PendingCapture twin = pendingCaptureStore.create(twinPayload);
            java.nio.file.Files.copy(source.rawFile.toPath(), twin.rawFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            twin.exposureAt = source.exposureAt;
            pendingCaptureStore.markCaptured(twin);
            return twin;
        } catch (Exception error) {
            android.util.Log.w("KonoRaw", "Could not keep the JPEG next to the RAW", error);
            return null;
        }
    }

    private KonoPendingCaptureStore.PendingCapture createCleanTwin(KonoPendingCaptureStore.PendingCapture source, JSObject payload) {
        if (payload.optBoolean("cleanTwin", false) || payload.optBoolean("doubleExposure", false)
            || galleryStore.findByCaptureId(source.id) != null) return null;
        try {
            JSObject clean = KonoImageProcessor.withoutFrames(payload);
            if (clean == null) return null;
            clean.put("cleanTwin", true);
            clean.remove("rawKeepJpeg");
            clean.put("requestId", "");
            clean.put("filename", payload.optString("filename", "photo.jpg").replaceFirst("(\\.[^.]+)?$", "-clean$1"));
            KonoPendingCaptureStore.PendingCapture twin = pendingCaptureStore.create(clean);
            java.nio.file.Files.copy(source.rawFile.toPath(), twin.rawFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            twin.exposureAt = source.exposureAt;
            pendingCaptureStore.markCaptured(twin);
            return twin;
        } catch (Exception error) {
            android.util.Log.w("KonoCapture", "Could not keep a frameless copy", error);
            return null;
        }
    }

    private void developJpegTwin(KonoPendingCaptureStore.PendingCapture twin) {
        try {
            JSObject response;
            try { response = processPendingCapture(twin, 0, now()); }
            catch (Exception processingError) {
                response = savePendingCaptureRawFallback(twin, new PhotoStackTiming(0, now()), processingError);
            }
            notifyListeners("nativePhotoRecoveryComplete", response);
        } catch (Exception error) {
            pendingCaptureStore.markFailed(twin, error);
        }
    }

    private void replyToPhotoStackCapture(PluginCall call, KonoPendingCaptureStore.PendingCapture capture,
            long captureMs, long startedAt, boolean pair, int traceCookie) {
        try {
            call.resolve(developPhotoStackCapture(capture, captureMs, startedAt, pair, traceCookie));
        } catch (Throwable error) {
            // Throwable, not Exception: an OutOfMemoryError used to skip the reject and leave JS waiting forever.
            Exception reported = error instanceof Exception ? (Exception)error : new Exception(String.valueOf(error.getMessage()), error);
            try { pendingCaptureStore.markFailed(capture, reported); } catch (Throwable ignored) { }
            call.reject(String.valueOf(error.getMessage()), reported);
        }
    }

    // Keep cleanup separate from the fallback handler: the combined lambda produced invalid release DEX.
    private JSObject developPhotoStackCapture(KonoPendingCaptureStore.PendingCapture capture,
            long captureMs, long startedAt, boolean pair, int traceCookie) throws Exception {
        try {
            return processPhotoStackOrSaveOriginal(capture, captureMs, startedAt);
        } finally {
            if (pair) doubleExposureCaptureRunning.set(false);
            endAsyncTrace("KonoCaptureProcessed", traceCookie);
            if (pendingCaptures.decrementAndGet() == 0) {
                cameraController.setPhotoProcessing(false);
                if (nearbySync != null) nearbySync.requestSync();
            }
        }
    }

    private JSObject processPhotoStackOrSaveOriginal(KonoPendingCaptureStore.PendingCapture capture,
            long captureMs, long startedAt) throws Exception {
        try {
            return processPendingCapture(capture, captureMs, startedAt);
        } catch (Exception processingError) {
            return savePendingCaptureRawFallback(capture, new PhotoStackTiming(captureMs, startedAt), processingError);
        }
    }

    private void emitDevelopingPreview(KonoPendingCaptureStore.PendingCapture capture, JSObject payload) {
        Bitmap thumbnail = null;
        try {
            thumbnail = ImageDecoder.decodeBitmap(ImageDecoder.createSource(capture.rawFile), (decoder, info, source) -> {
                android.util.Size size = info.getSize();
                float scale = Math.min(1f, 192f / Math.max(size.getWidth(), size.getHeight()));
                decoder.setTargetSize(Math.max(1, Math.round(size.getWidth() * scale)), Math.max(1, Math.round(size.getHeight() * scale)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (!thumbnail.compress(Bitmap.CompressFormat.JPEG, 72, bytes)) return;
            int width = Math.max(1, payload.optInt("width", thumbnail.getWidth()));
            int height = Math.max(1, payload.optInt("height", thumbnail.getHeight()));
            boolean landscape = thumbnail.getWidth() > thumbnail.getHeight();
            notifyListeners("nativePhotoProcessingPreview", new JSObject()
                .put("requestId", payload.optString("requestId")).put("captureId", capture.id)
                .put("capturedAt", capture.metadata.optLong("capturedAt", capture.exposureAt))
                .put("width", landscape ? Math.max(width, height) : Math.min(width, height))
                .put("height", landscape ? Math.min(width, height) : Math.max(width, height))
                .put("previewDataUrl", "data:image/jpeg;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)));
        } catch (IOException | RuntimeException ignored) {
            // Development may have already completed and reclaimed the source.
        } finally {
            if (thumbnail != null) thumbnail.recycle();
        }
    }

    @PluginMethod
    public void getDoubleExposureState(PluginCall call) {
        if (!DOUBLE_EXPOSURE_AVAILABLE) {
            call.resolve(new JSObject().put("pending",false).put("available",false));
            return;
        }
        processingExecutor.execute(() -> {
            try {
                JSObject pair=doubleExposureStore.read();
                if(pair!=null && pair.optInt("guideVersion",1)<4){
                    JSObject first=galleryStore.findByCaptureId(pair.optString("firstId"));
                    if(first!=null)doubleExposureStore.updateGuide(pair,imageProcessor.exposureSensorLayer(doubleExposureStore.firstOriginal(first),pair.getJSObject("payload",new JSObject()),true));
                }
                call.resolve(doubleExposureStore.state().put("blocked",hasUnfinishedExposure())
                    .put("developing",doubleExposureCaptureRunning.get()));
            }
            catch(Exception error){call.reject(error.getMessage(),error);}
        });
    }

    @PluginMethod
    public void resetDoubleExposure(PluginCall call) {
        if (!DOUBLE_EXPOSURE_AVAILABLE) {
            call.reject("Double exposure is currently disabled");
            return;
        }
        if(doubleExposureCaptureRunning.get()){call.reject("Wait for the previous exposure to finish");return;}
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
            first.optString("filename"),first.optString("cameraName"),
            new JSObject().put("orientation",result.orientation).put("cacheBust",System.currentTimeMillis()),result.transparentData);
        try {exportProcessedPhoto(result,first.optString("filename"),first.getLong("createdAt"));}catch(Exception error){android.util.Log.w("KonoDoubleExposure","First photo export pending",error);}
        notifyListeners("nativePhotoRecoveryComplete",new JSObject().put("item",first).put("saved",true));
        return first;
    }

    private JSObject deferFirstExposure(KonoPendingCaptureStore.PendingCapture capture, JSObject payload, JSObject existing, long captureMs, long startedAt) throws Exception {
        if(!payload.optBoolean("doubleExposure",false))return null;
        if(galleryStore.findByCaptureId("double-"+capture.id)!=null)return null;
        JSObject pair=doubleExposureStore.read();
        String expected=payload.optString("doubleExposureFirstId");
        if(!expected.isEmpty() && (pair==null || !expected.equals(pair.optString("firstId"))))return null;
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
            if(guide==null)throw new IOException("First exposure is missing its gallery original");
            item=galleryStore.write(guide,original,payload.optString("filename"),payload.optString("cameraName"),
                new JSObject().put("captureId",capture.id).put("processing",true)
                    .put("capturedAt",payload.getLong("capturedAt"))
                    .put("processingLabel","Waiting for second exposure")
                    .put("filterFilename",filterFilename(payload.getJSObject("filter",new JSObject())))
                    .put("editRecipe",cloudEditRecipe(payload)));
            pendingCaptureStore.markGalleryWritten(capture,item);
        }
        if(stage==0)doubleExposureStore.first(item,payload,guide);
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
        String expected=payload.optString("doubleExposureFirstId");
        if(!expected.isEmpty() && (pair==null || !expected.equals(pair.optString("firstId")))) {
            // Recovery can find an already discarded pair. Keep the independently saved second photo.
            return doubleExposureStore.state();
        }
        if(pair==null || !camera.equals(pair.optString("camera")))throw new IOException("Missing first exposure");
        if(id.equals(pair.optString("firstId")))return doubleExposureStore.state();
        JSObject firstPayload = pair.getJSObject("payload",new JSObject());
        JSObject firstItem=developFirstExposure(pair);
        byte[] firstOriginal=doubleExposureStore.firstOriginal(firstItem);
        boolean mixed="minilux-gr".equals(camera);
        int turn=payload.optInt("doubleExposureAngle")-firstPayload.optInt("doubleExposureAngle");
        android.graphics.Bitmap combined;
        if(mixed){
            byte[] a=exposureLayer(firstPayload,firstOriginal,decodeBase64(firstPayload.optString("lutBase64")));
            byte[] b=exposureLayer(payload,original,decodeBase64(payload.optString("lutBase64")));
            combined=KonoDoubleExposure.blend(a,b,turn);
        } else {
            // Layers stay in memory: no PNG encode/decode between steps.
            android.graphics.Bitmap a=imageProcessor.exposureSensorBitmap(firstOriginal,firstPayload,false), b;
            try {b=imageProcessor.exposureSensorBitmap(original,payload,false);}
            catch(Exception error){a.recycle();throw error;}
            combined=KonoDoubleExposure.blend(a,b,turn);
        }
        byte[] combinedOriginal;
        // JPEG 98 instead of PNG: visually lossless, ~10x faster to write and read back.
        try {combinedOriginal = KonoDoubleExposure.encode(combined,android.graphics.Bitmap.CompressFormat.JPEG,98);}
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
            android.util.Log.w("KonoDoubleExposure","Second exposure failed; queued for recovery",error);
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
        // RAW mode: develop the DNG and colour-match it to the camera JPEG before anything reads the photo.
        KonoRawDeveloper.developIfPresent(pendingCapture.rawFile);
        JSObject payload = pendingCapture.payload();
        // Framed shots also get a clean copy (same look, no frame/overlay) as their own gallery photo.
        // Made here, after any RAW develop, so it shares the developed image.
        KonoPendingCaptureStore.PendingCapture cleanTwin = createCleanTwin(pendingCapture, payload);
        if (cleanTwin != null) enqueueDevelopment(() -> developJpegTwin(cleanTwin), false);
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
        if (payload.optBoolean("testShot", false)) extras.put("testShot", true);
        if (result.reducedFromFullResolution) extras.put("reducedFromFullResolution", true);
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

    // Keep exception-handler calls below six DEX register words. The release compiler
    // emitted an invalid invoke-range when the two long values were passed separately.
    private record PhotoStackTiming(long captureMs, long startedAt) {}

    private JSObject savePendingCaptureRawFallback(
        KonoPendingCaptureStore.PendingCapture pendingCapture,
        PhotoStackTiming timing,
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
                .put("testShot", payload.optBoolean("testShot", false))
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
            .put("captureMs", timing.captureMs())
            .put("inputBytes", original.length)
            .put("jpegBytes", original.length)
            .put("normalizedBytes", original.length)
            .put("galleryWriteMs", now() - galleryStart)
            .put("photosSaveMs", now() - photoStart)
            .put("photosSaveError", photosSaveError)
            .put("processingError", errorMessage(processingError))
            .put("processingBackend", "raw-fallback")
            .put("totalMs", Math.max(0, now() - timing.startedAt()))
            .put("platform", "android");
        pendingCaptureStore.complete(pendingCapture);
        return completedCaptureResponse(item, saved, timing.captureMs(), timing.startedAt(), null, metrics, true);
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
        if (!appForeground || recoveryComplete.get() || developmentHeld() || !recoveryScheduled.compareAndSet(false, true)) return;
        lifecycleHandler.postDelayed(recoveryKick, Math.max(2500, developmentDelayMs()));
    }

    private void recoverPendingCaptures() {
        try {
        if (!appForeground || pendingCaptures.get() > 0 || developmentDelayMs() > 0) return;
        for (KonoPendingCaptureStore.PendingCapture capture : pendingCaptureStore.listRecoverable()) {
            if (!appForeground || pendingCaptures.get() > 0 || developmentDelayMs() > 0) return;
            try {
                if (!DOUBLE_EXPOSURE_AVAILABLE && capture.payload().optBoolean("doubleExposure",false)) continue;
                JSObject response;
                try {
                    response = processPendingCapture(capture, 0, now());
                } catch (Exception processingError) {
                    response = savePendingCaptureRawFallback(capture, new PhotoStackTiming(0, now()), processingError);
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
    public void pruneCameraSamples(PluginCall call) {
        sampleSyncExecutor.execute(() -> {
            try {
                java.util.Set<String> keep = new java.util.HashSet<>();
                com.getcapacitor.JSArray sources = call.getArray("keepSources");
                if (sources != null) for (int i = 0; i < sources.length(); i++) keep.add(sources.getString(i));
                if (keep.isEmpty()) { call.reject("Nothing to keep: refusing to clear all samples"); return; }
                com.getcapacitor.JSArray keys = call.getArray("keepKeys");
                java.util.Set<String> keepKeys = null;
                if (keys != null) { keepKeys = new java.util.HashSet<>(); for (int i = 0; i < keys.length(); i++) keepKeys.add(keys.getString(i)); }
                int deleted = cameraSamples().prune(keep, keepKeys);
                Log.i("KonoSamples", "Pruned " + deleted + " unused sample files, kept sources=" + keep.size());
                call.resolve(new JSObject().put("deleted", deleted));
            } catch (Exception error) {
                call.reject("Unable to prune camera samples", error);
            }
        });
    }

    @PluginMethod
    public void listFavoriteCameraSampleSources(PluginCall call) {
        sampleSyncExecutor.execute(() -> {
            try {
                if (!cameraSampleWorkAllowed || !appForeground || pendingCaptures.get() > 0) {
                    call.reject("Favorite samples paused for capture");
                    return;
                }
                call.resolve(new JSObject().put("items", galleryStore.favoriteCameraSampleSources(call.getArray("visibleFavoriteIds"))));
            } catch (Exception error) {
                call.reject("Unable to read favorite sample sources", error);
            }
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
                String favoriteUrl = call.getString("favoriteSourceFileUrl");
                String favoriteDataUrl = call.getString("favoriteSourceDataUrl");
                boolean localFavorite = favoriteUrl != null || favoriteDataUrl != null;
                byte[] input = favoriteUrl != null
                    ? KonoCameraSamples.readBounded(galleryStore.requireGalleryFile(favoriteUrl), KonoCameraSamples.SOURCE_LIMIT)
                    : favoriteDataUrl != null ? decodeDataUrl(favoriteDataUrl) : samples.readSource(hash);
                KonoCameraSamples.requireBytes(input, KonoCameraSamples.SOURCE_LIMIT);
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
                call.resolve(samples.put(call.getString("key"), limitCameraSample(main), frame, hash, localFavorite));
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
                JSObject filter = call.getObject("filter", new JSObject());
                boolean lightroom = !save && fullStack && filter.optBoolean("lightroomEffects");
                String source = lightroom ? call.getString("sourceFileUrl") : null;
                byte[] input = source == null ? decodeDataUrl(call.getString("dataUrl")) : galleryStore.readGalleryFile(source);
                byte[] lut = decodeBase64(call.getString("lutBase64"));
                if (input == null || lut == null) throw new IOException("Missing photo or LUT data");
                JSObject payload=call.getData();
                if (lightroom) payload = new JSObject(payload.toString())
                    .put("width", KonoLightroomEffects.MAX_SIDE).put("height", KonoLightroomEffects.MAX_SIDE);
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
            } catch (OutOfMemoryError error) {
                call.reject("Not enough memory to develop this photo.");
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

    @PluginMethod
    public void getGalleryItemForViewer(PluginCall call) {
        galleryExecutor.execute(() -> {
            try {
                JSObject item = galleryStore.findByField("id", call.getString("id"));
                if (item != null) {
                    File file = galleryStore.requireGalleryFile(item.optString("fileUrl"));
                    if (file.isFile() && file.length() > 0) {
                        call.resolve(new JSObject().put("item", item));
                        return;
                    }
                }
                call.resolve(new JSObject());
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    /**
     * Old photos (saved before thumbnails, or whose thumbnail failed) made the grid decode the full-size
     * JPEG for every tile, slower the further back you scrolled. Make their thumbnails once, newest first,
     * in the background, and tell the page in batches so open tiles switch to the small file.
     */
    private void scheduleThumbnailBackfill() {
        thumbnailBackfillExecutor.execute(() -> {
            try {
                Thread.sleep(4000); // stay out of the way of app start and the first camera frames
                java.util.List<String> ids = galleryStore.idsMissingThumbnails();
                android.util.Log.i("KonoThumbBackfill", "missing=" + ids.size());
                JSArray batch = new JSArray();
                int done = 0;
                long startedAt = SystemClock.elapsedRealtime();
                for (String id : ids) {
                    while (pendingCaptures.get() > 0) Thread.sleep(400); // never compete with a capture
                    JSObject item = galleryStore.backfillThumbnail(id);
                    if (item == null) continue;
                    done += 1;
                    batch.put(new JSObject().put("id", id).put("thumbnailFileUrl", item.optString("thumbnailFileUrl")));
                    if (batch.length() >= 12) {
                        notifyListeners("nativeGalleryThumbnails", new JSObject().put("items", batch));
                        batch = new JSArray();
                    }
                }
                if (batch.length() > 0) notifyListeners("nativeGalleryThumbnails", new JSObject().put("items", batch));
                android.util.Log.i("KonoThumbBackfill", "made=" + done + " ms=" + (SystemClock.elapsedRealtime() - startedAt));
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } catch (Exception error) {
                android.util.Log.w("KonoThumbBackfill", "stopped", error);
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
                String sdHash=call.getString("sdSourceHash");
                String draftId=call.getString("sdDraftId");
                byte[] data = decodeDataUrl(call.getString("dataUrl"));
                if (data == null) throw new IOException("Missing gallery image");
                JSObject extras=replacementExtras(call);
                if(sdHash!=null) {
                    sdPhotos().requireReadHash(sdHash);
                    // Retrying the save of the same draft returns the stored record (no duplicate).
                    JSObject same=draftId==null?null:galleryStore.findByField("sdDraftId",draftId);
                    if(same!=null) {call.resolve(new JSObject().put("item",same));return;}
                    // Every saved SD look is its own KONO gallery entry: the first keeps "sd-<hash>",
                    // later versions get "sd-<hash>-v<N>". Earlier versions are never overwritten.
                    java.util.List<JSObject> versions=galleryStore.sdVersions(sdHash);
                    if(!versions.isEmpty() && !call.getBoolean("newVersion",false))throw new IOException("This photo was already imported. Edit its existing KONO gallery photo instead.");
                    int revision=versions.isEmpty()?0:versions.get(0).optInt("sdRevision",0)+1;
                    extras.put("captureId",revision==0?"sd-"+sdHash:"sd-"+sdHash+"-v"+revision);
                    extras.put("sdRevision",revision).put("sdSourceHash",sdHash);
                    // Unique, stable Photos name per version (idempotent retries reuse it).
                    extras.put("sdExportName","kono-sd-"+sdHash+(revision>0?"-v"+revision:""));
                    if(draftId!=null)extras.put("sdDraftId",draftId);
                }
                byte[] original = decodeDataUrl(call.getString("originalDataUrl"));
                long capturedAt=call.getData().optLong("capturedAt");
                if(capturedAt>0)extras.put("capturedAt",capturedAt);
                if(call.getBoolean("importSource",false))extras.put("importSource",true);
                byte[] transparent=decodeDataUrl(call.getString("transparentDataUrl"));
                JSObject item = galleryStore.write(data, original, call.getString("filename"), call.getString("cameraName", "camera"), extras,transparent);
                if(sdHash!=null)sdPhotos().remember(sdHash,false);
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
                JSObject item = galleryStore.metadataFor(call.getString("fileUrl"));
                if (item != null) cloudSyncManager.queueDeletion(item);
                call.resolve(new JSObject().put("deleted", galleryStore.delete(call.getString("fileUrl"))));
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    private final ExecutorService qrShareExecutor = Executors.newSingleThreadExecutor();

    /** QR share: upload the chosen gallery photos right away and return a 7-day link plus its QR image. */
    @PluginMethod
    public void shareGalleryQr(PluginCall call) {
        qrShareExecutor.execute(() -> {
            try {
                org.json.JSONArray urls = call.getArray("fileUrls");
                if (urls == null || urls.length() == 0) throw new IOException("No photos to share");
                java.util.List<File> files = new java.util.ArrayList<>();
                java.util.List<String> names = new java.util.ArrayList<>();
                for (int i = 0; i < urls.length(); i++) {
                    File file = galleryStore.requireGalleryFile(urls.getString(i));
                    files.add(file);
                    names.add(file.getName());
                }
                org.json.JSONObject shared = KonoCloudSyncManager.shareForQr(getContext(), files, names);
                String url = shared.getString("url");
                call.resolve(new JSObject().put("url", url).put("count", shared.getInt("count"))
                    .put("expiresAt", shared.getLong("expiresAt")).put("qr", KonoQrShare.qrDataUrl(url, 900)));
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

    @PluginMethod // TEMP-RAWTEST
    public void captureRawTest(PluginCall call) {
        java.io.File dir = getContext().getExternalFilesDir("RawTest");
        if (dir != null) dir.mkdirs();
        cameraController.captureRawTest(dir, message -> call.resolve(new JSObject().put("message", message)));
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
            double aspect = recipe.optDouble("aspect", 0);
            recipe.put("filename",activeVideoFilename);
            if(recipe.getJSObject("filter",new JSObject()).optBoolean("singleUseLab")) {
                recipe.put("lutBase64",Base64.encodeToString(getSingleUseLabLut(),Base64.NO_WRAP))
                    .put("effects",singleUseLabEffects());
                JSObject filter=recipe.getJSObject("filter");filter.put("name","SPK - PRO 400H");
            }
            activeVideoRawFile = videoDeveloper.prepare(recipe);
            videoDeveloper.recording(true);
            boolean audio=getPermissionState("microphone")==PermissionState.GRANTED;
            cameraController.startVideoRecording(activeVideoRawFile, audio, aspect, (state, error) -> {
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

    /** Largest side used when a full-resolution develop runs out of memory (12 MP). */
    static final int FULL_RESOLUTION_FALLBACK_SIDE = 4032;

    private KonoImageProcessor.Result processPayload(JSObject payload, byte[] input, byte[] lut, boolean fullStack) throws Exception {
        try {
            return processPayloadOnce(payload, input, lut, fullStack);
        } catch (OutOfMemoryError outOfMemory) {
            int width = payload.optInt("width", 2688), height = payload.optInt("height", 4032);
            if (Math.max(width, height) <= FULL_RESOLUTION_FALLBACK_SIDE) throw outOfMemory;
            // Never lose the photo: develop it again at 12 MP. The full-resolution original is kept either way.
            System.gc();
            double factor = FULL_RESOLUTION_FALLBACK_SIDE / (double) Math.max(width, height);
            JSObject smaller = new JSObject(payload.toString())
                .put("width", Math.max(1, (int) Math.round(width * factor)))
                .put("height", Math.max(1, (int) Math.round(height * factor)));
            KonoImageProcessor.Result result = processPayloadOnce(smaller, input, lut, fullStack);
            result.reducedFromFullResolution = true;
            android.util.Log.w("KonoCapture", "Full-resolution develop ran out of memory; developed at 12 MP");
            return result;
        }
    }

    private KonoImageProcessor.Result processPayloadOnce(JSObject payload, byte[] input, byte[] lut, boolean fullStack) throws Exception {
        if (lut == null) throw new IOException("Missing LUT data");
        JSObject secondary=DOUBLE_EXPOSURE_AVAILABLE ? payload.getJSObject("doubleExposureRecipe") : null;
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
        // Full resolution saves at JPEG quality 100, like highest quality.
        filter.put("highestQuality", payload.optBoolean("highestQuality", false) || payload.optBoolean("fullResolution", false));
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
        cameraController.setRawMode(false); // this path hands back one JPEG directly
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
        if (silentMode) return;
        // Scripted tests (test-shots.sh tag-on): no buzz, so the phone can't shift between comparison frames.
        if ("1".equals(systemProperty("debug.kono.nohaptics"))) return;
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
        if (silentMode) return;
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
        emitNativeExposureFeedback(source,requestedAtElapsedMs,"");
    }

    private void emitNativeExposureFeedback(String source, long requestedAtElapsedMs, String requestId) {
        long now = SystemClock.elapsedRealtime();
        lastLevelHapticAt = now + 900;
        vibrate("heavy");
        JSObject event = new JSObject()
            .put("source", source)
            .put("requestId", requestId)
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
            .put("shotAspect", shotAspect(payload, filterName))
            .put("adjustments", adjustments);
    }

    // Long/short ratio the photo was shot at: a re-edit passes it on; a capture's requested size is it.
    // ROMA and INS 70 force their own shape, so they record none.
    private static Object shotAspect(JSObject payload, String filterName) {
        if (payload == null) return JSONObject.NULL;
        double given = payload.optDouble("shotAspect", 0);
        if (given > 0 && Double.isFinite(given)) return given;
        if ("camera-25".equals(filterName) || "camera-46".equals(filterName) || "camera-5".equals(filterName)) return JSONObject.NULL;
        double w = payload.optDouble("width", 0), h = payload.optDouble("height", 0);
        return w > 0 && h > 0 ? Math.max(w, h) / Math.min(w, h) : JSONObject.NULL;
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
        if (cameraController != null) cameraController.setMeteringForeground(false);
        if (cameraController != null) cameraController.setOrientationTracking(false);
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
        if (cameraController != null) cameraController.setMeteringForeground(true);
        if (cameraController != null) cameraController.setOrientationTracking(true);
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
        refreshDevelopmentHold();
        emitDebugDeleteRange();
        emitRawRecolorJob();
    }

    /** adb-only test cleanup, all native (one pass, no per-photo JS round trip). Resume the app after setting:
     *   setprop debug.kono.deleterange tagged[:dry]          every shot taken while debug.kono.testshot was 1
     *   setprop debug.kono.deleterange FROM_MS-TO_MS[:dry]   every photo whose createdAt is in the range
     *  Only the shell can set debug.* properties, so no other app can trigger it. Logs under KonoDebugDelete. */
    private String lastDebugDelete = "";
    private void emitDebugDeleteRange() {
        String value = systemProperty("debug.kono.deleterange");
        if (value.isEmpty() || value.equals(lastDebugDelete)) return;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(?:(tagged)|(\\d+)-(\\d+))(:dry)?$").matcher(value);
        if (!m.matches()) { Log.w("KonoDebugDelete", "bad value " + value); return; }
        boolean tagged = m.group(1) != null, dry = m.group(4) != null;
        long from = tagged ? 0 : Long.parseLong(m.group(2)), to = tagged ? 0 : Long.parseLong(m.group(3));
        if (!dry) lastDebugDelete = value;
        galleryExecutor.execute(() -> {
            try {
                long start = SystemClock.elapsedRealtime();
                java.util.List<JSObject> all = galleryStore.allItems();
                java.util.List<JSObject> hits = new java.util.ArrayList<>();
                for (JSObject item : all) {
                    long created = item.optLong("createdAt", 0);
                    if (tagged ? item.optBoolean("testShot", false) : created >= from && created <= to) hits.add(item);
                }
                // Undeveloped (held) shots live only in the pending journal: drop those too, no developing first.
                java.util.List<KonoPendingCaptureStore.PendingCapture> pendingHits = new java.util.ArrayList<>();
                if (pendingCaptureStore != null) for (KonoPendingCaptureStore.PendingCapture capture : pendingCaptureStore.listRecoverable()) {
                    long created = capture.metadata.optLong("createdAt", 0);
                    boolean test = false;
                    try { test = capture.payload().optBoolean("testShot", false); } catch (Exception ignored) { }
                    if (tagged ? test : created >= from && created <= to) pendingHits.add(capture);
                }
                Log.i("KonoDebugDelete", (dry ? "dry run " : "deleting ") + hits.size() + " of " + all.size()
                    + (tagged ? " tagged" : " in range") + " + " + pendingHits.size() + " undeveloped");
                if (dry) return;
                for (KonoPendingCaptureStore.PendingCapture capture : pendingHits) pendingCaptureStore.discard(capture);
                if (!pendingHits.isEmpty()) getActivity().runOnUiThread(this::refreshDevelopmentHold);
                int deleted = 0, failed = 0;
                for (JSObject item : hits) {
                    try {
                        cloudSyncManager.queueDeletion(item);
                        if (galleryStore.delete(item.optString("fileUrl"))) deleted++; else failed++;
                    } catch (Exception error) { failed++; }
                }
                Log.i("KonoDebugDelete", "done deleted=" + deleted + " failed=" + failed + " left=" + galleryStore.allItems().size()
                    + " in " + (SystemClock.elapsedRealtime() - start) + " ms");
                notifyListeners("nativeGalleryBulkDeleted", new JSObject().put("deleted", deleted));
            } catch (Exception error) {
                Log.e("KonoDebugDelete", "failed", error);
            }
        });
    }

    /** Live viewfinder look (colour only). {enabled:false} clears it. Built off the UI thread; drawing is GPU-only. */
    @PluginMethod public void setPreviewLook(PluginCall call) {
        if (!KonoPreviewLook.supported() || cameraController == null) { call.resolve(new JSObject().put("supported", false)); return; }
        if (!call.getBoolean("enabled", true) || "off".equals(systemProperty("debug.kono.previewlook"))) {
            cameraController.setPreviewLook(null);
            call.resolve(new JSObject().put("supported", true).put("enabled", false));
            return;
        }
        previewLookExecutor.execute(() -> {
            try {
                byte[] lut = decodeBase64(call.getString("lutBase64"));
                if (lut == null) throw new IllegalArgumentException("Missing LUT");
                Object effect = KonoPreviewLook.effect(lut, call.getFloat("intensity", 1f),
                    call.getObject("effects", new JSObject()), call.getObject("filter", new JSObject()));
                cameraController.setPreviewLook(effect);
                Log.i("KonoPreviewLook", "look on: " + call.getObject("filter", new JSObject()).optString("name", "?")
                    + " intensity " + call.getFloat("intensity", 1f));
                call.resolve(new JSObject().put("supported", true).put("enabled", true));
            } catch (Exception error) {
                Log.w("KonoPreviewLook", "look preview failed", error);
                cameraController.setPreviewLook(null);
                call.reject(error.getMessage(), error);
            }
        });
    }

    // ---- One-off RAW recolour (adb) --------------------------------------------------------------------
    // RAW photos developed before the fitting fix came out ~14% less colourful. The DNGs are gone, so the developed
    // RAW original is corrected (re-fitted to its JPEG twin when one exists, else a correction learned from J+R
    // pairs), then the photo is re-rendered with its saved recipe and swapped in the gallery and in Photos.
    // Job: Android/data/com.konocam.app/files/RawRecolor/job.json {"items":[{"id","twinId"?}]} + pooled.lut,
    // started with `setprop debug.kono.recolor run:<nonce>` and an app resume. Backups: RawRecolor/backup/<id>/.
    private String lastRecolorNonce = "";

    private File recolorDir() { return new File(getContext().getExternalFilesDir(null), "RawRecolor"); }

    private void emitRawRecolorJob() {
        String value = systemProperty("debug.kono.recolor");
        if (!value.startsWith("run:") || value.equals(lastRecolorNonce)) return;
        lastRecolorNonce = value;
        try {
            JSObject job = new JSObject(new String(readFile(new File(recolorDir(), "job.json")), java.nio.charset.StandardCharsets.UTF_8));
            Log.i("KonoRecolor", "job with " + job.getJSONArray("items").length() + " photos");
            notifyListeners("nativeRawRecolorJob", job, true);
        } catch (Exception error) {
            Log.e("KonoRecolor", "job unreadable", error);
        }
    }

    private JSObject galleryItemById(String id) {
        for (JSObject item : galleryStore.allItems()) if (id.equals(item.optString("id"))) return item;
        return null;
    }

    /** Recipe and sizes for one photo, and whether it can be recoloured (RAW original, known framing). */
    @PluginMethod public void rawRecolorInfo(PluginCall call) {
        previewLookExecutor.execute(() -> {
            try {
                JSObject item = galleryItemById(call.getString("id", ""));
                if (item == null) throw new IOException("No such photo");
                File finalFile = galleryStore.requireGalleryFile(item.optString("fileUrl"));
                File original = galleryStore.requireGalleryFile(item.optString("originalFileUrl"));
                if (original.equals(finalFile)) throw new IOException("Photo has no separate original");
                File backup = new File(new File(recolorDir(), "backup/" + item.optString("id")), "original.jpg");
                File source = backup.isFile() ? backup : original;
                String software = new androidx.exifinterface.media.ExifInterface(source).getAttribute(androidx.exifinterface.media.ExifInterface.TAG_SOFTWARE);
                if (!"KONO CAM RAW".equals(software)) throw new IOException("Not a developed RAW (" + software + ")");
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeFile(source.getPath(), o);
                android.graphics.BitmapFactory.Options f = new android.graphics.BitmapFactory.Options();
                f.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeFile(finalFile.getPath(), f);
                call.resolve(new JSObject().put("item", item).put("originalWidth", o.outWidth).put("originalHeight", o.outHeight)
                    .put("finalWidth", f.outWidth).put("finalHeight", f.outHeight));
            } catch (Exception error) {
                call.reject(error.getMessage(), error);
            }
        });
    }

    /** Backs up, corrects the RAW original, re-renders with the given look payload, swaps gallery + Photos. */
    @PluginMethod public void recolorRawGalleryItem(PluginCall call) {
        processingExecutor.execute(() -> {
            long started = now();
            android.graphics.Bitmap picture = null;
            try {
                String id = call.getString("id", "");
                JSObject item = galleryItemById(id);
                if (item == null) throw new IOException("No such photo");
                File finalFile = galleryStore.requireGalleryFile(item.optString("fileUrl"));
                File original = galleryStore.requireGalleryFile(item.optString("originalFileUrl"));
                File backupDir = new File(recolorDir(), "backup/" + id);
                File backupOriginal = new File(backupDir, "original.jpg"), backupFinal = new File(backupDir, "final.jpg");
                if (!backupOriginal.isFile()) {
                    if (!backupDir.isDirectory() && !backupDir.mkdirs()) throw new IOException("No backup folder");
                    java.nio.file.Files.copy(original.toPath(), backupOriginal.toPath());
                    java.nio.file.Files.copy(finalFile.toPath(), backupFinal.toPath());
                }
                picture = KonoRawDeveloper.decode(backupOriginal, 0);
                float[] lut;
                String twinId = call.getString("twinId", "");
                String method;
                JSObject twin = twinId.isEmpty() ? null : galleryItemById(twinId);
                if (twin != null) {
                    android.graphics.Bitmap reference = KonoRawDeveloper.decode(galleryStore.requireGalleryFile(twin.optString("originalFileUrl")), 256);
                    android.graphics.Bitmap thumb = KonoRawDeveloper.areaScale(picture, reference.getWidth(), reference.getHeight());
                    lut = KonoRawDeveloper.fitLut(thumb, reference);
                    thumb.recycle(); reference.recycle();
                    method = "twin";
                } else {
                    byte[] raw = readFile(new File(recolorDir(), "pooled.lut"));
                    java.nio.FloatBuffer floats = java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
                    lut = new float[floats.remaining()];
                    floats.get(lut);
                    if (lut.length != 33 * 33 * 33 * 3) throw new IOException("Bad pooled LUT");
                    method = "pooled";
                }
                KonoRawDeveloper.applyLut(picture, lut);
                File temp = new File(original.getPath() + ".recolor.tmp");
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(temp)) {
                    if (!picture.compress(android.graphics.Bitmap.CompressFormat.JPEG, 98, out)) throw new IOException("Encode failed");
                }
                picture.recycle(); picture = null;
                KonoRawDeveloper.copyExif(backupOriginal, temp);
                if (!temp.renameTo(original)) { temp.delete(); throw new IOException("Could not replace original"); }
                byte[] input = readFile(original);
                byte[] look = decodeBase64(call.getString("lutBase64"));
                KonoImageProcessor.Result result = processPayload(call.getData(), input, look, true);
                galleryStore.replace(item.optString("fileUrl"), item.optString("originalFileUrl"), result.data,
                    item.optString("filename"), item.optString("cameraName"), new JSObject().put("rawRecolored", method), result.transparentData);
                boolean photos = false;
                try { photos = canExportToSharedGallery() && galleryStore.overwriteInPhotos(item.optString("fileUrl")); }
                catch (Exception error) { Log.w("KonoRecolor", "Photos copy not updated for " + id, error); }
                Log.i("KonoRecolor", "recoloured " + item.optString("filename") + " (" + method + ", photos " + photos + ") in " + (now() - started) + " ms");
                call.resolve(new JSObject().put("method", method).put("photos", photos));
            } catch (Exception error) {
                Log.w("KonoRecolor", "failed " + call.getString("id"), error);
                call.reject(error.getMessage(), error);
            } finally {
                if (picture != null) picture.recycle();
            }
        });
    }

    @PluginMethod public void debugLog(PluginCall call) {
        android.util.Log.i(call.getString("tag", "KonoDebug"), call.getString("message", ""));
        call.resolve();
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
        sdReadExecutor.shutdownNow();
        thumbnailExecutor.shutdownNow();
    }

    private static void beginAsyncTrace(String name, int cookie) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Trace.beginAsyncSection(name, cookie);
    }

    private static void endAsyncTrace(String name, int cookie) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Trace.endAsyncSection(name, cookie);
    }
}

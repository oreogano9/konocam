import { readFileSync } from "node:fs";

const appSource = readFileSync(new URL("../web/app.js", import.meta.url), "utf8");
const stylesSource = readFileSync(new URL("../web/styles.css", import.meta.url), "utf8");
const cloudSettingsSource = readFileSync(new URL("../web/cloudSettings.js", import.meta.url), "utf8");
const quickCameraSettingsSource = readFileSync(new URL("../web/quickCameraSettings.js", import.meta.url), "utf8");
const androidCloudPolicySource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoCloudUpdatePolicy.java", import.meta.url),
  "utf8",
);
const androidLaunchPolicySource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoLaunchIntentPolicy.java", import.meta.url),
  "utf8",
);
const nativeSource = readFileSync(new URL("../ios/App/App/AppDelegate.swift", import.meta.url), "utf8");
const androidNativeSource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java", import.meta.url),
  "utf8",
);
const androidCameraSource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoCameraController.java", import.meta.url),
  "utf8",
);
const androidGpuSource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoGpuProcessor.java", import.meta.url),
  "utf8",
);
const androidMovingSource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoMovingCapture.java", import.meta.url),
  "utf8",
);
const androidMainActivitySource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/MainActivity.java", import.meta.url),
  "utf8",
);
const androidHardwareShutterGateSource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoHardwareShutterGate.java", import.meta.url),
  "utf8",
);
const androidLevelGuideMathSource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoLevelGuide.java", import.meta.url),
  "utf8",
);
const androidGallerySource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoGalleryStore.java", import.meta.url),
  "utf8",
);
const androidPendingCaptureSource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoPendingCaptureStore.java", import.meta.url),
  "utf8",
);
const androidCloudSyncSource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoCloudSyncManager.java", import.meta.url),
  "utf8",
);
const androidImageProcessorSource = readFileSync(
  new URL("../android/app/src/main/java/com/konocam/app/KonoImageProcessor.java", import.meta.url),
  "utf8",
);
const androidBuildSource = readFileSync(new URL("../android/app/build.gradle", import.meta.url), "utf8");
const androidProguardSource = readFileSync(new URL("../android/app/proguard-rules.pro", import.meta.url), "utf8");
const androidAssetPreparationSource = readFileSync(new URL("./prepare-android-assets.mjs", import.meta.url), "utf8");
const androidBenchmarkSource = readFileSync(
  new URL("../android/benchmark/src/main/java/com/konocam/app/benchmark/KonoMacrobenchmark.java", import.meta.url),
  "utf8",
);
const androidManifestSource = readFileSync(
  new URL("../android/app/src/main/AndroidManifest.xml", import.meta.url),
  "utf8",
);

function sourceBetween(source, start, end) {
  const startIndex = source.indexOf(start);
  const endIndex = source.indexOf(end, startIndex + start.length);
  return startIndex >= 0 && endIndex > startIndex ? source.slice(startIndex, endIndex) : "";
}

const thumbnailErrorHandler = sourceBetween(
  appSource,
  "function handleGalleryImageError",
  "async function renderMoreGalleryItemsIfNeeded",
);
const trimMetadataWindow = sourceBetween(
  appSource,
  "function trimGalleryMetadataWindow",
  "function insertGalleryItemAtFront",
);
const nativeVideoEncoder = sourceBetween(
  nativeSource,
  "private func makeFilteredVideoFile",
  "private func makePixelBuffer",
);
const stopCameraSource = sourceBetween(appSource, "function stopCamera(options = {})", "function toggleCameraCropMode");
const androidPauseSource = sourceBetween(
  androidNativeSource,
  "protected void handleOnPause()",
  "protected void handleOnDestroy()",
);
const focusCaptureSource = sourceBetween(
  appSource,
  "async function captureWithTemporaryNativeFocus",
  "function handleShutterLongPressAction",
);
const iosLevelGuideSource = sourceBetween(
  nativeSource,
  "private func handleLevelMotion",
  "private func fireHaptic",
);
const androidLevelGuideSource = sourceBetween(
  androidNativeSource,
  "public void onSensorChanged",
  "public void onAccuracyChanged",
);
const androidStillBindingSource = sourceBetween(
  androidCameraSource,
  "private void bindStillUseCases()",
  "private void bindAnalysisUseCase()",
);
const androidAnalysisBindingSource = sourceBetween(
  androidCameraSource,
  "private void bindAnalysisUseCase()",
  "private void deliverAnalysisFrameIfRequested",
);

const checks = [
  {
    name: "Android accepted captures are journaled durably before processing",
    pass: /PendingCaptures/.test(androidPendingCaptureSource)
      && /output\.getFD\(\)\.sync\(\)/.test(androidPendingCaptureSource)
      && /new FileOutputStream\(capture\.rawFile, true\)[\s\S]*output\.getFD\(\)\.sync\(\)/.test(androidPendingCaptureSource)
      && /StandardCopyOption\.ATOMIC_MOVE/.test(androidPendingCaptureSource)
      && /pendingCaptureStore\.markCaptured\(pendingCapture\)[\s\S]*processingExecutor\.execute/.test(androidNativeSource)
      && /schedulePendingCaptureRecovery\(\)/.test(androidNativeSource)
      // Deferred development may push recovery later, never earlier than 2.5 s.
      && /postDelayed\(recoveryKick, Math\.max\(2500, developmentDelayMs\(\)\)\)/.test(androidNativeSource)
      && /processingExecutor\.execute\(this::recoverPendingCaptures\)/.test(androidNativeSource),
  },
  {
    name: "Android processing failure preserves the same captured raw instead of recapturing",
    pass: /savePendingCaptureRawFallback\(pendingCapture/.test(androidNativeSource)
      && /galleryStore\.write\([\s\S]*original,[\s\S]*original,/.test(androidNativeSource)
      && /failedNativeCapture/.test(appSource)
      && /Android will recover the original without taking another photo/.test(appSource),
  },
  {
    name: "Android GPU readback reuses the source bitmap in bounded chunks",
    pass: /readFramebufferIntoBitmap\(source, width, height\)/.test(androidGpuSource)
      && /rowsPerChunk/.test(androidGpuSource)
      && !/allocateDirect\(width \* height \* 4\)/.test(androidGpuSource)
      && /int rowsPerChunk = Math\.max\(1, Math\.min\(128/.test(androidImageProcessorSource)
      && !/new int\[width \* height\]/.test(androidImageProcessorSource)
      && /if \(gpuOutput != working\) working\.recycle\(\)/.test(androidImageProcessorSource),
  },
  {
    name: "Android EGL programs LUTs and same-size textures are reused",
    pass: /ensureInitialized\(\)/.test(androidGpuSource)
      && /if \(!lutLoaded \|\| nextLutHash != lutHash\)/.test(androidGpuSource)
      && /GLUtils\.texSubImage2D/.test(androidGpuSource)
      && /width != outputWidth \|\| height != outputHeight/.test(androidGpuSource)
      && /OVERLAY_FRAGMENT_SHADER/.test(androidGpuSource)
      && /int nextOutput = currentOutput == 2 \? 0 : 2/.test(androidGpuSource)
      && /gpuProcessor\.process\(working, lut, intensity, renderingEffects, film, grainSeed, prepared\.layers,\s*rainbowColor\)/.test(androidImageProcessorSource),
  },
  {
    name: "Android gallery paging uses a maintained in-memory index",
    pass: /private List<JSObject> itemIndex/.test(androidGallerySource)
      && /ensureIndex\(\)/.test(androidGallerySource)
      && /updateIndex\(item\)/.test(androidGallerySource)
      && /itemIndex\.removeIf/.test(androidGallerySource),
  },
  {
    name: "Android hidden gallery decoding and DOM work defer during capture",
    pass: /function shouldDeferHiddenGalleryVisualWork[\s\S]*cameraStarting[\s\S]*cameraCaptureInProgress[\s\S]*cameraSaveProcessing/.test(appSource)
      && /function preloadGalleryThumbnailImages[\s\S]*shouldDeferHiddenGalleryVisualWork\(\)/.test(appSource)
      && /function scheduleGalleryHiddenRender[\s\S]*getNativePlatform\(\) === "android"[\s\S]*gallery:hidden-render-deferred[\s\S]*window\.setTimeout\(run, 180\)/.test(appSource)
      && /GALLERY_ANDROID_BACKGROUND_PRELOAD_MAX = 12/.test(appSource)
      && /GALLERY_ANDROID_THUMBNAIL_LOADS = 4/.test(appSource)
      && /const concurrency = android \? 1 : 3/.test(appSource)
      && /new IntersectionObserver[\s\S]*rootMargin: "320px"/.test(appSource)
      && /function pumpGalleryThumbnailLoads[\s\S]*GALLERY_ANDROID_THUMBNAIL_LOADS/.test(appSource),
  },
  {
    name: "Android native camera overlay decode is cached and off the UI thread",
    pass: /loadedOverlayPath/.test(androidCameraSource)
      && /loadingOverlayPath/.test(androidCameraSource)
      && /if \(cleaned\.equals\(loadedOverlayPath\) \|\| cleaned\.equals\(loadingOverlayPath\)\) return/.test(androidCameraSource)
      && /callbackExecutor\.execute\(\(\) -> \{[\s\S]*BitmapFactory\.decodeStream/.test(androidCameraSource)
      && /previewGeometryUpdateScheduled/.test(androidCameraSource),
  },
  {
    // Stock frames are no longer disabled per camera; see docs/MCDONALD_DEFAULT_FRAME_FIX.md and test-mcdonald-default-frame.mjs.
    name: "no camera silently disables its stock frame",
    pass: /function isFrameDisabledCamera\(filter\) \{\s*if \(filter\?\.universalOverlay\) return false;\s*return false;\s*\}/.test(appSource)
      && /isFrameDisabledFilter\(int filterId\) \{\s*return false;\s*\}/.test(androidImageProcessorSource),
  },
  {
    name: "Android Back navigates inside KONO CAM instead of finishing the activity",
    pass: /OnBackPressedCallback/.test(androidMainActivitySource)
      && /dispatchInAppBack/.test(androidMainActivitySource)
      && /konoAndroidBack/.test(androidMainActivitySource)
      && /function handleInAppBack[\s\S]*closeGalleryItem\(\)[\s\S]*exitGallerySelectionMode\(\)[\s\S]*setCameraListOpen\(false\)[\s\S]*setFavoriteCameraDrawerOpen\(false\)[\s\S]*openCameraFromGallery/.test(appSource)
      && /addEventListener\("konoAndroidBack", handleInAppBack\)/.test(appSource),
  },
  {
    name: "Android background transitions stop CameraX sensors and cloud work",
    pass: /visibility-hidden[\s\S]*stopCamera\(\{ force: true, keepCameraMode: true, skipGalleryLoad: true \}\)/.test(appSource)
      && /pagehide[\s\S]*stopCamera\(\{ force: true, keepCameraMode: true, skipGalleryLoad: true \}\)/.test(appSource)
      && /postDelayed\(backgroundCameraStop, 500\)/.test(androidPauseSource)
      && /backgroundCameraStop[\s\S]*levelGuideRequested = false[\s\S]*cameraController\.stop/.test(androidNativeSource)
      && /cloudSyncManager\.setMode\(KonoCloudSyncManager\.MODE_CAMERA\)/.test(androidPauseSource),
  },
  {
    name: "Android camera startup cannot remain on a permanent black screen",
    pass: /APP_UI_REVEAL_TIMEOUT_MS = 4000/.test(appSource)
      && /NATIVE_CAMERA_START_TIMEOUT_MS = 6000/.test(appSource)
      && /function armAppUiRevealFallback[\s\S]*startup:ui-reveal-timeout[\s\S]*revealAppUi\(\)/.test(appSource)
      && /withTimeout\(nativeBridge\.startCamera[\s\S]*result\?\.cancelled \|\| result\?\.active === false/.test(appSource)
      && /state\.cameraStartupRetryCount < NATIVE_CAMERA_START_MAX_RETRIES/.test(appSource)
      && /function scheduleCameraStartupRetry[\s\S]*native-camera:start-retry/.test(appSource)
      && /nativeAppResumed[\s\S]*cameraActive/.test(androidNativeSource)
      && /nativeAppResumed[\s\S]*resetStaleNativeCameraState\("native-resume"\)/.test(appSource),
  },
  {
    name: "Android pre-ready hardware shutters use a bounded queue",
    pass: /ArrayDeque<PendingHardwareShutter> pendingHardwareShutters/.test(androidNativeSource)
      && /MAX_PRE_READY_SHUTTERS = 10/.test(androidNativeSource)
      && /while \(!pendingHardwareShutters\.isEmpty\(\)\)/.test(androidNativeSource),
  },
  {
    name: "Android Jelly red button emits one shutter per physical press",
    pass: /if \(recognizedShutterKey \|\| consumeZoomEvent\)/.test(androidMainActivitySource)
      && /PROGRAMMABLE_CROSS_SOURCE_WINDOW_MS = 1_200/.test(androidHardwareShutterGateSource)
      && /shutter-deduplicated/.test(androidNativeSource)
      && /hardwareShutterDeduplicatedCount/.test(androidNativeSource),
  },
  {
    // R8 is off deliberately until it stops miscompiling capture callbacks; this flags a silent re-enable or removal of that note.
    name: "Android release R8 opt-out stays documented while asset optimization and macrobenchmarks remain enabled",
    pass: /release \{\s*\/\/ R8 currently produces invalid capture-callback bytecode[^\n]*\n\s*minifyEnabled false/.test(androidBuildSource)
      && /cwebp/.test(androidAssetPreparationSource)
      && /coldStartupUntilNativeCameraReady/.test(androidBenchmarkSource)
      && /shutterUntilDurableAndProcessed/.test(androidBenchmarkSource)
      && /openAndScrollGallery/.test(androidBenchmarkSource),
  },
  {
    name: "Android release keeps Capacitor runtime plugin annotations",
    pass: /-keepattributes[^\n]*RuntimeVisibleAnnotations/.test(androidProguardSource)
      && /-keep @interface com\.getcapacitor\.annotation\.\*\*/.test(androidProguardSource)
      && /-keep @com\.getcapacitor\.annotation\.CapacitorPlugin class \*/.test(androidProguardSource)
      && /-keep class com\.konocam\.app\.KonoNativeBridgePlugin/.test(androidProguardSource),
  },
  {
    name: "Android cloud uploads are durable and run in camera mode only when allowed",
    pass: /MODE_CAMERA = "camera"/.test(androidCloudSyncSource)
      && /MODE_GALLERY = "gallery"/.test(androidCloudSyncSource)
      && /MODE_BACKGROUND = "background"/.test(androidCloudSyncSource)
      && /isAllowedMode\(String mode, SharedPreferences prefs\)[\s\S]*KonoCloudUpdatePolicy\.allowTransfers\(mode, prefs\.getBoolean\("allowCameraSync", true\)\)/.test(androidCloudSyncSource)
      && /return "gallery"\.equals\(mode\) \|\| \("camera"\.equals\(mode\) && allowCameraSync\)/.test(androidCloudPolicySource)
      && /if \(isStopped\(\) \|\| !isAllowedMode/.test(androidCloudSyncSource)
      && /client\.put\(manifestKey/.test(androidCloudSyncSource)
      && androidCloudSyncSource.indexOf("client.put(manifestKey") > androidCloudSyncSource.indexOf("client.put(recipeKey")
      && /output\.getFD\(\)\.sync\(\)/.test(androidCloudSyncSource)
      && /encryptSecret\(secret\)/.test(androidCloudSyncSource)
      && /encryptSecret\(sessionToken\)/.test(androidCloudSyncSource)
      && /putBoolean\("uploadActive", true\)/.test(androidCloudSyncSource)
      && /putInt\("uploadTotal", completed \+ queue\.length\)/.test(androidCloudSyncSource)
      && /backfillExistingPhotos\(context\)/.test(androidCloudSyncSource)
      && /CloudUploadReceipts/.test(androidCloudSyncSource)
      && /putInt\("uploadCompleted", completed\)/.test(androidCloudSyncSource)
      && /Uploading \$\{current\}\/\$\{total\} images/.test(cloudSettingsSource)
      && /startNativeCloudSyncProgressPolling/.test(cloudSettingsSource)
      && /stopNativeCloudSyncProgressPolling/.test(cloudSettingsSource)
      && /setNativeCloudSyncMode\("gallery"\)/.test(appSource)
      && /setNativeCloudSyncMode\("camera"\)/.test(appSource),
  },
  {
    name: "camera saves have count and byte backpressure before capture haptics",
    pass: /const MAX_CAMERA_SAVE_QUEUE_ITEMS = 6;[\s\S]*const MAX_CAMERA_SAVE_QUEUE_BYTES = 96 \* 1024 \* 1024;/.test(appSource)
      && /function requestCameraCapture[\s\S]*if \(isCameraSaveBackpressured\(\)\)[\s\S]*vibrateCapture\(\);/.test(appSource),
  },
  {
    name: "gallery storage failures retain and retry queued captures",
    pass: /job\.galleryRetryCount[\s\S]*state\.cameraSaveQueue\.unshift\(job\)[\s\S]*CAMERA_SAVE_RETRY_DELAY_MS/.test(appSource),
  },
  {
    name: "browser camera switching acquires replacement before stopping the old stream",
    pass: /replacementStream = await navigator\.mediaDevices\.getUserMedia[\s\S]*state\.cameraStream = replacementStream;[\s\S]*previousStream\?\.getTracks/.test(appSource)
      && /const switchToken = \+\+state\.cameraSwitchToken/.test(appSource),
  },
  {
    name: "camera swipe pointer events have one owner",
    pass: !/cameraShell\.addEventListener\("pointer(?:down|move|up|cancel)"/.test(appSource)
      && /workspace\.addEventListener\("pointerdown", handleCameraSwipeStart\)/.test(appSource),
  },
  {
    name: "transition-end gallery rendering waits for active captures",
    pass: /function scheduleGalleryTransitionEndRender[\s\S]*if \(state\.cameraCaptureInProgress\)[\s\S]*scheduleGalleryCaptureEndRender\(reason\)/.test(appSource),
  },
  {
    name: "thumbnail failures are non-destructive",
    pass: thumbnailErrorHandler.includes("Preview unavailable")
      && !thumbnailErrorHandler.includes("deleteGalleryItem")
      && !thumbnailErrorHandler.includes("removeGalleryItemFromState"),
  },
  {
    name: "native deletion must explicitly succeed before local state changes",
    pass: /if \(!result\?\.deleted\) \{[\s\S]*throw new Error\("Native gallery file was not deleted\."\)/.test(appSource),
  },
  {
    name: "masonry gallery avoids invalid uniform-row virtualization and silent trimming",
    pass: /function shouldVirtualizeGallery[\s\S]*return false;/.test(appSource)
      && !trimMetadataWindow.includes("splice("),
  },
  {
    name: "mobile gallery owns a stable fixed scroll surface",
    pass: /body\.mobile-gallery-active \.mobile-gallery \{[\s\S]*height: 100svh;[\s\S]*overflow-y: auto;[\s\S]*position: fixed;/.test(stylesSource),
  },
  {
    // Full-screen viewer: media shrinks into the flexible stage row, so controls stay on short screens without scrolling.
    name: "gallery viewer fits media above its controls on short screens",
    pass: /\.gallery-viewer \{[^}]*grid-template-rows: minmax\(0, 1fr\) auto;[^}]*inset: 0;[^}]*position: fixed;/.test(stylesSource)
      && /\.gallery-viewer__stage \{[^}]*height: 100%;[^}]*min-height: 0;/.test(stylesSource)
      && /\.gallery-viewer img,\s*\.gallery-viewer video \{[^}]*height: 100%;[^}]*min-height: 0;[^}]*max-height: 100%;[^}]*object-fit: contain;/.test(stylesSource),
  },
  {
    name: "native camera operations are mutually exclusive",
    ios: true,
    pass: /private enum CameraOperation: Equatable/.test(nativeSource)
      && /private func beginCameraOperation/.test(nativeSource)
      && /guard self\.beginCameraOperation\(\.stackCapture\)/.test(nativeSource),
  },
  {
    name: "native stop requests wait for active capture completion",
    ios: true,
    pass: /private var pendingCameraStopCalls: \[CAPPluginCall\]/.test(nativeSource)
      && /private func performPendingCameraStopIfNeeded/.test(nativeSource)
      && /self\.pendingCameraStopCalls\.append\(call\)/.test(nativeSource),
  },
  {
    name: "lifecycle-forced camera stops still wait for an active photo",
    pass: /if \(state\.cameraCaptureInProgress \|\| \(state\.cameraPendingCaptureCount > 0 && !options\.force\)\) \{[\s\S]*state\.pendingCameraStopOptions/.test(stopCameraSource)
      && !/cameraCaptureInProgress && !options\.force/.test(stopCameraSource),
  },
  {
    name: "Android pause relies on CameraX lifecycle instead of cancelling capture",
    pass: /stopLevelGuideInternal\(\);/.test(androidPauseSource)
      && !/cameraController\.stop/.test(androidPauseSource),
  },
  {
    name: "Android photo resolution is bounded by native memory class",
    pass: /photoMaxSideForMemoryClass/.test(androidCameraSource)
      && /memoryClassMb <= 192\) return 2200/.test(androidCameraSource)
      && /memoryClassMb <= 256\) return 2800/.test(androidCameraSource)
      && /getNativePlatform\(\) === "android"[\s\S]*state\.nativePhotoMaxSide/.test(appSource),
  },
  {
    name: "Android offscreen processing avoids a full-size default GPU surface",
    pass: /EGL14\.EGL_WIDTH, 1, EGL14\.EGL_HEIGHT, 1/.test(androidGpuSource),
  },
  {
    name: "Android live preview stays portrait while photo capture follows the device",
    pass: /PREVIEW_ROTATION = Surface\.ROTATION_0/.test(androidCameraSource)
      && /new Preview\.Builder\(\)\.setTargetRotation\(PREVIEW_ROTATION\)/.test(androidCameraSource)
      && /capture\.setTargetRotation\(captureRotation\)/.test(androidCameraSource)
      && !/if \(preview != null\) preview\.setTargetRotation\(captureRotation\)/.test(androidCameraSource),
  },
  {
    name: "Android camera overlays preserve their source aspect ratio",
    pass: /overlayView\.setScaleType\(ImageView\.ScaleType\.FIT_CENTER\)/.test(androidCameraSource)
      && /new CameraCornerMaskView\(activity\)/.test(androidCameraSource)
      && !/body\.android-platform\.camera-mode-active \.camera-device-frame \{[\s\S]*?aspect-ratio: auto;/.test(stylesSource),
  },
  {
    name: "Android shared-gallery export failure preserves the local capture",
    pass: /JSObject item = galleryStore\.write[\s\S]*try \{[\s\S]*exportToPhotosIfAllowed[\s\S]*catch \(Exception exportError\)[\s\S]*call\.resolve/.test(androidNativeSource),
  },
  {
    name: "Android native resume always restores the shooting surface",
    pass: /protected void handleOnResume\(\)[\s\S]*notifyListeners\("nativeAppResumed"/.test(androidNativeSource)
      && /addListener\?\.\("nativeAppResumed"[\s\S]*prepareCameraModeForLifecycle\("native-resume"\)[\s\S]*restoreCameraModeFromLifecycle\("native-resume"\)/.test(appSource)
      && /function prepareCameraModeForLifecycle[\s\S]*closeGalleryItem\(\)[\s\S]*state\.gallerySelectionMode = false/.test(appSource),
  },
  {
    name: "Android Jelly quick shot waits for a ready camera without changing normal launch",
    pass: /android:name="\.QuickShot"[\s\S]*android:targetActivity="\.MainActivity"/.test(androidManifestSource)
      && /KEYCODE_CAMERA[\s\S]*KEYCODE_PROG_RED/.test(androidMainActivitySource)
      && /endsWith\("\.QuickShot"\)[\s\S]*deliverLaunchIntentWhenReady\(intent, quickShotAlias, jellyProgrammableButton, trigger, 0\)/.test(androidMainActivitySource)
      && /HARDWARE_SHUTTER_REQUEST_TTL_MS = 15_000[\s\S]*drainPendingHardwareShutter/.test(androidNativeSource),
  },
  {
    name: "Jelly normal-app programmable intent only shoots after camera readiness",
    pass: /isJellyProgrammableButtonIntent\(intent\)/.test(androidMainActivitySource)
      && /FLAG_ACTIVITY_NEW_TASK \| Intent\.FLAG_ACTIVITY_CLEAR_TOP/.test(androidMainActivitySource)
      && /action == null \|\| action\.isBlank\(\)/.test(androidLaunchPolicySource)
      && /jellyProgrammableButton \? "jellyProgrammableButtonIntent" : "normalLaunch"/.test(androidMainActivitySource)
      && /cameraReady = plugin\.isHardwareShutterReady\(\)/.test(androidMainActivitySource)
      && /if \(shouldCapture\) plugin\.requestHardwareShutter\(trigger\)/.test(androidMainActivitySource),
  },
  {
    name: "Android hardware shutter diagnostics trace launch key native and JS capture stages",
    pass: /recordHardwareKeyEvent\(event, recognizedShutterKey, shutterRequested, recognizedZoomKey, zoomRequested\)/.test(androidMainActivitySource)
      && /recordLaunchIntent\(intent, quickShotAlias, cameraReady, shouldCapture, trigger\)/.test(androidMainActivitySource)
      && /\.put\("captureRequested", captureRequested\)/.test(androidNativeSource)
      && /public void getHardwareShutterDebug\(PluginCall call\)/.test(androidNativeSource)
      && /"keyName", KeyEvent\.keyCodeToString/.test(androidNativeSource)
      && /addListener\?\.\("hardwareShutterDebug"/.test(appSource)
      && /hardware-shutter:capture-request/.test(appSource)
      && /JS_CAPTURE=\$\{result\.accepted \? "ACCEPTED" : "REJECTED"\}/.test(appSource),
  },
  {
    name: "Android programmable red button shares the on-screen shutter long-press action",
    pass: /requestHardwareShutterGesture\("programmableKey", "down"\)/.test(androidMainActivitySource)
      && /requestHardwareShutterGesture\("programmableKey", event\.isCanceled\(\) \? "cancel" : "up"\)/.test(androidMainActivitySource)
      && /notifyListeners\("hardwareShutter", event\)/.test(androidNativeSource)
      && /phase === "down"[\s\S]*beginHardwareShutterLongPress/.test(appSource)
      && /phase === "up"[\s\S]*endHardwareShutterLongPress/.test(appSource)
      && /beginHardwareShutterLongPress[\s\S]*SHUTTER_LONG_PRESS_MS[\s\S]*handleShutterLongPressAction\(\)/.test(appSource)
      && /endHardwareShutterLongPress[\s\S]*stopNativeVideoRecording\("hardware-release"\)/.test(appSource),
  },
  {
    name: "Android volume up cycles shared zoom modes without changing media volume",
    pass: /recognizedZoomKey = keyCode == KeyEvent\.KEYCODE_VOLUME_UP/.test(androidMainActivitySource)
      && /plugin\.requestHardwareZoom\("volumeUp"\)/.test(androidMainActivitySource)
      && /recognizedShutterKey \|\| consumeZoomEvent/.test(androidMainActivitySource)
      && /notifyListeners\("hardwareZoom"/.test(androidNativeSource)
      && /addListener\?\.\("hardwareZoom"[\s\S]*toggleCameraCropMode/.test(appSource)
      && /const CAMERA_CROP_MODES = CAMERA_ZOOM_MODES;/.test(appSource)
      && /export const CAMERA_ZOOM_MODES = \[[\s\S]*label:'28'[\s\S]*label:'35'[\s\S]*label:'50'/.test(quickCameraSettingsSource),
  },
  {
    name: "Android out-of-focus uses manual lens distance and restores autofocus",
    pass: /LENS_INFO_MINIMUM_FOCUS_DISTANCE/.test(androidCameraSource)
      && /CONTROL_AF_MODE_OFF/.test(androidCameraSource)
      && /LENS_FOCUS_DISTANCE/.test(androidCameraSource)
      && /void resetFocus\(\)[\s\S]*focusLockDiopters = -1f;[\s\S]*applyCamera2Options\(\)[\s\S]*cancelFocusAndMetering/.test(androidCameraSource)
      && /cameraController\.resetFocus\(\)/.test(androidNativeSource),
  },
  {
    name: "level haptics accelerate near portrait-or-landscape level and survive activity pauses",
    pass: /event\.values\[2\]/.test(androidLevelGuideSource)
      && /Math\.hypot\(filteredX, filteredY\)/.test(androidLevelGuideMathSource)
      && /MIN_SCREEN_GRAVITY_RATIO = 0\.55f/.test(androidLevelGuideMathSource)
      && /ACTIVE_RATIO = 0\.12f/.test(androidLevelGuideMathSource)
      && /SLOW_INTERVAL_MS = 560/.test(androidLevelGuideMathSource)
      && /FAST_INTERVAL_MS = 105/.test(androidLevelGuideMathSource)
      && /vibrateLevelTick\(\)/.test(androidNativeSource)
      && /levelGuideRequested[\s\S]*registerLevelGuideListener\(\)/.test(androidPauseSource),
  },
  {
    name: "iOS level haptics use screen-plane gravity only",
    ios: true,
    pass: /horizonRatio = min\(abs\(gravity\.x\), abs\(gravity\.y\)\)/.test(iosLevelGuideSource)
      && !/gravity\.z|forwardRatio|forwardAligned/.test(iosLevelGuideSource),
  },
  {
    name: "Android GIF uses on-demand bounded CameraX analysis frames",
    pass: /new ImageAnalysis\.Builder\(\)[\s\S]*new Size\(1280, 720\)[\s\S]*STRATEGY_KEEP_ONLY_LATEST[\s\S]*OUTPUT_IMAGE_FORMAT_RGBA_8888/.test(androidAnalysisBindingSource)
      && /bindToLifecycle\([^;]*analysis\)/.test(androidAnalysisBindingSource)
      && /bindToLifecycle\([^;]*preview, imageCapture\)/.test(androidStillBindingSource)
      && !/bindToLifecycle\([^;]*preview, imageCapture, imageAnalysis\)/.test(androidStillBindingSource)
      && /void releaseAnalysisUseCase\(\)[\s\S]*cameraProvider\.unbind\(analysis\)/.test(androidCameraSource)
      && /pendingAnalysisFrame/.test(androidCameraSource)
      && /image\.toBitmap\(\)/.test(androidCameraSource)
      && /image\.close\(\)/.test(androidCameraSource),
  },
  {
    name: "Android video records natively before applying effects at fixed 30 FPS",
    pass: /androidx\.camera:camera-video:1\.6\.1/.test(androidBuildSource)
      && /new Recorder\.Builder\(\)[\s\S]*Quality\.FHD/.test(androidCameraSource)
      && /bindToLifecycle\([^;]*preview, videoCapture\)/.test(androidCameraSource)
      // Pausable clips have no time limit; free storage minus a 128 MB reserve bounds them instead.
      && /new FileOutputOptions\.Builder\(output\)\s*\.setFileSizeLimit\(Math\.max\(1,output\.getParentFile\(\)\.getUsableSpace\(\)-128L\*1024\*1024\)\)/.test(androidCameraSource)
      && /prepareRecording\(activity,\s*options\)/.test(androidCameraSource)
      && /VideoRecordEvent\.Finalize/.test(androidCameraSource)
      && /cameraController\.startVideoRecording/.test(androidNativeSource)
      && /cameraController\.stopVideoRecording/.test(androidNativeSource)
      && /videoDeveloper\.ready\(/.test(androidNativeSource)
      && !/activeVideoSession|movingCapture\.startVideo/.test(androidNativeSource)
      && /MediaMetadataRetriever/.test(androidMovingSource)
      && /getFrameAtIndex/.test(androidMovingSource)
      && /processor\.processBitmap/.test(androidMovingSource)
      && /outputIndex \* 1_000_000L \/ fps/.test(androidMovingSource)
      && /Math\.min\(30, fps\)/.test(androidMovingSource)
      && !/class VideoSession/.test(androidMovingSource)
      && /VIDEO_CAPTURE_FPS = 30/.test(appSource)
      && /VIDEO_CAPTURE_MAX_SIDE = 1920/.test(appSource),
  },
  {
    name: "Android visual shutter feedback follows sensor capture start and uses ZSL when supported",
    pass: /CAPTURE_MODE_ZERO_SHUTTER_LAG/.test(androidCameraSource)
      && /onCaptureStarted\(\)\s*\{[^}]*captureStartedFeedback\.accept\(capturedAt\);\s*pulseCaptureFeedback\(null\);/.test(androidCameraSource)
      && /pulseCaptureFeedback\(Runnable synchronizedFeedback\)[\s\S]*captureFeedbackView\.setAlpha\(1f\)/.test(androidCameraSource)
      && !/onImageSaved\([^)]*\)\s*\{\s*pulseCaptureFeedback/.test(androidCameraSource)
      && /captureFeedbackView\.setBackgroundColor\(Color\.BLACK\)/.test(androidCameraSource)
      && /emitNativeExposureFeedback\("photo-stack", captureRequestedAt\)/.test(androidNativeSource)
      && /requestToExposureMs/.test(androidNativeSource)
      && /emitNativeExposureFeedback[\s\S]*vibrate\("heavy"\)/.test(androidNativeSource)
      && /emitNativeCaptureSaved\(captureMs, "photo-stack"\)/.test(androidNativeSource)
      && /notifyListeners\("nativePhotoCaptured"/.test(androidNativeSource)
      && /function vibrateStillCaptureRequest[\s\S]*getNativePlatform\(\) === "android"/.test(appSource)
      && /addListener\?\.\("nativePhotoCaptured"/.test(appSource),
  },
  {
    name: "focus long press takes one shot and restores autofocus",
    pass: /lockNativeFocus\(distance\)/.test(focusCaptureSource)
      && /FOCUS_CAPTURE_SETTLE_MS/.test(focusCaptureSource)
      && /requestCameraCapture\(\{ source: "focus-long-press" \}\)/.test(focusCaptureSource)
      && /if \(!accepted\)[\s\S]*resetNativeFocus\(\)/.test(focusCaptureSource)
      && /@PluginMethod[\s\S]*public void resetFocus\(PluginCall call\)/.test(androidNativeSource),
  },
  {
    name: "iOS focus long press registers reset and maps lens distances",
    ios: true,
    pass: /CAPPluginMethod\(name: "resetFocus"/.test(nativeSource)
      && /normalizedDistance == "far" \? 0\.0 : 1\.0/.test(nativeSource),
  },
  {
    name: "Android GIF and filtered video stay bounded and avoid Spektra",
    pass: /MAX_GIF_FRAMES = 60/.test(androidMovingSource)
      && /MAX_VIDEO_DURATION_MS = 30_000/.test(androidMovingSource)
      && /processor\.processBitmap/.test(androidMovingSource)
      && /MediaCodec\.createEncoderByType/.test(androidMovingSource)
      && /MediaMuxer/.test(androidMovingSource)
      && !/spektra/i.test(androidNativeSource)
      && !/Spektra/.test(androidMovingSource),
  },
  {
    name: "Android gallery preserves photo GIF video and GIF loop variants",
    pass: /"photo"\.equals\(mediaType\)[\s\S]*"gif"\.equals\(mediaType\)[\s\S]*"video"\.equals\(mediaType\)/.test(androidGallerySource)
      && /attachGifVariants/.test(androidGallerySource)
      && /setGifBoomerang/.test(androidGallerySource)
      && /name\.startsWith\(id \+ "-"\)/.test(androidGallerySource),
  },
  {
    name: "native video capture is bounded and timestamp-aware",
    ios: true,
    pass: /maximumVideoDuration/.test(nativeSource)
      && /maximumVideoFrames/.test(nativeSource)
      && /maximumVideoBytes/.test(nativeSource)
      && /presentationTimes: \[TimeInterval\]/.test(nativeSource)
      && /private func makeFilteredVideoFile/.test(nativeSource)
      && /try autoreleasepool/.test(nativeSource)
      && !/var renderedFrames: \[CGImage\]/.test(nativeVideoEncoder),
  },
  {
    name: "native gallery IDs preserve full UUIDs and deletion reports real results",
    ios: true,
    pass: /UUID\(uuidString: prefix\)/.test(nativeSource)
      && /private func deleteNativeGalleryFiles\(for fileURL: URL\) throws -> Bool/.test(nativeSource)
      && /call\.resolve\(\["deleted": deleted\]\)/.test(nativeSource),
  },
];

// The Android pipeline skips iOS AppDelegate invariants; this branch does not carry current iOS code.
const androidOnly = process.argv.includes("--android-only");
const activeChecks = androidOnly ? checks.filter((check) => !check.ios) : checks;
const failures = activeChecks.filter((check) => !check.pass);
if (failures.length) {
  console.error("Stability hardening invariant check failed:");
  for (const failure of failures) {
    console.error(`- ${failure.name}`);
  }
  process.exit(1);
}

console.log(`Stability hardening invariants ok (${activeChecks.length} checks${androidOnly ? ", iOS skipped" : ""}).`);

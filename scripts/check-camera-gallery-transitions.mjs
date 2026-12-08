import { readFileSync } from "node:fs";

const appSource = readFileSync(new URL("../web/app.js", import.meta.url), "utf8");
const stylesSource = readFileSync(new URL("../web/styles.css", import.meta.url), "utf8");
const shellSource = readFileSync(new URL("../web/adaptiveShell.js", import.meta.url), "utf8");
const shellStyles = readFileSync(new URL("../web/adaptiveShell.css", import.meta.url), "utf8");
const cameraSource = readFileSync(new URL("../android/app/src/main/java/com/konocam/app/KonoCameraController.java", import.meta.url), "utf8");
const bridgeSource = readFileSync(new URL("../android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java", import.meta.url), "utf8");
const processorSource = readFileSync(new URL("../android/app/src/main/java/com/konocam/app/KonoImageProcessor.java", import.meta.url), "utf8");
const preferencesSource = readFileSync(new URL("../web/preferences.js", import.meta.url), "utf8");

const checks = [
  {
    name: "full resolution is off unless the user turns it on",
    source: () => preferencesSource,
    pattern: /readStoredFullResolution\(\) \{ return readBoolean\(FULL_RESOLUTION_STORAGE_KEY, false\); \}/,
  },
  {
    name: "full resolution lifts every develop-size cap",
    pattern: /function getCameraSaveMaxSide\(job = null\) \{\s*if \(job\?\.fullResolution \?\? state\.fullResolution\) return FULL_RESOLUTION_MAX_SIDE;/,
  },
  {
    name: "full resolution lifts the heavy-frame and simple-stack caps",
    pattern: /isComplexNomoLayoutCamera\(filter\) && !state\.fullResolution[\s\S]*getScaledCaptureOutputSize\(state\.fullResolution \? FULL_RESOLUTION_MAX_SIDE : HEAVY_CAMERA_SAVE_MAX_SIDE\)/,
  },
  {
    name: "a full-resolution develop that runs out of memory is redone at 12 MP",
    source: () => bridgeSource,
    pattern: /catch \(OutOfMemoryError outOfMemory\)[\s\S]*FULL_RESOLUTION_FALLBACK_SIDE[\s\S]*result\.reducedFromFullResolution = true;/,
  },
  {
    name: "a 12 MP fallback is recorded on the photo",
    source: () => bridgeSource,
    pattern: /if \(result\.reducedFromFullResolution\) extras\.put\("reducedFromFullResolution", true\);/,
  },
  {
    name: "the see-through frame PNG stays at 12 MP",
    source: () => processorSource,
    pattern: /FRAME_PNG_MAX_SIDE = 4032;[\s\S]*longest <= FRAME_PNG_MAX_SIDE\) return encodeFramePngAtSize/,
  },
  {
    name: "a finished gallery swipe slides on from the drag position (no snap-back fling)",
    pattern: /if\(route==='gallery'\)\{\s*\/\/[^\n]*\n[^\n]*\n\s*openGalleryFromCamera\(\{reason:'camera-swipe'\}\);\s*if\(!state\.cameraGalleryTransitioning&&!state\.cameraGalleryDeferred\)resetCameraBrowserGesture\(\);/,
  },
  {
    name: "gallery re-renders reuse cards whose photo already shows",
    // Pending tiles are kept too (with their in-flight load); only broken ones are rebuilt.
    pattern: /const showingImage = previousImage\?\.complete && previousImage\.naturalWidth > 0;[\s\S]*previous\?\.__konoCardSignature === signature && \(showingImage \|\| pendingImage \|\| previous\.querySelector\("\.mobile-gallery__developing-preview"\)\)[\s\S]*fragment\.append\(previous\)/,
  },
  {
    name: "gallery object URLs are revoked only after the new grid is in place",
    pattern: /galleryGrid\.replaceChildren\(fragment\);[\s\S]{0,400}?mobileGallery\.scrollTop = savedScroll\.top;[\s\S]{0,200}?pruneGalleryThumbnailLoads\(\);\s*for \(const url of previousObjectUrls\)/,
  },
  {
    name: "camera/gallery keep-warm constant exists",
    pattern: /const CAMERA_GALLERY_KEEP_WARM_MS = \d+;/,
  },
  {
    name: "camera stays warm long enough for a quick look at the gallery",
    pattern: /const CAMERA_GALLERY_KEEP_WARM_MS = (?:[2-9]\d{4}|\d{6,});/,
  },
  {
    name: "Android Back returns to a warm camera instead of ignoring it",
    pattern: /\(state\.cameraActive && state\.cameraGalleryDeferred\) \|\| \(!state\.cameraActive && !state\.cameraStarting && !state\.cameraStopping\)\) \{\s*openCameraFromGallery\(\{ reason: "android-back-gallery" \}\);/,
  },
  {
    name: "a rotated gallery releases the warm camera to the cold path",
    pattern: /const rotated = window\.innerWidth > window\.innerHeight;[\s\S]*performance\.now\(\) < warmUntil/,
  },
  {
    name: "viewfinder still slides with the camera body (no per-frame native chase)",
    pattern: /function animateNativePreviewOffsetTo\([\s\S]*if \(state\.previewSnapshot && state\.nativeCameraActive\) \{\s*settleNativePreviewUnderSnapshot\(targetY, durationMs\);/,
  },
  {
    name: "covered live preview is not sent drag offsets while the still is shown",
    pattern: /if \(state\.previewSnapshot\) return; \/\/ the still moves with the page/,
  },
  {
    name: "viewfinder still is prepared at touch-down",
    pattern: /workspace\.addEventListener\("pointerdown", \(\) => \{[\s\S]{0,200}requestPreviewSnapshot\(\);/,
  },
  {
    name: "native fallback slide uses one matched-easing animation",
    pattern: /nativeBridge\.animatePreviewOffset\(\{ x: 0, y: state\.nativePreviewOffsetY, durationMs:/,
  },
  {
    name: "parked camera keeps its real viewfinder geometry",
    pattern: /if \(state\.cameraGalleryDeferred \|\| state\.cameraGalleryTransitioning\) \{\s*return;\s*\}/,
  },
  {
    name: "big live view shows the saved photo's shape, not the whole sensor frame",
    pattern: /const previewAspect = getLiveViewAspect\(\);[\s\S]*nativeBridge\.setPreviewRect\(\{[\s\S]*previewAspect,\s*edgeAligned,/,
  },
  {
    name: "live view and capture streams are both pinned to 4:3",
    source: () => cameraSource,
    pattern: /new Preview\.Builder\(\)[\s\S]{0,250}RATIO_4_3_FALLBACK_AUTO_STRATEGY[\s\S]*captureResolution = new ResolutionSelector\.Builder\(\)\s*\.setAspectRatioStrategy\([\s\S]{0,80}RATIO_4_3_FALLBACK_AUTO_STRATEGY/,
  },
  {
    name: "eyepiece window and bezel art share one scale and offset",
    source: () => shellSource + "\n" + shellStyles,
    pattern: /const apertureWidth = 109 \* EYEPIECE_SCALE[\s\S]*941 - 156 - EYEPIECE_IN\)\*scale - pw\/2[\s\S]*797\.5 \+ EYEPIECE_DOWN\)\*scale - ph\/2[\s\S]*scale\(var\(--eyepiece-scale/,
  },
  {
    name: "gallery drag stays on a vertical rail",
    pattern: /workspace\.style\.transform=`translate3d\(0px,\$\{-lift\}px,0\)`;\s*scheduleNativePreviewOffsetUpdate\(-lift,0\);/,
  },
  {
    name: "enlarged eyepiece is cut along its ring and kept inside the body-edge rails",
    source: () => shellSource + "\n" + shellStyles,
    pattern: /const EYEPIECE_IN = Math\.max\(0, 50 - \(156 \+ \(67 - 156\) \* EYEPIECE_SCALE\)\)[\s\S]*clip-path:inset\([^)]*round [^)]*\)/,
  },
  {
    name: "warm gallery mode exists",
    pattern: /function enterWarmGalleryMode\(options = \{\}, reason = "camera-gallery-open", startedAt = 0\)/,
  },
  {
    name: "warm return path exists",
    pattern: /function returnFromWarmGallery\(reason = "gallery-camera-open"\)/,
  },
  {
    name: "warm gallery-to-camera return is transition guarded",
    pattern: /function returnFromWarmGallery\(reason = "gallery-camera-open"\)[\s\S]*classList\.add\("gallery-camera-returning"\)[\s\S]*scheduleGalleryCameraReturnFinish\(state\.galleryCameraReturnToken, reason, startedAt\)/,
  },
  {
    name: "camera-to-gallery uses warm mode after slide",
    pattern: /enterWarmGalleryMode\(\{ \.\.\.options, force: true, skipGalleryLoad: true \}, reason, transitionStartedAt\)/,
  },
  {
    name: "queued capture finalization uses the normal gallery opener",
    pattern: /if \(pendingStopOptions\?\.deferredGallery && state\.cameraActive\) \{\s*window\.setTimeout\(\(\) => openGalleryFromCamera\(\{ \.\.\.pendingStopOptions, force: true \}\), 0\)/,
  },
  {
    name: "camera-to-gallery tracks open start time",
    pattern: /state\.cameraGalleryOpenStartedAt = transitionStartedAt;/,
  },
  {
    name: "warm gallery debug events expose counted open timing",
    pattern: /counted: shouldCountWarmOpen,[\s\S]*openMs: shouldCountWarmOpen \? state\.debug\.lastWarmGalleryOpenMs : null/,
  },
  {
    name: "queued gallery frame render defers during transition or capture",
    pattern: /function scheduleGalleryFrameRender\(reason = "gallery-frame"\)[\s\S]*if \(isGalleryRenderBlockedByTransition\(\)\) \{\s*scheduleGalleryTransitionEndRender\(reason\);\s*return;\s*\}[\s\S]*if \(state\.cameraCaptureInProgress\) \{\s*scheduleGalleryCaptureEndRender\(reason\);\s*return;\s*\}[\s\S]*debugEvent\("gallery:frame-render"/,
  },
  {
    name: "requestGalleryRender avoids sync render during transition or visible capture",
    pattern: /if \(isGalleryRenderBlockedByTransition\(\)\) \{\s*scheduleGalleryTransitionEndRender\(reason\);\s*return;\s*\}[\s\S]*if \(surfaceVisible && state\.cameraCaptureInProgress\) \{\s*scheduleGalleryCaptureEndRender\(reason\);\s*return;\s*\}[\s\S]*if \(options\.nextFrame\) \{\s*scheduleGalleryFrameRender\(reason\);/s,
  },
  {
    name: "visible capture inserts render after capture completes",
    pattern: /function scheduleGalleryCaptureEndRender\(reason = "gallery-capture-end"\)[\s\S]*if \(state\.cameraCaptureInProgress\) \{[\s\S]*state\.galleryCaptureEndRenderTimer = window\.setTimeout\(run, 50\);[\s\S]*debugEvent\("gallery:capture-end-render"/,
  },
  {
    name: "cold gallery-to-camera cover blocks gallery renders",
    pattern: /function isGalleryRenderBlockedByTransition\(\) \{\s*return state\.cameraGalleryTransitioning \|\| document\.body\.classList\.contains\("gallery-camera-returning"\);\s*\}/,
  },
  {
    name: "gallery DOM renders wait until camera slide ends",
    pattern: /function scheduleGalleryTransitionEndRender\(reason = "gallery-transition-end"\)[\s\S]*CAMERA_GALLERY_TRANSITION_MS - elapsed[\s\S]*isGalleryRenderBlockedByTransition\(\)[\s\S]*state\.debug\.galleryTransitionEndRenderCount \+= 1;[\s\S]*debugEvent\("gallery:transition-end-render"/,
  },
  {
    name: "first gallery load render is transition safe",
    pattern: /async function loadGalleryOnDemand\(options = \{\}\)[\s\S]*const renderReason = options\.reason \?\? "gallery-load";[\s\S]*renderGalleryWhenTransitionSafe\(renderReason\);/,
  },
  {
    name: "hidden gallery render defers during camera slide",
    pattern: /function scheduleGalleryHiddenRender\(reason = "background"\)[\s\S]*if \(isGalleryRenderBlockedByTransition\(\)\) \{\s*scheduleGalleryTransitionEndRender\(reason\);\s*return;\s*\}/,
  },
  {
    name: "transition-safe render helper also defers during visible capture",
    pattern: /function renderGalleryWhenTransitionSafe\(reason = "gallery-render"\)[\s\S]*if \(isGallerySurfaceVisible\(\) && state\.cameraCaptureInProgress\) \{\s*state\.galleryDirty = true;\s*scheduleGalleryCaptureEndRender\(reason\);\s*return;\s*\}/,
  },
  {
    name: "virtual gallery renders are transition safe",
    pattern: /renderGalleryWhenTransitionSafe\("gallery-virtual-refresh"\);[\s\S]*renderGalleryWhenTransitionSafe\("gallery-window-previous"\);[\s\S]*renderGalleryWhenTransitionSafe\("gallery-window-next"\);[\s\S]*renderGalleryWhenTransitionSafe\("gallery-render-more"\);/,
  },
  {
    name: "gallery settings renders are transition safe",
    pattern: /renderGalleryWhenTransitionSafe\("gallery-layout-change"\);[\s\S]*renderGalleryWhenTransitionSafe\("gallery-display-limit-change"\);[\s\S]*renderGalleryWhenTransitionSafe\("gallery-display-limit-loaded"\)/,
  },
  {
    name: "quick gallery-to-camera return uses warm path before cold start",
    pattern: /if \(returnFromWarmGallery\(reason\)\) \{\s*return;\s*\}\s*const returnStartedAt = options\.startedAt \|\| performance\.now\(\);/s,
  },
  {
    name: "gallery swipe prewarms cold camera return before release",
    pattern: /if \(distance >= GALLERY_CAMERA_PREWARM_DISTANCE\) \{\s*prepareCameraReturnFromGallery\("gallery-swipe-prewarm"\);\s*\}/s,
  },
  {
    name: "gallery swipe cancel stops prewarmed camera return",
    pattern: /function cancelPreparedCameraReturnFromGallery\(reason = "gallery-swipe-cancel"\)[\s\S]*stopCamera\(\{ force: true, skipGalleryLoad: true \}\);/,
  },
  {
    name: "camera prewarm preserves active gallery swipe state",
    pattern: /const preserveGallerySwipe = Boolean\(options\.preserveGalleryTransform && state\.gallerySwipe\.prewarmStarted\);[\s\S]*if \(!preserveGallerySwipe\) \{[\s\S]*state\.gallerySwipe\.prewarmToken = 0;[\s\S]*\}/,
  },
  {
    name: "gallery swipe-back is allowed during warm gallery",
    pattern: /\|\| \(state\.cameraActive && !state\.cameraGalleryDeferred\)/,
  },
  {
    name: "hidden captures are blocked during warm gallery",
    pattern: /if \(state\.cameraGalleryDeferred\) \{\s*debugEvent\("capture:ignored"/s,
  },
  {
    name: "level guide stops during warm gallery",
    pattern: /state\.cameraActive && !state\.cameraGalleryDeferred && !document\.hidden && \(state\.levelGuideEnabled \|\| visual\)/,
  },
  {
    name: "camera controls disable during warm gallery",
    pattern: /const cameraControlsActive = state\.cameraActive && !state\.cameraGalleryDeferred && !state\.gifCaptureInProgress && !state\.videoCaptureInProgress;/,
  },
  {
    name: "debug report exposes warm gallery state",
    pattern: /warmGallery: state\.cameraGalleryDeferred/,
  },
  {
    name: "debug report exposes scheduled gallery frame renders",
    pattern: /frameRenderScheduled: state\.galleryFrameRenderScheduled,[\s\S]*captureEndRenderScheduled: Boolean\(state\.galleryCaptureEndRenderTimer\),[\s\S]*transitionEndRenderScheduled: Boolean\(state\.galleryTransitionEndRenderTimer\)/,
  },
  {
    name: "debug report exposes transition perf counters",
    pattern: /transitionPerf: \{\s*warmGalleryOpens:[\s\S]*galleryTransitionEndRenders: state\.debug\.galleryTransitionEndRenderCount,[\s\S]*lastGalleryTransitionEndRenderMs: state\.debug\.lastGalleryTransitionEndRenderMs,/s,
  },
];

const styleChecks = [
  {
    name: "mobile gallery surface is paint-contained",
    pattern: /\.mobile-gallery \{[\s\S]*contain: paint;/,
  },
  {
    name: "returning gallery keeps its scroll box (no jump to top / empty rows)",
    pattern: /body\.gallery-camera-returning \.mobile-gallery \{[^}]*overflow: hidden;/,
  },
  {
    name: "cards waiting for a thumbnail hide the broken-image alt text",
    pattern: /\.mobile-gallery__item img:not\(\[src\]\) \{\s*visibility: hidden;/,
  },
  {
    name: "mobile gallery grid isolates layout and paint",
    pattern: /\.mobile-gallery__grid \{[\s\S]*contain: layout paint style;/,
  },
  {
    name: "gallery cards keep intrinsic containment",
    pattern: /\.mobile-gallery__item \{[\s\S]*contain: content;[\s\S]*content-visibility: auto;/,
  },
];

const failures = [
  ...checks.filter((check) => !check.pattern.test(check.source ? check.source() : appSource)),
  ...styleChecks.filter((check) => !check.pattern.test(stylesSource)),
];

if (failures.length) {
  console.error("Camera/gallery transition invariant check failed:");
  for (const failure of failures) {
    console.error(`- ${failure.name}`);
  }
  process.exit(1);
}

console.log(`Camera/gallery transition invariants ok (${checks.length + styleChecks.length} checks).`);

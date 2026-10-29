# KONO CAM Android Port Handoff

## 2026-10-05 Beta 42 Supersedes Orientation Seeding

Do not seed a fixed gallery orientation then post a delayed FULL_SENSOR request: these can disagree and produce competing rotations. setGalleryOrientation now issues one request only. Keep galleryOrientationRequested separate from CameraX active/stopping state; retain sensor orientation during cold gallery return prewarm until the transition is finished. Revision-guard asynchronous web bridge responses.

viewfinderExpandedPreferred remembers the user's full/small choice. Temporary collapse uses remember:false, and updateMobileCameraState restores the preference only when the camera page is active and no gallery-return transition is visible. Tests: scripts/test-camera-view-memory.mjs.

## 2026-10-05 Beta 41 Touch Ownership

Do not let beginCameraSwipe capture the viewfinder's pointer on the workspace. The viewfinder owns its pointer capture, while events bubble for swipe recognition. Otherwise pointerleave/move/up can be retargeted away from the long-press handler. Test both ownership paths with scripts/test-viewfinder-interactions.mjs. Both Wi-Fi phones need the same release: the second was still on beta38 during the beta40 hold report.

## 2026-10-05 Beta 40 Interaction And Orientation Contract

Viewfinder long press (450ms, 12px movement cancellation) toggles full screen with a haptic; a short full-screen tap captures, and swipes must not do either. Camera window brightness is 1; gallery/settings/background restore -1 (system policy). Do not change system brightness globally.

Keep the camera shell portrait-locked. Gallery entry seeds requested orientation from the camera's tracked physical rotation, then enables FULL_SENSOR after 120ms with a revision guard. Web gallery visibility waits for matching dimensions, with an 800ms fallback. Native visual reference rotation counter-rotates sensor orientation; do not reverse the center tilt again.

Landscape gallery has only a photo strip in layout flow. Dynamically injected import details and empty-state UI must be absolute-positioned, otherwise they add vertical scroll and displace photos/rail. At 621x349, a 1.5-aspect item measures 469.5x313, with 18px top/bottom gaps and zero vertical scroll range. Relevant tests: scripts/test-viewfinder-interactions.mjs, scripts/test-gallery-rotation.mjs, scripts/test-gallery-landscape-gestures.mjs, KonoLevelRotationTest.

Last updated: 2026-10-02

## 2026-10-05 INS 70

Frames now uses buildFrameSetCatalog (one card per randomized recipe) while the raw asset catalog remains variant-based for audit/tools. Full source-camera photographic asset sets are attached through withOverlayChoice; preserve overlaySetEffects/randomizedOverlaySet in native payloads. Do not mutate selected camera defaults. KonoLevelRotation handles shortest-angle targets for animated native guide reference lines.

See docs/INS70_TRANSPARENT_EXPORT.md. Beta 37 adds square INS 70 image content/expanded preview and a hidden transparent PNG companion exported alongside JPG. Preserve original paper dimensions; remove white matte only outside its contour. Packaged frame names become WebP, so detection cannot require the PNG suffix. PNGs are not yet part of cloud sync.

## Shooting Preview And Metering

Beta.13 expands PreviewView on viewfinder tap via `setExpandedPreview`, hiding
only native overlay/corner views and using FIT_CENTER. Red events must reach JS
even with the camera unbound; JS consumes the whole navigation down/up gesture.
Gallery rotation uses `kono-gallery-rotation` and `setGalleryOrientation`; lock
portrait again on camera return. Keep file orientation separate from UI rotation.

Beta.14 uses a horizontal photo grid and fixed left control rail when gallery
rotation is enabled in landscape. Keep `contain: none` on that scroll surface:
paint containment makes fixed controls scroll away. Pagination switches axes,
thumbnail observers preload all directions, and resize updates portrait masonry
spans in place. Gallery swipe-return is disabled in this sideways layout; Camera
and red-button return still work. Photo files themselves are never rotated here.

Beta.11 adds persisted `kono-monochrome-preview`, affecting only the native
PreviewView hardware display layer. It must never desaturate the capture source.
Beta.12 adds `kono-highlight-priority`: custom broad-highlight AE regions plus
-0.7 EV, clamped to device support. KonoHighlightMetering tests the 48x36 grid
selector; the controller samples once/second, without AF flags or shutter waits.
Keep stop/unbind callback cleanup and processing/manual-focus guards intact.
Unsupported region metering retains EV bias. Both settings default off.

## Android 16 Update

Physical Jelly testing confirmed a faster direct-button configuration: Shortcut
keys > Func1 > Programmable key > None. Vendor key 401 then reaches MainActivity
in 4-9 ms instead of going through the 500 ms shortcut wait. Unqueued physical
press-to-exposure measured 466-480 ms. This mode sacrifices system launch-KONO
shortcut behavior; short clicks in-app are handled on release to preserve long
press gestures. See docs/ANDROID16_RESPONSIVENESS.md for results and restoration.

Release `1.0.5-film-beta.8` (code 11) additionally hides the status bar through
AndroidX window insets on creation/resume/focus. Hide only statusBars, not
navigationBars; allow transient system gestures and avoid global device settings.

Release `1.0.5-film-beta.7` (code 10) recognizes Jelly Android 16 MAIN/LAUNCHER
shortcut intents in addition to older blank-action intents, supports vendor key
401 when delivered directly, and dispatches ready launch intents without another
UI task. Cold opens still do not shoot. Actual physical-button timings and
validation limits are recorded in `docs/ANDROID16_RESPONSIVENESS.md`. The Jelly
firmware waits about 500 ms after red-button release before launching the app;
that delay is outside KONO's capture pipeline. Compile/target SDK remain 36.

Purpose: help a future AI or engineer port KONO CAM to Android without rediscovering the current iOS/web architecture. Keep this file current whenever native camera, gallery, storage, effects, or build/distribution behavior changes.

## Current State

KONO CAM is a hybrid Capacitor app:

- Web UI and most app state live in `web/`.
- iOS native camera, gallery, haptics, orientation, hardware shutter, Photos save, and heavy final processing live in `ios/App/App/AppDelegate.swift`.
- Android now has a working native implementation under `android/`, using Java, CameraX, a native preview shell, OpenGL ES 2 photo processing, app-private gallery files, and MediaStore export.
- Capacitor bridge plugin name is `KonoNativeBridge`.
- Correct iOS project is `ios/App/App.xcodeproj`.
- App ID is `com.konocam.app`.
- The camera UX is optimized around native iPhone capture, not browser `getUserMedia`.
- GitHub/AltStore release hosting exists, but should only be updated on explicit request because uploading the IPA is slow.

## Current Android Scope

Android now supports still and bounded moving capture:

- Still capture, rear/front cameras, flash, crop/zoom, physical orientation, rapid shutter queuing, lifecycle recovery, LUT filters, manual effects, NOMO overlays, native gallery, preset re-editing, MediaStore save, and local multi-delete are implemented.
- Long-press GIF samples fresh native viewfinder frames, applies the same Android LUT/manual/overlay stack, encodes at a bounded effective rate, and stores normal plus boomerang variants. The gallery loop toggle switches between those local variants.
- Long-press video streams processed viewfinder frames into a bounded H.264/MP4 encoder. It retains no full recording in memory, includes no audio, and stops at 30 seconds. Slow phones drop effective FPS rather than queueing frames.
- Out-of-focus mode uses Camera2 manual lens distance for closest/far when supported and center autofocus as a fixed-focus fallback. Normal autofocus is restored after still capture and before moving capture.
- Every Android activity resume returns the web UI to shooting mode. Home, app switching, and screen lock close gallery viewer/selection/settings state and restart CameraX.
- Volume keys, `KEYCODE_CAMERA`, and `KEYCODE_PROG_RED` trigger the shutter while the app is active. A generic Tasker/Jelly activity launch opens without capturing until CameraX and the JS shutter listener are ready, then acts as a single shutter press. The separate `KONO CAM Quick Shot` launcher is the explicit opt-in path that queues one cold-launch shot until camera and JS listeners are ready.
- Spektrafilm/Spektra is not ported. Its Android settings are hidden, startup forces it off, native metrics report it as not applied, the Spektrafilm profile/LUT data directory is removed from Android packaging, and the copied web algorithm module is replaced by a disabled compatibility shim.
- Android gallery listing exposes valid photo, GIF, and video records with native thumbnails. Missing files do not affect the count.
- iOS and desktop/web GIF, video, and Spektra behavior remain unchanged.

Primary Android files:

- `android/app/src/main/java/com/konocam/app/KonoCameraController.java`
- `android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java`
- `android/app/src/main/java/com/konocam/app/KonoImageProcessor.java`
- `android/app/src/main/java/com/konocam/app/KonoMovingCapture.java`
- `android/app/src/main/java/com/konocam/app/KonoGpuProcessor.java`
- `android/app/src/main/java/com/konocam/app/KonoGalleryStore.java`
- `android/app/src/main/java/com/konocam/app/KonoPendingCaptureStore.java`

## Android Reliability And Performance Architecture

- A shutter accepted by CameraX is written directly to `files/PendingCaptures/<capture-id>-raw.jpg`. The raw file descriptor and atomically replaced metadata journal are both synced before processing begins. Startup recovers every journal entry that still has a non-empty raw JPEG.
- A filter, overlay, gallery, thumbnail, or MediaStore failure never triggers a second exposure. Processing failure writes the same staged JPEG as a clearly reported raw fallback; JS refuses its old Android recapture path once native capture has started.
- The one-thread processing pipeline owns a persistent EGL context, compiled base/overlay programs, reusable source/output textures, and a hash-keyed LUT texture. LUT/manual effects and all normal NOMO overlays are rendered before one bounded, row-chunked readback.
- GPU overlay composition ping-pongs between the output texture and the no-longer-needed source texture. It does not allocate a third full-resolution render target. The CPU fallback also edits in bounded row chunks rather than allocating `width * height` pixel arrays.
- Full still dimensions are adaptive to Android heap class: 2200 px max side at 192 MB or below, 2800 px through 256 MB, and up to 4032 px above that. JPEG output uses quality 96.
- `KonoGalleryStore` maintains a sorted in-memory metadata index and only rebuilds it when the gallery directory changes. Writes, replacements, and deletes update the index directly.
- Gallery metadata may load after camera startup, but Android never constructs hidden gallery DOM. Hidden thumbnail warming is cancellable, sequential, and capped at 12 items; visible cards load only near the viewport with at most two concurrent decodes. All thumbnail decoding pauses while CameraX starts, a photo captures, or a save processes.
- The native preview overlay caches its decoded bitmap/path, decodes changed assets off the UI thread, rejects stale loads, and coalesces preview geometry updates to the latest frame.
- Normal Android background/resume keeps CameraX lifecycle-bound instead of explicitly tearing down the use cases. The UI still resets to shooting mode on every resume.
- Pre-ready hardware shutter input uses a 10-entry FIFO with a 15-second TTL. The separate processing queue remains bounded so accepted work cannot grow without limit.
- Production release enables R8 and resource shrinking. `npm run android:copy` then performs Android-only lossless PNG-to-WebP conversion and removes redundant payloads; source web assets are not modified.
- Release ProGuard rules must preserve Capacitor's runtime annotation attributes and annotation interfaces. Keeping only `KonoNativeBridgePlugin` allows R8 to strip `@CapacitorPlugin`, which makes Capacitor permission lookup crash during `startCamera` in release builds.
- Macrobenchmarks live in `android/benchmark`: cold app launch to native camera ready, shutter to durable/processed completion, and gallery open/scroll. Native trace sections are `KonoCameraReady`, `KonoCaptureDurable`, `KonoCaptureProcessed`, and `KonoGalleryPage`.

## Android Port Goal

The Android app should keep the existing web UI where practical, but replace iOS-only native behavior with a Kotlin/Java Capacitor plugin that exposes the same `KonoNativeBridge` JS API.

Best target architecture:

- Capacitor Android shell.
- Kotlin native plugin named `KonoNativeBridge`.
- CameraX for live preview and still capture.
- Native Android view or `PreviewView` behind/inside the WebView coordinate system.
- MediaStore for saving finished photos to a `KONO CAM` album.
- App-private file storage for local gallery full images and thumbnails.
- RenderScript is deprecated; use GPU/OpenGL ES/Vulkan/AGSL where practical, otherwise Kotlin CPU fallback only for small thumbnails or emergency paths.

## Important Files

- `web/app.js`: main state machine, capture flow, gallery loading, settings persistence, native bridge calls.
- `web/styles.css`: gallery/settings/drawer UI and camera shell CSS.
- `web/index.html`: settings controls and UI containers.
- `web/effectCatalog.js`: effect metadata and manual effect defaults.
- `web/spektraGrain.js`: web Spektra implementation/reference.
- `ios/App/App/AppDelegate.swift`: current native source of truth for iOS behavior.
- `capacitor.config.json`: Capacitor config and plugin registration.
- `KONO APP.md`: general devlog.
- `ANDROID_PORT_HANDOFF.md`: this Android-specific port log.

## Current Native Bridge Surface

The Android plugin should implement these methods with the same names and compatible payloads:

- `startCamera`
- `stopCamera`
- `switchCamera`
- `setPreviewRect`
- `setPreviewOffset`
- `setPreviewFlashOverlay`
- `hideStartupSplash`
- `setFlashEnabled`
- `setCropFactor`
- `setScreenBrightness`
- `hapticImpact`
- `startHardwareShutter`
- `startLevelGuide`
- `stopLevelGuide`
- `capturePhoto`
- `captureAndSavePhotoStack`
- `captureAndSaveGifStack`
- `startVideoRecording`
- `stopVideoRecording`
- `setFocusLock`
- `processPhoto`
- `processPhotoStack`
- `processAndSavePhotoStack`
- `processAndSavePhoto`
- `reprocessGalleryItem`
- `replaceGalleryItemData`
- `listGalleryItems`
- `writeGalleryItem`
- `deleteGalleryItem`
- `setGalleryGifBoomerang`
- `saveGalleryItemToPhotos`
- `savePhoto`

Events currently expected by JS:

- `hardwareShutter`
- `nativeSpektraPendingPreview`
- Level-guide events from `startLevelGuide` behavior.

Porting advice: preserve method names first. If Android needs different internals, hide them behind the same bridge so `web/app.js` stays mostly unchanged.

## Native Camera Behavior To Recreate

iOS currently uses:

- `AVCaptureSession`
- `AVCapturePhotoOutput`
- `AVCaptureVideoPreviewLayer`
- Native preview clipping/masking.
- Motion-based orientation fallback for landscape capture.
- Native flash support where available.
- Native crop factor sync from web crop button.
- Hardware shutter via `AVCaptureEventInteraction` on iOS 17.2+.

Android equivalent:

- Use CameraX `Preview` + `ImageCapture`.
- Use `PreviewView` or a custom native view layered with Capacitor.
- Use `ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY` for shutter feel unless quality regression is unacceptable.
- Use `ImageCapture.OutputFileOptions` only after final processing if the app needs processed image output.
- For hardware shutter, handle volume key events in the Activity/plugin and route to JS/native capture. Android does not need the iOS volume-observer workaround.
- Use device rotation/orientation sensor plus display rotation. Do not rely only on Activity orientation if the UI is locked portrait.

## Gallery And Storage

Current iOS direction:

- Native local gallery lives under app Documents `NativeGallery`.
- Full-size JPEG is stored as a file.
- New captures store a separate `originalFileUrl` sidecar file beside the processed JPEG, so gallery preset changes can reprocess from the unedited source.
- Thumbnail JPEG is generated during write.
- JS renders metadata and thumbnail URLs, not full-size blobs.
- Native gallery list is paginated/lazy-loaded.
- Legacy IndexedDB blob gallery exists but should not be the long-term mobile path.
- Gallery viewer preset order follows camera-mode order and marks favorites without reordering them.
- Preset changes render a token-guarded in-memory preview from `originalFileUrl`; B&W target presets use a grayscale blurred loading preview. Saving exports to Photos and updates the app-gallery processed preview while preserving the original sidecar.
- GIF/video preset editing is disabled so animated/video media cannot be accidentally flattened to JPEG.
- Infinite gallery mode is explicitly experimental and keeps loaded metadata/cards; it does not use the old equal-row virtualizer because the gallery is variable-height masonry.

Android target:

- Store local gallery files in `context.filesDir/NativeGallery` or `context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)/NativeGallery`.
- Store one metadata JSON per image or one indexed JSON database file. Prefer simple file-backed records at first.
- Store both processed output and original sidecar for every new capture. Metadata should expose `fileUrl`, `thumbnailFileUrl`, and `originalFileUrl`.
- Generate thumbnail files during save.
- Return `file://` or Capacitor-convertible URIs to JS for thumbnails and full images.
- Save public copies to MediaStore under album/relative path `Pictures/KONO CAM`.
- Never render full-size images in gallery grids.
- Implement `reprocessGalleryItem` against the original sidecar, not the processed JPEG. For legacy items without originals, fallback to current `fileUrl`.

## Processing Pipeline

Current intended final-save order:

1. Native capture.
2. Normalize orientation, mirror, crop.
3. Apply camera LUT/tone where supported.
4. Apply manual effects.
5. Apply optional imported effects, including Spektra.
6. Apply overlays: grain, dust, light leak, vignette, date, prism/tilt where supported.
7. Save processed JPEG to Photos and native local gallery.
8. Generate thumbnail and update JS gallery.

Known iOS-specific processing:

- CoreImage is used for many image transforms/effects.
- Metal Spektra grain/glare exists in `AppDelegate.swift`.
- Spektrafilm full pipeline LUT support exists.
- Some complex NOMO camera layouts have special handling/fallback risk.

Android target processing options:

- Use Android `Bitmap` + Kotlin CPU only for first functional pass.
- Move heavy effects to GPU as soon as possible.
- Candidate GPU stacks: OpenGL ES fragment shaders, Vulkan compute, or AGSL/RuntimeShader where API level allows.
- Use `androidx.exifinterface` to read/write orientation metadata if any file path preserves EXIF.
- Prefer physically rotating pixels for local gallery thumbnails/full image parity, because the existing app expects gallery/saved photos to look horizontal when shot horizontal.

## Spektra Port Notes

Spektra is performance-sensitive, but it is explicitly out of scope for the current Android photo stabilization pass.

Current iOS state:

- Spektra can use `SpektraMetalRenderer`.
- There is a Swift CPU fallback.
- Debug metrics include `spektraApplied`, `spektraPreset`, `spektraMode`, `spektraBackend`, `spektraFullPipelineApplied`, `spektraError`, and `spektraMs`.
- User cares whether Spektra visibly applies and whether processing time is acceptable.

Android recommendation:

- Do not port Spektrafilm until the standard Android photo workflow has passed physical-device testing.
- Do not start with a slow full-resolution CPU implementation as the final answer.
- First implement a compatible no-crash native path with debug metrics.
- Then port grain/glare to GPU.
- Keep the same debug metric names so existing reports remain useful.

## Settings And Persistence

Settings currently use `localStorage` in `web/app.js`.

Important persisted settings include:

- selected camera
- favorite cameras
- theme and accent color
- gallery density
- half-size save
- minimal mode, now default-on for fresh installs
- haptic level guide, now default-on for fresh installs
- level guide zone, no longer user-selectable and hardcoded to `wide`
- focal length label, currently hidden from visible settings
- manual effects
- NOMO Grain now defaults to max value `10` for every camera when camera defaults are applied.
- imported effects such as Spektra
- disposable softness

Android port should not move settings native unless necessary. Keep web-owned settings and pass snapshots to native capture calls.

## Startup Expectations

The app is designed to feel camera-first:

- Startup should show a splash until camera is ready.
- Gallery loading should be lazy and must not block camera startup.
- Native camera queue and gallery queue are separate on iOS.

Android target:

- Start CameraX as early as possible after permission.
- Do not scan gallery on cold start.
- Do not load optional effect profiles unless selected.
- Keep a native startup/splash layer if Android native preview can cover the WebView before JS is ready.

## UI Boundary

Do not redesign the UI during an Android port unless explicitly requested.

Current UI:

- Gallery, Settings, camera list drawer, and favorites drawer are web UI.
- Camera live preview is native on iOS.
- Camera overlay/hit zones are mostly web/CSS, but preview positioning is coordinated with native.
- The flash visual overlay should sit between live preview and camera overlay.

Android target should preserve the same boundary at first:

- Native preview behind web overlay.
- Web camera shell/hit zones remain unchanged.
- Bridge handles preview rect/offset/crop.

## Risks And Traps

- Do not use browser `getUserMedia` as the main mobile camera path.
- Do not store full-size gallery blobs in IndexedDB on mobile.
- Do not force portrait output for fallback captures.
- Do not trust EXIF orientation alone if gallery display ignores it.
- Do not update GitHub/AltStore release unless explicitly requested.
- Do not make Spektra CPU-only at full resolution and call it finished.
- Be careful with complex camera overlays/layouts; some are memory-heavy and historically crash-prone.
- Keep debug reports rich. They are the main field diagnosis tool.

## Android Implementation Plan

1. Add Capacitor Android platform if absent: `npx cap add android`.
2. Create Android `KonoNativeBridge` plugin with all method stubs.
3. Implement camera permission and `startCamera`/`stopCamera` with CameraX preview.
4. Implement preview rect/offset/crop bridge.
5. Implement simple native capture that saves an unprocessed JPEG to local gallery and MediaStore.
6. Implement local gallery list/write/delete/save using file-backed records and thumbnails.
7. Wire JS native eligibility to Android without changing iOS behavior.
8. Add orientation-correct capture output.
9. Port LUT/manual effects.
10. Port remaining still-photo overlays in priority order. Do not port Spektrafilm unless the Android scope explicitly changes later.
11. Add Android-specific debug metrics and compare with iOS reports.

## Update Protocol For Future Changes

When the app changes, update this file if the change affects Android porting:

- Native bridge method payloads or return values.
- Capture pipeline order.
- Gallery storage schema.
- Thumbnail behavior.
- Settings keys.
- Effect algorithms.
- Startup assumptions.
- Distribution/build assumptions.

Add entries below with date/time, what changed, why it matters for Android, and files touched.

## Android Port Change Log

### 2026-08-07 22:58 CEST - Mac Renderer Aligned To Android Reference

- Android image rendering remains unchanged and is the parity reference. Its cloud recipe serializer now includes fade and exact overlay-selection metadata so future Mac edits can recreate the shutter-time state.
- Mac LUT channel order, color space, tone/detail math, overlay selection/hash behavior, ordering, blend modes, tiling, orientation gates, and special frame geometry were aligned to Android.
- Existing uploaded developed JPEGs remain the exact Mac baseline; ordinary adjustment deltas operate from that baseline to avoid visual jumps where legacy recipes lack texture selections.
- Eight Mac tests, Android metadata compilation, and all web stability checks pass. Installed Mac bundles were rebuilt and signature-verified. Metadata-complete signed APK SHA-256: `ca0178afdd12fac7c2948019514b219aa90e8732b283d05e3656135a6bb12eb3`. No GitHub or store push was performed.

### 2026-08-07 22:09 CEST - Existing Gallery Cloud Backfill And Exact Mac Initial Preview

- Cloud WorkManager scans existing native photo metadata before processing the durable queue. Older app-gallery photos are uploaded even if they predate cloud-sync installation or configuration.
- App-private per-photo upload receipts make the scan idempotent. A gallery write/edit deletes the receipt before replacing the queue item, so changed photos upload again; corrupt/missing legacy records do not block the batch.
- Mac initially displays the uploaded Android `developed.jpg` byte result and loads the uploaded recipe into its controls. Mac rendering begins only after an edit. Manifest timestamp changes invalidate stale developed, thumbnail, and recipe cache objects.
- Verification: five Mac tests, web stability checks, Android Java and instrumentation compilation, all 15 emulator device tests, signed APK install, and a 2.344-second cold activity launch with no fatal log event.
- Signed APK: `dist/android/KONO-CAM.apk`, 60,707,529 bytes, SHA-256 `1aa20f83caa46ce6601fab8996003f1d28b11f592fe40c5194017c48b00861c4`. No GitHub or store push was performed.

### 2026-08-07 21:38 CEST - Visible Gallery Upload Progress

- Native cloud status now exposes queued, active, total, and completed counters. The upload worker rescans its durable queue so still photos added during an active gallery/background batch join the same visible total.
- Gallery displays `Uploading N/M images` and explicit waiting, disabled, setup-required, paused/error, and complete states. One-second status polling runs only while Gallery is visible and stops on return to camera.
- Stability checks protect the progress contract and Android instrumentation covers the idle counter defaults. Web checks and Android Java/test compilation pass.
- Signed APK: `dist/android/KONO-CAM.apk`, 60,707,529 bytes, SHA-256 `880673b4b4d2b26b4cd6d7f5573118ba02fc91cc9bad346f6ad69cd00fe10d94`.
- Emulator runtime verification is currently blocked by the host having about 604 MB free; the emulator refuses to boot. No GitHub or store push was performed.

### 2026-08-07 21:00 CEST - Gallery/Background Cloud Sync And Mac Companion

- Added a durable Android S3 upload queue for still photos. Each package contains immutable original JPEG, developed JPEG, thumbnail, editable recipe, and a manifest uploaded last.
- Upload work is explicitly blocked in camera mode. It runs only in gallery or background mode, rechecks the mode during every 64 KiB streaming chunk, and leaves interrupted packages queued rather than delaying capture.
- AWS secret and optional session token are encrypted with Android Keystore AES-GCM. The access key and non-secret bucket configuration remain in private app preferences. No credentials are committed.
- Gallery writes enqueue only photo items. Recipe metadata includes filter, intensity, deterministic overlay seed, manual effects, KONO grain/dust/light leak/vignette, and disposable softness. Spektrafilm remains excluded.
- Added Android-only Advanced Settings controls for the S3 bucket, region, prefix, credentials, queue status, and enable switch.
- Added the native SwiftUI KONO CAM Companion under `macos/KonoCompanion`, with thumbnail-first S3 browsing, local cache/import, KONO LUT/overlay editing, manual adjustments, crop/rotate, Enhance, zoom/pan, export, and non-destructive cloud save.
- Verification: all web checks, 14 Android instrumentation tests, Mac Swift tests including a real encrypted KONO LUT render, signed-release cold launch, and packaged Mac launch passed. S3 transport still requires live credentials for end-to-end validation.
- Signed APK from that pass: `dist/android/KONO-CAM.apk`, SHA-256 `94618b11a761bab7a9ee27fbd2553d33145c485cef512a5445277aeef2a432eb` (superseded by the upload-progress build above).
- Mac app: `dist/macos/KONO CAM.app`, ad-hoc signed for local use. No GitHub or store push was performed.

### 2026-08-07 09:35 CEST - Release-Only Capacitor Launch Crash

- Reproduced the installed signed APK crash on an Android 15 host-GPU emulator. R8 retained `KonoNativeBridgePlugin` but stripped its runtime `@CapacitorPlugin` annotation, so Capacitor dereferenced a null plugin annotation while resolving `startCamera` permissions.
- Release rules now preserve runtime annotation attributes, Capacitor annotation interfaces, `PluginMethod`, every annotated Capacitor plugin, and the app-local bridge class. The stability checker enforces this contract.
- Rebuilt and installed the exact signed `dist/android/KONO-CAM.apk`. A clean first launch remained alive at the permission surface; after granting Camera, two repeated cold launches reached the native `KONO camera ready` accessibility state with no fatal exception.
- Verified APK: 60,564,879 bytes, SHA-256 `8fae8251d5484009f4c92bbb47be385adba952502c7d9c58b01e36a929c6414b`, signed with the existing update certificate. No GitHub or store push was performed.

### 2026-08-07 03:08 CEST - Durable Capture And End-To-End Android Hardening

- Added an fsynced app-private pending-capture journal. CameraX now writes the clicked frame directly into durable staging before asynchronous processing, and startup processes or raw-saves any interrupted capture.
- Removed Android's second-exposure JS fallback. A processing failure stores and exports the exact original shutter frame instead.
- Reworked still processing around one persistent OpenGL ES 2 context. Shader programs, full-size textures, and unchanged LUTs are reused; manual effects and NOMO overlays are fused before one chunked readback. Camera-specific region frames retain their existing geometry.
- Bounded both GPU readback and CPU fallback pixel buffers to roughly 2 MiB chunks and reused the source texture as the overlay ping-pong target, avoiding an extra full-frame bitmap/texture.
- Added a maintained gallery metadata index, capture-aware hidden-gallery deferral, cached/off-thread native overlay decode, geometry coalescing, lifecycle-bound CameraX resume, and a 10-entry pre-ready hardware shutter FIFO.
- Enabled release R8/resource shrinking and Android-only lossless WebP asset packaging. The generated asset copy removes 64 redundant files, converts 23 PNGs, and saves 77.1 MiB versus an unoptimized copy.
- Added durable-capture and indexed-gallery instrumentation coverage plus startup/capture/gallery Macrobenchmarks. Android no longer builds hidden gallery DOM; background thumbnail warming is sequential/capped, and visible thumbnails use a near-viewport observer with a two-decode Android limit.
- Final verification on the host-GPU Android 15 Jelly-sized emulator: `npm run check:web`, Android lint, debug/release/benchmark assembly, all 13 instrumentation tests, and all three five-iteration Macrobenchmarks pass without an ANR or fatal event. Median cold initial display was 890.69 ms; shutter-to-durable was 418.36 ms; shutter-to-processed was 1,056.86 ms; gallery frame CPU time was 19.53/32.69/48.65/83.42 ms at P50/P90/P95/P99. These are emulator regression baselines, not physical Jelly Star predictions.
- Current generated release APK: `android/app/build/outputs/apk/release/app-release.apk`, 60,564,879 bytes, SHA-256 `c60472116a273c7e941fea8ba7c2bfc535abd8439f7c28d28fa51d8afc811772`.
- Physical-device Macrobenchmark, real camera/flash, thermal, memory, and long-session evidence should still be collected on Jelly Star before calling device performance final.
- Spektrafilm remains deliberately disabled on Android. No release or GitHub push was performed.

### 2026-08-03 00:52 CEST - Resume Camera, Jelly Quick Shot, Focus, GIF, And Video

- Native `handleOnResume` now signals the web layer. Re-entry closes gallery viewer, gallery selection, settings, drawers, and transitions, then restores the portrait shooting surface and CameraX.
- Added a dedicated `KONO CAM Quick Shot` launcher alias plus volume, camera, and red programmable key handling. Cold quick shots wait up to 15 seconds for the listener and active camera; normal app-icon launch never auto-shoots.
- Replaced Android's timer-based center autofocus approximation with Camera2 manual focus distance where supported, reporting support/target data and restoring autofocus after capture.
- Added `KonoMovingCapture`: GIF uses compressed bounded frames and Android GIF encoding; video processes one viewfinder bitmap at a time and incrementally encodes H.264/MP4 for up to 30 seconds. Both use the existing native LUT/manual/NOMO overlay stack, and neither invokes Spektra.
- Android gallery now lists moving media, builds GIF/video thumbnails, preserves normal and boomerang GIF variants, exports media to `Pictures/KONO CAM`, and deletes all same-UUID sidecars locally.
- Runtime evidence on the 480x854/192 MB emulator: cold Quick Shot produced and exported a filtered photo; GIF produced a playable 480x720 file; a three-second hold produced a readable 512x768 H.264 MP4 at an effective 7.3 FPS; video and GIF viewers loaded correct media/dimensions; manual close-focus reported Camera2 support at 20 diopters.
- Nine connected tests pass, including Android GIF encoding and readable MP4 metadata. Physical Jelly Star validation remains required for programmable-button mapping, real rear camera, flash, focus distances, thermals, GIF/video FPS, and long-session stability.
- Final signed artifact: `dist/android/KONO-CAM.apk`, 80,025,494 bytes, SHA-256 `512715abb873b49f75cf656d9acf040783f2d1421205ad070c8553911ff0f942`, verified with APK Signature Scheme v2 and the existing update certificate.
- Spektrafilm remains deliberately absent. No GitHub, AltStore, or release push was performed.

### 2026-08-02 16:00 CEST - Fixed Preview Orientation And Jelly Overlay Fit

- Keep the Android activity and CameraX `Preview` target at portrait rotation. The orientation listener updates `ImageCapture` only, so the camera UI/live preview does not rotate while saved JPEGs still become landscape in the correct physical orientation.
- Never restore the Android CSS override that used `aspect-ratio: auto` plus viewport width/height. It distorted every camera shell on Jelly-sized displays and desynchronized artwork, viewfinder, and hit zones.
- The web camera frame now retains each overlay class's intrinsic aspect ratio and fits by height. Native `overlayView` uses `FIT_CENTER`; black parent/shell backing provides stable side margins rather than cropping controls.
- A native `CameraCornerMaskView` cuts four small black triangles above the PNG overlay. This removes light/green rounded-edge pixels where the vertically overscanned shell meets the Jelly viewport.
- Emulator evidence at 480x854: shell rect 356x769 (0.463 aspect), fixed portrait activity in both sideways sensor positions, and two saved landscape records at 1856x1467. Seven connected tests and all web/stability checks pass.
- Signed output: `dist/android/KONO-CAM.apk`, 79,861,430 bytes, SHA-256 `370234290b61f5c38f5ea7de54396345b3e77f15e98e687aa51c8bfdea351108`, using the existing release certificate.
- Still required: confirm preview behavior, both landscape save directions, corner masking, and real flash on a physical Jelly Star and one mainstream Android phone.

### 2026-08-02 15:15 CEST - Still-Photo Stress And Camera-Overlay Fidelity

- Android scope is explicitly still-photo only for this phase. GIF/video remain disabled and Spektrafilm must not be added to the Android package.
- A corrected signed-release burst test saved ten of ten immediate shutter requests in 10.3 seconds on the 192 MB Jelly-sized emulator with no fatal/OOM event. Accepted captures also survived immediate Home and immediate screen-off, then restored directly to an active camera.
- The OpenGL ES processor now uses a 1x1 EGL pbuffer around its image-sized FBO, avoiding a redundant full-frame offscreen allocation.
- Shared MediaStore export errors are isolated after the app-private gallery write, so a safely stored capture resolves with `saved: false` instead of rejecting and risking a duplicate fallback.
- Camera overlay metadata paths such as `assets/42/...` now resolve against the packaged `public/nomo-cameras/` root. Region frames, cropped-to-photo frames, orientation-only effects, tiled blends, and deterministic frame transforms are handled natively at the heavy-camera 1200px cap.
- INS A, INS 70, McDonald’s, Lunar Rabbits, and 620 B now use the native photo stack with their packaged camera assets. Lonesome keeps the simplified native path because its Justify/background TV composition is not yet safely represented by the Android compositor.
- Gallery draft Save now passes and persists the new `filterFilename`; reloading no longer restores the old preset label after the pixels and thumbnail were replaced. The original sidecar remains untouched.
- Debug and release packages can coexist because debug uses `com.konocam.app.debug`. Seven connected tests now cover gallery lifecycle/replacement metadata, invalid-record filtering, EXIF orientation, mirroring, LUT output, camera frame asset loading, and memory budgeting.
- Final signed artifact for this pass: `dist/android/KONO-CAM.apk`, 76 MB, SHA-256 `b323e240fdd23a6edaaa04d389ae7a5efb7193c50ee089f0da6683e454e2b168`.
- Remaining release evidence is physical-device testing on Unihertz Jelly Star and one mainstream Android phone: rear/front camera, real flash, both landscape directions, long burst, repeated background/lock, gallery re-edit/export/delete, memory, and a longer session.

### 2026-08-02 14:17 CEST - Photo Reliability, Device Tests, And Signed APK

- Lifecycle-forced camera stops now wait for an accepted still capture; Android pause no longer tears CameraX down underneath a processing shot.
- Camera startup reports the Android memory class and an adaptive still-processing maximum side: 2200 for 192 MB or less, 2800 through 256 MB, and 4032 above that.
- Added six Android instrumented tests for processed/original/thumbnail/metadata lifecycle, invalid-record filtering, EXIF rotation, front mirroring, LUT output, and memory budget mapping.
- Android build/test commands select Java 21 automatically. `npm run android:check:device` runs the full web, lint, debug-build, and connected native test suite.
- CameraX View's transitive `camera-video` dependency is explicitly excluded; the final dependency graph and APK contain neither CameraX Video/Media3 nor Spektrafilm payloads.
- `npm run android:release` now creates/reuses a private ignored release key, signs the APK, verifies its certificate, and copies it to `dist/android/KONO-CAM.apk`. Back up `android/keystore.properties` and `android/keystore/kono-cam-release.jks` together; losing either prevents updates to installed copies.
- The signed APK cold-launched and stored photos at 480x854, 720x1280, and 1080x1920 emulator layouts without a fatal or out-of-memory event. Physical-phone validation is still required.

### 2026-08-02 14:00 CEST - Working Photo-Only Android Build

- Added the Capacitor Android app and a native `KonoNativeBridge` implementation.
- Added CameraX preview/still capture with front/rear switching, flash, crop/zoom, orientation updates, focus, volume shutter, and lifecycle-safe start/stop behavior.
- Added the native preview/overlay shell so preview, flash tint, and camera PNG share one coordinate system while the gallery transition offsets the shell.
- Added OpenGL ES 2 still processing for camera LUTs and standard effects, plus the native NOMO overlay stack. Spektrafilm is not included.
- Added app-private processed/original/thumbnail/metadata files and MediaStore export to `Pictures/KONO CAM`.
- Added paginated photo-only native gallery listing, full photo viewer, original-sidecar preset drafts, Save/export, local replacement preview, and multi-select local deletion that leaves MediaStore copies untouched.
- Android hides GIF/video/Spektra controls, removes Spektrafilm data assets during packaging, and no longer depends on CameraX Video or Media3.
- Verified on a 480x854 Jelly-sized Android emulator: cold launch to camera, rear/front capture, flash request, crop across background/resume, both landscape dimensions, multiple visibly different color/B&W filters, a ten-tap still burst, gallery background preload, landscape cards, full viewer, preset re-edit/save, and multi-delete count correction.
- Remaining proof: repeat camera orientation, flash, front-camera mirroring, performance, memory, and ten-shot reliability on a physical Unihertz Jelly Star and at least one mainstream Android phone.

### 2026-05-14 11:59 CEST - Initial Android Port Handoff

- Added this file as the Android-specific source of truth.
- Captured current hybrid Capacitor architecture, native bridge surface, iOS camera/gallery/effects responsibilities, Android equivalents, and porting risks.
- No Android implementation exists yet in this repo.

### 2026-05-14 12:31 CEST - Settings Surface Simplification

- Settings UI was simplified: desktop import controls, mobile capture open/take/close controls, reset/original/download buttons, focal length label toggle, and level-zone selector were removed from the visible settings page.
- Hidden DOM hooks remain for existing JS paths that still depend on those element IDs.
- Advanced Settings now contains manual Effects, Spektra Grain, Copy settings, and Debug report as the final item.
- Android port should treat level guide zone as `wide` unless a future UI reintroduces the selector.

### 2026-05-14 12:37 CEST - Max Grain Camera Defaults

- Added `CAMERA_DEFAULTS_BACKUP_2026-05-14.md` before changing defaults.
- All cameras now apply NOMO Grain value `10` after per-camera defaults load.
- Android port should mirror this in its default-effect application path, not only in the UI.

### 2026-05-14 12:48 CEST - Native Preview Swipe And Overlay Overscan

- Android-target idea only: camera-to-gallery swipe settle may need native preview offset animation in device-pixel units during the automatic slide.
- Android-target idea only: native preview offset scheduling may need coalescing so animation frames are not dropped while a bridge call is in flight.
- Android-target idea only: camera overlay frame may need aspect-ratio-specific overscan to avoid visible rounded overlay corners on different phones.
- The iOS/web implementation of this experiment was reverted at `2026-05-14 12:52 CEST` because it was requested for Android planning, not the current app.
- Android port should treat native preview movement and overlay movement as one coordinate system, including any device-pixel conversions.

### 2026-05-14 12:52 CEST - iOS Revert Of Android-Targeted Preview Experiment

- Reverted the current app's native preview offset retry loop, automatic swipe-settle offset animation, and CSS overlay overscan multiplier.
- Keep the idea above as an Android port consideration, but do not assume it is active behavior in the current iOS app.

### 2026-05-14 13:38 CEST - Gallery Original Sidecars And Preset Reprocess

- Gallery schema now includes `originalFileUrl` for native file-backed records.
- New native captures and native `writeGalleryItem` calls can persist an original sidecar beside the processed JPEG.
- Added native bridge method `reprocessGalleryItem`, which takes the existing processed file URL, original file URL, LUT/filter/effects payload, and overwrites the processed file plus thumbnail.
- Android should mirror this with app-private processed/original/thumbnail files and MediaStore save only for final exported copies.

### 2026-05-14 16:58 CEST - Gallery Reprocess Preview State

- During gallery preset reprocess, the viewer should immediately display the original sidecar/current source with a heavy blur.
- If the selected target preset is B&W, the temporary preview is grayscale plus blur.
- This is web UI behavior, but Android must still expose stable `originalFileUrl` values so the preview appears instantly without loading full processed blobs.

### 2026-07-11 03:21 CEST - Capture And Gallery Reliability Contract

- iOS now enforces one camera-operation state machine across still, GIF, video, switch, and stop operations. Android should implement equivalent serialization rather than relying on JS capture flags alone.
- Stop requests during capture wait for capture completion; they must not reject and leave the bridge/UI disagreeing about camera state.
- Rapid still requests are bounded before haptics, and queued saves are retained/retried when gallery storage is temporarily unavailable.
- Camera switching must be transactional: prepare the replacement CameraX camera before releasing the current one, or roll back on failure.
- Filtered video buffers bounded compressed sampled frames, then filters and appends one decoded frame at a time using real timestamps. Android should prefer a true streaming encoder/GPU pipeline long-term, but must not retain every decoded frame before encoding.
- Native gallery IDs are full UUIDs. Never derive identity by splitting a UUID-backed filename at the first hyphen.
- A local gallery delete removes processed, original, thumbnail, and metadata files only. It does not delete MediaStore/Photos copies, and the bridge must return `deleted: true` only after files are actually gone.
- Thumbnail decode/load errors are not deletion evidence. Retry the full image, then show an unavailable placeholder without deleting storage.
- Native and legacy IndexedDB gallery records are merged and deduplicated, so an Android migration must not hide fallback records merely because native records exist.
- Capacitor is currently 8.4.1 and the supported local Node baseline is 22+.

### 2026-08-10 - Jelly Red-Button Deduplication

- Jelly's red programmable button may emit both a hardware key and a `MainActivity` launch intent. Keep `KonoHardwareShutterGate` and full key-gesture consumption intact so one physical press cannot enqueue two captures.
- The gate only merges matching key/intent reports from one press and very fast driver duplicates; rapid separate key presses remain valid.
- Hardware shutter diagnostics expose a `deduplicated` counter and `shutter-deduplicated` events.

### 2026-08-13 - Android Shutter Latency And Level Feedback

- Still capture requests CameraX zero-shutter-lag, retaining automatic minimum-latency fallback when the camera lacks PRIVATE reprocessing support or flash disables ZSL.
- Do not move shutter feedback back to JS request time. The black native viewport pulse and heavy haptic originate together from CameraX `onCaptureStarted()` on the UI thread. The successful JPEG callback is deliberately silent and remains the later durability/diagnostic checkpoint.
- `captureFeedbackView` belongs between the native preview/flash layer and camera PNG overlay, so only the viewfinder blacks out.
- `KonoLevelGuide` owns normalized portrait/landscape roll detection, smoothing, flat-phone rejection, stable dwell, and hysteresis. Its double pulse must remain distinct from the single heavy capture confirmation.
- Core-library desugaring is required because cloud sync uses `java.time` while Android still declares minSdk 24.
- Foreground Jelly red-button `KEYCODE_CAMERA`/`KEYCODE_PROG_RED` down and up phases feed the same 520 ms long-press action as the on-screen shutter. Keep volume-down immediate. Generic launcher/Tasker intents are open-only before native camera/listener readiness and become single shots after readiness; only the dedicated `KONO CAM Quick Shot` alias may request a cold-launch single shot.
- Keep Android level-guide intent (`levelGuideRequested`) separate from active accelerometer registration (`levelGuideActive`). Tasker/Jelly launch intents briefly pause the activity, so pause unregisters the sensor while resume restores it whenever it was still requested.
- Filtered Android GIF/video frames come from an on-demand CameraX `ImageAnalysis` use case at `1280x720`, not `PreviewView.getBitmap()`. Keep `STRATEGY_KEEP_ONLY_LATEST`, request conversion only when `KonoMovingCapture` needs a frame, and close every `ImageProxy`. Video targets 24 FPS/up to 1280px but uses real timestamps when heavy effects cannot sustain that cadence.
- Android video keeps reusable overlay bitmaps alive for one recording and writes a constant 24-FPS timeline. `FilteredVideoEncoder.repeatLastFrameUntil` fills missed deadlines using cached YUV without repeating bitmap conversion; report both encoded `frameCount` and processed `uniqueFrameCount` to diagnose device throughput.
- Treat Android background as a hard idle boundary. `handleOnPause` immediately stops the level sensor and cloud work, then schedules CameraX teardown after 500 ms; `handleOnResume` cancels that teardown to tolerate Jelly/Tasker red-button lifecycle bounces. JS `visibilitychange`/`pagehide` also call native `stopCamera`. Cloud uploads are gallery-only, never background.

### 2026-08-14 - Cloud Queue Recovery And Remote Deletion Tombstones

- Android cloud uploads must resolve queued IDs against the current `NativeGallery/<id>.json` record immediately before transfer. Queue snapshots can contain obsolete app-private file URLs after a gallery replacement or deletion.
- A missing optional original or thumbnail falls back to the developed JPEG. A missing developed JPEG or metadata record is abandoned and removed from the queue so one stale item cannot indefinitely block historical uploads.
- Mac deletion first writes `albums/KONO CAM/_deleted/<id>.json`. Android performs an authenticated HEAD before upload, writes `CloudDeletedPhotos/<id>.json` locally when found, removes any matching queue item, and excludes that ID from future enqueue/backfill operations.
- The bucket policy now needs prefix-restricted `s3:DeleteObject` for Mac package deletion in addition to List/Get/Put. Do not grant bucket administration.
# 2026-09-05 stability update

Android capture payload now persists `cropAlreadyApplied`; never infer this from live camera state when processing journaled photos. Native `processPhotoStack` returns `editRecipe`, and replacement accepts it. Gallery Save is guarded against double taps and stale viewer completion. Recovery only scans previous-process journals, yields to captures, and pauses scheduling offscreen. Startup waits for PreviewView STREAMING with timeout. Cloud queue acknowledgement is revision-safe, but immutable upload file snapshots remain pending. See `docs/ANDROID_FIXES_2026-09-05.md` for limitations and remaining work.
# 2026-09-05: Upload screen-awake lifecycle

`KonoCloudSyncManager.setStateListener` exposes native upload-state changes; `KonoNativeBridgePlugin.updateSyncScreenAwake` applies WebView `setKeepScreenOn` only for foreground, enabled, gallery-mode active uploads. Listener is unregistered on destroy and the request clears on pause. Do not replace this with a background CPU wake lock or override manual locking. Release 1.0.2 (3).

# 2026-09-20: Capture pipeline handoff

Android `captureAndSavePhotoStack` still resolves its Capacitor call after development, app gallery write, and Photos export. It additionally emits `nativePhotoDurable` with the web `requestId` after the original JPEG and processing recipe have been synced to disk. Only this durable event may release the JS capture lock early. Continue to track the native job until the original call resolves or rejects; native pending limit is six. The JS `cameraAcquisitionSequence` prevents an older completion from unlocking a newer shot. Gallery entry must wait for accepted queued captures. Preserve the exposure haptic/blackout timing at CameraX `onCaptureStarted` and do not reduce full-size photo, JPEG, focus, or effect quality. Crash recovery still reads journaled captures after a restart.
# 2026-09-05: Quiet UI

Global status toasts were removed entirely at user request in 1.0.3 (4). Keep diagnostic events in the debug report; do not reintroduce bottom-screen announcements. Dedicated gallery upload progress is unchanged.

# 2026-09-08: Gallery photo import

Settings now exposes a multi-image picker. Imports use the preset, intensity, effects, and overlay selections currently active in shooting mode, run through the native final-stack renderer, and enter `NativeGallery` with the imported source as `originalFileUrl`. The imported original therefore remains available to the existing gallery preset editor. Import deliberately sets `skipPhotosExport`; it must not create a duplicate in MediaStore merely by entering the app gallery. Cloud sync remains governed by the normal gallery-mode queue.

# 2026-09-08: Single Use Lab alternative developer

`kono-single-use-lab-processing` is a persisted web setting and defaults off. When checked, every native still-stack payload carries `singleUseLab: true`; queued capture and gallery-draft jobs snapshot this value. Android replaces the normal camera stack with the checked-in Pro 400H cube and dedicated native spatial response. Keep `android/app/src/main/assets/single-use-lab/pro-400h-32.rgb` packaged and run `scripts/test-single-use-lab-route.mjs` when modifying Settings, native payloads, or image processing. Full details are in `docs/SINGLE_USE_LAB_ANDROID.md`.

# 2026-09-18: Grain lattice and RAW import

Darkroom grain no longer samples one disk per grid cell. CPU/GPU use pixel noise plus a rotated quintic-interpolated component, maintaining tone/exposure response without the former visible lattice. Settings importer supports common RAW extensions via `decodeRawPhoto` and AndroidLibRaw 2.0.7 (restricted JitPack repository group). It develops sensor data, not the embedded JPEG, into a full-size 8-bit sRGB PNG source; existing gallery original sidecars then retain that unfiltered PNG for preset edits. Do not claim sensor RAW retention or a 16-bit RAW editor. Native import limits: 64 MB, 32 MP. Keep the decoder's JNI consumer rules and distributed native libraries when shrinking releases; retain applicable LGPL/LibRaw license notices for redistribution.

# 2026-09-20: Release startup verifier regression

The beta.5 signed APK failed at `BridgeActivity` startup with `java.lang.VerifyError` in `KonoNativeBridgePlugin.lambda$captureAndSavePhotoStack`, before WebView initialization. Debug builds opened, so debug-only testing missed it. Refactoring the callback and adding `-dontoptimize` did not reliably fix the generated dex. Beta.6 restores the previous native capture callback and disables release minification/resource shrinking until a release-tested refactor is available. The signed release APK was installed on a clean Android 35 emulator, opened to camera, and produced a MediaStore JPEG via volume-down shutter. Always install and launch the signed release APK on an emulator or device before handing it over; compiling alone is insufficient. The tested deliverable is `dist/android/KONO-CAM-Beta.apk` (versionCode 9).


## Beta.15 — USB preference synchronization (2026-10-02)

Added KonoSettingsSyncPlugin and web/settingsSync.js. Each of 20 persistent preferences gets an independent timestamp and device identity; incoming changes wait for pending captures/saves before the WebView reloads. External app files expose outgoing.json and accept incoming.json for the Mac companion. This is separate from photo/cloud synchronization and excludes credentials/permissions/session-only adjustments. Node settings-sync, navigation and gallery-save regression checks passed. Companion sources and notes: Documents/Codex/2026-10-02/can/outputs.
# Beta 20 cloud lifecycle and updates

Beta 23 restores the pre-redesign Beta 21 UI at the user's request. PNG camera overlay and previous viewfinder geometry are active again. The coded shell, new styling, spacing/snap changes and legacy toggle from Beta 22 were removed. Keep version codes increasing so rollback installs without deleting app data.

Cloud transfers can run on the camera page via allowCameraSync (default true), persisted in encrypted-cloud-config preferences alongside existing settings. Actual backgrounding always pauses, irrespective of preference. Native lifecycle clamps delayed JS mode changes to background. S3 connections are tracked for immediate disconnect on pause, including PUT and HEAD.

Updates are downloaded/checksummed/package- and signature-verified by the cloud worker before updateVersionCode becomes available. preparedRelease describes cache/kono-latest.apk. updateReady gates web prompts; the installer no longer downloads. Prompts are Gallery-only. Do not restore download-on-confirm behavior or allow work in background.

## Beta 36 - synced photo dates (2026-10-05)

Cloud manifests retain the original `createdAt`. Android album exports now write
that date into MediaStore DATE_TAKEN and JPEG EXIF with UTC offset, without pixel
recompression. Existing exports get one date repair per revision using
`photoExportDateV1` receipts; a removed phone-album copy is not recreated by repair.
The web gallery uses `web/galleryOrder.js` for descending date and stable ID order,
matching the native index. Pagination offsets never determine presentation order,
and null offsets must not be interpreted as zero. See `docs/SYNCED_PHOTO_ORDER.md`.

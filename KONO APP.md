# KONO APP

Future goal: [Sony a6400 SD-card JPEG import with date range and deduplication](docs/SONY_SD_IMPORT_GOAL.md). Requested 2026-10-05; not implemented.

## 2026-10-05 Beta 44 Camera Return Orientation Handoff

- Explicit page intent now owns orientation; the return animation cannot enable gallery rotation again.
- Committed landscape returns request portrait and wait for stable viewport dimensions before revealing the camera. A second resize restarts the stability window; backgrounding/reset cancels obsolete returns. Failed rotation leaves the gallery usable.
- Landscape swipe prewarming is deferred until return is committed. Framework window rotation uses jump-cut because the app covers resizing and animates its own page reveal; the intermediate crossfade still spun an old gallery snapshot in device recordings.
- Beta 43 was installed but user observed a portrait gallery flash and a small camera shell flash. Beta 44 keeps the gallery background opaque while layout settles, prepares full-screen native geometry under the gallery cover, and uses the same guarded reveal for warm/cold returns. Native expanded-preview confirmation now resolves after the UI-thread update.
- Focused handoff, view-memory, viewfinder, gallery rotation/gesture and transition checks pass. Native orientation request/layout logs are available under KonoOrientation for device verification.
- Final signed code 47 installed on the cable-connected JELLYS0000015609, preserving data. Four repeat page-switch scenarios passed in both camera sizes; recordings confirm that the intermediate live portrait gallery and small-before-full camera reveal are covered. Android unit tests and focused web regressions pass. A brief black cover remains during window resizing; hands-on animation feel still needs user confirmation.
- Final APK SHA-256: 3203c1c0f9ea055c13c4de7d8f6f8cca6617baa6c253f50127832cd964b4bb27. Archived in iCloud under Apps/KONO CAM/Android/Releases/1.0.5-film-beta.44/KONO-CAM.apk. No AWS publication in this pass.

## 2026-10-05 Beta 42 View Memory And Rotation Stabilization

- Separate preferred viewfinder size from its temporary visibility. Warm and cold gallery returns restore the last full/small mode; stopping the camera no longer erases the choice.
- Remove fixed-orientation seeding plus delayed FULL_SENSOR command. Native now makes one requested-orientation change per committed page change.
- Gallery orientation follows explicit page intent, not hardware-active/stopping flags. Prewarming retains gallery rotation until return finishes; stale bridge replies are revision-guarded.
- Regression tests cover full/small restoration, hardware stop without portrait relock, prewarm without rotation change, and a single native orientation command.
- Code 45 installed on both Wi-Fi phones. Primary-device check: hold to full screen, swipe to landscape gallery, wait beyond warm-camera shutdown, then Camera returns to full screen. Physical rotation while holding/moving the phone still needs user confirmation.

## 2026-10-05 Beta 41 Viewfinder Hold Ownership

- Camera swipe start no longer steals pointer capture from the viewfinder. The viewfinder captures its own pointer so move/up events reach the hold handler; swipe events still bubble to the parent and movement cancels the hold.
- Added a regression test asserting no parent pointer capture for viewfinder touches, while retaining it elsewhere. Existing hold/tap/swipe and brightness tests remain passing.

## 2026-10-05 Beta 40 Shooting And Landscape Gallery

- Long-press viewfinder for 450ms to enter/leave full screen with haptic confirmation; short taps in full screen capture photos. Movement/cancellation suppress both actions.
- Counter-rotate the visual guide orientation reference; retain the existing center tilt behavior and bubble morph.
- Camera pages use full window brightness. Gallery/settings/background restore system brightness (-1), not a global system-setting change.
- Enter rotatable gallery using tracked physical camera orientation before enabling full sensor rotation; suppress the transient wrong-orientation gallery layout with a bounded fallback.
- Landscape gallery uses dynamic viewport height, centered aspect-preserving photos, no inherited vertical scroll, and absolutely positioned import/empty UI. The dynamically inserted import menu previously pushed the strip down and enabled unwanted vertical offset of the rail.
- Android unit tests, viewfinder gesture/brightness tests, gallery pagination/gesture tests and camera-transition checks pass. Broader legacy stability/long-press invariant checks still report failures and are not claimed as passing.
- Installed code 43 on the primary Wi-Fi debug phone. Verified long-hold entry and exit visually, shooting brightness override 1.0, automatic landscape gallery entry with correctly aligned strip/rail, and gallery brightness override restored to system (NaN in dumpsys display). Physical guide rotation direction still needs hands-on confirmation.

## 2026-10-05 Beta 39 Rainbow Core Matching

- Removed Lith Print and Ektar 100 from the camera picker; retained legacy recipe compatibility for existing photo metadata.
- Traced original Rainbow vignette, LUT, grain, tint, bloom, dust and frame order. Native Rainbow now bypasses KONO creative film/darkroom processing and places vignette before LUT, grain before tint, dust afterwards.
- Kept Single Use Lab isolated and prevented cached vignette bitmap recycling.
- Exact soft-light equation and base-color preservation passed a real-device GPU instrumentation test; classifier, route and removed-camera compatibility checks passed.
- Full parity remains incomplete: original config/tints, blur parameters, bloom and day/color frame textures are missing; grain placement and dust geometry require further validation. See docs/RAINBOW_ORIGINAL_PROCESSING.md and the parity progress tracker.

## 2026-10-05 NOMO Camera Parity Audit Tracker

- Living camera-by-camera inventory, special-camera list, implementation gaps and progress checklist: [NOMO Camera Parity Progress](docs/NOMO_CAMERA_PARITY_PROGRESS.md).
- Audited 53 active NOMO cameras plus two KONO studies; all 55 referenced-asset records pass structural checks. This does not certify original visual parity. No app behavior or APK changes in this audit.

## 2026-10-05 INS A Original Water Blending

- Beta 38 / code 41: original NOMO decompilation confirms Water uses GPUImage polynomial soft-light at v / 10, not Screen. INS A v=10 remains full opacity; corrected Android GPU, CPU fallback and web preview paths instead of arbitrarily weakening the texture.
- Frame opacity and random one-of-three Water selection remain unchanged. Existing photos are not rewritten. See docs/INS_A_WATER_BLEND.md for source evidence and formula.
- Water regression checks, frame-set tests, web syntax and Android unit tests pass.

## 2026-10-05 INS 70 Square Capture And Transparent PNG

- Included follow-up: Frames groups randomized variants into seven set cards. Selection includes its associated textures/stages without replacing the chosen color camera; historical variant selections/favorites map to the set. Native rendering randomizes frame/water plus independently seeded dust/grain/leaks. Actual set grain textures do not double with procedural grain.
- Native level guide side lines animate quarter-turn orientation changes over 280 ms along the shortest rotation, and interrupted rotations retarget from their current angle. Animators stop when hidden/detached. Rotation math has dedicated Android unit tests.

- Beta 37 / code 40: INS 70 captures square image content and has a square expanded native viewfinder. Its approved paper frame retains its portrait shape.
- Captures/imports and saved INS 70 edits export both the normal white-background JPG and a lossless PNG with clean transparent exterior/shadow. One local gallery record owns both files; replacing a preset refreshes/removes the PNG, and local deletion removes it.
- Other frames are unchanged. Companion PNGs are local/export-only; current cloud sync continues with its existing JPEG/original route.
- Focused INS 70 checks, gallery save race tests, Android unit tests and signed release build are checked. Legacy web invariant suites still contain unrelated iOS/video/three-column assumptions and do not all pass. No physical-device verification or AWS publication is implied.


## 2026-10-03 Repeated Update Prompt Fix

- Beta 19 / code 22 adds native and UI installed-version guards and clears stale cached update flags on launch.
- `KonoCloudUpdatePolicyTest` covers equal, older, absent, and genuinely newer advertised versions; Android unit tests and JS syntax checks passed.
- This supersedes the source-only follow-up described below. Installed beta 19 / code 22 on `JELLYS0000060902` with data-preserving USB replacement to stop the stale beta-18 prompt immediately. AWS publication is separately verified.

## 2026-10-03 Cloud Progress Update Test

- Second updater verification passed on `JELLYS0000060902`: beta 18 / code 21 installed through Android with originating package `com.konocam.app`. Both phones now match.
- On this phone the missing prompt returned after an app restart. Existing beta-17 prompts are suppressed for the session after being offered, and discovery waits behind sync.
- Prepared and unit-tested `KonoCloudUpdatePolicy` to prevent an installed version from being offered via a stale cached availability flag. This follow-up is source-only, not included in the already-published beta 18; ship with the next distinct version code.

- Beta 18 / code 21 adds shared-gallery record counts and per-file download progress, with an MB fallback for unknown sizes.
- Progress updates are throttled to 500 ms. Already-cached photos count as checked records, not new downloads.
- Update discovery now runs before photo downloads to avoid waiting for a large sync pass.
- Android unit tests, signed release build, and existing signing-certificate verification passed.
- Publish this build through the existing private AWS latest APK/manifest path, not USB installation, to test the in-app updater on the connected beta-17 phone.
- Updater test passed on `JELLYS0000015609`: Android reports code 21 / beta 18, installation through `com.google.android.packageinstaller`, originating package `com.konocam.app`. No USB install was used for beta 18.

## 2026-10-03 Shared Gallery And AWS Updates

- Android release `1.0.5-film-beta.17`, version code 20, signed with the existing update key.
- Shared photo cutoff is fixed at 3 October 2026 midnight Europe/Rome; older photos remain local.
- Gallery-only bidirectional sync preserves developed JPEG, original, thumbnail, and editing recipe.
- Durable deletion queue and AWS tombstones propagate deletion to synced app galleries, without deleting device Photos exports.
- Private fixed-key latest APK/manifest publication; installer verifies checksum, package, version, and signing certificate and requires Android consent.
- Installed successfully on first debug-connected phone `JELLYS0000060902`; camera reports ready and gallery loads.
- Android unit tests and release/signature checks passed; cloud instrumentation compiled but was not run. AWS CLI list/write/read/delete permission smoke test passed using a temporary object.
- Full `check:web` still reports four iOS-only long-press assertions. Android camera/gallery invariants and gallery-save race checks passed.
- AWS latest APK and manifest published; completed APK and nonsecret guide archived under iCloud Projects/Jelly Camera and Music/Apps/KONO CAM/Android/1.0.5-film-beta.17.
- Remaining verification: second-phone installation, matching cloud configuration, cross-device capture/edit/delete sync, and future update installer flow. Do not describe those as tested yet.
- Protocol and setup: `docs/SHARED_GALLERY_AND_UPDATES.md`; publisher: `scripts/publish-cloud-update.mjs --publish`.

Last updated: 2026-08-07 22:58 CEST

Canonical requested note path:
`/Users/konradparada/Library/Mobile Documents/iCloud~md~obsidian/Documents/Greenhouse/Dev/KONO APP.md`

Current blocker: macOS denies Codex access to the iCloud Obsidian folder with `Operation not permitted`. Until that permission is fixed, this local repo note is the fallback source of truth.

## Current App Shape

- Hybrid Capacitor app with web UI in `web/`, an iOS native bridge in `ios/App/App/AppDelegate.swift`, and a native Android photo/GIF/video bridge under `android/`.
- Correct Xcode project: `ios/App/App.xcodeproj`.
- Mobile camera now defaults to native `AVCaptureSession` instead of browser `getUserMedia`.
- UI remains HTML/CSS/JS inside Capacitor.
- Gallery, Settings, camera list drawer, and favorites drawer now use the Concept B compact-camera UI direction with dark mode as the default and adaptive theme options.
- Desktop/import workflows still use the web renderer.

## Devlog

### 2026-10-02 - Aspect-Safe Rotated Gallery

- Rotatable landscape gallery browses along the phone's long edge (horizontal),
  with Camera/Settings, selection controls and upload status in a left rail.
- Thumbnail boxes preserve individual photo ratios and use contain rather than
  crop. Portrait masonry row spans update on resize without reloading images.
- Pagination and thumbnail preloading support both scroll axes; gallery swipe
  return is portrait-only to avoid intercepting sideways browsing. Camera button
  and hardware red-button return remain available in landscape.
- Viewer side controls now support narrow Jelly Star landscape screens too.

### 2026-10-02 - Clean Viewfinder And Gallery Rotation

- Viewfinder tap toggles expanded native sensor preview; FIT_CENTER prevents
  additional cropping. Camera PNG, corner masks and controls are hidden, while
  B&W preview selection remains active. Tap again or Back restores the shell.
- Red programmable button from gallery/viewer/settings/drawers returns to camera
  only. Its matching release is consumed, so navigation cannot also take a shot.
- Added saved, default-off Rotate gallery with phone setting. Native gallery
  uses full-sensor UI orientation; camera/settings retain portrait lock. Files
  and capture orientation metadata are not rewritten.
- Unit tests, Java compilation, JS syntax and navigation gesture tests pass.

### 2026-10-02 - Highlight Priority Metering

- Added persisted, default-off toggle beside monochrome viewfinder.
- Android samples a reusable 48x36 preview once per second, targeting broad
  bright regions for AE only, without triggering AF. Uses -0.7 EV compensation
  within the device range; unsupported region metering retains compensation.
- Sampling pauses during photo processing/manual focus and stops with camera
  teardown. No ImageAnalysis stream, shutter wait, or output-quality change.
- Uniform/dark scenes use center; isolated hot pixels cannot steer metering.
- This is custom highlight-oriented AE, not a vendor-provided metering mode.

### 2026-10-02 - Optional Monochrome Viewfinder

- Added persisted Black-and-white viewfinder toggle, off by default.
- Android desaturates only the compatible CameraX preview display layer with a
  hardware color matrix. Camera shell and captured JPEG processing stay unchanged.
- Browser shooting preview uses CSS grayscale; setting reapplies on camera start.

### 2026-10-02 - Photo-First Gallery Viewer

- Photo stage fills available screen space without the old width cap, extra
  margins, rounded border or short-screen height cap. Images remain contained,
  never cropped or stretched.
- Preset, camera name, Save and Delete sit in a compact separate bottom dock;
  wide landscape screens use a side dock. Only Close overlays the photo.
- Existing IDs, save/delete behavior and media loading remain unchanged.
- Added layout invariants. Full web checks still stop at existing unrelated
  iOS long-press/GIF/video bridge checks.

### 2026-10-01 - Faster Physical Jelly Shutter Configuration

- Disabling double/long shortcuts alone did not reduce the firmware wait.
- Selecting Programmable key / None passes vendor key 401 directly to KONO in
  4-9 ms. Four physical presses reached exposure and JPEG callbacks; three
  unqueued shots took 466-480 ms from physical down to exposure, compared with
  about 980 ms using the app-launch shortcut. One close follow-up waited longer.
- Faster mode is left enabled. It no longer opens KONO through the system
  shortcut from other apps. Original launch assignment remains stored; selecting
  Shortcut settings restores it. No APK change or quality reduction needed.

### 2026-10-01 - Hidden Android Status Bar

- Release 1.0.5-film-beta.8 (code 11) hides only the top status bar on creation,
  resume and regained window focus using AndroidX window insets. Navigation
  controls remain available; an edge swipe can reveal the status bar temporarily.
- No camera geometry, capture processing or global device settings were changed.

### 2026-10-01 - Android 16 Jelly Button Compatibility

- Recognize the Jelly Android 16 MAIN/LAUNCHER shortcut intent, retain legacy
  blank-action handling, and support direct Jelly vendor key 401. Ready launch
  intents dispatch synchronously; cold opens still do not shoot.
- Installed signed release 1.0.5-film-beta.7 (code 10) over the existing app
  without clearing data. Three physical red presses and three volume presses
  each reached exposure and JPEG callbacks. Capture quality was not changed.
- Physical red press to exposure measured 968-985 ms versus volume 495-530 ms.
  Firmware waits 501-503 ms after red-button release before sending the intent.
  Native CameraX request to exposure measured 257-294 ms across these six shots.
- Android unit tests, signed release assembly, release lint and the focused
  capture-pipeline JS tests passed. Generic web checks stop on existing
  iOS-specific long-press assertions. Details: docs/ANDROID16_RESPONSIVENESS.md.
- No GitHub/store push. APK: dist/android/KONO-CAM-Beta.apk.

### 2026-08-25 - Full-Quality Android Shutter Latency Pass

- Normal Android still photography now binds only CameraX Preview plus full-resolution ImageCapture. The 1280x720 RGBA ImageAnalysis stream is attached lazily for GIF/video and removed when moving capture finishes, so it no longer competes for camera stream bandwidth during ordinary photos.
- JPEG quality remains 96, the full native ImageCapture path remains active, and no preview-frame or reduced-resolution still fallback was introduced.
- Native exposure diagnostics now include `requestToExposureMs`, measured immediately before CameraX `takePicture()` through `onCaptureStarted()`, so physical Jelly Star reports can compare actual sensor-start latency against the previous approximately 527 ms trace.
- Web/stability checks, Android Java compilation, unit tests, release assembly, and APK v2 signature verification pass. Signed APK: `dist/android/KONO-CAM.apk`, 60,807,551 bytes, SHA-256 `2a8ec804dada30f0f08d4b019413d472fe6f7845309887a4f46a487633e781d5`. No GitHub/store push was performed.

### 2026-08-07 22:58 CEST - Android-To-Mac Photo Pipeline Parity

- Android remains the visual reference and its image renderer was not changed. Future Android cloud recipes now transport the previously omitted fade value and exact grain/dust/light-leak/vignette/stack selections.
- Fixed the Mac LUT decoder swapping red and blue, and changed Mac processing from linear RGB to the display-sRGB space used by Android.
- Replaced Mac's approximate exposure/contrast/saturation/temperature/tint/highlight/shadow/fade processing with Android's shader equations. Sharpen and disposable softness now use the Android source-neighbor, radius, and edge-mask math.
- Mac overlay processing now uses Android-compatible selection indices, Java-stable hashes, alpha values, orientation gates, blend modes, tiling, ordering, frame regions, and McDonald's/Lunar Rabbits transforms. Camera catalog parameters decode safely whether stored as strings, numbers, or booleans.
- The phone-developed JPEG remains the exact initial Mac preview. Ordinary adjustment changes apply deltas to that developed baseline, preventing legacy photos with incomplete texture metadata from jumping to a different look. Filter/overlay/crop/rotation changes re-render from the immutable original through the parity pipeline.
- Uploaded recipes populate camera, intensity, rotation, crop, all phone tone/color values, fade, grain, dust, light leak, vignette, softness, and deterministic overlay state. Reset restores that loaded recipe; Save makes the saved result and recipe the next baseline.
- Eight Mac tests pass, including legacy recipe decoding, mixed camera metadata, real LUT output, Android tone/detail equations, and McDonald's/620 B special-frame paths. Web checks and Android metadata compilation pass. Rebuilt, signed, installed, and launched `/Applications/KONO CAM.app`, and refreshed the Desktop copy.
- Rebuilt metadata-complete signed APK: `dist/android/KONO-CAM.apk`, SHA-256 `ca0178afdd12fac7c2948019514b219aa90e8732b283d05e3656135a6bb12eb3`, using the existing update certificate. No GitHub or store push was performed.

### 2026-08-07 22:09 CEST - Existing Android Photos Backfilled And Mac Preview Matched

- Android cloud sync now scans existing `NativeGallery` photo metadata inside its background/gallery WorkManager job, so photos taken before cloud sync was enabled enter the durable upload queue too.
- Successful uploads write app-private receipts. Backfill skips receipts and existing queue entries, while editing/replacing a photo invalidates its receipt and queues the updated version again. Invalid legacy records are skipped without blocking valid photos.
- The Mac companion now opens the uploaded phone-developed JPEG as its exact initial preview instead of immediately approximating it through the Mac renderer. The uploaded recipe still preloads camera, intensity, overlay seed, KONO effects, manual adjustments, rotation, and crop controls; changing a control renders from the immutable original.
- Mac refresh invalidates developed/thumbnail/recipe cache entries when a manifest `updatedAt` changes, and Reset returns to the uploaded phone recipe rather than generic defaults.
- Verification passed: five Mac tests, all web checks, Android Java/test compilation, all 15 Jelly emulator instrumentation tests, Mac app signature verification, and exact signed-APK cold launch with no fatal event.
- Signed APK: `dist/android/KONO-CAM.apk`, 60,707,529 bytes, SHA-256 `1aa20f83caa46ce6601fab8996003f1d28b11f592fe40c5194017c48b00861c4`. Mac app: `dist/macos/KONO CAM.app`. No GitHub or store push was performed.

### 2026-08-07 21:38 CEST - Visible Android Cloud Upload Progress

- Android Gallery now shows live cloud-backup state, including `Uploading N/M images`, waiting count, paused/error state, setup-required state, and completion.
- Upload progress is persisted by the native worker and includes photos queued while a batch is already running. The web UI polls only while Gallery is visible, so camera mode receives no upload-status polling work.
- Added stability assertions and Android instrumentation coverage for the native progress fields. All web checks and Android Java/test compilation pass.
- Rebuilt signed `dist/android/KONO-CAM.apk`: 60,707,529 bytes, SHA-256 `880673b4b4d2b26b4cd6d7f5573118ba02fc91cc9bad346f6ad69cd00fe10d94`, using the existing update certificate.
- Emulator runtime verification remains blocked because macOS reports only about 604 MB free and the Android emulator rejects startup for insufficient disk space. No GitHub or store push was performed.

### 2026-08-07 21:13 CEST - KONO Cloud Destination Configured

- Confirmed the restricted `codex-album-uploader` AWS profile and bucket `konrad-photo-portfolio-082237395700-eu-west-3-an` in `eu-west-3`.
- Changed the shared KONO object prefix from the placeholder `photos/` to the existing `albums/KONO CAM/` folder across Mac, Android, web settings, cache paths, and cloud-format documentation.
- Removed hardcoded Mac save/cache roots so all object keys now derive from the configured prefix.
- Configured the local Mac companion without exposing credentials: public settings are in app preferences and the secret remains in macOS Keychain.

### 2026-08-07 21:05 CEST - Shared App Logo On macOS

- The Mac companion now uses the same 1024px black `KONO CAM` master artwork as the mobile app.
- `scripts/build-macos-companion.mjs` generates a complete multi-resolution `KONOCAM.icns` during every build and packages it through `CFBundleIconFile`, so future Mac builds retain the icon automatically.
- Rebuilt and ad-hoc signed `dist/macos/KONO CAM.app`; bundle metadata, icon resource, code signature, and launch were verified.

### 2026-08-07 09:35 CEST - Android Signed-Release Launch Crash Fixed

- Reproduced the crash from the exact signed APK. It was release-only: R8 kept the native bridge class but removed Capacitor's runtime `@CapacitorPlugin` metadata, causing a null dereference when `startCamera` checked camera permissions.
- Android release rules now retain Capacitor annotation attributes/interfaces as well as the bridge class. The stability check fails if that protection is removed.
- Rebuilt and installed `dist/android/KONO-CAM.apk`. Clean first launch survived the permission flow, and two camera-authorized cold launches reached `KONO camera ready` without a fatal exception.
- Artifact: 60,564,879 bytes, SHA-256 `8fae8251d5484009f4c92bbb47be385adba952502c7d9c58b01e36a929c6414b`, signed with the existing update certificate. No GitHub/AltStore push was performed.

### 2026-08-07 03:08 CEST - Android Capture Durability And Performance Hardening

- Android CameraX now writes every accepted exposure directly to an fsynced app-private pending-capture journal before asynchronous filter/gallery work. Startup resumes interrupted entries; processing failure stores the exact same raw frame instead of recapturing.
- Reused one OpenGL ES context, base/overlay shader programs, source/output textures, and unchanged LUT texture across photos. LUT/manual effects and NOMO overlays now finish before one chunked GPU readback, including the existing camera-specific region/frame geometry.
- Reused the source texture as the overlay ping-pong target, so fused overlays do not require a third full-resolution render target. GPU readback and CPU fallback both use roughly 2 MiB row chunks instead of full-frame transfer arrays.
- Added a maintained native gallery index, capture-aware visual deferral, cached off-thread camera-overlay decode, latest-only geometry updates, lifecycle-bound CameraX background/resume, and a bounded 10-entry startup hardware-shutter queue.
- Android no longer creates gallery DOM while Gallery is hidden. Background thumbnail warming is cancellable, sequential, and capped at 12; visible thumbnails load near the viewport with no more than two Android decodes at once.
- Enabled R8 plus resource shrinking for production release. Android asset preparation removes redundant payloads and losslessly converts selected PNGs to WebP; the current copy removes 64 files, converts 23 PNGs, and saves 77.1 MiB.
- Added pending-capture and gallery-index instrumentation tests plus cold-camera, durable/processed shutter, and gallery open/scroll Macrobenchmarks. All web checks, Android lint, debug/release/benchmark assembly, all 13 emulator instrumentation tests, and all three five-iteration Macrobenchmarks pass without an ANR or fatal event.
- Host-GPU Android 15 emulator regression baselines: 890.69 ms median cold initial display, 418.36 ms median shutter-to-durable, 1,056.86 ms median shutter-to-processed, and 19.53/32.69/48.65/83.42 ms gallery frame CPU P50/P90/P95/P99. These are not physical Jelly Star performance predictions.
- Current generated release APK is `android/app/build/outputs/apk/release/app-release.apk`, 60,564,879 bytes (approximately 58 MiB), SHA-256 `c60472116a273c7e941fea8ba7c2bfc535abd8439f7c28d28fa51d8afc811772`, versus the prior approximately 76 MiB unshrunk build. Physical Jelly Star performance, real camera/flash, thermal, memory, and long-session testing remain required. No Spektrafilm work and no GitHub/AltStore/release push were performed.

### 2026-08-03 00:52 CEST - Android Always-Camera Resume And Moving Capture

- Android now returns to the shooting surface after Home, app switching, and screen off/on. Native resume events clear gallery viewer, selection mode, settings, drawers, and transition offsets before CameraX restarts.
- Added Jelly hardware paths for volume, camera, and programmable red key events. A second launcher target named `KONO CAM Quick Shot` safely queues one cold-launch photo until the camera is operational; the ordinary launcher does not auto-capture.
- Android out-of-focus mode now sets real Camera2 lens distance for close/far on supported cameras, falls back safely on fixed-focus cameras, and restores normal autofocus after a still or before GIF/video.
- Added bounded filtered GIF capture with normal/boomerang variants and a working gallery loop toggle. Added bounded filtered H.264 video capture that processes/encodes one viewfinder frame at a time, uses no audio, and caps recordings at 30 seconds.
- Native Android gallery listing/viewing now includes photo, GIF, and video records plus thumbnails; all variants share the UUID prefix so app-only deletion removes every sidecar without touching exported MediaStore copies.
- Emulator proof: Quick Shot saved a real filtered photo; GIF saved/previewed at 480x720; a three-second video hold saved a readable 512x768 H.264 MP4 at about 7.3 FPS; close-focus used a supported 20-diopter manual request; nine native device tests pass.
- Final signed APK: `dist/android/KONO-CAM.apk`, 80,025,494 bytes, SHA-256 `512715abb873b49f75cf656d9acf040783f2d1421205ad070c8553911ff0f942`; APK Signature Scheme v2 verification passed with the existing update certificate.
- Spektrafilm remains excluded from Android assets, runtime, dependencies, and this implementation. No GitHub/AltStore push was performed. Physical Jelly Star testing remains required.

### 2026-08-02 16:00 CEST - Android Fixed Preview And Aspect-Safe Overlay

- Android camera UI and live-preview target rotation now stay portrait while the orientation sensor continues rotating saved JPEG output. Both simulated landscape directions kept the 480x854 Jelly-sized activity portrait and produced landscape 1856x1467 gallery records.
- Removed the Android-only full-viewport overlay stretch. Camera PNGs retain their source aspect ratio and fit by height, with black side margins on wider screens instead of squished artwork or cropped controls.
- Native overlay rendering now uses aspect-preserving `FIT_CENTER`, and the native camera parent/shell use black backing so transparent overscan does not reveal the web UI.
- Added a small native four-corner cut mask above the overlay to hide bright/green rounded PNG edge pixels on the Jelly layout without changing viewfinder or control geometry.
- Added stability invariants that reject sensor-driven preview target rotation, non-uniform Android overlay sizing, or removal of the native corner mask.
- Verification: 480x854 Jelly emulator visual checks, left/right sensor injection, two landscape captures, seven connected Android tests, web checks, Java compilation, and diff whitespace checks passed. Physical-device validation remains required.
- Updated signed APK: `dist/android/KONO-CAM.apk`, 79,861,430 bytes, SHA-256 `370234290b61f5c38f5ea7de54396345b3e77f15e98e687aa51c8bfdea351108`; the existing update certificate was reused.
- No GitHub/AltStore push was performed.

### 2026-08-02 15:15 CEST - Android Still-Photo Completion Pass

- Scope remains Android still photos only. GIF/video stay disabled and Spektrafilm remains excluded from the Android assets, runtime, and dependency graph.
- Corrected the release-test setup and proved a ten-press burst produces ten distinct local photos in 10.3 seconds on the 192 MB Jelly-sized emulator, without a fatal error, out-of-memory event, or rejected shutter.
- Proved an accepted capture still completes when the app is immediately backgrounded or the screen is switched off; reopening returns to camera mode with an enabled native shutter.
- Reduced the OpenGL ES offscreen EGL surface to 1x1 because rendering already uses an image-sized FBO, removing a redundant full-photo GPU allocation.
- MediaStore export failure no longer rejects or duplicates a capture after its app-private processed/original files are safely written.
- Fixed Android camera-specific overlay asset lookup and ported region-aware frames, cropped-to-photo frames, orientation-only overlays, tiled blends, and stable randomized frame selection. INS A, INS 70, Lonesome, McDonald’s, Lunar Rabbits, and 620 B all completed emulator captures; Lonesome intentionally keeps the safe simplified layout path.
- Fixed gallery preset Save metadata: the processed file, camera name, thumbnail, and `filterFilename` now update together while the original sidecar remains unchanged. Runtime re-edit/Save kept the gallery count stable and survived reload with the new preset selected.
- Android debug builds now use `com.konocam.app.debug`, so device tests can coexist with the release app without replacing its signature or data.
- Verification now includes seven connected Android tests, full web checks, Android lint/debug assembly, portrait/landscape special-camera captures, gallery re-edit/Save, rapid burst, background capture, and screen-off capture.
- Final signed APK: `dist/android/KONO-CAM.apk`, 76 MB, SHA-256 `b323e240fdd23a6edaaa04d389ae7a5efb7193c50ee089f0da6683e454e2b168`.
- No GitHub/AltStore push was performed. Physical Unihertz Jelly Star and mainstream-phone validation is still required before calling the Android port release-proven.

### 2026-08-02 14:17 CEST - Android Photo Reliability And Signed Release

- Kept Android strictly still-photo only: GIF/video and Spektrafilm remain excluded, while iOS/web behavior is unchanged.
- Fixed lifecycle shutter reliability so a background/lock request waits for an accepted still capture instead of stopping CameraX mid-shot.
- Added a native memory-class photo-size budget: low-memory devices process at a bounded maximum side while higher-memory phones retain larger output.
- Added six device tests covering gallery file lifecycle, invalid/moving record exclusion, EXIF rotation, front-camera mirroring, LUT application, and memory-size mapping.
- Added Java 21-pinned Android build/test commands and a repeatable signed APK build. The private update key and credentials are ignored by Git and must be backed up together.
- Removed CameraX View's unused transitive CameraX Video/Media3 runtime; the final Android dependency graph and APK contain no video or Spektrafilm payload.
- Verified the signed release can cold-launch and capture/store photos at 480x854, 720x1280, and 1080x1920 emulator sizes. Full web checks, Android lint/debug build, and all six native tests pass.
- Output: `dist/android/KONO-CAM.apk` (signed, APK Signature Scheme v2). No GitHub/AltStore push was performed.
- Remaining proof: physical Unihertz Jelly Star and one mainstream Android phone should repeat flash, both landscape directions, front mirroring, rapid shutter, background-during-capture, memory, and long-session checks.

### 2026-08-02 14:00 CEST - Android Photo-Only Stabilization

- Scope: Android is currently still-photo only. GIF/video controls and dependencies are disabled on Android, and Spektrafilm/Spektra is replaced by a disabled shim with no profile/LUT data; iOS/web behavior is preserved.
- Added/verified CameraX rear/front capture, flash requests, crop/zoom persistence, orientation-aware JPEGs, bounded rapid shutter handling, native OpenGL ES 2 LUT/effect processing, NOMO overlays, app-private processed/original/thumbnail records, and MediaStore export to `Pictures/KONO CAM`.
- Added/verified background gallery preload, horizontal landscape cards, full photo viewer, original-sidecar preset drafts, explicit Save/export with local preview replacement, and local multi-delete that does not remove MediaStore copies.
- Fixed native gallery totals after local deletion and made Android native listing count only valid photo records, ignoring old moving-media records and missing files.
- Verification: web checks, Android unit checks, lint, debug APK build, and Jelly-sized emulator smoke tests passed. Physical Unihertz Jelly Star orientation/flash/mirroring/performance testing remains required.
- Scope note: no GitHub, AltStore, or release push was performed.

### 2026-07-11 03:21 CEST - Stability, Gallery, And Native Capture Hardening

- Native camera operations now share one queue-owned state machine, preventing still, GIF, video, switch, and stop operations from racing each other.
- Camera switches are transactional: the web path acquires and starts the replacement stream before stopping the old one, while native input replacement rolls back if configuration fails.
- Native stop requests received during capture are queued and resolved after capture processing, rather than being rejected and leaving JS/native camera state out of sync after backgrounding.
- Filtered video capture is bounded by duration, frame count, and encoded-input bytes; it uses real capture timestamps, processes/appends one decoded frame at a time instead of retaining a full `CGImage` array, and removes temporary files on success or failure.
- Rapid shutter capture now has explicit count/byte backpressure before haptics. Gallery-storage failures retain captures in the queue and retry instead of silently dropping the job.
- Gallery metadata now merges native and IndexedDB records instead of hiding legacy/fallback records whenever any native item exists.
- Native gallery identity now preserves complete UUIDs. Delete/reprocess resolves the metadata record first, and native deletion reports success only when related processed/original/thumbnail/metadata files are actually gone.
- Thumbnail load failure is non-destructive: the card retries the full image and then shows `Preview unavailable`; it never deletes the photo merely because a thumbnail failed to decode.
- Gallery preset rendering is serialized and token-guarded, preventing stale rapid preset changes from replacing the latest preview. Preset editing is disabled for GIFs/videos rather than flattening them to JPEG.
- Gallery swipe handling now has one pointer-event owner. Transition-end renders also re-check active capture state before replacing the grid.
- Mobile Gallery is a fixed, viewport-sized scroll owner. The incorrect equal-row virtualizer was disabled for the variable-height masonry grid; experimental Infinite mode now keeps loaded cards instead of silently trimming them.
- Viewer object URLs are tracked/revoked, and the viewer can scroll on short/landscape screens instead of clipping actions.
- Browser camera autostart no longer triggers a permission prompt without a confirmed browser grant. Native Capacitor camera startup behavior is unchanged.
- Capacitor was updated from 8.3.1 to 8.4.1, Node 22+ is declared, all npm audit findings were resolved, and the browser title is now `KONO CAM`.
- AltStore GitHub publishing now requires a clean worktree whose HEAD matches GitHub `main`, and rebuilds the IPA by default; each guard has an explicit emergency override.
- GitHub Actions now runs the Node 22 install, all web/stability checks, and production dependency audit on pushes and pull requests.
- Verification: 85 web/source invariants pass, `npm audit --omit=dev` reports zero vulnerabilities, browser checks pass at 390x844 and 844x390 with no console errors, and the unsigned generic iOS Debug build succeeds with Capacitor 8.4.1.
- Scope note: no GitHub push or AltStore release was performed. Physical-device camera, Photos, GIF, and video behavior still requires an iPhone smoke test.

### 2026-06-02 17:35 CEST - Gallery Viewer And GIF Layout Fixes

- Request: fix gallery viewer glitches when opening images/GIFs, fix horizontal GIFs stretching vertical, improve GIF framerate, and make the gallery adapt so mixed image sizes do not leave visual gaps.
- Change: gallery viewer now waits for the selected image/GIF load event before showing the initial overlay, invalidates stale selected-media loads when closed, and closes back to the gallery with a status/debug event if the current selected image/GIF fails to load instead of leaving an empty dim overlay.
- Change: GIF capture now requests 12fps, raises the output max side from 720px to 960px, and the native bridge defaults/clamps to 12fps instead of clamping to 8fps.
- Change: native GIF frame normalization now uses 0.98 JPEG quality instead of 0.92 before applying the final camera stack, reducing pre-encoder quality loss.
- Change: native GIF rendering now uses the same orientation-swapped output size logic as still captures, so landscape GIF frames are rendered and reported as landscape instead of being processed through portrait dimensions.
- Change: gallery modes now use CSS columns with `break-inside: avoid` cards for a continuous packed collection; Infinite gallery mode keeps virtualization but its spacer blocks span all columns.
- Change: virtual gallery row estimates now read CSS `columnGap`, so Infinite-mode loading math matches the packed-column layout more closely.
- Verification: added `scripts/check-gallery-viewer-gif-layout.mjs` to `npm run check:web`; latest `node --check web/app.js`, `node --check scripts/check-gallery-viewer-gif-layout.mjs`, `npm run check:web`, `npm run ios:copy`, `git diff --check`, and unsigned iOS Debug build passed on 2026-06-02 17:55 CEST.
- Scope note: device behavior still needs real iPhone confirmation for landscape GIF playback and the exact gallery packing feel with the user's local library.

### 2026-06-01 09:33 CEST - Long Press Shutter Modes

- Request: make long-press shutter configurable between GIF mode and out-of-focus mode.
- Change: Settings now includes `Long press shutter` with `GIF mode` and `Out of focus mode`; GIF mode exposes timing values from 0.5s through 10s and a Boomerang loop toggle, while out-of-focus mode exposes closest/far focus lock.
- Change: the shutter button now distinguishes tap capture from long press; long press suppresses the follow-up click so it does not also take a still photo.
- Change: shutter long-press now explicitly prevents WebView default pointer behavior, context menus, iOS callout, and text selection on the shutter controls.
- Change: normal shutter taps are now handled on pointer-up, with follow-up clicks suppressed, so iOS can no longer break tap capture by suppressing synthetic clicks after long-press gesture prevention.
- Change: shutter pointer-capture release is now guarded for WebView quirks, and cancelled/left long-press gestures suppress stray follow-up clicks instead of risking accidental still captures.
- Change: native iPhone bridge now has `captureAndSaveGifStack`, sampling native preview frames, applying the current camera LUT/effects/overlay/Spektra stack, encoding a GIF, writing it to local app gallery, and saving it to the KONO CAM Photos album.
- Change: GIF recording now acts as a full capture lock in the web UI: shutter buttons report busy, stop/gallery actions are blocked, and swipe gestures cannot open drawers or gallery while the GIF is recording.
- Change: GIF capture now resets stale preview frames on camera start/stop, ignores stale video frames, and waits for actual distinct fresh frames up to a bounded deadline instead of counting empty frame attempts or repeating the same frame.
- Change: native GIF metrics now report accepted frame count, target frame count, frame attempts, deadline status, GIF bytes, Spektra status, and timing so copied debug reports can prove what happened on-device.
- Change: GIF saves now pass the generated `.gif` filename into Photos resource creation, and Photos fallback paths preserve a matching original filename alongside the GIF UTI.
- Change: native bridge now has `setFocusLock`, using closest lens position by default or far lens position when selected.
- Change: focus lock now explicitly requires custom lens-position support before resolving closest/far, so unsupported cameras fail clearly instead of pretending the lens moved.
- Change: focus lock now resolves from AVCapture's completion handler and reports both target and actual lens position in debug evidence.
- Change: native focus now resets to continuous autofocus on camera start/switch, after still captures, and before GIF recording, so an intentional out-of-focus lock does not leak into unrelated later shots or GIFs.
- Change: copied debug reports now include `lastGifCapture` and `lastFocusLock`, including lens-position support and GIF frame/deadline metrics.
- Change: GIF debug metrics now include output frame count, normal-loop GIF byte size, and loop mode, so a phone debug report can prove whether boomerang actually expanded the encoded GIF frames.
- Change: local GIF gallery items carry GIF metadata and show a Boomerang toggle in the viewer; native `setGalleryGifBoomerang` can apply/remove boomerang on saved local GIFs using the preserved normal-loop sidecar.
- Change: gallery GIF boomerang edits now return and persist debug evidence for source frame count, output frame count, GIF bytes, normal-loop bytes, and loop mode, making apply/remove test results visible in copied debug reports.
- Change: the gallery viewer now clears the previous GIF `src` before loading the cache-busted updated GIF, making boomerang apply/remove more reliable in the preview.
- Publish prep: AltStore build number bumped to `7`, with release notes for long-press GIF/focus modes.
- Verification: `npm run check:web` now includes `scripts/check-long-press-modes.mjs`; latest local gates passed on 2026-06-01 19:00 CEST: `npm run check:web`, `npm run ios:copy`, and `xcodebuild -project ios/App/App.xcodeproj -scheme App -configuration Debug -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build`.
- Scope note: implementation is compile/static-verified, but completion is still unproven until real iPhone testing confirms animated GIF save/playback in the KONO CAM Photos album, current camera effects in the GIF frames, gallery boomerang apply/remove, and closest/far lens behavior.

### 2026-05-30 22:14 CEST - Camera Gallery Transition Smoothing

- Request: make camera-to-gallery and gallery-to-camera transitions feel as smooth and snappy as possible, especially right after taking a photo.
- Change: camera gallery button now uses the same slide-up transition path as camera swipe, instead of instantly stopping the camera.
- Change: the gallery button stays usable while a capture is finishing; if Gallery is requested during that window, the camera UI now slides away immediately and the gallery becomes visible/interactable while capture finalization continues.
- Change: capture start now primes gallery metadata and thumbnail cache in the background, so the common shoot-then-open-gallery path has less work left to do.
- Change: camera-to-gallery peek mode now keeps the gallery layer visible behind the sliding camera layer instead of revealing a blank hidden background.
- Change: after opening gallery, the native camera now stays warm behind the gallery for a short grace window; returning quickly cancels teardown and slides the already-running camera back instead of restarting iOS camera.
- Change: warm gallery-to-camera return is now marked as an active camera/gallery transition, so gallery DOM renders are deferred during the reverse slide as well as the camera-to-gallery slide.
- Change: gallery swipe-back is allowed during the keep-warm window even though the camera is technically still active behind the gallery.
- Change: warm gallery entry/return now clears inline gallery transforms, so a partial pull-down swipe cannot leave the next gallery open visually offset.
- Change: warm return cleanup is token-guarded so a stale timeout cannot clear a newer camera/gallery transition.
- Change: haptic level guide is stopped during warm-gallery mode even though the camera session remains alive behind the gallery.
- Change: hardware/button capture requests are ignored during warm-gallery mode, preventing hidden captures while browsing the gallery.
- Change: camera controls are disabled while warm-gallery mode is active, so the UI follows the visible Gallery state rather than the hidden live camera session.
- Change: copied debug reports now explicitly include warm-gallery state, camera/gallery transition flags, gallery dirty/hidden-render flags, and whether the gallery surface is visible.
- Change: copied debug reports now include compact transition performance counters for warm gallery opens, warm returns, cold returns, and their latest timings.
- Change: warm gallery open timing now covers the shoot-then-gallery path where Gallery is tapped while capture finalization is still running.
- Change: `npm run check:web` now also runs a static camera/gallery transition invariant check, protecting the keep-warm, deferred-gallery, hidden-capture block, level-guide block, and debug-report fields from accidental removal.
- Change: the transition invariant check now verifies warm-open start-time tracking and deferred-capture warm-open counting.
- Change: the warm return path emits `gallery-camera-transition:warm-start` and `gallery-camera-transition:warm-end`; delayed teardown emits `camera-gallery-transition:warm-stop`.
- Change: gallery opening now warms/renders the gallery window after the slide has had a paint frame, avoiding synchronous gallery render work on the first transition frame.
- Change: gallery background/pre-capture loading now schedules a hidden first-window render once metadata is loaded, so the first gallery open has less DOM work left to do.
- Change: gallery rendering now builds cards in a document fragment, swaps them into the grid once, and marks the first visible thumbnails as eager/high-priority during render.
- Change: capture completion no longer forces a full gallery DOM render while camera mode is still active; new/finished items mark the gallery dirty and render when the gallery surface is visible or during an idle hidden render.
- Change: visible gallery updates that land during a camera/gallery transition or active capture are now rendered on the next animation frame instead of synchronously inside the capture callback.
- Change: once the deferred capture finishes, the native camera is stopped behind the already-visible gallery instead of blocking the initial gallery transition.
- Change: slow gallery renders now emit `gallery:render-slow` debug events with duration, rendered count, virtual state, and surface visibility.
- Change: copied debug reports now include whether a gallery frame render is scheduled, and frame-rendered updates emit `gallery:frame-render`.
- Change: gallery-to-camera now starts camera boot while the gallery layer slides away, reducing the hard visual snap when returning to camera.
- Change: gallery swipe-back now prewarms cold camera boot once the pull-down intent is clear, so release-to-camera can reuse startup work already in progress.
- Change: camera startup now preserves the active gallery pull-down/prewarm token instead of resetting it, so release can commit the already-started return and cancel can still stop it safely.
- Change: cancelled gallery pull-downs stop the prewarmed camera boot and restore the gallery, preventing accidental hidden camera sessions after a partial swipe.
- Change: gallery DOM updates requested during the camera-to-gallery slide now wait until the slide ends, preventing freshly captured items from forcing grid replacement mid-animation.
- Change: first-time gallery load renders and hidden preload renders now use the same transition-safe path, so initial gallery population cannot rebuild the grid during the camera slide either.
- Change: selection, virtual-window, delete/edit, and gallery settings re-renders now use the transition-safe gallery render helper, leaving only the helper's internal scheduled renders as direct gallery DOM replacements.
- Change: copied debug reports now include whether a transition-end gallery render is scheduled, and that render emits `gallery:transition-end-render`.
- Change: copied debug reports now include transition-end gallery render count, wait time, and render duration, making real-device shoot-to-gallery jank easier to confirm or rule out.
- Change: visible gallery updates requested while capture finalization is still active now wait for capture end before replacing the gallery grid, avoiding a post-shot grid rebuild while the user is entering Gallery.
- Change: gallery frame renders that were queued before a slide/capture state change now re-check transition and capture state at execution time, then defer if needed instead of racing the animation.
- Change: the mobile gallery surface and grid now use CSS containment so delayed grid replacements stay isolated from the camera/app shell as much as possible.
- Change: `npm run check:web` now verifies the gallery containment CSS in addition to the camera/gallery JS transition invariants.
- Change: gallery-to-camera return layer now sits above the camera layer and keeps an opaque gallery background even when native camera mode turns the normal gallery background transparent.
- Change: cold gallery-to-camera return cover now blocks gallery DOM renders too, so grid updates cannot run while the return cover/reveal is active.
- Change: gallery-to-camera cleanup now waits for native preview readiness when using the native camera, with a bounded fallback, instead of revealing a half-started camera shell.
- Change: gallery-to-camera now keeps the gallery cover stationary while the native camera boots, then runs the reverse slide only once the native preview is ready or the bounded fallback fires.
- Change: if gallery-to-camera has to wait beyond the slide duration for native preview readiness, debug reports now include `gallery-camera-transition:waiting-native`.
- Change: gallery-to-camera reverse slide start now emits `gallery-camera-transition:reveal-start`, including whether it was native-ready or timeout-driven.
- Change: camera/gallery transition timers are now tokenized and cleaned up, so stale callbacks from a previous swipe/tap cannot clear transforms during a newer transition.
- Change: transition transforms now use compositor-friendly `translate3d(...)` plus temporary `will-change` hints during camera/gallery handoff.
- Change: camera/gallery transition start/end timings now emit debug events, making real-device transition delays visible in copied debug reports.
- Verification: `npm run check:web`, `npm run ios:copy`, and unsigned generic iOS Debug build passed after the latest transition/render deferral changes.
- Scope note: native camera start/stop still depends on iOS camera session timing; this pass reduces web UI and gallery-render jank around that native work.

### 2026-05-30 10:22 CEST - Gallery Thumbnail Preload And Landscape Cards

- Request: make gallery images feel loaded ahead of scrolling, support compact/normal and Infinite mode, and fix landscape images appearing as vertical previews.
- Change: gallery cards now use per-image aspect ratios from saved width/height/orientation metadata instead of forcing every thumbnail into a portrait ratio.
- Change: gallery rendering now preloads thumbnail images around the current virtual/rendered window, including nearby rows before and after the visible range.
- Change: switching compact/normal gallery layout now re-renders the gallery so virtual measurements and preloads match the active column count.
- Scope note: iOS Photos originals are unchanged; this only affects app-gallery thumbnail presentation and preload behavior.

### 2026-05-29 23:59 CEST - AltStore Build 5 Publish Prep

- Request: push the current capture performance/reliability changes when possible.
- Change: bumped the iOS build number from `4` to `5` so AltStore can detect the update.
- Change: pushed the current `main` branch to `oreogano9/konocam` and published GitHub release `altstore-v1.0-5`.
- Verification: latest local checks before publish: `node --check web/app.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.
- Verification: `ALTSTORE_ALLOW_PROVISIONING_UPDATES=1 npm run altstore:ipa`, `npm run altstore:github`, and `gh release view` passed; generated source reports version `1.0` build `5` with a 138,768,241-byte IPA.

### 2026-05-29 23:56 CEST - Random Cam Native Capture Prep

- Request: continue improving capture snappiness without changing camera behavior.
- Change: Random Cam shots on the native camera path now use a capture-only filter selection branch that applies the picked camera/settings and loads LUT bytes, but skips unnecessary WebGL preview texture upload and render work before native capture.
- Change: added a debug event for this capture-only filter selection path so reports can distinguish Random Cam prep from normal visible filter loading.
- Verification: `node --check web/app.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-29 23:50 CEST - Overlay Decode Cache

- Request: keep improving capture/app snappiness without changing behavior.
- Change: overlay image loading now uses shared path-level image and promise caches, so startup warm-up, foreground rendering, and camera save processing do not decode the same overlay PNGs concurrently.
- Verification: `node --check web/app.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-29 23:48 CEST - Background Photos Export For Native Captures

- Request: keep making capture feel snappier and safer without changing the visible camera behavior too much.
- Change: native final-stack captures now resolve after the processed JPEG and local app-gallery item are written, instead of blocking the next queued shot on iOS Photos album export.
- Change: iOS Photos export now continues in the background and emits a `nativePhotoSaveComplete` event with success/failure timing for debug history and status feedback.
- Change: capture status now explicitly says when a shot is already saved to the local gallery and still exporting to Photos in the background.
- Verification: `node --check web/app.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-29 23:37 CEST - Capture Asset Warm-Up

- Request: keep improving image capture snappiness and reliability without changing behavior too much.
- Change: the selected camera's LUT bytes and overlay assets now warm in the background when the app initializes and when the web/native camera becomes ready, reducing first-shot capture prep work.
- Change: background overlay warm-up is cache-only and no longer mutates the currently active overlay, so late preload completions cannot switch the active camera overlay after the user changes cameras.
- Verification: `node --check web/app.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-29 23:30 CEST - Shutter Queue Reliability Guard

- Request: improve capture reliability so repeated shutter presses feel safe and do not give false feedback.
- Change: queued shutter captures now keep their pending count until the delayed queued capture actually starts, preventing a queued shot from disappearing during the short drain delay.
- Change: queued capture draining now uses a single scheduled drain flag, avoiding overlapping drain timers when capture state changes quickly.
- Change: the native final-stack capture bridge now rejects new capture requests while a previous stack capture is still processing, not only while the camera JPEG is pending.
- Verification: `node --check web/app.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-29 23:13 CEST - Camera UI Churn Reduction

- Request: improve performance across the app and keep behavior stable.
- Change: native preview offset updates now round to half-pixel precision, skip duplicate offsets, and avoid overlapping `setPreviewOffset` bridge calls while a previous call is still in flight.
- Change: camera drawer selection syncing now uses a cache key for the selected camera and favorites set, avoiding repeated full button scans during frequent camera-state updates.
- Change: queued shutter taps now vibrate when the queued capture actually starts instead of when it is only accepted into the pending queue, reducing false “vibrated but no shot started yet” feedback.
- Verification: `node --check web/app.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-29 22:53 CEST - Virtualized Infinite Gallery Pass

- Request: after saving an edited gallery photo, make the gallery switch to the newly saved filter preview.
- Request: make infinite gallery possible without gallery performance collapsing as the image count grows.
- Change: edited-gallery Save now replaces the local app-gallery item, then reloads the viewer from the saved gallery file instead of leaving the temporary draft preview attached.
- Change: native gallery listing now pages lightweight file candidates first and parses only the requested metadata page, reducing startup and infinite-scroll work for large galleries.
- Change: native gallery page requests now reuse a cached sorted gallery index instead of rescanning and resorting the NativeGallery directory on every scroll page.
- Change: the native gallery index cache invalidates after gallery writes, replacements, and deletes so new captures and deleted files stay reflected.
- Change: native pagination now returns `nextOffset`, so stale metadata can be skipped without trapping the JS loader on the same page.
- Change: native gallery items now carry `galleryOffset` values so the web gallery can discard and later reload pages while keeping scroll math stable.
- Change: infinite gallery mode now uses a bounded virtual thumbnail window with top/bottom spacers instead of appending DOM cards forever.
- Change: infinite gallery mode now caps the loaded JS metadata window at 240 records, loading previous/next native pages as the user scrolls near the window edges.
- Change: new captures and Spektra pending previews now enter the gallery through the same front-insert path, keeping offsets and native totals consistent with the bounded metadata window.
- Change: gallery thumbnails now use async/low-priority image decoding, fixed thumbnail aspect, scroll-frame batching, and CSS containment to reduce gallery scroll pressure.
- Verification: `node --check web/app.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-26 01:36 CEST - Saved Gallery Edits Update Local Preview

- Request: after editing an existing gallery photo and tapping Save, switch the app-gallery image to the newly saved filter preview.
- Change: edited gallery Save still exports the draft to the iOS Photos `KONO CAM` album, but now also replaces the local app-gallery processed image and thumbnail with that saved draft.
- Change: added native `replaceGalleryItemData` so file-backed gallery records can be updated in place without creating duplicate local gallery items.
- Change: IndexedDB-backed gallery records now update their blob, thumbnail, filename, camera name, and inferred filter when the edited draft is saved.
- Verification: `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-21 11:14 CEST - Gallery Display Limit Setting

- Request: add a Settings control for how many images the app gallery should show, with Default, double, double again, and Infinite options, then push the app update.
- Change: Settings now has a `Gallery images` selector with Default 30, Double 60, Double again 120, and Infinite.
- Change: finite gallery limits cap visible gallery cards and preload enough native gallery records to fill the selected cap.
- Change: Infinite keeps lazy-loading beyond the finite caps and shows an experimental slowdown warning under the setting.
- Change: bumped the iOS build number to `4` so AltStore can detect the pushed update.
- Verification: `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.

### 2026-05-21 11:07 CEST - Gallery Edit Drafts And Multi-Select Delete

- Request: make gallery preset changes preview-only until Save, and add long-press multi-select deletion for app-gallery items.
- Change: gallery preset changes now render an in-memory draft preview and no longer write local gallery records, thumbnails, or replacement images while browsing presets.
- Change: added native `processPhotoStack` as a no-save preview renderer that reuses the native final-stack path and returns a JPEG data URL without writing Photos or local gallery files.
- Change: viewer Save now exports the current edited draft to the iOS Photos `KONO CAM` album and leaves the app gallery unchanged.
- Change: added long-press gallery selection mode with selected counts, Cancel, Delete, and a confirmation that selected items are removed only from the app gallery, not from iOS Photos.
- Change: original sidecar JPEGs stay hidden from native gallery scans, and local deletion continues removing processed, original, thumbnail, and metadata files.
- Verification: `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-21 10:50 CEST - Gallery Preset Reprocess Fixes

- Request: fix gallery preset editing sometimes showing/saving originals, repair repeated preset changes, and make the preset list match camera-mode order.
- Change: native gallery listing now ignores `-original-` sidecar JPEGs, so originals used for reprocessing do not appear as normal gallery images.
- Change: gallery image, thumbnail, and favorite-preview URLs now support cache-busting after in-place native reprocess, so repeated preset changes reload the updated file instead of showing a stale cached image.
- Change: the gallery preset dropdown now follows the same filter order as camera mode; favorites stay marked with a star but no longer reorder the list.
- Verification: `npm run check:web`, `npm run ios:copy`, and unsigned iOS Debug build passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-16 11:55 CEST - Camera Gallery Transition Hardening

- Request: performance-check the weird camera-to-gallery and gallery-to-camera behavior, preload gallery images when camera opens, and always return to camera mode after app background/screen lock.
- Change: camera startup now schedules a background gallery metadata and first-batch thumbnail preload as soon as camera opening begins, without rendering gallery DOM until gallery mode actually needs it.
- Change: native camera stop/start now has a stop barrier so gallery-to-camera returns do not race an unfinished native `stopCamera`.
- Change: upward camera-to-gallery settle now animates the native preview offset with the web overlay, reducing the live-view uncoupling after finger release.
- Change: app lifecycle handlers now arm camera-mode restore on hidden/pagehide and reopen camera mode on visible/pageshow.
- Verification: `node --check web/app.js`, `npm run check:web`, and `npm run ios:copy` passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-14 16:58 CEST - Gallery Processing Preview

- Request: while a gallery preset is applying, instantly show a blurred unprocessed preview; if the target preset is B&W, show the preview in blurred B&W.
- Change: gallery preset reprocessing now swaps the viewer image to the original sidecar/current source immediately before processing starts.
- Change: the processing state now uses a stronger Gaussian-style CSS blur, dimming, and grayscale for B&W camera presets.
- Change: preview object URLs are cleaned up when the viewer opens, closes, finishes, or fails processing.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-14 13:38 CEST - Gallery Preset Reprocess

- Request: add a way to change the gallery image preset after taking a picture, with favorite cameras first in the dropdown, applied to the original unedited photo.
- Change: added a `Preset` dropdown to the gallery image viewer; favorite cameras are pinned first and other cameras follow.
- Change: new native gallery saves now keep an `originalFileUrl` sidecar next to the processed image, so future preset changes reprocess from the original capture instead of stacking filters on an already edited JPEG.
- Change: added native `reprocessGalleryItem` to overwrite the processed gallery image and thumbnail in place while preserving the original sidecar.
- Change: old gallery items without an original sidecar fall back to reprocessing from their current image.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-14 12:59 CEST - AltStore Update Build 2

- Request: push to GitHub so the app can update through AltStore.
- Change: bumped the iOS build number from `1` to `2` so AltStore can detect the update.
- Change: preparing a GitHub commit and AltStore release publish to `oreogano9/konocam`.

### 2026-05-14 12:57 CEST - Disable Camera Button Press Overlays

- Request: stop showing the see-through button press overlays because they look glitchy.
- Change: disabled `CAMERA_OVERLAY_FEEDBACK`, which removes CSS-only visual press/active feedback for shutter, crop, flash, and facing controls.
- Kept: the actual camera PNG overlay, hit zones, and button behavior remain unchanged.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-14 12:52 CEST - Revert Android-Targeted Swipe/Overscan Edit

- Request: undo the previous live-preview swipe-follow and overlay stretch change because it was intended for the future Android version, not this iOS/web app.
- Change: removed the native preview offset retry loop added for automatic camera-to-gallery settle.
- Change: removed the automatic native preview offset animation when committing the upward swipe to gallery.
- Change: removed the camera overlay overscan multiplier and aspect-ratio overscan rules.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-14 12:48 CEST - Swipe Preview Follow And Overlay Overscan

- Problem: during upward camera-to-gallery swipe, the live native view followed drag but could uncouple during the automatic settle animation.
- Reverted: this entry was undone at `2026-05-14 12:52 CEST` because the request was meant for Android planning, not this app build.
- Change: native preview settle offset now uses device-pixel screen height, matching the bridge coordinate system used by preview rects.
- Change: native preview offset scheduling now coalesces to the latest requested offset instead of dropping animation updates while a previous bridge call is in flight.
- Change: camera overlay frame now slightly overscans the screen and increases overscan on unusually wide/tall phone aspect ratios, reducing visible rounded-corner leaks.
- Verification: `node --check web/app.js`, `npm run check:web`, and `npm run ios:copy` passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-14 12:37 CEST - Max Grain Defaults For All Cameras

- Request: back up the current default settings for all cameras, then make grain max by default for every camera.
- Change: added `CAMERA_DEFAULTS_BACKUP_2026-05-14.md` with the pre-change effective defaults table for all 54 cameras.
- Change: added `DEFAULT_NOMO_GRAIN_VALUE = 10` and force-applied it in `applyFilterEffectDefaults()`, so every selected camera starts with NOMO Grain at the current max.
- Change: updated `ANDROID_PORT_HANDOFF.md` so a future Android port mirrors the same default behavior.
- Verification: `node --check web/app.js`, `npm run check:web`, and `npm run ios:copy` passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-14 12:31 CEST - Settings Simplification And Defaults

- Request: make dark mode background fully black, simplify Settings, hide legacy/import controls, default Minimal Mode and Haptic Level Guide on, and make level guide use the widest zone without a selector.
- Change: dark theme now uses true black app/gallery/settings backgrounds instead of accent gradients.
- Change: visible Settings now removes Open photo, NOMO filter, Filter intensity, Mobile Capture open/take/close controls, reset/show-original/download buttons, focal length label toggle, level-zone selector, and explanatory helper copy.
- Change: added an `Advanced settings` disclosure that contains Effects, Spektra Grain, Copy settings, and Debug report as the last item.
- Change: Minimal Mode and Haptic Level Guide default to enabled for fresh installs; level guide zone is hardcoded to `wide`.
- Change: updated `ANDROID_PORT_HANDOFF.md` with the settings/default implications for a future Android port.
- Verification: `node --check web/app.js`, `npm run check:web`, and `npm run ios:copy` passed.
- Scope note: GitHub/AltStore release was not updated.

### 2026-05-14 11:59 CEST - Android Port Handoff Doc

- Request: create a new markdown file to help another AI port KONO CAM to Android in the future.
- Change: added `ANDROID_PORT_HANDOFF.md` with current app architecture, native bridge method list, camera/gallery/effects/storage state, Android equivalents, traps, and a future update protocol.
- Scope note: no Android code was added.

### 2026-05-14 11:57 CEST - GitHub Release Title Cleanup

- Request: make `KONO CAM 1.0` show as just `KONO CAM` on the AltServer/GitHub page.
- Change: updated `npm run altstore:github` so the GitHub Release title uses only the app name.
- Change: republished release `altstore-v1.0-1` with title `KONO CAM` while keeping the stable source URL unchanged.
- Verification: `node --check scripts/publish-altstore-github.mjs`, `npm run check:web`, `npm run altstore:github`, and `gh release view` passed.

### 2026-05-14 11:51 CEST - AltStore About Copy

- Request: make the AltStore About text say `KONO CAM - Don't think, take photos`.
- Change: updated AltStore source and app metadata subtitle/description in `altstore/source.config.json`.
- Change: republished GitHub release assets through `npm run altstore:github`, keeping the same stable source URL.
- Verification: live `curl` parse of `https://github.com/oreogano9/konocam/releases/latest/download/source.json` shows the corrected About copy.

### 2026-05-14 11:30 CEST - GitHub AltStore Hosting

- Request: host the shareable AltStore source on `https://github.com/oreogano9/konocam`.
- Change: initialized `oreogano9/konocam` with a minimal README pointing to the stable AltStore source URL.
- Change: added `npm run altstore:github`, which regenerates the AltStore source for GitHub Releases and publishes `KONO-CAM.ipa`, `source.json`, and `icon.png`.
- Change: published release `altstore-v1.0-1` with the current 138,746,761-byte IPA.
- Source URL: `https://github.com/oreogano9/konocam/releases/latest/download/source.json`.
- Verification: `node --check scripts/publish-altstore-github.mjs`, `npm run check:web`, `npm run altstore:github`, `gh release view`, and a live `curl` parse of the hosted `source.json` passed.

### 2026-05-14 11:23 CEST - AltStore Shareable Source Tooling

- Request: start with the shareable AltStore source right away.
- Change: added `altstore/source.config.json` as the editable source/app metadata for KONO CAM.
- Change: added `npm run altstore:ipa` to sync Capacitor, archive the iOS app, and package `dist/altstore/KONO-CAM.ipa`.
- Change: added `npm run altstore:source` to generate AltStore Classic `source.json`, copy the app icon, include IPA byte size, and include camera/photo privacy permissions.
- Change: added `ALTSTORE.md` with the exact build, generate, host, and update flow for sharing the source with friends.
- Verification: `node --check scripts/generate-altstore-source.mjs`, `node --check scripts/build-altstore-ipa.mjs`, `npm run check:web`, a fake-IPA `npm run altstore:source` generation test, real `npm run altstore:ipa`, and placeholder-host `npm run altstore:source` passed.
- Output: generated `dist/altstore/KONO-CAM.ipa`, `dist/altstore/source.json`, and `dist/altstore/icon.png`; source URLs still need the real HTTPS host instead of the placeholder.

### 2026-05-14 11:14 CEST - Dark Default And Accent Color Setting

- Request: make dark mode the default and add accent color controls below Theme.
- Change: new installs now default the UI theme to `Dark` instead of `System`; existing saved theme choices still persist.
- Change: added an `Accent color` settings block with preset swatches and a custom color picker.
- Change: accent color is stored in localStorage and applied through `--ui-accent` / `--ui-accent-strong`, so the orange/amber UI accents can be recolored.
- Verification: `node --check web/app.js`, `npm run check:web`, and `npm run ios:copy` passed.

### 2026-05-11 20:06 CEST - Concept B Gallery And Settings Redesign

- Request: apply the approved Concept B minimal Japanese compact-camera mockup to the app UI.
- Change: redesigned Gallery, Settings, camera list drawer, and favorites drawer around warm off-white/dark charcoal theme tokens, thin dividers, compact rows, restrained amber/clay accents, and softer photo/card geometry.
- Change: kept the actual camera live-view surface, camera overlay, hit zones, native preview mask, shutter behavior, and native bridge untouched.
- Change: added a persisted `Theme` setting with `System`, `Light`, and `Dark`; System follows `prefers-color-scheme`.
- Change: added a gallery photo count and renamed the gallery density toggle to `Compact gallery grid`.
- Verification: `node --check web/app.js`, `npm run check:web`, `npm run ios:copy`, `git diff --check`, and Playwright CLI gallery screenshots in light/dark passed.

### 2026-05-10 21:38 CEST - Stability Hardening And Native Gallery Cleanup

- Request: harden app stability and clean up the native gallery path.
- Change: camera startup now has a `cameraStarting` guard plus start-token invalidation, so repeated taps/swipes cannot overlap stale native/web camera starts with stops.
- Change: camera/gallery/settings transitions now reset stuck swipe transforms, drawer state, gallery peek state, and native preview offsets at mode boundaries.
- Change: native file-backed gallery items now delete native-first and skip unnecessary IndexedDB delete transactions.
- Change: gallery broken-image cleanup now uses the same native-vs-legacy delete split and central state removal helper.
- Verification: `node --check web/app.js`, `npm run check:web`, and `npm run ios:copy` passed.

### 2026-05-10 21:25 CEST - Revert Reverse Gallery-To-Camera Slide

- Problem: the reverse gallery-to-camera slide transition seriously broke app behavior.
- Change: removed the `startCameraFromGallery()` transition helper and the temporary `camera-returning-gallery` CSS state.
- Change: gallery swipe-to-camera now calls the normal `startCamera()` path again.
- Change: the Gallery `Camera` button now calls the normal `startCamera()` path again.
- Verification: `node --check web/app.js`, `npm run check:web`, and `npm run ios:copy` passed.

### 2026-05-09 23:09 CEST - Remove RetroArch Presets And Restyle Focal Label

- Request: remove the RetroArch shader dropdown and make the `28mm` / `35mm` / `50mm` label smaller, regular weight, and positioned in the right viewfinder corner.
- Change: removed the RetroArch-style imported effect dropdown from the web UI and imported-effects payload.
- Change: removed the native Swift final-save RetroArch-style preset pass and helper drawing functions.
- Change: focal label now uses smaller regular-weight text, still inverted with `mix-blend-mode: difference`, and anchors to the right side of the viewfinder.
- Verification: `node --check web/app.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-09 23:02 CEST - Reverse Gallery-To-Camera Slide

- Request: make sliding back from gallery to camera use the same animation as camera-to-gallery, but reversed.
- Change: added a gallery-return transition state that keeps the gallery visible while the camera workspace starts at `translateY(-100svh)` and slides back to `0`.
- Change: gallery swipe-to-camera and the Gallery `Camera` button now use the same reverse transition helper.
- Change: native preview offset is animated during the return so the live camera follows the sliding camera shell, then the preview rect is resynced at the final position.
- Verification: `node --check web/app.js`, `npm run check:web`, and `npm run ios:copy` passed.

### 2026-05-09 22:56 CEST - Viewfinder Focal Label Fix

- Problem: the optional `28mm` / `35mm` / `50mm` viewfinder label could be clipped and was rendered below the camera PNG overlay.
- Change: moved the label out of the preview-slot stacking layer and onto the camera-frame layer so it can sit above the overlay while still using the viewfinder CSS geometry.
- Change: made the label roughly 3x larger, heavier, non-wrapping, and positioned from the top-left corner of the viewfinder to avoid clipping.
- Change: switched the label to white with `mix-blend-mode: difference` so it inverts against whatever is underneath.
- Verification: `npm run check:web` and `npm run ios:copy` passed.

### 2026-05-09 22:42 CEST - Disposable Softness MTF Retune

- Problem: first Disposable Softness pass could feel slightly milky because it included a low-opacity highlight bloom component.
- Research note: better lens-softness simulation should model MTF/detail falloff: suppress high-frequency detail and edge sharpness, especially off-center, without lifting blacks or adding broad glow.
- Change: removed highlight bloom from Disposable Softness.
- Change: retuned native CoreImage processing toward small-radius center detail attenuation, negative unsharp-mask microcontrast reduction, and stronger radial edge blur.
- Verification: `node --check web/app.js`, `node --check web/effectCatalog.js`, `npm run check:web`, and unsigned iOS Xcode build passed.

### 2026-05-09 22:40 CEST - Optional Viewfinder Focal Label

- Request: add a tiny `28mm`, `35mm`, or `50mm` label in the lower-left of the live view, rotated 90 degrees clockwise, and make it toggleable in settings.
- Change: added a persisted `Show focal length label` setting in Mobile Capture settings. It defaults off.
- Change: the camera viewfinder now renders a tiny black focal-length label inside the live preview slot when enabled.
- Change: the label updates with the crop mode button and is included in debug/settings reports as `focalLabelEnabled`.
- Verification: `node --check web/app.js`, `node --check web/effectCatalog.js`, `npm run check:web`, and `npm run ios:copy` passed.

### 2026-05-09 22:30 CEST - Disposable Softness Filter

- Request: add an optional off-by-default filter that makes photos feel softly disposable-camera-like without using plain Gaussian blur.
- Change: added `Disposable Softness` under the Optical settings group with values 0-3. Default remains off.
- Change: native final-save eligibility now allows `disposableSoftness`, so supported camera captures stay on the Swift/CoreImage stack.
- Change: Swift native processing now applies disposable softness after LUT/manual tone and before grain/overlays. The effect now focuses on MTF/detail falloff: subtle center softening, stronger radial corner softness, and fine-detail rolloff without bloom.
- Verification: `node --check web/app.js`, `node --check web/effectCatalog.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-09 22:16 CEST - Shutter Acceptance Queue

- Problem: rapid shutter taps could vibrate on touch-down even when the later capture click was ignored because another capture was still saving.
- Finding: capture buttons triggered haptics through `pointerdown`, separate from the actual capture path. That made the phone feel like it took a picture before the app had accepted the shot.
- Change: removed premature button haptics and routed button plus hardware shutter through one `requestCameraCapture()` path.
- Change: if a shot is already saving, the app now queues up to four accepted shutter presses, vibrates only for accepted/queued shots, and starts queued captures sequentially.
- Change: debug reports now include `saveQueue.pendingCaptures`, with debug events for `capture:queued`, `capture:queued-start`, and `capture:queue-full`.
- Verification: `node --check web/app.js`, `npm run check:web`, and `npm run ios:copy` passed.

### 2026-05-09 22:10 CEST - Resume Crop Preview Stabilization

- Problem: if crop/zoom mode was active, switching away from the app and returning could make the live native viewfinder appear tiny or double-cropped.
- Finding: native preview zoom used an affine transform on `AVCaptureVideoPreviewLayer`. iOS can preserve/reapply layer state oddly across background/foreground, which risks stale or compounded scale/bounds behavior.
- Change: native preview crop now uses an oversized preview layer frame inside the clipped viewfinder window instead of affine scaling. The layer transform is reset to identity before each layout.
- Change: JS now re-sends native crop factor, preview offset, and preview rect on `resize`, `pageshow`, and visible `visibilitychange` events.
- Change: crop button updates now re-run native preview rect sync after the native crop factor call resolves.
- Verification: node --check web/app.js, npm run check:web, and npm run ios:copy passed.

### 2026-05-09 15:46 CEST - Native Startup Splash Layer

- Problem: the startup splash could show a black screen forever because the native camera shell can sit above the WebView, hiding the CSS/web splash.
- Change: Swift now installs a native `UIImageView` startup splash using `public/assets/startup/kono-startup.png` above the native camera shell.
- Change: added a `hideStartupSplash` native bridge method. JS calls it from `revealAppUi()` when camera readiness succeeds or when the app needs to reveal an error/non-mobile UI.
- Change: when native preview layout updates, Swift keeps the startup splash on top until it is explicitly removed.
- Verification: node --check web/app.js, npm run check:web, and npm run ios:copy passed.

### 2026-05-09 15:38 CEST - Startup Splash Until Camera Ready

- Request: show `/Users/konradparada/Downloads/ChatGPT Image May 9, 2026, 03_34_58 PM.png` while the app loads, and only show the real app UI after the camera is ready and operational.
- Change: copied the image into `web/assets/startup/kono-startup.png` and added a fixed full-screen startup splash layer to the initial HTML.
- Change: body now starts with `app-loading`; the app UI remains rendered but invisible underneath so native preview geometry can still be measured during camera boot.
- Change: `revealAppUi()` removes the splash after successful web or native camera readiness. It also reveals the UI on non-mobile/failure paths so errors are not hidden forever.
- Verification: node --check web/app.js, npm run check:web, and npm run ios:copy passed.

### 2026-05-05 00:39 CEST - Favorite Drawer Preview Loading

- Request: opening the right-side favorite camera slider should load gallery items so the favorite cards can populate their latest-shot previews.
- Change: opening the favorite camera drawer now triggers lazy gallery loading via `loadGalleryOnDemand()`, then re-renders the drawer if it is still open.
- Change: favorite camera preview thumbnails are rotated 90 degrees clockwise from the previous drawer orientation to better match the rotated favorites UI.
- Scope note: this only changes favorite drawer previews; main gallery thumbnails are unchanged.
- Verification: node --check web/app.js, npm run check:web, and npm run ios:copy passed.

### 2026-05-04 23:15 CEST - Camera Boot First Paint

- Problem: cold launch was faster, but the WebView could still flash a non-camera screen before JS finished opening the camera.
- Change: the static HTML now starts with a temporary `camera-boot camera-mode-active` state so the first painted mobile screen is the camera shell instead of gallery/settings/editor UI.
- Change: JS now treats `cameraForceOpenUntilStarted` as camera UI active, keeping the camera shell visible while native camera startup is in progress.
- Change: once the camera is active, JS removes the temporary boot state and normal camera/native camera classes take over.
- Verification: node --check web/app.js, npm run check:web, and npm run ios:copy passed.

### 2026-05-04 23:10 CEST - Camera-First Startup

- Request: make the app open into camera mode and become ready to shoot as fast as possible.
- Change: startup no longer opens IndexedDB or lists native gallery items. Gallery data now loads on demand when the gallery is opened.
- Change: Spektra profile loading was removed from startup. The Spektra profile now loads lazily only when Spektra rendering/fallback processing needs it.
- Change: native hardware shutter setup is no longer kicked from generic UI binding during boot; it starts when native camera startup runs.
- Change: native gallery list/write/delete/save-to-Photos operations now use a separate `galleryQueue`, so gallery file work cannot block `cameraQueue` camera startup/session work.
- Expected effect: cold launch should reach `Opening camera...` / `Native camera ready...` with less contention from gallery and optional effect setup.
- Verification: node --check web/app.js, npm run check:web, npm run ios:copy, and unsigned iOS Xcode build passed.

### 2026-05-04 22:11 CEST - Complex Camera Native Simple Fallback

- Problem: McDonald’s still crashed even after downscaling the queued fallback. The debug report showed no McDonald’s save event, meaning the app was likely dying before queued JS fallback debug could persist.
- Change: complex layout cameras in native camera mode now bypass the old JS/WebGL fallback entirely and save through a simplified native capture stack.
- Change: the simplified native path keeps native camera capture, LUT, crop/mirror, manual/native effects, Photos save, and native gallery write, but strips the complex NOMO frame/region/rotate stack for now.
- Change: debug reports now include `native-capture-simple:success` timing as a native timing event.
- Scope note: this is a crash-prevention fallback. McDonald’s/INS/Lunar special frames need a proper native port before they can be safely re-enabled at full layout fidelity.

### 2026-05-04 21:48 CEST - Complex Camera Crash Guard

- Problem: after routing McDonald’s and other complex NOMO layouts away from the incomplete native final stack, they could still hit a high-memory hybrid fallback path and crash on device.
- Change: native-camera fallback captures for complex layout cameras are now downscaled to the heavy-camera safety size before being queued.
- Change: native LUT + JS/CPU stack fallback now also downscales complex/frame-heavy cameras before bridge transfer and canvas processing, preserving the older layout stack while reducing WebView memory pressure.
- Scope note: this is a stability guard. Exact native McDonald’s/INS/Lunar layout parity still requires porting their special frame/rotate/region rules into Swift/Metal before re-enabling full native final stack.

### 2026-05-04 12:36 CEST - Native Stack Risk Audit

- Request: check whether other cameras have the same native frame/layout issue as McDonald’s.
- Finding: audited all NOMO camera metadata for stack overlays and complex layout markers. Risky cameras are `INS A`, `INS 70`, `Lonesome`, `McDonald’s`, `Lunar Rabbits`, and `620 B`.
- Change: native final-stack eligibility now excludes those complex layout cameras until their exact frame/water/blend/rotate/text semantics are ported natively.
- Change: native stack effect support now rejects camera stack effects with `only`, `region`, `replace=1`, or `fillmode=tiled` unless explicitly handled, preventing silent wrong native composites.
- Status: `135 M3` and `135 P` remain native-stack eligible because their current metadata is compatible with the implemented native behavior.
- Verification: node audit confirmed native stack support only for `135 M3` and `135 P` among stack-overlay cameras; node --check web/app.js, npm run check:web, npm run ios:copy, and unsigned iOS Xcode build passed.

### 2026-05-04 12:34 CEST - McDonald’s Frame Layout Fallback

- Problem: McDonald’s started saving with black bars and the frame edges inside the photo after it was routed through the native final stack.
- Finding: McDonald’s/Lunar Rabbits use NOMO-specific `Frame`, `RotateBack`, orientation-only blend/text metadata, and crop-to-photo frame regions that are not fully implemented in the native final stack yet.
- Change: McDonald’s and Lunar Rabbits are now excluded from native final-stack eligibility, so they fall back to the older web stack instead of using the incomplete native frame path.
- Scope note: this is a correctness fallback. A future native implementation should port the full McDonald’s/Lunar Rabbits frame/rotate/blend/text layout rules before re-enabling native final stack for these cameras.
- Verification: node --check web/app.js, npm run check:web, npm run ios:copy, and unsigned iOS Xcode build passed.

### 2026-05-04 12:15 CEST - Native Viewfinder Flash Layering

- Problem: after moving the camera shell native, the web flash/tint layer rendered above the native camera overlay.
- Change: added a native preview flash overlay view inside the native camera shell, positioned above the live preview viewfinder and below the native camera overlay image.
- Change: JS now asks native to show flash tint/pulse when native camera mode is active, and hides the old web flash/tint divs in native mode.
- Verification: node --check web/app.js, npm run check:web, npm run ios:copy, and unsigned iOS Xcode build passed.

### 2026-05-04 12:08 CEST - Native Camera Shell and Gallery Bridge Tightening

- Request: tighten overlay/gallery behavior by moving the camera shell toward native, keeping preview and overlay in one coordinate system, and cleaning up the native gallery bridge.
- Change: native iOS now creates a camera shell container containing both the `AVCaptureVideoPreviewLayer` viewfinder and a native `UIImageView` overlay loaded from the same overlay asset path as the web UI.
- Change: JS now sends both the full camera shell rect and the viewfinder rect to native on camera start/preview updates, plus the active overlay path, so native can position preview and overlay together.
- Change: native vertical swipe offset now moves the whole native shell container, not just the preview window, so the live view and overlay should stay coupled during drag and release animation.
- Change: in native camera mode the web overlay image and preview slot backgrounds are transparent; the web layer remains for buttons/hit zones while the native layer owns the visual camera shell.
- Change: native gallery records now include normalized file-backed/thumbnail-backed/processing/source/aspect/orientation metadata, and JS normalizes native gallery records before rendering.
- Verification: node --check web/app.js, npm run check:web, npm run ios:copy, and unsigned iOS Xcode build passed.

### 2026-05-04 10:36 CEST - Removed Experimental Creative Shader Toggles

- Request: remove the four custom shaders that were added for Cheap Plastic Lens, Film Gate Damage, Light Leak Engine, and Expired Film Chaos.
- Change: removed the `Creative Shaders` settings group and all four effect IDs from the web effect catalog.
- Change: removed web/fallback processing for those effects, including the dedicated Expired Film Chaos seed.
- Change: removed native iPhone final-stack processing for those effects, so final save behavior is back to the existing supported NOMO/manual/Spektra stack.
- Verification: node --check web/app.js, node --check web/effectCatalog.js, npm run check:web, npm run ios:copy, and unsigned iOS Xcode build passed.

### 2026-05-03 12:58 CEST - Spektrafilm Density Grain in Metal

- Request: continue the full-Metal Spektra work by making the Metal grain closer to the original Spektrafilm grain model.
- Change: the Metal Spektra pass now receives Kodak Gold 200 profile constants and the selected Spektra preset constants instead of using only generic procedural noise.
- Change: the shader now works in density space: sRGB input is linearized, converted to optical density, processed through three channels and three sublayers with layer max-density, particles-per-pixel, uniformity, density-minimum, dye-cloud, and microstructure terms, then converted back to RGB.
- Change: `Neutral` still applies a luminance-weighted density delta to avoid color shift, while `Original Density` uses per-channel density deltas for closer Spektrafilm behavior.
- Change: successful Metal runs now report `spektraBackend: "metalSpektrafilmGrain"` so phone debug reports can confirm the new path is active.
- Scope note: this is a profile-driven density-domain Metal approximation of Spektrafilm grain, not exact pixel-for-pixel parity with SciPy Poisson/binomial RNG and Gaussian blur yet. Exact parity would need a validation harness and multi-pass Metal blur/RNG work.
- Verification: `node --check web/app.js`, `node --check web/spektraGrain.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-03 12:52 CEST - Spektrafilm Full-Pipeline LUT

- Request: make Spektra run the full original Spektrafilm film/print/scanner simulation instead of only the standalone grain approximation.
- Change: generated a 32³ native LUT from the upstream Spektrafilm Python runtime using `kodak_gold_200 -> kodak_portra_endura`, with the deterministic `FilmingStage -> PrintingStage -> ScanningStage` color pipeline baked into `web/spektrafilm/luts/kodak_gold_200_portra_endura_full_pipeline_32.rgb`.
- Change: native Spektra now applies that full-pipeline LUT before the Metal grain/glare pass, so Spektra saves include the original film/print/scanner color transform plus native Metal grain/glare.
- Change: added `scripts/generate-spektrafilm-full-pipeline-lut.py` so the baked LUT can be regenerated from the original Spektrafilm source.
- Debug: native timing metrics now report `spektraFullPipelineApplied` and `spektraFullPipeline`.
- Scope note: the color pipeline is baked from the original runtime; stochastic/spatial effects are still handled in app through native Metal grain/glare rather than running the Python runtime on iPhone.
- Verification: LUT generation succeeded, `node --check web/app.js`, `node --check web/spektraGrain.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-03 12:40 CEST - Safe Camera Stop During Capture

- Problem: device logs showed `stopCamera` being called while `captureAndSavePhotoStack` was still finishing, followed by AVFoundation `FigCaptureSourceRemote` assertions.
- Finding: native `stopCamera` guarded the old raw capture path but not the newer native stack capture processing window after `AVCapturePhoto` returned.
- Change: Swift now treats native stack post-processing as capture-in-progress until Photos/gallery save resolution finishes, and rejects camera stop during that window.
- Change: JS now defers camera closing if a capture is in progress, then runs the requested close/settings/gallery transition after the capture finishes.
- Note: the `UIScene lifecycle will soon be required`, CoreMotion managed-preferences permission, sandbox extension, and WebKit query-parameter messages in the log are system warnings/noise, not the actual install blocker shown by this trace.
- Verification: `node --check web/app.js`, `node --check web/spektraGrain.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-03 12:34 CEST - Metal Spektra Grain and Glare Pass

- Request: move the current Spektra grain work to Metal and add glare with `active: true`, `percent: 0.25`, `roughness: 0.70`, and `blur: 0.50`.
- Change: native Spektra now tries a Metal compute renderer first for procedural grain plus highlight glare before falling back to the old Swift CPU path.
- Change: native timing metrics now report `spektraBackend` so debug reports can show `metal`, `swiftCpuFallbackAfterMetalError`, or `swiftCpuFallbackNoMetal`.
- Change: native timing metrics now report `spektraGlare` with the active glare values when the Metal/Spektra pass is applied.
- Scope note: this is a Metal-native Spektra grain/glare pass, not a full port of the upstream Spektrafilm film/print/scanner pipeline yet.
- Verification: `node --check web/app.js`, `node --check web/spektraGrain.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-03 12:26 CEST - Spektra Pending Gallery Preview

- Request: show something in gallery while long Spektra shots are still processing.
- Change: native Spektra capture now emits a `nativeSpektraPendingPreview` event after the real captured frame is normalized and before the slow Spektra pass starts.
- Change: gallery inserts a temporary blurred preview card from that captured frame, with a loading spinner and `Processing` label.
- Change: when the final native Spektra save resolves, the temporary card is replaced in-place with the final native gallery item instead of adding a duplicate.
- Change: if native Spektra fails, the temporary card is removed so the gallery does not keep a fake stuck image.
- Spektrafilm/Metal note: full Spektrafilm import is not done in this pass. The upstream runtime is a multi-stage pipeline (`FilmingStage -> PrintingStage -> ScanningStage`) with film/profile transforms, couplers, print paper, scanner, LUT/spectral services, and grain. Porting that correctly means a dedicated Metal renderer, not just toggling the current Swift CPU Spektra loop.
- Verification: `node --check web/app.js`, `node --check web/spektraGrain.js`, `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-03 12:14 CEST - Landscape Upside-Down Correction

- Problem: landscape output finally rendered as horizontal, but both landscape directions were 180 degrees wrong/upside down.
- Change: swapped the final landscape render transforms for `landscapeLeft` and `landscapeRight` without changing output dimensions, cropping, gallery metadata, or orientation detection.
- Expected result: clockwise and counterclockwise landscape shots should still save/display horizontally, but now with the correct side up.

### 2026-05-03 12:06 CEST - Spektra Grain Modes

- Request: Spektra should support both current no-color-shift behavior and a closer original-density behavior.
- Change: Spektra Grain now has an internal mode selector with `Neutral` and `Original Density`.
- Change: `Neutral` keeps the existing luminance-density grain modulation to avoid color shifts.
- Change: `Original Density` applies per-channel density deltas from the Spektrafilm grain model, so it is closer to the original density behavior but can shift color.
- Native: Swift receives the selected mode through `importedEffects.spektraGrain.mode` and reports the applied mode in `spektraMode`.
- Performance note: this is still JS/Swift CPU. The 27s native Spektra timing requires a real Metal compute pass next; this mode change is not the Metal optimization.

### 2026-05-03 12:00 CEST - Landscape Output Diagnosis Pass

- Problem: landscape photos were still appearing vertical in gallery/Photos.
- Investigation: parallel native/web diagnosis found two likely causes: capture orientation could silently fall back to portrait, and two-column gallery thumbnails were forced into a portrait `3:4` crop.
- Change: native capture now keeps the `AVCapturePhotoOutput` connection in portrait and uses physical/motion orientation only for the final processed JPEG rotation, avoiding double-orientation/cropping behavior.
- Change: capture orientation detection now prefers CoreMotion gravity, caches the last valid physical orientation, and reports `orientationSource`, `deviceOrientation`, and gravity values in native timing metrics.
- Change: native gallery records now store output pixel width/height and orientation, so JS can distinguish horizontal files.
- Change: two-column gallery thumbnails no longer force `3:4` portrait cropping; landscape files should display as horizontal thumbnails.
- Verification: `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-03 11:50 CEST - KONO CAM Photos Album

- Request: saved iPhone photos should land in a Photos album named `KONO CAM`.
- Change: the native PhotoKit save path now requests read/write Photos access when needed, creates or reuses the `KONO CAM` album, and adds each newly saved asset to that album.
- Change: the Photos permission copy now explicitly says KONO CAM uses access to create/reuse the album and save finished photos there.
- Safety: if album permission is denied or album save fails, the app falls back to the existing add-only Recents save path so captures are not lost.

### 2026-05-03 11:42 CEST - Explicit Horizontal Landscape Output

- Problem: landscape captures must appear as horizontal images in gallery and Photos, but the previous orientation path could rely on iOS image-orientation behavior too much.
- Change: every native capture now first renders the normal portrait output, then explicitly rotates that finished image into a horizontal canvas for landscape-left or landscape-right captures.
- Change: `landscapeLeft` rotates counterclockwise and `landscapeRight` rotates clockwise, producing a real horizontal JPEG instead of a vertical JPEG with orientation ambiguity.
- Change: the JS fallback path now uses the same portrait-first, rotate-after model, so fallback gallery/saved files also become horizontal when shot horizontal.
- Verification: `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-03 11:26 CEST - Camera Swipe Coupling and Rotation Regression Fix

- Problem: during the camera-to-gallery swipe, the native live view followed the overlay while the finger was dragging, but stopped following when the release animation took over.
- Change: the web release animation now drives a matching native preview-offset animation until the camera closes or snaps back, so the live view should stay coupled to the overlay hole for the whole transition.
- Problem: the previous landscape rotation patch could double-rotate/crop captures, including portrait shots that should have stayed vertical.
- Change: native normalization now draws `UIImage` with its capture orientation honored into the requested portrait or landscape output canvas instead of manually rotating raw pixels a second time.
- Change: fallback JS native-photo cropping no longer manually rotates the decoded image; it keeps the landscape canvas size and lets the decoded image orientation render into it.
- Change: motion fallback thresholds are stricter and only used after explicit `UIDevice` orientation, reducing false landscape detection from small sideways tilt.
- Verification: `npm run check:web`, `node --check web/spektraGrain.js`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-03 11:14 CEST - Spektra Stage Diagnostics

- Problem: a fresh phone debug report still showed `spektraApplied: false` with the generic `Unable to process native image` error, so the previous parser hardening was not enough to identify the real failing point.
- Change: native Spektra now throws stage-specific errors for decode, profile file load, profile table shape, invalid dimensions, RGBA conversion, grain loop, and JPEG encode.
- Change: profile parsing now accepts `[Double]`, `[NSNumber]`, and generic `[Any]` numeric arrays, and validates expected row/channel counts before using the tables.
- Expected result: if Spektra still fails, the next debug report should show a precise `spektraError` such as profile, RGBA, grain loop, or JPEG encode, instead of the generic native-image message.
- Verification: `npm run check:web`, `node --check web/spektraGrain.js`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-03 10:41 CEST - Spektra Profile Parser Fix

- Problem: debug reports showed `spektraApplied: false`, `spektraMode: ""`, and `spektraError: "Unable to process native image"`, proving Spektra was not being applied.
- Finding: the failure happened in around 18 ms, before the heavy grain algorithm could realistically run, so the likely failure point was native profile loading/parsing rather than the Spektra grain math.
- Change: native Spektra profile parsing now accepts JSON numbers through robust `Any`/`NSNumber` conversion for 1D, 2D, and 3D numeric tables instead of relying on strict `as? [Double]` casts.
- Expected result: `kodak_gold_200.json` should now load in the iOS bundle, allowing the native Spektra pass to reach the grain algorithm and report `spektraApplied: true` with `spektraMode: spatialOnlyNeutral`.
- Verification: `npm run ios:copy` and unsigned iOS Xcode build passed.

### 2026-05-03 00:20 CEST - Spektra Spatial-Only Mode

- Problem: native Spektra no longer crashed, but the visible image change could be effectively absent or too hard to distinguish from the base NOMO render.
- Decision: keep Spektra as a standalone spatial effect, not a full Spektrafilm color/development simulation.
- Change: Spektra now still uses the imported Spektrafilm density curves, three sublayer curves, particle model, microstructure, and dye-cloud/final blur.
- Change: instead of applying per-channel density deltas that can shift color, the Spektra result is converted into one neutral luminance density modulation and applied equally to RGB. This preserves hue/color while showing the Spektrafilm grain structure.
- Debug: native metrics now report `spektraMode: spatialOnlyNeutral` when the pass applies.
- Verification: `npm run check:web`, `node --check web/spektraGrain.js`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-03 00:14 CEST - Landscape Capture Rotation Fix

- Problem: landscape shots were still saving/displaying as portrait because the native app is interface-locked to portrait and capture orientation trusted `UIDevice.current.orientation` before motion data.
- Change: shutter-time orientation now prefers CoreMotion when it clearly detects landscape, so portrait UI lock no longer blocks landscape capture detection.
- Change: native capture normalization now rotates the raw captured pixels into the landscape output canvas instead of only swapping output width and height.
- Change: JS/native fallback capture crop now applies the same landscape pixel rotation before saving, so unsupported fallback paths do not force portrait output.
- Verification: `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-03 00:02 CEST - Spektra Grain Parity Check

- Investigation: rechecked `/Users/konradparada/Documents/Codex/Spektrafilm/src/spektrafilm/model/grain.py`, `runtime/params_schema.py`, and the GUI grain preset tests against the web and Swift ports.
- Finding: the imported preset values match Spektrafilm's GUI grain presets: Very Low, Low, Medium, Strong, and Extreme.
- Finding: the grain pass correctly depends on Spektrafilm density curves and three sublayer curves; those are already imported through `kodak_gold_200.json` and used by both web and Swift.
- Finding: the full Spektrafilm development pipeline also has directional couplers before grain, but that is a broader film-color/development stage, not part of the standalone `Spektra Grain` control. It was not added because this control is meant to stay separate from NOMO color recipes.
- Change: Spektra Gaussian blur now uses Spektrafilm-style reflected edges and the same `int(3 * sigma + 0.5)` radius rule in both JS and Swift, instead of clamping image borders.
- Known limitation: native Spektra still uses Swift CPU stochastic sampling, not NumPy's exact RNG or handwritten Metal, so the exact random dot pattern will not match Spektrafilm pixel-for-pixel.

### 2026-05-02 23:52 CEST - Spektra Fail-Open Save Update

- Problem: when native Spektra failed, JS intentionally skipped fallback to avoid the old WebView crash path, which meant no photo appeared in the gallery.
- Change: native Spektra now fails open. If the Spektra grain pass throws, the app saves the filtered non-Spektra native image instead of rejecting the whole capture.
- Change: Spektra native processing max side is reduced from `1800` to `1200` to reduce memory/CPU pressure while the native Swift CPU implementation remains in place.
- Debug: native metrics now include `spektraError` when the Spektra pass fails, alongside `spektraApplied` and `spektraPreset`.
- Verification: `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-02 23:32 CEST - Spektra Native Reliability Check

- Problem: Spektra Grain could appear to do nothing or fail silently because Swift read the JS bridge `enabled` value with a strict `Bool` cast.
- Change: native Spektra now accepts bridge booleans as `Bool`, `NSNumber`, or common string truthy values.
- Change: native Spektra now returns a structured apply result instead of only raw JPEG data.
- Debug: native timing metrics now include `spektraApplied` and `spektraPreset`, so reports can prove whether Spektra ran or was skipped.
- Verification: Spektra profile assets are present in both `web/spektrafilm/profiles/kodak_gold_200.json` and `ios/App/App/public/spektrafilm/profiles/kodak_gold_200.json`; `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-02 23:21 CEST - Native Gallery Action Update

- Problem: saving an opened native gallery image to Photos still fetched the full file through JS as a blob/dataUrl.
- Change: Swift now exposes `saveGalleryItemToPhotos`, which validates the native gallery file path, reads the JPEG directly from app storage, and saves it to Photos without WebView blob conversion.
- Change: JS gallery save now uses `saveGalleryItemToPhotos` for file-backed native records and falls back to the old blob/share/download path only for legacy IndexedDB records.
- Debug: native gallery save/delete actions now emit success/error debug events with item id and filename.
- Verification: `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-02 23:08 CEST - Native Gallery Pagination Update

- Problem: the WebView still received the full native gallery list at startup, which scales poorly as the local gallery grows.
- Change: Swift `listGalleryItems` now accepts `offset` and `limit`, returns only that slice, and includes `total` plus `hasMore`.
- Change: JS initial gallery load now requests only the first native page, then requests additional native pages as the user scrolls near the bottom.
- Fallback behavior: legacy IndexedDB gallery items are still supported, but they are loaded only after native pages are exhausted or when there are no native records.
- Debug: gallery debug output now includes `nativeOffset`, `nativeTotal`, `nativeHasMore`, `nativeLoading`, and `legacyLoaded`.
- Verification: `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build passed.

### 2026-05-02 20:48 CEST - Gallery Viewer Metadata Update

- Problem: some gallery items displayed `Camera unknown` because older/native file-backed records could have missing, null, or generic camera metadata.
- Change: gallery viewer now resolves missing camera names from saved filenames like `analoguecam-camera-4-...jpg` by mapping the embedded `camera-N` id back to the loaded NOMO camera catalog.
- UI change: the gallery viewer close `×` now sits in a separate image stage wrapper outside the photo corner, instead of overlapping the image border.
- Verification: `npm run check:web` passed.

### 2026-05-02 11:11 CEST - Gallery Memory Update

- Problem: iPhone gallery could crash from loading too many full-size shots at once.
- Change: gallery cards now use small 480px thumbnail blobs instead of pulling full-res photos into the grid.
- Change: full-size images load only when the user opens a shot or saves/shares it.
- Cleanup: broken gallery records now get deleted whether they came from native file storage or old IndexedDB blob storage.
- Performance: removed the auto-render loop that kept loading more gallery cards until the screen was overfilled.
- Known risk: old saves generate thumbnails lazily the first time they appear, so the first scroll through old shots may still do a little work.

### 2026-05-02 11:33 CEST - Native Gallery Update

- Problem: browser/IndexedDB gallery storage was still acting as the main gallery store.
- Change: Swift now owns native gallery listing through `listGalleryItems`.
- Change: Swift now writes native gallery items through `writeGalleryItem`, including full JPEG, 480px thumbnail JPEG, and sidecar JSON metadata.
- Change: native capture stack results now go straight into the JS gallery from native records instead of being mirrored back into IndexedDB.
- Fallback behavior: JS fallback saves now try native file-backed gallery storage first, then only fall back to IndexedDB if the native bridge fails or is unavailable.
- Cleanup: native delete now removes the full image, thumbnail, and metadata sidecar together.
- Remaining issue: Rainbow is still intentionally blocked from native eligibility because there is no native Rainbow pass yet; grain/dust/light leak/vignette are already native when the selected camera is eligible.

### 2026-05-02 12:01 CEST - Spektra Grain Native Port

- Problem: Spektra Grain was forcing the mobile save path back through JS/CPU/WebGL fallback.
- Change: Swift now receives the Spektra Grain imported-effect state during native capture/save.
- Change: native final-stack saves no longer reject Spektra Grain automatically.
- Change: Swift now loads the same bundled Kodak Gold 200 Spektrafilm profile and applies the current Spektra grain math natively after the NOMO overlay/frame stack, matching the web stage order.
- Performance guard: the Swift port processes Spektra one channel/layer plane at a time instead of allocating the full JS density-layer cube at once.
- Debug: native timing metrics now include `spektraMs` when the Spektra pass runs.
- Remaining issue: this is native Swift CPU, not handwritten Metal yet. If `spektraMs` is still high on phone, Spektra is the next obvious Metal shader target.

### 2026-05-02 12:23 CEST - Tap Interaction Cleanup

- Problem: iOS long-press selection was grabbing app UI/text like it was a web page.
- Change: global app UI now disables text selection, touch callouts, drag highlights, and tap highlights while keeping text fields/textareas selectable.
- Problem: rapid crop-button taps could send a bad tiny native preview rectangle and shrink the live viewfinder.
- Guardrail: JS now caches the last good native preview rect and ignores tiny/off-screen rects; Swift also refuses preview rects below 80px and falls back to the previous/full frame instead of shrinking.
- UX swap: gallery image `×` is now close, the old `Close` button is now `Delete`, and tapping the viewer backdrop closes the image.
- Spektra guard: fixed native RGBA pixel-buffer drawing and capped Spektra native saves to the heavy-effect max side for now; if native Spektra fails, the app avoids the old full-res JS fallback path that was likely crashing the WebView.

### 2026-05-02 12:32 CEST - Hardware Shutter Upgrade

- Problem: volume-button shutter was unreliable because it used the old system-volume-change workaround.
- Change: iOS 17.2+ now uses Apple’s `AVCaptureEventInteraction` as the primary hardware shutter path.
- Change: the app fires capture only on the official `.ended` event and ignores it if camera capture is already busy.
- Fallback preserved: older iOS still uses the hidden `MPVolumeView` / `AVAudioSession.outputVolume` observer workaround.
- Debug: JS now logs `hardware-shutter:ready` with either `captureEventInteraction` or `volumeFallback`.

### 2026-05-02 12:51 CEST - Landscape Favorites Drawer

- Change: camera mode now has a second drawer opened by swiping right-to-left.
- UI: the new drawer content is rotated 90 degrees clockwise so the favorite camera grid reads naturally while the phone is held landscape.
- Loadout cards: each favorite camera renders as a square with its camera name and the latest matching local-gallery thumbnail from that camera.
- Visual rule: favorite thumbnails use the saved photo thumbnail unfiltered; only the text receives a shadow for readability.
- Gesture treaty: left-to-right still opens the full camera list, right-to-left opens favorites, and vertical gallery swipe is blocked while either drawer is open.
- Memory cleanup: temporary favorite thumbnail object URLs are revoked when the favorites drawer closes.

### 2026-05-02 13:12 CEST - Favorites Drawer Image Flip Fix

- Bug fix: favorite drawer thumbnails were inheriting the 90-degree drawer rotation and appeared upside down in the landscape menu.
- Change: thumbnail images now counter-rotate inside their square cards while the card text stays in the landscape-readable drawer orientation.
- Visual rule preserved: the photo thumbnail remains visually unfiltered; only positioning/rotation is corrected.

### 2026-05-02 20:15 CEST - Landscape Save Orientation Patch

- Bug fix: landscape shots could still save as portrait when iOS reported `.unknown`, `.faceUp`, or `.faceDown`, or when capture dropped into the JS fallback path.
- Change: native capture now records the shutter-time orientation and uses CoreMotion gravity as a backup orientation signal before falling back to the UI orientation.
- Fallback fix: native blob cropping in the web path now swaps output size for landscape captures instead of hard-locking every fallback image to `2688 x 4032`.
- Debug: fallback capture events now carry `orientation`, so a bad landscape save can be traced as native orientation failure vs fallback render failure.
- Verification cleared: `npm run check:web`, `npm run ios:copy`, and unsigned iOS Xcode build all passed.

### 2026-05-02 19:59 CEST - Preview Mask Sync Patch

- Change: favorite-camera cards now mark the active selected favorite with a bright rounded white outline.
- Problem: native live preview was chasing the web overlay during the upward gallery swipe.
- Change: Swift now owns a clipped native preview window view, keeps the `AVCaptureVideoPreviewLayer` inside it, and moves that window via a lightweight `setPreviewOffset` bridge call during swipe.
- Cleanup pass: Minimal Mode overlay corners now flood-fill transparent from corner-connected near-white pixels while preserving the viewfinder cutout.
- Camera tune: `135 GR` now overrides only NOMO grain to `10` and dust to `5`; crop, Minimal Mode, flash, facing, Spektra, and other effects remain user-controlled.

## Implemented

### 2026-08-07 - Android Cloud Queue And macOS Companion

- Android can now queue each local still photo as an S3 package containing its immutable original, developed image, thumbnail, and editable recipe.
- Upload never runs in shooting mode. WorkManager is enabled only in Gallery/background, streams files without loading all full-resolution images into memory, and pauses safely if camera mode returns.
- Cloud credentials are configurable from Android Advanced Settings; secrets and temporary session tokens are protected by Android Keystore.
- Added a native monochrome SwiftUI Mac companion with a thumbnail-first oldest-to-newest library, local cache/import, KONO styles and overlays, optical softness, manual Lightroom-style adjustments, Enhance, crop/rotate, zoom/pan, full-resolution export, and non-destructive cloud saves.
- Shared package schema is documented in `docs/KONO_CLOUD_FORMAT.md`. Spektrafilm is deliberately excluded.
- Final local artifacts are `dist/android/KONO-CAM.apk` and `dist/macos/KONO CAM.app`. The cloud transport awaits real AWS credentials for end-to-end testing.

- NOMO camera/filter catalog imported into the web app.
- Camera overlays imported and mapped, including QuickSnap, Random Cam, BNW, Pink Translucent, Green Translucent, and #FR2/Kodak M35.
- Minimal Mode setting added: a persisted settings toggle that applies the Minimal Mode camera overlay to all camera presets while enabled. The Minimal overlay asset has a transparent viewfinder cutout generated from the white viewfinder area, and its camera-mode hit areas are remapped from the latest source overlay layout.
- Minimal Mode currently uses only the original/base Minimal Mode overlay image. The separate state overlays for flash-on, pressed buttons, and front/selfie toggle were rolled back for stability.
- Mobile full-screen camera mode with native camera preview behind the transparent WebView.
- Camera start/stop paths now use a startup guard and token invalidation to avoid overlapping stale camera opens with gallery/settings transitions.
- Native iOS status bar is hidden in the Capacitor app so clock/wifi/battery do not overlay app UI.
- Native camera controls: capture, flash, camera switch, crop factor, haptics, screen brightness for selfie flash, hardware volume shutter, level-guide haptics.
- Shutter taps now use an accepted-capture queue: button and hardware shutter presses vibrate only when the shot starts or is queued, and rapid accepted shots are serialized.
- Long press shutter can now be set to `Video mode`: holding the shutter starts native iPhone video recording, releasing/canceling/backgrounding stops it, and the completed `.mov` is saved to the local app gallery plus the `KONO CAM` Photos album.
- Gallery can now open native video items with an inline video viewer; video gallery items are excluded from still-photo preset reprocessing.
- Optional live viewfinder focal-length label can show the current crop mode as `28mm`, `35mm`, or `50mm`; it defaults off.
- Native camera preview now uses a Swift clipped preview-window view plus `setPreviewOffset` for gallery-swipe tracking, instead of resizing the preview layer on every swipe frame.
- Hardware shutter uses Apple’s official `AVCaptureEventInteraction` on iOS 17.2+ and falls back to the older volume-observer workaround on older iOS.
- Hardware volume shutter now listens via both `AVAudioSession.outputVolume` KVO and iOS system volume-change notifications, with debug events emitted as `hardware-shutter`; the hidden `MPVolumeView` is reattached if the native root view changes.
- Gallery with local saved shots, delete, save/share, optional two-column layout, lazy scroll loading, thumbnail-backed grid rendering, stale broken-image cleanup, and debug report.
- Gallery and Settings support a persisted `Theme` selector: `System`, `Light`, or `Dark`; the default is now `Dark`.
- Gallery and Settings support a persisted accent color setting with swatches and custom color input.
- Native gallery deletion is native-first for file-backed records and avoids unnecessary IndexedDB transactions.
- Gallery viewer behavior: `×` closes, `Delete` deletes, backdrop tap closes.
- Native gallery records now include full-size file URL, thumbnail file URL, camera name, and created timestamp sidecar metadata.
- Native gallery records can now include `mediaType: video`, movie duration metadata, generated JPEG video thumbnails, and movie pixel dimensions.
- Long-press video mode now samples native camera frames, runs them through the current camera LUT/effects/native overlay stack, encodes the processed frames as a `.mov`, writes a local native gallery item, and saves the video to Photos.
- Gallery grid layout now uses row-major CSS grid placement instead of newspaper-style CSS columns, so items load horizontally across rows.
- Gallery viewer reveal now handles cached images/GIFs and video metadata loads so opening a gallery item does not stay on the transparent placeholder layer.
- Gallery viewer now uses an opaque black shell and immediate media reveal, with actual loaded image/GIF/video dimensions fed back into the viewer aspect state.
- Gallery viewer markup now lives outside the transformed gallery scroller, so opening a photo/GIF uses a true viewport-fixed overlay instead of a scroller-sized overlay.
- Gallery cards now use dense adaptive grid rows based on each item aspect ratio to reduce masonry gaps while keeping landscape items visibly horizontal.
- GIF capture now targets 15fps instead of 12fps, with native frame collection and GIF frame delay floors lowered to allow smoother playback.
- Native GIF gallery metadata now writes output width/height/orientation explicitly, and native gallery listing repairs missing dimensions for existing image/GIF records.
- Random Cam camera selection and random preset capture behavior.
- Right-to-left camera-mode swipe opens a rotated favorites drawer with square favorite-camera cards and each camera’s latest matching shot thumbnail.
- Favorite drawer cards show the current selected favorite camera with a white rounded outline.
- B&W camera grouping/flags.
- Manual effects UI and strict visible effect catalog.
- Optional `Disposable Softness` optical filter is available in settings and defaults to off. Native captures apply it through CoreImage as radial cheap-lens MTF/detail falloff, not a flat blur or milky bloom.
- Final save routing prefers native Swift/CoreImage stack when supported.
- Native/CoreImage final save supports LUT, intensity, manual tone controls, sharpen, NOMO grain/dust/light leak/vignette overlays, and supported frame/blend/water stack overlays.
- Native final save now supports Spektra Grain for eligible non-Rainbow cameras, using the imported Spektrafilm Kodak Gold 200 profile and the same preset names: Very Low, Low, Medium, Strong, Extreme.
- Spektra Grain has two modes: `Neutral` for no color shift and `Original Density` for closer per-channel density behavior with possible color changes.
- Spektra native saves apply a baked full Spektrafilm `kodak_gold_200 -> kodak_portra_endura` film/print/scanner color LUT before grain/glare.
- Spektra native saves now try a profile-driven density-domain Metal compute grain/glare pass first, with Swift CPU fallback if Metal cannot compile or run on device.
- Spektra Metal glare defaults are active with `percent: 0.25`, `roughness: 0.70`, and `blur: 0.50`.
- Spektra native saves currently use the heavy-effect max side safety cap to reduce memory pressure while the stochastic/spatial Spektrafilm runtime remains native-Metal rather than Python-on-device.
- Native one-shot capture path for supported live-camera shots: `AVCapturePhoto -> native crop/mirror -> CoreImage LUT/effects -> native overlay stack -> JPEG -> Photos + native file-backed gallery record`.
- Native Photos saves now create/reuse a `KONO CAM` album and add saved images there, with Recents-only fallback if album access is blocked.
- Native final stack timing metrics are now reported into debug JSON for real profiling: capture, decode/normalize, CoreImage, overlay compositing, gallery write, Photos save, total time, and byte sizes.
- Native final-stack captures now preserve shutter-time landscape orientation by swapping the saved output dimensions when the device is landscape.
- Native capture now uses motion gravity as a fallback for landscape detection when `UIDevice.current.orientation` is unknown/flat/face-up/face-down.
- Native capture now keeps the camera connection portrait and applies physical orientation only during final JPEG output rotation, reducing double-rotation/crop risk.
- Native gallery items include pixel width/height and capture orientation metadata for new saves.
- Native fallback/web processing now preserves landscape capture dimensions instead of forcing portrait output.
- Unsupported capture cases fall back to existing JS/WebGL/CPU paths instead of failing.

## Not Fully Native Yet

- A handwritten Metal compute path now exists for native Spektra grain/glare, using Spektrafilm profile/preset constants in density space.
- CoreImage is used for native final processing and may be Metal-backed internally by iOS.
- Live filtered preview is not a native Metal filtered preview.
- Spektra mode switching is implemented; the native path now attempts Metal first, with Swift CPU fallback.
- Full upstream Spektrafilm film/print/scanner color processing is baked into a native LUT, not evaluated dynamically from the Python runtime on iPhone.
- Full upstream stochastic/spatial Spektrafilm internals are not 1:1 Metal yet; current native handling is Metal grain/glare plus fallback Swift CPU grain.
- Rainbow camera remains JS CPU.
- Rainbow remains excluded from native final stack until a native Rainbow pass is implemented; removing that guard now would produce incorrect Rainbow output.
- Some legacy gallery behavior still reads IndexedDB records, but new native-capable saves prefer Swift file-backed gallery items.
- Some older gallery records can point to native files that no longer exist after rebuild/reinstall/cache cleanup; image-load failure is now non-destructive and surfaces `Preview unavailable` for diagnosis.
- Gallery cards now render 480px thumbnail blobs instead of full-size blobs/files. Full-size gallery images are loaded only when an item is opened or saved.
- Base64/dataUrl bridge traffic still exists for older fallback paths and selected-gallery save paths.
- WebGL renderer still exists for desktop/import, previews, and fallback exports.
- Long-press video mode is filtered but not true real-time full-rate video filtering; it samples frames at a capped rate/size and post-processes them through the still-photo stack before encoding.
- Spektra is skipped for video frames for now; running full Spektra per frame would be too slow without a dedicated optimized Metal video path.

## Suggested Next Implementations

- Move native file-backed gallery fully into Swift: list/load/delete/share/save-to-Photos through bridge methods, with JS only rendering returned records.
- Replace remaining `dataUrl` bridge calls with native file URLs or temporary file handles.
- Profile Spektra Grain on device through `spektraMs`, `spektraBackend`, and `spektraFullPipelineApplied`; if fallback appears, fix the Metal runtime path first.
- Port Rainbow camera to Swift/CoreImage or Metal if strict 1:1 behavior is still needed on native capture.
- Use the new native timing metrics from real phone debug reports to choose the first handwritten Metal target. Likely candidates are overlay compositing, procedural grain, or repeated LUT/effect renders, but decide from measured bottlenecks.
- Later, build native Metal/CoreImage live preview only if preview FPS remains a problem.

## Known Risks / Watch Items

- Native and JS output may differ slightly for manual tone effects because CoreImage filters approximate the existing WebGL/CPU formulas.
- Native capture path only handles cameras/effects marked eligible by JS routing; unsupported cameras fall back.
- Gallery contains mixed item types: old IndexedDB blob shots and newer native file-backed shots.
- First load after this thumbnail change may create thumbnails lazily for visible older records; after that, those records reuse stored thumbnails.
- iCloud/Obsidian note path currently inaccessible to Codex due macOS privacy permissions.
- `AppDelegate.swift` is doing too much: bridge, camera, CoreImage, haptics, motion, Photos, gallery file writes. It should eventually be split.
- Heavy overlay cameras can still be expensive at full size.
- Long-press video now depends on the live video data output used for preview frame sampling; if no fresh frames are collected, video mode rejects without writing a broken gallery item.
- Filtered video can be CPU/queue-heavy because every sampled frame runs the still-photo stack and overlay compositor before video encoding.
- Dense adaptive gallery layout uses approximate row spans; it should remove large holes, but it is still not a full native UICollectionView masonry layout.
- Higher GIF FPS increases per-capture processing work, especially for Spektra or heavy overlay cameras.
- Spektra Grain should be much faster when `spektraBackend` reports `metal`; debug `spektraMs` should still be watched because fallback can still use Swift CPU.
- During camera swipe, JS sends native preview offset updates during drag, but the Android-targeted automatic settle/overlay overscan experiment was reverted.
- Any future app change should update this note, and preferably the canonical Obsidian note once accessible.

## Verification Commands

- `npm run check:web`
- `node -e "JSON.parse(require('fs').readFileSync('web/nomo-cameras/cameras.json','utf8')); console.log('cameras.json ok')"`
- `npm run ios:copy`
- `xcodebuild -project ios/App/App.xcodeproj -scheme App -configuration Debug -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build`

### 2026-08-10 - Jelly Red-Button Duplicate Capture Guard

- Android now consumes the complete volume-down/camera/programmable-key gesture, including key-up and repeats, so Jelly's system shortcut cannot receive the remainder of an already-handled shutter press.
- Added a native shutter gate that collapses the Jelly programmable key event and its matching `MainActivity` launch intent into one capture request.
- Genuine rapid presses remain independent; only same-press cross-source signals and implausibly fast duplicate driver/intent events are rejected.
- Hardware shutter debug output now includes `deduplicated` and `shutter-deduplicated` records for physical-device diagnosis.

### 2026-08-13 - Android Capture Feedback, ZSL, And Level Haptics

- Android CameraX now requests zero-shutter-lag capture. Supported devices use CameraX's recent-frame ring buffer; unsupported devices and flash captures fall back automatically to minimum-latency capture.
- JPEG quality remains 96 and the durable pending-capture journal still commits before CameraX capture begins.
- Android still shots no longer play the delayed request-time two-pulse haptic. CameraX's successful JPEG callback now produces one heavy haptic and a 110 ms black pulse inside the live viewfinder, below the camera PNG overlay.
- Native diagnostics report `nativePhotoCaptured`, `photo-captured`, capture milliseconds, and whether the camera reports ZSL support.
- Android level haptics now normalize gravity, reject face-up/flat positions, smooth sensor noise, use separate enter/exit thresholds, require stable alignment, and recognize the nearest portrait or landscape horizon axis.
- Level confirmation is a distinct crisp double pulse; shutter confirmation remains one heavy pulse.
- Enabled Android core-library desugaring so cloud-sync `java.time` calls remain valid on the declared Android 7/minSdk 24 floor and full lint can enforce that compatibility.

### 2026-08-13 - Android Exposure-Timed Viewfinder Blackout

- Moved the native black viewfinder pulse from CameraX `onImageSaved()` to `onCaptureStarted()` so visual shutter feedback tracks the physical capture starting instead of JPEG encoding and disk completion.
- The heavy shutter haptic now fires from the same UI-thread exposure callback as the black pulse, keeping the visual and tactile signals synchronized. JPEG-save completion remains a silent diagnostic and durability checkpoint.

### 2026-08-13 - Jelly Red Button Long Press

- Foreground `KEYCODE_CAMERA` and `KEYCODE_PROG_RED` gestures now forward native key-down and key-up/cancel phases to the web shutter controller instead of taking a still immediately on key-down.
- Android Tasker/Jelly launches targeting the main activity now open the camera without firing the shutter. Foreground hardware key gestures still capture, while the dedicated `KONO CAM Quick Shot` launcher remains the explicit cold-launch capture path.
- Android's haptic level guide now emits light repeating ticks only near a level horizon, with cadence accelerating continuously from about 560 ms at the edge of the active zone to about 105 ms at dead level. Portrait and landscape holding orientations are both supported.
- Android Jelly/Tasker red-button launches are now lifecycle-aware: opening or returning to KONO CAM does not capture, while pressing the same assigned button when the camera activity is already foregrounded requests one still. Direct foreground key down/up gestures retain long-press behavior.
- Jelly/Tasker launch-intent shutter gating now uses actual CameraX plus JS-listener readiness rather than activity resume state, because Jelly briefly cycles the activity lifecycle for each programmable-button launch. Launch debug events now expose `quickShotAlias`, `cameraReady`, and `captureRequested` separately.
- Android level-guide lifecycle now tracks requested state separately from sensor registration. Activity pauses still unregister the accelerometer, but resume automatically registers it again when the guide was requested, fixing horizon haptics stopping after the first Tasker/Jelly red-button photo.
- Android filtered video now requests real `1280x720` RGBA frames from an on-demand CameraX `ImageAnalysis` stream instead of screenshotting the low-resolution `PreviewView`. The target is now 24 FPS at up to 1280px with a higher AVC bitrate floor, while preserving the selected LUT, manual effects, and overlays.
- Android filtered-video cadence now uses an exact constant-24-FPS presentation timeline and efficiently repeats the last processed YUV frame when a heavy effect misses a deadline, instead of writing irregular completion timestamps. Static effect assets are decoded once and reused for the recording. Metrics distinguish encoded `frameCount` from genuinely processed `uniqueFrameCount`.
- Android background mode is now explicitly idle: activity pause immediately unregisters the level sensor and cancels cloud work, then unbinds CameraX after a cancellable 500 ms debounce so Jelly/Tasker red-button lifecycle bounces do not break the shutter. Web visibility/pagehide always stop the native camera and block hidden gallery or capture-asset preloads. S3 upload is gallery-only. A sensor-exposed durable photo may finish saving before shutdown to avoid data loss.
- A short red-button tap takes one still on release. Holding for the same 520 ms threshold as the on-screen shutter invokes the configured GIF, video, or temporary-focus action; releasing held video stops recording.
- Volume-down remains an immediate still shutter. Launcher-only programmable-button intents remain single shots because Android does not include hold/release timing in an activity launch intent.

### 2026-08-14 - Mac Gallery, Albums, Cloud Deletion, And Android Upload Repair

- Replaced the Mac companion's permanent three-column editor with a gallery-first black interface: compact album rail, adaptive photo grid, newest photos at the bottom, and a centered immersive viewer occupying 70% of the window.
- Photo opening uses a scale/fade centerpiece transition. Previous/next buttons and arrow keys use directional animated transitions; zoom, pan, rotation, crop, export, phone-style filters, manual edits, and Enhance remain available.
- Added persistent local albums with right-click create/add/remove actions and drag reordering. Albums can link to a local folder; sync writes current developed files in album order as dynamic `001-camera-id.jpg` names and removes only files generated by the previous KONO album sync.
- Mac cloud deletion uploads `_deleted/<photo-id>.json` before deleting the manifest, recipe, thumbnail, developed image, and original. The local cache and album references are removed only after the tombstone exists.
- Android checks cloud deletion tombstones before queued upload and historical backfill, and keeps a durable local suppression marker after observing one. Deleted Mac photos therefore cannot be reintroduced by a later phone edit.
- Repaired `IOException: Cloud source file is missing`: each Android queue item now refreshes from current gallery metadata, falls back to the developed JPEG when an optional original/thumbnail is absent, and abandons unrecoverable deleted records instead of blocking every later upload.
- The Mac app is rebuilt, ad-hoc signed, and refreshed at `/Applications/KONO CAM.app` and `~/Desktop/KONO CAM.app`.
- The Mac gallery now pre-downloads every `developed.jpg` with four bounded concurrent transfers and displays cache progress. It does not pre-download `original.jpg`.
- Opening, navigating, exporting an unchanged photo, rotating, and cropping use the developed cache. Camera-style/structural edits fetch the original on demand; concurrent viewer/prefetch requests share one in-flight S3 task per object key.
- Rebuilt signed Android artifact with cloud queue recovery: `dist/android/KONO-CAM.apk`, SHA-256 `45cf45b99a25750266d51ffb5631458cfcbed9809f4d281ba016d797c634d6d0`.

### 2026-08-18 - McDonald's Photo Frame Removal

- McDonald's keeps its LUT, grain, vignette, prism, tilt, and manual effects, but its opaque `mcdonald-photo.png` frame is no longer composited into developed photos.
- The exclusion is consistent across Android native processing, iOS native processing, and the web fallback. Lunar Rabbits continues using its separate frame behavior.

### 2026-08-18 - Android In-App Back Navigation

- Android's system Back button is now always consumed by `MainActivity` and forwarded to the web shell instead of finishing the activity and opening the launcher.
- Back closes the topmost app state in order: photo viewer, gallery multi-select, camera/favorites drawer, expanded Advanced Settings, Settings, then Gallery. The camera screen is the protected root.
- Settings remembers whether it was opened from Camera or Gallery so Back returns to the actual previous screen.
- The gallery preset dropdown now lists starred cameras first. Favorites and non-favorites each retain their relative order from the main camera list.

### 2026-08-18 - Android Black-Screen Startup Recovery

- Fixed stale JS/native camera state after Android's background CameraX teardown: native resume now reports whether CameraX is actually active, and JS resets/restarts a camera it previously believed was still running.
- Cancelled CameraX starts are no longer accepted as ready. Native camera startup has a six-second watchdog and two bounded retries.
- The custom startup cover has a four-second fail-open timeout, so renderer/catalog/camera failures cannot leave the app permanently hidden behind a black screen.

### 2026-09-04 - Android Photo-First Performance Hardening

- Temporarily removed Video mode from the long-press setting. Existing saved Video selections migrate to Focus mode, and the Android native bridge rejects stale video-start requests so the expensive frame-by-frame developer cannot run accidentally.
- Camera startup no longer waits for cloud-sync status and no longer starts gallery preloading before CameraX binding. Gallery thumbnails begin during an idle window after native camera readiness; cloud status follows later or loads immediately when Settings opens.
- Pending durable-capture recovery no longer starts during native plugin construction. It waits until CameraX is ready, then allows a 2.5-second quiet period and yields again if a new photo is being captured.
- Reduced gallery CameraX warm retention from 3.2 seconds to 1.2 seconds. This retains quick swipe-back behavior while reducing camera/GPU contention during gallery use.
# 2026-09-05: Android targeted audit fixes

Implemented save-race protection, edited-recipe replacement, immutable capture zoom metadata, foreground/yielding orphan recovery, preview-stream readiness with timeout, deferred capture-time gallery preload, batched debug persistence, visible status toasts, and revision-safe cloud acknowledgement. Release version 1.0.1 (2); video stays disabled and photo quality settings are unchanged. See `docs/ANDROID_FIXES_2026-09-05.md` for verification and explicitly remaining audit work. No remote publication.
# 2026-09-05: Keep awake during gallery uploads

Android release 1.0.2 (3): the WebView requests screen-on only while the foreground gallery has an active cloud upload. Native upload-state preference changes update this immediately, without JS polling or a background wake lock. Upload completion/failure, disabling sync, leaving gallery, pausing, and destruction release the request. Manual screen locking is not prevented. No remote publication.
# 2026-09-05: Remove global announcements

Release 1.0.3 (4) removes the global status toast, its live region, timer, and styles entirely at user request. Debug logging and existing settings status remain; gallery upload progress is unchanged. No GitHub publication.
# 2026-09-05: Mac companion rendering and editor

Mac-only fixes: preserve phone output dimensions as optional captureWidth/captureHeight recipe fields; normalize originals before effects, and apply desktop rotation/crop after the stack. Use encoded-RGB processing with explicit sRGB previews, matching Android arithmetic rather than switching to approximate developed-image color deltas. Correct frame affine composition and flipped texture translations; match Android's fallback dust/leak selection lists. Preserve crop sizing across texture edits and fix fractional crop rounding. Added focused up/down camera cycling and a persistent toggleable bottom filmstrip that loads thumbnails only. Cancel stale preview work on selection changes. Swift tests cover crop geometry, encoded exposure, grain blending, and legacy recipes. Full per-camera device pixel parity is not claimed; missing or stale source recipes cannot recover unknown original settings. APK unchanged.

# 2026-09-08: Import into Android gallery

Added a multi-photo importer to Settings. Each selected image is processed with the camera preset currently selected in shooting mode and stored in the app gallery with its untouched original sidecar. Imported images support the existing gallery preset preview/edit/save workflow. Importing does not automatically export another copy to Android MediaStore.

# 2026-09-08: Optional Single Use Lab developer

Added an off-by-default, persisted Settings checkbox for an alternative Single Use Lab Pro 400H developer. The Android route uses a measured 32-cube generated by the local Single Use Lab/Spektrafilm engine and native low-fi lens, glare, halation, falloff, scan, and density-aware grain stages. Capture jobs snapshot the toggle at shutter time. See `docs/SINGLE_USE_LAB_ANDROID.md` for fidelity boundaries, regeneration, and licensing notes. No remote publication.

# 2026-09-18: Remove square grain lattice

Replaced the darkroom's one-disk-per-square-cell grain sampler with fine pixel noise plus a rotated, quintic-interpolated correlated component. The former regular disk centers could reveal a repeating grid at stronger grain settings. GPU and CPU implementations share the same formula; tone/exposure-dependent strength remains intact. This affects newly processed photos, not existing developed JPEGs. Added statistical lattice/seed regression coverage.

# 2026-09-18: Android RAW import

Settings importer now recognizes common camera RAW extensions even when the file provider supplies a generic MIME type. AndroidLibRaw 2.0.7 develops actual sensor data with camera white balance and full-size demosaic, producing an 8-bit sRGB lossless PNG editing source before the selected KONO preset is applied. Later preset changes use that unfiltered PNG source. The original sensor RAW is not retained in app storage; the UI explicitly asks users to keep it separately. Limits are 64 MB and 32 MP, with sequential processing and native resource cleanup. Format/camera support depends on the pinned LibRaw decoder. Release 1.0.4-film-beta.4 (7). No remote publication.

# 2026-09-20: Android shutter and startup responsiveness

Native CameraX provider initialization begins while the WebView loads; Android skips web shader compilation and overlay-image decoding during camera startup. Catalog fetch and AES key import run concurrently. LUT capture payloads and web overlay loads reuse cached work. The native bridge now emits a per-request `nativePhotoDurable` event only after CameraX wrote the full-resolution original and its processing recipe was fsynced. JS releases the shutter on that event while the existing native processing executor continues developing and saving the photo. It tracks up to six developing requests, retains native completion/recovery behavior, guards against an older completion clearing a newer capture, and removes the old 120 ms delay between queued Android shots. Gallery navigation waits for already accepted queued shots to be captured. Photo dimensions, CameraX capture mode, JPEG quality, focus, and effects remain unchanged. New native metrics include preparation, request-to-exposure, durable, and processing queue time. Release 1.0.5-film-beta.5 (8); local build only.

# 2026-10-01: Automated Android performance audit

Added isolated debug-only instrumentation for internal real-camera capture, preset rendering, zoom/focus/flash/B&W/overlay modes, queued bursts, gallery transitions, and background/resume. Both device suites passed: 30 temporary photos, no production data clear or Photos/cloud/gallery writes. Automated ADB sampling captures CPU, PSS, graphics/driver memory, thermal status, and available per-UID GPU work counters. Results and no-quality-loss optimization priorities are in `docs/ANDROID_PERFORMANCE_2026-10-01.md`. Findings: normalization dominates warmed processing (54%); flash acquisition is multi-second; capture-run PSS peaked at 550 MiB; cold gallery return showed a 153 ms rAF gap. Phone was already severely thermally throttled, so results are not a cooled release baseline. No production behavior/quality changes or publication.
# 2026-10-03 - Beta 20: prepared updates and optional camera cloud transfers

- Android downloads and verifies the latest APK before offering installation. Installer uses the cached APK; prompts appear in Gallery only, avoiding shutter interruption.
- Advanced Settings adds persisted Sync while using camera (default on; Save cloud settings commits it). Gallery sync remains available with this preference off.
- Background/screen-off paths explicitly pause cloud work and disconnect active GET, HEAD and PUT requests. Late web callbacks cannot override native paused state.
- Fixed cloud-mode setter returning no Promise, which broke lifecycle `.catch` callers. Cloud polling now also runs on the shooting page without rebuilding hidden gallery contents.
- AWS transport baseline on Mac, six 2 MiB files: uploads 10.118s / 6.870s / 4.864s at concurrency 1/2/4; downloads 7.194s / 2.861s / 2.889s. Checksums verified, temporary objects removed. These are not phone timings; transfer concurrency itself remains unchanged in this release.
- Android unit tests, JS syntax, and signed release build passed. Installed on JELLYS0000060902; Package Manager confirms beta.20 / code 23. No FATAL EXCEPTION or TypeError in the inspected post-launch log window. Archived APK, release manifest and transport baseline in iCloud. Future-version prefetch still needs an end-to-end check with the next genuine release.
# 2026-10-03 - Beta 21 sideways photo strip

- Landscape Gallery uses one full-height, zero-gap photo strip regardless of portrait column setting; original image aspect ratios retained.
- All gallery thumbnails lose decorative borders/rounded corners. Landscape title/control rail scrolls away to the left rather than staying fixed over photos.
- Downward landscape pulls return to shooting; leftward pulls do so only when starting on the title rail at the start of the gallery. Ordinary horizontal photo scrolling remains native. Cancelled touches never commit a camera return; selection/control gestures are excluded.
# 2026-10-03 - Beta 23 UI rollback

- User rejected Beta 22 redesign. Restored web app, HTML, CSS and settings sync exactly from archived Beta 21 release; reversed native coded-shell geometry changes.
- Original PNG overlay, old viewfinder and previous borderless single-strip landscape gallery restored. No photo data, processing settings or cloud configuration cleared.
- Release version increases to code 26/Beta 23 solely to install rollback over Beta 22. Beta 22 notes below are historical and no longer describe the current UI.

# 2026-10-03 - Beta 22 instrument UI redesign (reverted)

- Replaced default camera PNG shell with responsive HTML/CSS controls, retaining shutter/facing/flash/zoom handlers and familiar positions. Legacy camera overlay toggle restores old PNG rendering and is persisted/synced.
- CameraX reports preview aspect; coded viewfinder uses that portrait ratio and FIT_CENTER instead of arbitrary PNG aperture/FILL_CENTER. Native preview, exposure feedback and processing unchanged.
- Monochrome UI surfaces, stronger headings, larger pill controls, accent primary actions; settings rows wrap on small screens. No remote fonts or framework.
- Sideways Gallery has minimum 18px edge/inter-photo spacing and center snap points, including first/last centering room and title-rail start snap. Existing gesture rules retained.
- JS syntax, 32 camera/gallery invariants, landscape gesture/pagination tests, settings-sync tests, Android unit tests and signed release build passed. Inspected actual Jelly shell, Settings and sideways Gallery; verified Legacy restores PNG, then restored coded preference. Full design analysis: docs/UI_REDESIGN_ANALYSIS.md.
# Beta 24: Gallery-only refinements

Restored the requested sideways gallery breathing room (18px gaps and edge padding), smooth center snapping, and end spacing so the first/last photos can center. Keeps the single borderless strip, existing edge gestures and offscreen title rail. Camera overlay and all previous UI styling stay unchanged. Reduced-motion users retain instant scrolling. Gesture/pagination tests pass; check:web still reports existing iOS long-press bridge invariant failures.
# Beta 25: Interrupted cloud transfer recovery

Intentional connection cancellation is tracked separately from network failures, including SocketException on disconnect. Pauses reset the scheduling cooldown; resumed workers clear stale errors immediately. Network failures retry with a 10-second linear backoff. Live transfer progress takes precedence over previous error text; a pending retry is no longer labeled as a permanent pause.
# Beta 26: Single-column aspect ratio fix

Corrected the stale three-column sizing calculation to one column. Single-column cards use natural aspect-ratio rows rather than masonry spans, preventing clipped photo containers. Sideways mode always reports one row/column for sizing helpers. Two-column masonry remains unchanged.
# Beta 27: Synced photos in system gallery

Cloud downloads export developed JPEGs to Pictures/KONO CAM. Existing unchanged cloud records from the last 48 hours are exported on subsequent sync scans; cutoff is frozen at first launch. Per-photo/revision receipts and deterministic MediaStore names avoid duplicate exports across retries. Photos originating on this device are skipped when device metadata is available. Originals remain private editing sidecars. No Photos deletion API is introduced.

# Beta 45: Full-screen viewfinder tap capture

Valid short pointer releases now request capture directly, avoiding Android pointerleave suppressing the later click. Pointer-generated clicks are ignored to prevent duplicate captures; keyboard activation remains supported. Long-press switching and swipe movement guards remain unchanged. Viewfinder interaction tests and signed release build passed. Installed over the existing app without clearing data; user confirmed the tap works. APK archived under iCloud Codex/By Type/Apps/KONO CAM. No further gallery transition changes or AWS publication in this pass.
# 2026-10-07 - Cameras Browser Beta 56

Replaced camera drawers with a four-card continuous browser; added synced 0-3
ratings and isolated cached developed samples. Original-source sample selection
uses a special Gallery mode with temporary non-saving long-press previews.
Orientation-aware navigation and two-axis native preview offsets are integrated.
See `docs/CAMERAS_BROWSER.md` for interfaces, cache format and verification gaps.
Signed local APK only; not published to AWS. Physical rotation and two-device
sample sync remain unverified because no debug phone was connected.
# 2026-10-07 - Flat Camera Shell Beta 57

Removed the grip from the generated main shell. Completed per-camera film labels
are connected by stable camera IDs. Added optional default-on native battery
display with five code-drawn bands and a slow red blink at 10% or lower.
Battery observation stops outside the foreground compact shooting screen.
See `docs/FLAT_CAMERA_SHELL.md`. Includes the beta 56 Cameras redesign.
Published to AWS at the user's request after signed build and targeted tests;
real-phone verification remains pending. Further canister generation stopped.
# 2026-10-07 - Preview Refinement Beta 58

Cameras brightness and native scrolling refined; added isolated 30-minute photo
style previews, portrait frame geometry, gallery touch-axis/rotation safeguards,
cleaner gallery icons and charging battery animation. See
`docs/PREVIEW_REFINEMENT.md` for interfaces and verification limits. Native/JS
targeted checks pass; device testing is pending. AWS publication requested.
Current agents completed and closed; future agent use requires an explicit ask.

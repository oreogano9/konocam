# Handoff: one-button video from the left rail (KONO CAM, Android)

Status: **implemented and installed on the debug Jelly Star** (2026-11-30). Nothing was published. This document retains the original handoff and its verification checklist.

- Quick Video keeps the live still framing. CameraX tries 4:3 for narrow crops and falls back to the wide stream if necessary; Media3 center-crops the developed result before effects.
- Both video entry paths lock auto-exposure when the recorder starts on cameras that support AE lock. The still camera restores its exposure policy after recording.
- Verified on the Jelly Star: start, tap-to-pause with a frozen timer, resume, stop, native exposure-lock acknowledgment, unchanged selected aspect, and 28-to-35 mm on-screen zoom during recording. The aspect and Burst controls are available again after stop. Saved exports included 1088 x 1294 (1.19:1 portrait) and 804 x 1920 (2.39:1 portrait), in display orientation.
- The app module suite, Android unit tests, and camera/gallery transition checks pass. The stability audit still reports the same nine pre-existing failures. Injected volume-up and post-video still capture were not verified on the device.

## What the user asked for
- A button on the left gutter (left rail of the full-screen viewfinder) that **starts a video**.
- **Tapping the screen pauses**, tapping again **resumes**.
- **Pressing the gutter button again stops** the video.
- **Changing aspect ratio is disabled** while recording. **Zoom stays available.**
- The video **keeps the photo aspect** that's selected (4:3, 1:1, 3:2, 2.39…), cropped. The user explicitly chose this over the recorder's fixed 16:9.

Full plan: `~/.claude/plans/pure-sparking-planet-of-26b45e77-dc68-4908-b6b7-43c3c34482ce.md`.

## Design
This is not the old "video mode", which flips the layout to 16:9 and hides the photo controls. It's a `state.quickVideo` flag that reuses the existing pipeline:
- `startNativeVideoRecording()` / `stopNativeVideoRecording()` in `web/app.js`
- tap → `requestCameraCapture` → `handleVideoGesture(false)` → native `pauseVideoRecording` (`Recording.pause/resume` already exists)
- the timer from `createVideoIndicator` (`web/videoMode.js`)
- `KonoVideoDeveloper` (Media3 Transformer) post-processing

`state.videoMode` stays **false** during quick video. Many paths check `!state.videoMode` (edge viewfinder, layout), so setting it would wreck the screen.

## Web handoff changes
- `web/index.html`: `#viewfinderVideoButton` (an `<i>` red dot), added after `#viewfinderBurstButton` in `.viewfinder-left-controls`.
- `web/styles.css`: rules appended at the end of the file.
  - Video button slot: portrait grid column 2; landscape column 1, row 4.
  - The dot turns into a red square when `aria-pressed="true"`.
  - While `body.quick-video-active`:
    - silent, burst, aspect, selfie-flip and focus buttons are faded and get `pointer-events: none`;
    - the timer's × exit button is hidden.
- `web/app.js`:
  - `state.quickVideo`, `state.quickVideoAspect` added next to `videoMode` in the state object.
  - `viewfinderVideoButton` const added after `viewfinderBurstButton`.
  - `startQuickVideo()`, `stopQuickVideo()`, `syncQuickVideoUi()` added right after `canUseBurst()`. `canUseBurst` now also returns false during quick video.
  - `startNativeVideoRecording`: its guard accepts `state.quickVideo`. It also sends `aspect: state.quickVideoAspect` (long/short ratio ≥ 1) when in quick video.
  - `requestCameraCapture`: a tap pauses/resumes when `videoMode || quickVideo`.
  - Viewfinder hold handler: does nothing during quick video. In video mode it stops the recording.
  - `cycleStillAspect()`: returns early when `videoMode || quickVideo || videoCaptureInProgress`. That covers both the aspect button and volume-down.
  - `scheduleNativePreviewRectUpdate`: `viewfinderAspectButton.disabled = !choice || state.quickVideo`.
  - `updateVideoIndicator`: also shows the timer during quick video.
  - `nativeVideoState` `'finalized'` listener: if the recording ended on its own (not through `stopQuickVideo`), clears `quickVideo` and resyncs the UI.
  - Click: `viewfinderVideoButton` toggles `startQuickVideo` / `stopQuickVideo`. It's wired right after `viewfinderAspectButton.addEventListener("click", cycleStillAspect)`.

Already confirmed from the code:
- Zoom: `toggleCameraCropMode` → `setCropFactor` → `applyZoom` → `setZoomRatio` doesn't rebind, so it's safe while recording.
- Native finalize rebinds the still use cases and emits `state:'finalized'`.

## Implementation and verification checklist
1. **Native: `aspect` param.**
   - `KonoNativeBridgePlugin.startVideoRecording` (~line 1903): read `call.getDouble("aspect")`.
   - Pass it to `cameraController.startVideoRecording(...)` (~1930).
   - Store it in the video job data, the JSObject saved for `KonoVideoDeveloper` with filter/effects; find where the job's `data` is written.
2. **Native: recorder shape.** In `KonoCameraController.startVideoRecording` (~954), when `aspect > 0 && aspect < 1.6`:
   - Record 4:3: `new Recorder.Builder().setAspectRatio(AspectRatio.RATIO_4_3)`. The quality selector may need `Quality.HD`/`FHD` with 4:3; check the resulting size (about 1440×1080).
   - Bind the Preview with `RATIO_4_3` as well; it's `RATIO_16_9` today.
   - Otherwise keep 16:9.
   - Without `aspect` (classic video mode), behaviour is unchanged.
3. **Native: crop in development.** In `KonoVideoDeveloper.drain()` (~109) and `start()` (~129):
   - After reading width/height (rotation already swapped), compute the target size. Use `aspect` in the frame's orientation: landscape frame w/h = aspect, portrait frame = 1/aspect. Round to even.
   - Build `owner.videoLayers(...)` at the **cropped** size.
   - In `start()`, insert first in `effects`: `Presentation.createForWidthAndHeight(cw, ch, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)` (androidx.media3.effect).
   - Pass cw/ch from drain to start, e.g. via fields or the data object.
4. **Tests**: extend `scripts/test-fullscreen-viewfinder.mjs`:
   - the button toggles start/stop;
   - `cycleStillAspect` is blocked during quick video;
   - a tap routes to pause.

   Then run, from the project root:

   ```bash
   node scripts/test-app-modules.mjs
   ```

   ```bash
   node scripts/check-camera-gallery-transitions.mjs
   ```

   ```bash
   node scripts/check-stability-hardening.mjs
   ```

   ```bash
   node scripts/run-android-gradle.mjs :app:testDebugUnitTest
   ```

   `check-stability-hardening.mjs` has a **baseline of 9 failures**, which are fine; only new ones matter. `node --check web/app.js` is a quick syntax check.
5. **Build and install**:

   ```bash
   npm run android:release
   ```

   ```bash
   adb -s JELLYS0000060902 install -r dist/android/KONO-CAM-Beta.apk
   ```

6. **Verify on the phone**:
   - The button starts recording, the timer runs, and the framing is unchanged.
   - Tap pauses (timer frozen), tap resumes.
   - Volume-down and the aspect button do nothing.
   - Volume-up zooms.
   - The button stops, and the video develops into the gallery.
   - `adb pull` the developed mp4 and check its size with ffprobe.
   - Afterwards, photos still use the chosen aspect, and burst works.

## Gotchas
- **Phone**: Jelly Star, adb serial `JELLYS0000060902`. It's the user's daily phone. **Before every scripted `adb shell input`, check the foreground app** with `dumpsys activity activities | grep topResumedActivity`. Only proceed if it's `com.konocam.app`. Scripted taps once hit Telegram's call button.
- A "Use USB for" system dialog often sits on top after reconnecting, and it eats touches.
- **WebView debugging**: release builds have none. To inspect, temporarily add `"webContentsDebuggingEnabled": true` under `android` in `capacitor.config.json`, build, then **restore the file**. The state object is module-scoped, so expose it temporarily, e.g. a `window.__konoDebug = {state}` line, and remove it after. Connect with:

  ```bash
  adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>
  ```

  Then use CDP `Runtime.evaluate`.
- `unbindCameraUseCases()` stops any recording. Avoid anything that rebinds during recording (camera flip, quality toggles).
- Known gaps from the explore pass:
  - The JS stop path expects `result.item`, but native stop returns `{recording, developing, durationMs}`.
  - The developed item arrives later through the `nativeVideoDevelopment` event (`event.item`).
  - Confirm a quick video actually lands in the gallery.
- Video development only runs while the app is in the foreground and not recording (`KonoVideoDeveloper.drain`).

## Other uncommitted work in this tree from the same session
All built, installed, and verified on the phone where noted:
- **Manual shutter at −4…−7** (`KonoCameraController`: `syncManualExposure`, `applyCamera2Options` shared with the focus lock). Plus the `nativeManualExposure` event and a shutter readout under the exposure scale.
- **Exposure scale to −7** (`EXPOSURE_PRIORITIES`, `KonoHighlightMetering`).
- **Swipe axes** (`cameraNavigationAngle()`): upright, sideways = exposure and up/down = gallery; landscape is as before.
- **Small viewfinder**: 1.35× (`QUIET_VIEWFINDER_SCALE`), with a full-area tap target. The overlay mode is hidden (`VIEWFINDER_OVERLAY_MODE_HIDDEN`).
- **Gallery**:
  - `#mobileGallery { contain: none; }`. `contain: paint` had made the "fixed" header (camera button) scroll away.
  - Return-to-camera recovery in `openCameraFromGallery`.
  - Tiny saved previews in `web/galleryPlaceholders.js`.
  - Faster grid toggle.

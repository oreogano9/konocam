# Android app audit - 2026-09-05

Scope: current working tree in `Disposable-Camera`, especially Android, the shared web shell, and phone-to-Mac cloud metadata. This is an inspection; no app implementation or APK was changed. Findings describe this working tree, including uncommitted work, rather than the historical Git HEAD.

## Verification and limits

- `npm run check:web`: passed 129 source-pattern invariants.
- Android `:app:testDebugUnitTest :app:lintDebug --offline`: successful. The 16 local unit tests were up to date; lint ran successfully. Local unit coverage is limited to launch policy, shutter deduplication, and horizon logic.
- Executed extracted, unmodified JavaScript functions in a Node VM with controlled async dependencies. Confirmed late-save viewer corruption, duplicate export requests, gallery metadata loading during an active capture, and disabled virtualization.
- ADB is installed and working, but no Android device is connected. Camera hardware, GPU latency, frame pacing, native lifecycle reproductions, and touch layout have not been tested live in this audit.
- Native gallery/image processing instrumentation tests and benchmarks exist, but require a connected device/emulator. Source-pattern checks cannot prove lifecycle and asynchronous behavior correct.

## High priority findings

### 1. Shutter acceptance is tied to processing completion, not capture completion

Evidence: `web/app.js:3361`, `web/app.js:3499`, `web/app.js:3535`, `web/app.js:3017`.

`saveCurrentCameraFrame` holds `cameraCaptureInProgress` while awaiting the entire native capture/filter/gallery/Photos operation. Additional presses increment a counter and return accepted without acquiring an image. The next capture starts only after the previous operation completes plus a 120 ms drain delay. Closing the camera clears the pending counter. Queued requests also do not snapshot the selected camera, crop, effects, or orientation at press time.

Impact: rapid presses can photograph a later scene; accepted queued presses can disappear on exit; later shots can use subsequently changed settings. The native durable journal protects acquired photos, not these JS-only intentions.

Fix: separate sensor acquisition, durable capture, developing, and export states. Snapshot each accepted request and release the acquisition lock after the JPEG is durable. Bound processing memory independently. Show explicit rejection when capacity is unavailable rather than implying the moment was captured.

### 2. Recovery is not coordinated with foreground state or new captures

Evidence: `android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java:649`, `:1409`, `:1432`.

Recovery is posted as an anonymous delayed Handler runnable. Pause/destroy only remove `backgroundCameraStop`; the recovery runnable is neither removed nor invalidated. Normal camera destruction sets the controller inactive, so its later guard should exit. A timer-induced crash is not established by this audit.

Once recovery starts, it processes the entire list without checking foreground state or yielding between photos. The initial pending-capture check is before executor submission and does not protect against a capture starting afterward. `listRecoverable` also does not exclude live capture IDs. `recoveryComplete` becomes true even after failures, preventing another recovery attempt in that plugin instance.

Fix: cancel a named runnable during pause/destroy, use a lifecycle generation and an in-flight guard, recover only orphaned captures, and process one recoverable item at a time with foreground/acquisition checks. Preserve failures for retry with backoff. Finishing the already acquired current photo remains necessary for durability.

### 3. Saving A can take over the viewer while the user is editing B

Evidence: `web/app.js:7340`, `web/app.js:7402`, `web/app.js:11168`.

After async export/replacement, the save flow unconditionally assigns `state.selectedGalleryItem`, clears the current draft, and redraws the viewer. It does not verify the source item or viewer generation. Save is not locked while running.

Controlled reproduction using the actual functions:

1. Begin saving photo A and suspend native export.
2. Select B and create a B draft.
3. Resolve A's export.
4. Observed selected photo A and B's draft cleared.

Two Save calls before either completed also initiated two separate exports.

Fix: give each save an immutable source/draft and operation ID; disable duplicate saves; update the gallery record independently of the viewer. Refresh or clear viewer state only if it still displays the exact draft being saved.

### 4. Saved preset changes retain the old recipe for Mac syncing

Evidence: `web/app.js:7402`, `:7684`; `KonoNativeBridgePlugin.java:837`; `KonoGalleryStore.java:195`, `:506`; `KonoCloudSyncManager.java:388`.

The preview job knows the new filter, effects, intensity and random overlay selections, but its returned draft contains only JPEG, filename, camera name and filter filename. Save replaces the JPEG and top-level filter name without replacing `editRecipe`. Cloud upload preferentially sends that old recipe. The generic `copyExtras` merge also does not allow an existing `editRecipe` to be overwritten, even if one is supplied through another replacement route.

Impact: the Mac sees the new developed image but recreates the old style when editing. This is a concrete explanation for phone/Mac mismatch after a phone preset edit.

Fix: retain and atomically save the complete render recipe with the edited image, explicitly replace `editRecipe`, and version image/thumbnail/recipe together.

### 5. Crop processing depends on the live camera state instead of the captured file

Evidence: `KonoNativeBridgePlugin.java:1122`; `web/app.js:3674`.

`processPayload` chooses whether to apply the requested crop based on whether CameraX is active at processing time. That does not establish whether the input JPEG already includes hardware zoom. A zoomed photo processed after CameraX stops can receive the crop again. Recovery can likewise change output depending on current camera state. Gallery/import processing shares this function.

Fix: persist capture-time zoom metadata, including whether zoom is already baked into the source. Use that immutable information for initial development, recovery, and re-editing. Add a fixed-source regression test that produces identical framing whether the live camera is on or off.

### 6. Cloud upload can acknowledge and discard a newer edit

Evidence: `KonoCloudSyncManager.java:135`, `:348`, `:352`.

Queue files and receipts are keyed only by photo ID. While an old upload is in flight, saving an edit replaces that ID's queue file and invalidates its receipt. The old upload can then finish, recreate the receipt, and delete the newly replaced queue file. Backfill subsequently treats the ID as uploaded. No revision/hash comparison protects the acknowledgement.

Fix: upload immutable revisions and acknowledge only the revision actually uploaded. Keep a later queued revision intact. Use a coherent snapshot of developed image, thumbnail and recipe rather than reading files that a concurrent save can replace.

## User interface and startup

### 7. Save confirmations and errors are invisible in the gallery

Evidence: `web/index.html:259`; `web/styles.css:1368`; `web/app.js:10312`.

`setStatus` writes only to `#statusMessage`, inside the Settings toolbelt. That toolbelt is `display:none` in gallery and camera modes. Viewer Save, failure and processing messages therefore update a hidden element. There is no visible viewer save-in-progress state.

Fix: an app-level status/toast region outside the hidden screens, plus inline viewer progress and disabled Save during export. Distinguish saved locally, exported to the phone album, uploading, and failed. Errors should remain visible until dismissed or resolved.

### 8. Camera readiness is reported before a preview frame is confirmed

Evidence: `KonoCameraController.java:185`; `web/app.js:2857`.

Native startup marks ready immediately after binding use cases. It does not wait for a streaming preview or observe a camera-open error before resolving. JS then removes the splash and stops its startup watchdog. A bound camera with a failed/non-streaming surface can therefore appear ready while black.

Fix: separate bound, opened and first-frame-ready states. Observe CameraX camera errors and PreviewView stream state, retain a first-frame deadline, and retry/rebind on a bounded failure policy. Device reproduction is needed to identify which specific black-screen failure users encounter.

### 9. Delayed startup chores still have missing lifecycle and capture guards

Evidence: `web/app.js:2885`, `:5345`, `:2186`.

The new preload timer waits after camera readiness but checks only visibility and gallery-loading flags when it runs. Actual function execution confirmed it calls `loadGalleryOnDemand` while `cameraCaptureInProgress=true`. Also, `saveCurrentCameraFrame` calls `primeGalleryDuringCapture` before acquiring the image; if the gallery is not loaded, that function starts the metadata/database load immediately (`web/app.js:9288`). Thumbnail decoding has additional guards; metadata/database work does not.

Cloud settings reload is scheduled after every native start with no cancellation, visibility check or settings-edit protection. Its response overwrites all fields and clears secret/token inputs. Opening Settings quickly and typing before the delayed response can lose unsaved input.

Fix: one cancellable startup idle scheduler with capture, generation and foreground checks. Load cloud form values once on entry, protect dirty fields, and poll status separately from editable configuration.

## Performance and maintainability

### 10. Infinite gallery is unbounded and rebuilds all loaded cards

Evidence: `web/app.js:5739`, `:6328`, `:6639`.

`shouldVirtualizeGallery` always returns false and `trimGalleryMetadataWindow` does nothing. `renderGallery` discards thumbnail observers/object URLs and creates cards for all loaded items. The existing experimental warning is appropriate, but earlier claims that this working tree has active virtualization were incorrect. At large library sizes, scrolling/loading/editing can increase DOM, image and metadata costs without a bound.

Fix: implement virtualization compatible with variable-height cards or use native RecyclerView. Preserve unchanged cards and image requests across updates. Keep finite modes as the reliable default until measured large-library tests pass.

### 11. Debug logging itself adds synchronous work to gestures and shutter events

Evidence: `web/app.js:745`, `:10317`.

Every debug event serializes and rewrites the full 220-event history plus counters/native snapshots to localStorage. A shutter or transition emits multiple events in succession. This runs on the WebView main thread; the exact device cost has not been measured.

Fix: retain an in-memory ring buffer, batch persistence with a short debounce, and flush important durability/lifecycle checkpoints. Avoid high-frequency full-history writes and measure their duration.

### 12. Performance metrics double-count image processing

Evidence: `KonoImageProcessor.java:140`, `:150`, `:207`, `:224`; `KonoNativeBridgePlugin.java:1215`.

The timer labeled `normalizeMs` includes `processBitmap`, including effects/overlays. Those operations are reported again under `coreImageMs` and `overlayMs`. JPEG encoding lacks its own timing. The fields cannot be treated as additive stage costs; the previous audit's numerical decomposition is not valid. Overall elapsed times remain useful. `performance.memory` also measures JS heap only and cannot rule out native bitmap/GPU memory pressure.

Fix: disjoint decode, orientation/crop, GPU, overlay preparation, JPEG encode, durable write and export spans; report queue wait separately. Add native memory/thermal diagnostics and capture request IDs.

### 13. Quality and release identity are not clearly exposed

Evidence: `KonoCameraController.java:829`; `web/app.js:3660`; `android/app/build.gradle:20`.

Final photo size is capped at 2200/2800/4032 pixels according to memory class, and some complex camera styles cap it at 1200 pixels. Turning Half-size off does not mean maximum sensor resolution. Every current release still reports versionCode 1/versionName 1.0, making installed-build diagnosis and automatic update ordering unreliable. The debug variant actually uses `com.konocam.app.debug`, a separate installation/storage namespace.

Fix: show effective output dimensions/quality in Settings, avoid claiming full sensor quality, and add monotonically increasing release version codes plus a build ID in the debug report. Keep captures at the existing safe size until memory improvements are measured.

## Recommended implementation order

1. Fix save concurrency, recovery lifecycle/races, crop provenance, and recipe correctness; protect photos and edits first.
2. Separate shutter acquisition from developing/export and make acceptance/failure feedback visible.
3. Verify first-frame startup readiness and make deferred work cancellable/capture-aware.
4. Version cloud uploads and protect dirty settings fields.
5. Correct telemetry, batch debug persistence, then measure photo-processing and gallery changes on Jelly Star.

Video remains disabled in the reviewed Android build. Re-enabling it is outside this audit's recommendation.

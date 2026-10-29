# Cameras Browser - Beta 56

Landscape navigation uses right for Cameras, left for Gallery and up for Frames.
Directions rotate with the native capture angle. Portrait defaults to the
clockwise landscape camera shell. Compact and full-screen shooting share the
same gesture arbiter; legacy pointer handlers are bypassed after initialization.

The black chooser shows a continuous two-row grid. Card contents rotate around
fixed centers. Ratings sort descending, then alphabetically; open sessions keep
their order until reopening. Existing favorites migrate to one star.
Hold 450 ms for the white 0-3 rating pill and sample-picker icon. Keyboard R opens
ratings, P opens sample selection, arrows move focus, and Escape closes.

The special Gallery picker contains an X tile first. Hold renders a temporary
preview that remains visible; a separate tap copies the original into sample
storage and returns to the same chooser session. GIF/video/processing items are
excluded. No temporary-preview write goes to Gallery, Photos or AWS.

## Storage And Sync

- `kono-camera-rating:<filename>`: integer 0-3 as a string; compatible favorites
  continue in `analoguecam-favorite-cameras`.
- `kono-camera-sample:<filename>`: synced JSON with sourceHash and version.
- Pending/local sample choices are deliberately not settings-sync keys. They
  publish only after source and render assets have uploaded successfully.
- App-private `CameraSamples/v1` has content-addressed sources, image blobs,
  descriptors and pending markers. AWS uses `_camera-samples/v1/` under the
  configured album prefix, separate from shared-gallery photo records.
- Cache keys include source SHA-256, camera identity, LUT/pipeline settings,
  saved effect overrides, stable artwork seeds and processing version.
- `camera-samples-v1` must be bumped when rendering changes without corresponding
  recipe/asset-path changes. Cache misses check AWS before local generation.
- Packwood Lake is bundled as `assets/camera-sample-default.jpg`. Work starts in
  Cameras/Gallery, not on the shooting hot path. Rendering is serial and output
  is bounded to 1024 pixels, including expanded framed results.
- Capture cancels sample transfers and checkpoints cancel rendering. An already
  submitted GPU operation may finish before its next cancellation checkpoint.
- Backgrounding stops new work and cancels cloud connections. Failed/paused
  uploads retry while an eligible foreground screen is open.

## Verification

Targeted JS tests cover browser ordering, ratings, popup bounds, angle mapping,
settings compatibility, upload-race handling and preview-only paths. Existing
viewfinder, gallery transitions, save-race and settings-sync tests pass.
Android unit tests and instrumentation compilation pass. Browser component
checks use explicit fixtures; they do not prove rendered-photo parity.

No debug phone was attached during implementation. Device rotation, actual
sample rendering for every camera, and two-device AWS round trips remain to be
verified. Full `check:web` still fails pre-existing iOS GIF/video bridge checks.
The release APK is built locally and archived in iCloud, not published to AWS.

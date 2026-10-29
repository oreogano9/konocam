# Quick Settings, gallery frames and SD card foundation

Source-only work, 2026-10-21. No version bump, APK assembly, install or publishing.

## What changed

- Quick Settings keeps its two-column, three-row grid in viewport coordinates. Sensor rotation only rotates each tile's icon, label and state around its own center. Active toggles use solid accent fill and explicit ON/OFF labels; exposure and zoom retain meaningful mode labels.
- Gallery long press has a Frames action. Camera default, None and frame sets use the existing frame browser. Selecting creates a full-quality draft from the retained original; Save remains explicit. The shooting camera and global frame preference are not modified. Failed frame changes retain the previous draft.
- New native edit recipes include the complete filter/effects/intensity/variant stack. Older recipes reconstruct their stored adjustments and effect values; flags never recorded by older versions cannot be recovered exactly.
- JPG output keeps its white matte. INS A, INS 70, 135 P and 620 B also produce PNG companions with exterior transparency. INS 70 retains its approved coverage asset. Other candidates use a bounded artwork-derived matte; white photo content is never keyed out. Black/non-candidate frames remain opaque. INS A's pale paper uses measured protected bounds and still needs device visual review.
- PNG companions now travel as optional checksummed assets in AWS photo revisions, including Photos export/retry and failed-download cleanup. Old JPG-only manifests remain supported. Hotspot sync already includes companions. No historical AWS records are rewritten automatically.

## SD card workflow

Settings > Import photos > Browse SD / USB card. Choose card folder opens Android's Storage Access Framework picker; select the card's DCIM/photo folder. Read access is persisted on that device, separately from synced settings. Cancel leaves the previous selection unchanged.

Folders are navigable and photos are listed in batches of 100. Visible thumbnails load serially. RAW files use provider/embedded thumbnails where available; RAW-only files without previews retain a labelled placeholder until opened. Full RAW development only happens when a photo is selected.

Tap opens the original. Hold offers Edit with current camera, Change style and Preview styles. Keyboard Context Menu / Shift+F10 opens the same actions. Style browsing reuses the existing temporary Cameras scaffold; choosing a style makes a full-quality draft in the SD editor, not in the ordinary gallery viewer. It cannot modify camera selection, ratings or permanent camera samples.

Only Save writes a new KONO gallery record and exports its JPG/optional PNG to Photos. The retained source becomes the editing sidecar. Card originals are never written, deleted or moved. A failed Photos export can be retried without adding another KONO gallery record. Saved records follow existing cloud/hotspot date eligibility rules; simply browsing or previewing never queues sync.

JPEG originals retain their source bytes. RAW uses the existing full sensor decoder and lossless PNG editing source, with the existing 64 MB input / 32 MP sensor limits. Capture time is read before RAW conversion; file modification time is the fallback when capture metadata is absent. Browser close invalidates pending render results and releases its source Blob/object URL. Temporary style sessions retain their existing 30-minute expiry policy.

This is an explicit folder-picker foundation, not automatic card insertion detection, background import, date-range import or duplicate-import tracking. RAW and paired JPEGs are both listed; saving the same source again intentionally creates another photo.

## Code map

- `web/quickCameraSettings.js` / `.css`: fixed tiles, content-only rotation and state styling.
- `web/galleryHoldMenu.js`, `galleryFrameRecipe.js`, `app.js`: frame drafts, recipe preservation, SD integration and explicit Save.
- `web/sdCardBrowser.js`: isolated folder/gallery/editor UI, paging, hold actions, stale-result protection.
- `KonoSdPhotos.java` / bridge methods: persisted SAF folder grant, issued-document allowlist, bounded reads, lazy thumbnail cache, RAW decoding and EXIF thumbnail orientation.
- `KonoFrameMatte.java` / `KonoImageProcessor.java`: exterior coverage and PNG encoding after white JPG encoding.
- `KonoCloudSyncManager.java` / `KonoGalleryStore.java`: optional PNG revision assets and obsolete-companion cleanup.

## Verification

- 59 JS test scripts pass, including the expanded 32-script application module suite and new frame/SD tests.
- Java app and instrumentation sources compile; 100 native unit tests pass.
- Seven previously obsolete suites remain excluded: camera-effect-persistence, camera-shell-assets, camera-view-memory, roma, shooting-navigation, device-camera-transitions and performance-tools. No Chrome/browser or device tests were run.
- No APK was built or uploaded. Existing beta/stable artifacts were not replaced.

## Next hardware checks before packaging

1. Rotate Quick Settings through portrait and both landscapes; verify tile centers stay fixed and every label stays readable.
2. Hold a gallery photo > Frames; try None, stock and INS A/INS 70/135 P/620 B, cancel, then Save. Compare white JPG and PNG on a checkerboard, including paper edges and shadows.
3. Insert a Sony/other card reader, choose DCIM, page folders, open JPEG and RAW, preview styles, close without Save and verify no gallery additions. Save once and confirm both outputs and retained capture time.
4. Disconnect during read/processing, retry Photos export, and verify a second updated device receives JPG plus PNG through AWS and hotspot sync. Live AWS transfer was not exercised in this source-only pass.

Platform references checked: https://capacitorjs.com/docs/plugins/android and https://developer.android.com/training/data-storage/shared/documents-files .

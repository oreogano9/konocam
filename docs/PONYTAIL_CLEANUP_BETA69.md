# Ponytail cleanup - Beta69

Date: 2026-10-09, Europe/Rome. Scope: obsolete Cameras/favorites drawer UI.
No processing, photo metadata, sync protocol or dependency changes in this pass.
Includes the previously implemented Beta68 favorite-conflict fix.

## Removed work

- Old camera drawer list/group/row builders and their hidden Random/Favorites
  buttons. Current camera selection and random-camera processing are retained.
- Obsolete separate favorites-drawer thumbnail search, rendering and blob URL
  allocation. Camera ratings still use the shared Cameras browser.
- Legacy drawer markup, dedicated CSS and unused DOM/state references.
- Old favorite-write helper used only by the removed drawer. Saved favorites
  reading/migration and cameraSamples rating writes remain unchanged.

Existing setCameraListOpen, setFavoriteCameraDrawerOpen and
syncCameraListSelection callers remain as small adapters to the shared browser.
Before initialization, they safely do nothing rather than opening a legacy UI.
Refresh does not rebuild or reorder the active browser session.

## Measured reduction

Counts use the source state immediately before this pass, not the dirty worktree's
overall Git diff. Unrelated prior work is preserved.

| File | Before | After | Fewer lines |
|---|---:|---:|---:|
| web/app.js | 12803 | 12532 | 271 |
| web/styles.css | 2667 | 2423 | 244 |
| web/index.html | 325 | 309 | 16 |

Production reduction: 531 lines. New behavioral/integration test: 44 lines.
Net code reduction including that test: 487 lines. Dependencies removed/added: 0.
Documentation is excluded from the code count. No latency or APK-size improvement
is claimed without a comparable device measurement.

## Verification

Passed syntax check and these ten targeted scripts:
test-camera-browser-integration, test-camera-browser, test-ui-cleanup,
test-startup-orientation, test-preview-refinement, test-capture-pipeline,
test-gallery-save-races, test-gallery-rotation-anchor, test-settings-sync,
test-photo-favorite-sync (all .mjs under scripts).

The new test checks chooser routing, favorite alias behavior, active-camera and
pre-initialization guards, selection/rating refresh, removal of obsolete markup
and CSS, and preservation of saved-favorites migration.

Signed Android build: version 1.0.5-film-beta.69 / code72, using the existing
certificate. Final source-in-APK and archive checks are recorded in the
continuation guide. No AWS publication or phone installation was requested.

## Intentionally left alone

Legacy swipe fallback, capture/rendering, shared photo sync, settings persistence,
camera sample caches, shaders and unrelated worktree changes were not refactored.
The previously audited stale broad invariant scripts were not repaired here.
No Chrome or physical-phone testing was performed. Large-scale app.js splitting
was skipped: deleting redundant work is lower risk than moving live startup state.

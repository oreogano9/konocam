# Startup recovery - Beta72

Android 1.0.5-film-beta.72, versionCode 75. Existing package and release signer.

## Cause and fix

The Beta69 legacy drawer cleanup removed the cameraList element and binding,
but left cameraList.innerHTML in populateFilterSelect. initializeApp loaded the
catalog, then threw ReferenceError before queueMobileCameraAutostart and
initializeCameraBrowser. main caught the error and disabled the app controls.
This explains the missing live preview and noninteractive shooting/gallery UI.
The stale statement was still present in Beta70 and Beta71. Earlier tests did
not execute this catalog initialization path and missed the failure.

Removed only the stale statement. No image processing, UI layout, storage,
cloud protocol, preferences or sample-cache identity changed.

## Regression coverage

Extended test-camera-browser-integration.mjs to execute the actual
populateFilterSelect and initializeApp function bodies with the bundled catalog
and minimal DOM/native adapters, deliberately without removed drawer globals.
It reproduces the original ReferenceError before the fix and passes afterward.
Checks camera autostart, browser/deferred setup, enabled camera selectors,
complete catalog options including Random Cam, and saved-camera preservation.
All 23 application regression scripts, 67 native unit tests and application
syntax checks passed. Packaged app.js matches the fixed source byte-for-byte;
code75 metadata and unchanged release certificate were verified.
This test executes startup orchestration; it does not exercise a real camera.

No debug device was attached. A direct AWS APK recovery download was requested
for approval if the broken installation cannot display its update prompt. Installing
the same signed package is an in-place update; do not uninstall or clear data.

Signed APK SHA-256:
b28919ed90d8a64ca9c3ead4bbfe5c9a567ed4eb391273d85b94f8bfa9253b18

## Publication and archive

Published Beta72 / code75 on the user's request to the existing private bucket
konrad-photo-portfolio-082237395700-eu-west-3-an under albums/KONO CAM/_updates/.
latest.apk uploaded before latest.json. Remote manifest version/hash/size/time
matched the local manifest; remote APK size and single-part ETag matched the
tested APK. No credentials or signing keys were uploaded.
The APK and 920 filtered source files were verified in the iCloud Test APK -
Catalog Startup Recovery - v1.0.5-film-beta.72 archive. Stable64/65/67 retained.
Permission review blocked generating a 24-hour bearer download link; explicit
user approval was requested. Publication itself succeeded. No phone test run.

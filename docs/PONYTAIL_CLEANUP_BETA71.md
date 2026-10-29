# Behavior-preserving cleanup - Beta71

Android version 1.0.5-film-beta.71, versionCode 74. Existing package and signer.

Removed the Cameras header that was constructed but never mounted: detached
heading/close nodes, icon, listener, unreachable header gesture branch and CSS.
Kept the visible card grid, return gestures, Escape and native dialog cancellation.
The temporary style browser uses the same scaffold and inherits the cleanup.

Removed duplicate session-token field assignments during cloud-form setup.
Credential validation, dirty-form protection, placeholders and error handling
are unchanged. No dependency, storage key, recipe or cache identity changed.

Compared with the verified Beta70 source: 22 fewer production lines across
cameraBrowser.js, cameraBrowser.css and cloudSettings.js. Added 15 regression
assertion/setup lines, for a net code reduction of 7 lines excluding documentation.
The application coordinator, image shaders, color routines, samples, navigation,
temporary style controller and native Java sources were not edited in this pass.

All 23 application regression scripts and 67 native unit tests passed. The cloud test now checks both
stored and missing credential placeholders and clearing of stale field values.
The browser test guards against reintroducing dead header code and verifies
that the dismissal handlers remain present; it is not a real-device UI test.

Signed APK SHA-256:
7e56159b462dbbae3d1d50b8bf0856a65f92b5c292dae675c5b6459372c81d97

This is a test candidate, not a newly device-validated stable release. At build
completion there was no AWS publication, phone installation or live cloud test.
Intentional pre-render/post-render sample-sync attempts were left alone because
combining them could change timing and offline behavior.

Signed package and code74 metadata were verified. Packaged app.js, browser JS/CSS
and cloudSettings.js match the working source byte-for-byte. APK and filtered
source are archived under iCloud KONO CAM/Test APK - Unused UI Cleanup -
v1.0.5-film-beta.71. Signing keys and credentials are excluded from the archive.

## AWS publication - 2026-10-09

Published on the user's explicit request to the existing private updater bucket
konrad-photo-portfolio-082237395700-eu-west-3-an, albums/KONO CAM/_updates/.
Uploaded latest.apk successfully before publishing latest.json. These fixed
keys replace the previous updater objects; no credentials or signing keys upload.
Read back the manifest and verified versionCode 74, versionName, SHA-256, size
and publication timestamp against the local manifest. Verified remote APK
ContentLength and single-part ETag against the local APK size and MD5.
No phone installation or phone-side update-prompt verification was performed.

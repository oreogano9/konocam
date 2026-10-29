# KONO CAM System Map

The Android app embeds the web interface in Capacitor. `web/app.js` owns page
intent, viewfinder preference, gestures and transition state. `web/styles.css`
lays out the gallery and camera shell. `KonoNativeBridgePlugin.java` requests
Android orientation and connects the UI to `KonoCameraController.java`.
CameraX owns native preview/capture. Photos and processing are separate from
the current orientation repair.

Android's orientation request is asynchronous: request, configuration/layout
change, then camera reveal. The implemented repair uses explicit page intent,
waits for stable portrait viewport dimensions, and cancels obsolete handoffs.
MainActivity suppresses Android's extra window snapshot animation; the app
covers resizing and animates the page reveal.

Verified checks: camera orientation handoff scenarios, camera view memory,
viewfinder interactions, gallery rotation/gestures, and camera transitions.
Release command: `npm run android:release`; deployment uses `adb install -r`.
Four physical-device page-switch scenarios passed in both camera sizes on
JELLYS0000015609. Intermediate frames were inspected from recordings. The
window resize uses a brief black cover; subjective smoothness awaits feedback.

Future requested work: Sony a6400 JPEG-first SD-card import with time-range
selection and durable deduplication (`docs/SONY_SD_IMPORT_GOAL.md`).

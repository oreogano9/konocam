# Android Spektra removal - Beta 73

Package: com.konocam.app, version 1.0.5-film-beta.73, code 76.

Removed the optional Spektra grain module, UI, state, preview timers, native
pending-preview listener, capture payload fields, failure branches and telemetry.
Excluded desktop-only experimental profiles and LUTs from Android assets.
Normal KONO/NOMO grain, Rainbow finishing, Single Use Lab, durable native capture
recovery, photos and saved settings remain intact.

The obsolete imported-effects field no longer participates in camera sample
recipes. Existing cached cards remain visible while replacement samples render;
this can cause a one-time sample refresh. Gallery originals are not affected.

Verification: 24 application regression scripts, legacy recipe compatibility,
67 native unit tests, signed release build, final APK entry/content scan (including
DEX), exact packaged app.js comparison, package/version/signature checks.
No Spektra matches in the final APK.

APK SHA-256:
ca379627d8aab09acc4f730e1ae7f3764476c3c1e2881e87e7c8805341ffd16a

Not device-tested or published to AWS in this task.

# Quick UI corrections - Beta 61

Android 1.0.5-film-beta.61, versionCode 64. Existing release signer and package.

- Cameras uses a normal vertical column of 2x2 card groups, native upward
  scrolling and inertia in every orientation. Scroll progress is kept on resize.
  Images remain unrotated; labels still follow orientation.
- Gallery's header is fixed at top-left instead of participating in horizontal
  scrolling/snap layout. Photo content reserves the header's height.
- Battery and film-counter containers use the same camera-case brightness
  variable (30% default), including their windows, glow and plastic covers.
  Charging and low-battery behavior and appearance controls remain unchanged.

Verification: camera-browser, UI-cleanup and shell-indicator test suites pass.
Signed release build and AWS manifest verification are required for delivery.
No connected-device visual verification was performed for this quick update.

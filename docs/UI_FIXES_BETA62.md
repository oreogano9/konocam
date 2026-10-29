# Completed pending UI list - Beta 62

Version 1.0.5-film-beta.62, code 65, existing package and release signer.

- Cameras: fixed 90-degree clockwise rotation of main and framed preview images,
  independent of device orientation. Swapped image dimensions preserve cover
  scaling and complete proportional frame insets. Names and stars still follow
  orientation.
- Cameras: column-reverse native scrolling, starting at the bottom and revealing
  more looks by dragging downward. Stable order and scroll progress retained.
- Cameras header and X are not inserted into the page. Cards reclaim their space.
  Selecting a look, the existing return gesture and Android Back still close it.
- Gallery: portrait-sized header width uses the short viewport edge in either
  orientation; fixed font, placement and row layout. Only icons rotate.
- Gallery rotation: protect the saved focused-photo anchor from resize-induced
  scroll events. Restore its relative viewport location through three layout
  passes, temporarily disabling smooth scrolling and snapping during restoration.

Tests passed: camera browser, UI cleanup, rotation anchor (including early
clamped scroll and repeated reverse rotation), camera orientation handoff,
landscape gestures, battery/counter/sample reuse and capture pipeline.
Signed release build and packaged-file identity checks passed.
No debug phone was connected; physical-device visuals were not verified.

APK SHA-256: 28f10c677d1859d43b5bd445d14072a530c7baab77bf8e471c3735c46b631051.

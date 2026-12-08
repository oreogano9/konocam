# Quiet Viewfinder and Exposure Swipe - 1.0.6-beta.24

Android beta only, versionCode 113.

- Long-press cycles Overlay, Full-Screen and Quiet. Quiet centers a small
  live view, dims the controls to 30%, hides the visual level and restores
  the system brightness policy. Gallery return retains the chosen mode.
- In landscape, drag directly on the live view to snap through SH+, SH, EV,
  HI and HI+ with a light haptic. Exposure bias and metering use the same
  setting as Quick Settings. Priority zone scans start immediately when
  eligible and repeat every 300 ms without blocking capture.
- The left-gutter button selects 4:3, 16:9, 2.39:1, 1:1 or 1.19:1 for
  ordinary stills. Fixed-ratio presets keep their geometry.
- The Cameras and Preview Styles grid uses consistent landscape tiles.
  Gallery explicitly covers the live preview during its camera transition.

37 application module regression scripts and 123 Android unit tests passed.
Instrumentation compiled. Metering speed, layout and the gallery transition
still need verification on a physical Jelly Star.

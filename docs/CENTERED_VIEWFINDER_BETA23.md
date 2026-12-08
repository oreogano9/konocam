# Centered Viewfinder and Quick Controls - 1.0.6-beta.23

Android beta only, versionCode 112.

- Full-screen still shooting centers the preview without changing the
  selected preset's aspect ratio or the standard 4:3 photo output.
- The narrower physical top-edge strip holds Flash, Selfie, Out of Focus,
  Exposure Priority and a read-only focal-length indicator.
- Controls use lower opacity and no resting background. Active settings
  brighten; touch feedback appears only while pressing.
- Out of Focus and Exposure Priority share their existing persisted quick
  settings. Exposure cycles through Shadow, Normal and Highlight.
- Retains beta.22 direct rear LED flash and beta.21 gallery fade.

All 37 app regression scripts passed, including tests for the centered
preview, zoom indicator, focus lockout during capture and exposure cycling.
On-device layout verification is pending.

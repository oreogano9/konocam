# Snappy Transitions, Synced Slide, WYSIWYG Live View - 1.0.6-beta.12

Published on 2026-11-13: https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: d5ca0fa1da47ea602aba25a1786b30d492ab3ad4a18686e6c3b4020463d36af9
Size 128673805 bytes. Signed with the existing KONO key; packaged web files
match source. Public manifest version/hash and GitHub asset size verified.
Stable (1.0.5) is unchanged. Archived in the KONO CAM iCloud folder under
Test APK - Snappy Transitions and WYSIWYG Live View - v1.0.6-beta.12.

Code 101. Beta only.

## Faster camera <-> gallery transitions

Measured on the KONO_Mac_Test emulator (real phones should be faster overall):

| Transition | Before | After |
|---|---|---|
| Camera -> gallery | 0.20-0.26 s | 0.15-0.16 s |
| Gallery -> camera within 20 s (warm) | 1.15-1.2 s | ~0.2 s (reveal starts at 17 ms) |
| Gallery -> camera after 20 s (cold) | 1.15-1.2 s | ~0.78 s |

- The camera stays warm behind the gallery for 20 s (was 1.2 s), so quick looks
  return without a cold restart. A gallery rotated to landscape, or the app
  going to the background, still releases it at once.
- Android Back now returns to a warm camera (it previously ignored it, which
  only went unnoticed because the camera went cold after 1.2 s).
- Camera readiness is checked every ~16 ms instead of 50 ms (JS and native).
- The slide animation is 150 ms (was 190 ms).
- Transition invariants (`check-camera-gallery-transitions`) now run in the
  main module suite, including the warm Back and landscape release checks.

Trade-off: while the gallery is open the camera preview keeps running for up
to 20 s, using some extra battery during that time.

## Camera -> gallery slide rework

The live preview is a native view behind the page, showing through the
viewfinder window. It used to be moved by per-frame bridge calls with a
different easing, so it drifted against the camera body and the window went
black at the start of the slide. Now:

- A small still of the preview (`previewSnapshot`, TextureView bitmap, JPEG in
  the cache) is taken at touch-down and shown inside the viewfinder while the
  body is dragged or slides, so it moves with the body by construction. The
  covered live preview is only repositioned underneath, then the still is
  removed. A cancelled drag snaps back and restores the live preview.
- If no fresh still exists when the slide starts, it waits up to 60 ms, then
  falls back to one native animation (`animatePreviewOffset`) with the same
  duration and easing as the page.
- While parked behind the gallery the camera keeps its real viewfinder
  geometry (it used to be resized to full screen, causing a zoomed-in first
  frame on return). Geometry is measured without the drag/slide transform, so
  drag offsets are no longer applied twice.
- A stale in-flight drag update can no longer cancel a running slide.

Emulator-only verification: frame recordings show the still moving with the
body and a clean return; exact timing (snapshot ~70 ms here) must be checked
on a phone.

## Live view matches the photo

- Big live view: shows exactly the saved photo's shape (2:3 for most cameras,
  each camera's own output shape otherwise) instead of the sensor's whole 4:3
  frame, so nothing visible falls outside the final crop.
- Live view and photo capture are both pinned to a 4:3 sensor stream, so a
  device cannot pick differently shaped streams that frame differently.
- The small viewfinder is 1.5x bigger (window and bezel art scaled together,
  shifted inward so the bezel stays on screen).

Emulator check: the big live view and the developed photo now share shape,
scale and edges; exact alignment needs a real phone (the emulator renders its
test scene differently per stream size).

# Pending UI changes

Confirmed requirements after Beta 61; implemented in Beta 62.

- Cameras: preview photos permanently rotated 90 degrees clockwise, independent
  of phone orientation. Names and stars retain their orientation behavior.
- Cameras: reverse bottom-to-top browsing to top-to-bottom.
- Cameras: remove the CAMERAS heading and X control, reclaiming the header space.
- Gallery: preserve the entire portrait title section's position and layout in
  landscape too. Do not reflow, relocate, or rotate the heading. Only icons
  rotate around their own centers. Pinning top-left alone does not satisfy this.
- Gallery bug: rotating from landscape to portrait loses the browsing position
  and jumps to the top. Preserve the currently focused photo and its relative
  viewport position across rotation; do not reset scroll to the first image.

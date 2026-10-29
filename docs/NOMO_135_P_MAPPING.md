# 135 P original artwork mapping

Source: `web/nomo-cameras/assets/48/res/Skin48/Common/specific.json`.
Camera identity: NOMO 48 / `camera-48` / 135 P.

## Photo artwork

- `frame-010.png`, `frame-020.png`, `frame-030.png`, `frame-040.png`:
  alternate images in one Blend stage, not four stacked borders.
- Recipe: `v=1.0`, `mode=normal`, `fillmode=fill`, `autorotate=1`,
  `randomfill=0`, `mirrorrandom=1`, `replace=0`.
- Dust alternatives: `dust-010.png`, `dust-020.png`, `dust-030.png`,
  intensity range 2..4. These are separate from the frame Blend stage.
- `grain-800-inapp` is a named procedural/in-app grain reference; no matching
  grain bitmap is listed in this camera's extracted artwork catalog.

## Original stage order

Prism 2; Vignette 6 (`corp=1`); Grains 3; Dust 2..4; LUT 10;
one selected frame Blend; Justify 5..10.

## Current mismatch and verification scope

Android `addGenericOverlayLayers` and `drawBlendOverlay` stretch non-tiled
Blend images. They do not inspect `autorotate` or `mirrorrandom`.
The four alternate names and normal/full-opacity blending are represented.
Exact selection distribution, orientation transform, mirror combinations,
and Justify semantics need tracing in original code and device output tests.
Recipe flags alone do not establish the exact original transformation.

No rendering fix or new APK is claimed by this mapping document.

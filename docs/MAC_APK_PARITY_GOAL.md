# Goal: Full Mac-to-APK filter parity

Status: shared-renderer local companion implemented; physical-phone pixel parity
and original KONO Mac app migration remain unverified. Priority: high.
Estimated effort: long.
Added at the user's request on 2026-10-04.

The local KONO CAM Mac app currently produces broken or different filter
results compared with the Android APK. Treat the APK's processing as the
reference. Correct the Mac app without changing the APK to fit it.

## Scope

- Match every camera's LUT/color transformations, processing order, exposure
  response, grain, dust, vignette, frames and special overlays.
- Import the captured image's actual settings and per-photo random selections;
  retain those selections when adjusting an edit rather than rerandomizing.
- Match source decoding, orientation, crop, framing, color space and export.
- Ensure changing one control does not unexpectedly alter other effects,
  reset the crop, or apply a second filter to an already developed image.
- Keep preview and saved/exported output consistent on Mac.

## Acceptance

Use identical original source images, presets, settings and seeds on Android
and Mac. Compare baseline and single-control edits in portrait and landscape,
including B&W, McDonald's, 135 P, 620 B and special frame cameras. Measure
pixel/color differences and review crops and overlay placement visually.
Validate against actual APK outputs via USB debugging where available.
Record differences and explicit tolerances; do not claim full parity from
matching preset names or a single visually similar photograph.

2026-10-21: inspected the existing Mac source and tested the installed Android
renderer in the Mac's headless ARM emulator. Four image-processing checks passed;
one portrait-frame preview geometry check failed. Recommended route: a small Mac
interface using a shared-source Android rendering worker, not another Core Image
port. RAW must use the same LibRaw decoder. See
[shared-renderer investigation](MAC_COMPANION_SHARED_RENDERER.md) for the reuse
boundary, limits, proof results and pixel-parity acceptance requirements.

2026-10-21 implementation: a separate native Mac companion now uses the actual
Android renderer in a dedicated local ARM emulator. It supports 57 default APK
recipes, RAW/JPEG/PNG, frames and explicit JPG/transparent-PNG export. Four Swift
tests, recipe checks, worker geometry/isolation checks and nine complete rendering
cases passed, including synthetic DNG and representative portrait frames. The
Packwood Lake reference also rendered successfully. The existing installed Mac
app and phone APK were not changed. The user requested local-only storage.

Source and built app:
`/Users/konradparada/Documents/ChatGPT/Jelly Modded phone/kono-companion/`.
Remaining: real Sony RAW testing, same-input/recipe/seed physical-phone pixel
comparison and captured per-photo/settings import. Shared code does not by
itself prove pixel equality across GPU drivers.

This is an additional goal, not a replacement for the existing Android goals.

# FunSaver Profiles and Focus Softness - Beta 1.0.6-beta.1

## Scope

Beta only. Stable 1.0.5 (89) remains unchanged. Three additive camera profiles use
the existing generated 32-cube LUT and Android film/darkroom processing routes.
No camera exposure, flash activation, frame, dust, or light-leak behavior is forced.

- FUNSAVER Classic: retained `funsaver800` recipe, stronger warmth/saturation,
  grain 5.5, lens softness 0.16, vignette 0.7.
- FUNSAVER Daylight: restrained warm bias, modest saturation/contrast, grain 3.8,
  lens softness 0.08, vignette 0.5.
- FUNSAVER Flash: slightly cooler balance and stronger contrast/shadow character,
  grain 5.5, lens softness 0.12, vignette 0.8. This does not synthesize flash lighting;
  use actual camera flash when appropriate.

These are informed interpretations, not measured sensitometry or a 1:1 Kodak
calibration. Scene, exposure, lens, scanner and negative inversion all affect the
reference appearance. Classic intentionally preserves the existing creative look.

## Research

- Kodak product specifications: ISO 800, 27 exposures, manual flash, fixed focus.
  https://business.kodakmoments.com/product/kodak-fun-saver-single-use-camera
- The Darkroom's own disposable-camera test: strong results in good light, flash
  useful in dim conditions; avoid treating every daylight image as coarse/muddy.
  https://thedarkroom.com/film/kodak-funsaver-single-use-disposable-camera/
- Analog.Cafe's first-hand extracted-film test: natural contrast and saturated,
  accurate color, exposure-dependent grain. Shot with Nikon optics, so this is a
  film-color reference, not evidence about the disposable lens.
  https://www.analog.cafe/r/kodak-funsaver-iso-800-colour-negative-film-review-3ts6

## Focus Softness

Unbuilt source revision (2026-10-18): zoom-dependent softness replaces the fixed
value for new shots: level 1 / 28 mm = 0.03%, level 2 / 35 mm = 0.05%,
level 3 / 50 mm = 0.07%. The enabled flag and amount are snapshotted into capture
recipes; changing zoom while development is queued does not alter that shot.
Older native pending recipes without an amount retain 0.06%. Generic camera
samples use level 1 (0.03%), independent of shooting zoom, to keep cache stable.
The published APK is still 1.0.6-beta.1 with fixed 0.06%; no build or publication
was performed for this revision.

Settings > Shooting > Focus softness. Off by default, persisted as
`kono-focus-softness`, included in timestamped settings sync. No slider.

The inspected KONO LAB implementation computes Gaussian radius from the long
edge despite the UI wording "width". Sigma is
`max(width,height) * percent / 100`. At 4032 pixels, the new zoom levels give
1.2096, 2.016 and 2.8224 pixels respectively. The published fixed-value version
uses 2.4192 pixels at 4032, 0.6144 pixels at 1024.

Order: normalize/crop -> focus softness -> camera color/manual effects -> film
response and grain -> artwork. Frames and newly generated grain stay sharp.
The live viewfinder is unchanged. This is separate from each profile's existing
disposable-lens softness setting and adds to that optical effect when enabled.

Native GPU implementation uses a separable linear-light Gaussian and reuses the
two existing full-size texture buffers. CPU fallback uses the same kernel,
linear-light lookup tables, clamped edges and a rolling row cache. Both use an
8-bit intermediate; this is not bit-identical to Core Image's float pipeline.
The 32-pixel support limit covers all current 4032-pixel developed photos and
1024-pixel samples. No additional dependency or source-image downscale is used.

Capture payloads retain the chosen toggle for deferred development/restart.
The setting also reaches imports, gallery edits, stock/custom samples and
temporary style previews through their native recipe payloads. Sample keys
change only when softness is enabled; off retains the old cache identity.

## Verification and Remaining Work

- 53 runnable JS suites and 90 native unit tests passed. Five known baseline
  failures in obsolete UI harnesses were excluded, as were device/performance
  runners. No new failure was found in the runnable suite.
- JS tests cover profile registration/defaults, distinct LUTs, valid effects,
  monotonic ramps, native eligibility, persistent settings, recipe snapshots,
  sample identity, and pre-grain/pre-frame ordering.
- Native unit tests cover response mapping, long-edge scaling, normalized
  symmetric Gaussian support and constant-tone preservation by the kernel.
- Instrumentation tests compare CPU/GPU pixel output, orientation, dimension
  changes and image-edge behavior. Compile them with the release checks.
- No debug phone is connected: device-only tests and photographic comparison
  remain unrun. Extra development time applies only when softness is enabled;
  this does not change sensor capture, idle delay, or capture resolution.

Delivery: signed Beta 1.0.6-beta.1 (90) to GitHub Beta only. Never overwrite Stable
or publish AWS from this task. Archive APK and sanitized source in iCloud.

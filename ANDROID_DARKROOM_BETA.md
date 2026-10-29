# Android darkroom beta 3

## Scope

APK only, in-place update (`com.konocam.app`, existing signing key).
No Spektra port, cloud publication, or Mac companion changes.

## Processing order

1. Existing camera LUT and manual controls, beta exposure/shadow/highlight response.
2. A bounded local log-luminance adjacency approximation (four neighbors, radius
   scales with output size, maximum six pixels). Not an iterative diffusion solver.
3. Small cross-channel density interaction, neutral-preserving and attenuated on
   warm colors. Not measured DIR-coupler sensitometry; the warm-color mask is not
   a face detector.
4. A separate mathematical print/scan finish: restrained diffuse toe normally,
   or warm highlights and accelerated shadow blackening for the Lith Print camera.
   This is not a full optical Callier simulation or a proprietary minilab clone.
5. Four-point sampling of finite disks in a stratified virtual grain plane, with
   per-cell radii/jitter, deterministic seed, exposure/luminance-dependent strength
   and bounded output. This is a lightweight quadrature approximation, not the
   IPOL paper's full Monte Carlo model. The texture is viewed at the output size.
6. Existing frame/dust/vignette effects, unchanged in position and compositing.

The extra GLES pass reuses the source texture, with no additional full-size bitmap
or texture. The CPU fallback retains a small ring of source rows for neighborhoods;
it must never read already processed neighbors. Grain off skips particle sampling.
GPU backend is now `opengles2-film-beta-v2-darkroom`; CPU fallback is identified
separately in debug metrics. No capture resolution or JPEG quality changes.

## Cameras

- Ektar 100: daylight-inspired, fine grain 2/10, no dust/leaks/vignette by default.
  This is NOT a calibrated 1:1 match. See EKTAR_CAMERA.md for sources and limits.
- Lith Print: dedicated warm monochrome print, grain 6/10 and clean borders.
- Existing camera grain defaults remain at 10. Manual grain remains adjustable.

## Zoom haptics

Settings > Zoom haptics, enabled by default, persisted as `kono-zoom-haptics`.
28mm = 1 light pulse; 35mm = 2; 50mm = 3, spaced 130ms apart.
Works through the shared touch/volume-up zoom path, after native crop completion.
New zoom selections cancel stale patterns. Capture, hidden page, leaving camera,
or disabling the setting suppresses feedback; no startup vibration.

## Validation and limits

Unit tests cover neutral preservation, bounded adjacency, ordered lith tones,
deterministic and approximately zero-mean grain. Instrumentation covers real GLES
compilation, flat-tone CPU/GPU comparison, orientation, overlay regression,
ring-buffer correctness and a 1867x2800 grain benchmark.

Emulator performance is not representative of the Jelly GPU. A physical Jelly
benchmark and visual comparison against real film remain required. The full web
invariant suite has existing iOS/native expectation failures; do not call that
suite green based on isolated JavaScript checks.

Local validation on 2026-09-06: Android unit tests and all ten image-processing
instrumentation tests passed. Final 1867x2800 emulator GPU+readback medians were
267ms grain off and 254ms grain on (three measured runs after warmup). These noisy
figures do NOT establish zero grain cost; hardware timing is still needed. The
grain loop has four bounded samples, and no second full-size buffer is added.
Ektar/Lith catalog, native eligibility, LUT order and zoom haptic tests passed.
Baseline HEAD reproduces the legacy web invariant failures, unrelated to this pass.
Run focused checks with `npm run test:film-beta`.

Research references:
- https://discuss.pixls.us/t/filmulator-algorithm-in-other-editors/1033/20
- https://repository.rit.edu/theses/4827/
- https://www.ipol.im/pub/art/2017/192/
- https://www.moersch-photochemie.de/wp-content/uploads/2023/03/Lith-Anleitung-Lessons-1-6-ENGLISH.pdf

The implementations here are original, bounded approximations; no GPL reference
source was copied. Full physical-model or stock-parity claims are not justified.

# Android Film Beta 1

Branch: `beta/android-film`. Baseline snapshot: `117eb0e`.

This is an isolated Android experiment. Install `dist/android/KONO-CAM-Beta.apk`.
Application ID: `com.konocam.app.beta`; version: `1.0.3-film-beta.1`.
It installs beside KONO CAM with separate private gallery/settings and saves photos
to the `KONO CAM Beta` album. Cloud credentials are not copied; the default cloud
prefix is `albums/KONO CAM Beta/`. If using Tasker, target the beta app separately.

## Rendering

- Grain replaces the existing bitmap grain overlay. Grain strength still uses the
  existing Grain setting. Grain varies with final luminance, is coarser in shadows,
  weaker in highlights, and increases with negative exposure. A saved grain seed
  keeps repeated edits deterministic. Grain is computed before frame/dust artwork.
- A continuous, hue-preserving shoulder compresses bright values before the final
  output clamp. It retains distinctions above display white that would otherwise
  clip during exposure adjustment. It cannot recover detail already clipped in the
  captured JPEG or camera LUT.
- Camera names select restrained warm, green, cool, or neutral monochrome profiles.
  These are creative profiles, not measured Kodak/Fuji film emulations. Shadow tint
  fades out above shadows and is attenuated for warm skin colors.
- Exposure retains the existing brightness adjustment and adds shadow desaturation,
  denser shadows and stronger grain when underexposed; positive exposure slightly
  reduces saturation, lowers the highlight shoulder and adds a subtle profile tint.

The existing GLES color pass performs the new work without another full-size image
or render pass. A CPU implementation provides the same film response on GPU failure.
Capture resolution, JPEG quality, shutter timing and background lifecycle are unchanged.
The camera live feed is not a processed proof; inspect the saved photograph.

The current Mac app does not reproduce these experimental profiles when re-editing
originals. Use the beta's separate cloud prefix when testing sync.

## Verification

2026-09-05: 20 unit tests passed; all 6 image-processor instrumentation tests
passed on the Android 15 Kono_Jelly_Emulated emulator, including GLES backend
assertions. Signed release build and APK signature verification passed (58 MiB).
Physical Jelly Star photo appearance and capture-to-save performance remain to test.

`node scripts/run-android-gradle.mjs :app:testDebugUnitTest`
checks highlight monotonicity/hue, grain variance and seed repeatability, neutral
monochrome, skin protection, and existing shutter/level behavior.

`node scripts/run-android-gradle.mjs :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.konocam.app.KonoImageProcessorInstrumentedTest`
checks rendering through GLES on an emulator, LUT switching, orientation and frames.

`npm run android:release` produces a signed release APK using the existing private
local signing key (ignored by Git). No store or GitHub publication is involved.

Phone acceptance: photograph daylight skin, a bright window and a dim interior;
compare Grain 0/5/10 and Exposure -1/0/+1, then a B&W camera. Verify repeated edits
do not change the grain seed, and inspect 100% crops for objectionable texture.

The repository-wide `check:web` currently also checks iOS implementation contracts;
this Android worktree carries the older committed iOS source, so four native-iOS
long-press checks fail independently of the beta. Android unit/device checks and
JavaScript syntax checks are the applicable validation here.

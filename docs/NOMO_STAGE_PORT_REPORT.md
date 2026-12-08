# NOMO native photo stage port

The port reaches 45 of the 53 stock camera recipes through Android's photo processor, including fresh camera samples. Each stage requires an explicit recipe entry or a supported `Name` mode. Tilt has 36 catalog entries, of which ACTION's entry has `Ignore=true` and 1234's has value zero. Prism has 27 entries, including INS 2 at value 7. The existing photo route remains in use for CAM BOY, BOOTH, ROMA, Rainbow, MOON, 67, LF, and 135 TC. Moving-photo frames retain their previous renderer.

Source paths below are relative to the sibling `analysis/jadx/sources` tree unless otherwise noted. The original source includes both the legacy JSON dispatch and the newer colon-delimited dispatch.

## Lens and blur stages

| Stage | Status and recovered implementation | Cameras |
|---|---|---|
| Prism | **Ported.** `com/blink/academy/nomo/VideoTools/o0OO000.java` and `o0OO000o.java`, plus `jadx/resources/res/raw/prism4.glsl`. Uses the 0.075 center radius, exponential refraction, strength `0.12 × Value / 10`, tangent sampling, and four spectral bands across 4, 8, 16, or 32 taps. | All 27 listed cameras. See the [parity inventory](NOMO_CAMERA_PARITY_PROGRESS.md#camera-inventory). |
| Tilt | **Ported with a resolution adaptation.** `FilterHelper.OooOOOO`, `GPUImageGaussianSelectiveBlurFilter` in `VideoTools/o0O0OOO0.java`, and `CommonHelper.Ooooo00` in `o000000O/o000oOoO.java`. DEX confirms the legacy multiplier is `0.5 × 2.5 × 0.7`. The colon format uses `v / 2`. The selective shader's recovered radius is zero, so its mask resolves to full Gaussian blur. | 34 active entries. See the [parity inventory](NOMO_CAMERA_PARITY_PROGRESS.md#camera-inventory). |
| Barrel | **Ported.** `Oooooo0/o00000O.java` and decoded `apk_raw/assets/filters/lighting/barrelDistortion.glsl`. Uses both radial coefficients and the shader's corner normalization. | 2.35, Pink Translucent |
| Anamorphic | **Approximation.** `o000000O/OooOo00.java` and `Oooooo0/o00000OO.java` recover a 2.35 crop and the addition of a highlight-generated horizontal flare with `v3` strength. The port uses bounded highlight taps in the existing 2.35 canvas. The original segmented highlight detection and flare merge are more elaborate. The preceding Barrel stage owns the recipe's `v1` and `v2`. | 2.35 |
| Fisheye | **Approximation.** `InsAHelper` in `o000000O/oo000o.java`, `CommonHelper.OoooO0O`, and `VideoTools/o00000OO.java`. Spherical refraction, `v / 10`, eight rim samples and angular rim modulation are recovered. The port folds zoom into the refracted source coordinates and approximates the original separate downsampled rim and square projection. | INS A |

| Stage | Status and recovered implementation | Cameras |
|---|---|---|
| DoubleTilt | **Ported with a resolution adaptation.** `InsAHelper.OooO0oO` and `CommonHelper.OooOo0`/ `Ooooo0o`. Two independent `v / 2` Gaussian branches, a spline using `light2` on the second, and `GPUImageSoftLightBlendFilter` (`VideoTools/oo0ooO.java`). | INS A |
| Bokeh | **Approximation.** `Oooo0OO/OooOO0O.java` and `apk_raw/assets/filters/swirly2/bokeh2Pass.glsl`. Uses a radial focus mask, tangentially stretched taps and luminance weighting. The original accumulates multiple depth-conditioned passes against `shape50_oval.dat`. The bounded gather omits that atlas and its full accumulation to keep native rendering tractable at photo resolution. | Swirly 2 |
| Blur | **Ported with a resolution adaptation.** `CommonHelper.OooOOOO` passes `v / 2` to `GPUImageGaussianBlurFilter` (`o00Oo0oO/o0000O00.java`). | 620 B |
| DoubleBlur | **Ported with a resolution adaptation.** `Ins70Helper` (`o000000O/o00Ooo.java`), `CommonHelper.OooOOoo`/ `OooOOo`, and `VideoTools/o0O0oo00.java`. Runs two independent Gaussian branches at `v1 / 2` and `v2 / 2`, and mixes them with `v2a`. | INS 70 |

Gaussian passes round the original sigma before building the kernel. Their offsets scale against a 3,000-pixel long edge so the same parameters work at sample and capture resolutions. Larger kernels use up to 12 bilinear tap pairs per axis. The CPU fallback also downsamples broad kernels to bound memory and work. These are resolution and sampling adaptations to the original pixel-space implementation.

## Color and artwork stages

| Stage | Status and recovered implementation | Cameras |
|---|---|---|
| Color | **Ported.** `CommonHelper.OooOOOo`, `InsAHelper`, and `VideoTools/oo0ooO.java`. Supports key 1 blue, 2 cyan, 3 red and 4 yellow with `v / 10` soft-light opacity. Native payloads can supply `overlaySelections.insAColor`. Missing or zero selects the original neutral branch. The current UI does not choose a key. | INS A |
| HighlightSuppress | **Ported.** `MamiyaHelper` (`o000000O/o0ooOOo.java`) and `CommonHelper.OooOooO`. Uses the recovered five-point natural spline with strength `(v / 10 + 1) / 2`. | 120 M7 |
| AtmosphericHaze | **Ported with a resolution adaptation.** `MamiyaHelper` and `CommonHelper.OooO0o0`. Stashes the input, blurs at `2.5 × v / 10`, applies the recovered contrast and lift splines, reduces saturation and screens the stashed image back in. The two splines are composed in a 256-entry table. | 120 M7 |
| Sky | **Ported.** `FilterHelper.OooOOO` (DEX), `VideoTools/o000O0Oo.java`, and `o000OO0O.java`. Applies the recovered `sky_gradient.jpg` multiply and the decoded `Sky.dat` cube at `Value / 10`. Uses the normalized photo orientation. | 135 LUNE |
| Mixture | **Approximation.** `SpecificsBean` and `support/manager/o000O000.java` identify the type, and camera 22 supplies the RGBA matte. The final sampler was unrecoverable. The port binds `ImageNames`, picks an inclusive value from 980 through 1020 using the capture seed, and uses that value as a 0.98–1.02 centered photo scale inside the fixed, full-bleed matte. The framed preview uses the artwork aspect. The web universal Frames picker still marks the set unavailable. | 135 M3 |

| Stage | Status and recovered implementation | Cameras |
|---|---|---|
| Justify | **Skipped in the packaged look.** `P135Helper.OooO` in `o000000O/oo0o0Oo.java` overlays `Common/reflection` with low alpha and independent shifts of roughly ±25%. Android recognizes this recipe entry, but the original reflection asset is absent from the recovered camera bundle. The renderer uses it only if the real asset is available. | 135 P |
| Blend flags | **Ported.** `CommonHelper.OooOO0` (DEX), `CommonHelper.OooO0O0`, and `support/utils/OooOO0.o00oO0O` recover `autorotate` and independent X/Y flips for `mirrorrandom`. Rotation and flips apply to both the developed artwork and the companion alpha mask. KONO uses the saved stack seed for repeatability. | 135 P |
| Date | **Approximation with recovered artwork and layout.** `FilterHelper.OooOoo`/ `OooO0o0`, `FontsUtil` (`support/utils/o00oO0o.java`), and `VideoTools/oo0o0Oo.java`. Uses the recovered LCD fonts, camera-dependent colors, date formats, screen blend, normalized offsets, and capture EXIF date when available. Photos without capture EXIF use development time. KONO maps placement to normalized photo orientation and approximates the original Gaussian glow with a raster shadow. | 135 B, 135 M, VID 8 stills, McDonald’s, Lunar Rabbits |
| RotateBack | **Partial existing support.** `McDHelper` and `LNY2023Helper` use the original capture orientation to turn the finished layout. The port keeps KONO's EXIF normalization and existing orientation-aware frame geometry. The missing box and text overlays preclude an equivalent final rotate-back composition. | McDonald’s, Lunar Rabbits |
| Txt and faddon-box | **Skipped.** `McDHelper` and `LNY2023Helper` expect camera artwork and text compositing inputs that are absent. | McDonald’s, Lunar Rabbits |

## Name dispatch

| Mode | Status and original evidence |
|---|---|
| XWIDE | **Ported.** `PhotoGenerator.OooO0o` and `OooO0Oo` in `o000000O/OooO00o.java` use an output ratio of (65/24). The normalizer applies that ratio in the existing output orientation. |
| Gameboy | **Skipped.** `CamboyHelper` in `o000000O/OooOOO.java` uses the square photo, the CAM BOY renderer and two paper layers. The paper assets are absent. |
| Glass | **Skipped.** `GlassCameraSupport` in `o0000o0O/OooOO0O.java` and `GlassFragment` in `o0000O0/n0.java` reference selectable glass LUTs, optical masks, body blur and frame assets. The recovered camera recipe supplies no complete self-contained branch. |
| Hublot | **Skipped.** `WatchHelper` in `o000000O/o0000O00.java` delegates to `FilterHelper.OooOOo0` with watch-specific capture state. WATCH's explicit Tilt uses the shared native pass. |
| BOOTH1, BOOTH2, Dual and 1234 | **Skipped layout helpers.** These depend on capture sequences. ACTION and 1234 still execute their listed Prism, and DUAL executes its listed Tilt, on single images. |

The dedicated Rainbow blur, bloom and frame chain remains out of scope. The generic `Name=INS_2` recipe on FISHEYE receives its listed Tilt. It has no explicit Fisheye stage.

## Pipeline behavior and verification

- The ordered path keeps recipe-relative lens, tone, dust, vignette, water and blend passes around the explicit LUT. Legacy recipes perform KONO's implicit LUT before the listed stages. The existing manual corrections and procedural grain stay attached to the LUT and darkroom passes. Older `Exposure`, `Contrast`, `Saturation`, `Fade`, `HighlightsSave` and `Sharpen` retain their existing KONO controls. Existing `Grains`, `Dust`, `Leak`, `Vignette`, `Lut`, `Water`, `Frame` and `Blend` keep their established parameter and artwork behavior, with the ordering and 135 P changes above.
- Region frames place the developed photo into the aperture after photo effects. The new path preserves KONO's opening crop, INS 70 square content, and companion export. The exact INS A aperture and orientation match still needs photo comparison.
- Affected photos usually run the ordered effects in the same EGL session as the LUT, with one final readback. Frame placement and date raster creation use Android Canvas. CPU fallback uses the same parsed parameters.
- Both required Gradle commands were attempted. The default cache is read-only in this session. With a writable copy of the Gradle cache under `/private/tmp`, both commands fail at Gradle startup with `FileLockContentionHandler: java.net.SocketException: Operation not permitted`. No Gradle task ran.
- All app main and release JVM test Java sources compiled directly with Java 21 against the checkout's Android SDK and cached dependencies. JUnit passed all 150 tests, including seven new tests. The repository checks for NOMO Water, overlay selection and INS 70 geometry also passed. The stage shaders compiled to SPIR-V with `glslc` using desktop GLSL syntax. Android GLES linking, fixed-image comparisons and device performance remain unverified. No phone installation was performed.

# NOMO Camera Parity Audit And Progress

Updated: 2026-10-05. Scope: current Android beta 39 / code 42 source.
This is a living checklist. Update evidence, status and verification below as
work proceeds; do not mark a camera complete just because its assets exist.
This checklist now includes the beta 39 implementation follow-up.

## Summary

- Catalog: 53 NOMO cameras. Ektar 100 and Lith Print were removed from the picker;
  legacy recipe decoding remains for existing photos.
- Lonesome (47) was intentionally removed, not accidentally omitted.
- The prior 55-record audit passed referenced-file and region-syntax checks;
  the two removed study records are no longer active catalog entries.
- 28 NOMO cameras have camera-specific decorative bitmap references.
- Seven frame sets are exposed: 135 M3, INS A, INS 70, 135 P, McDonald's,
  Lunar Rabbits, 620 B. M3 remains disabled pending its Mixture compositor.
- None of these counts establishes full original visual parity.
- LUT-backed color is available for every catalog NOMO camera. KONO also adds
  its own film-response/darkroom processing, so original LUTs alone cannot
  make the result a 1:1 NOMO reproduction.

## Important Shared Differences

Rainbow follow-up: native core order and creative-processing bypass corrected.
Original blur configuration, bloom and color/day frame assets are missing from
the recovered local resources. Grain placement and dust geometry still need
validation. See RAINBOW_ORIGINAL_PROCESSING.md; full parity remains incomplete.

1. Android executes LUT/manual color/detail processing, its own film response,
   grain, dust, leaks, vignette, Frame, Blend and Water. It does not interpret
   every original recipe stage in order. Merely listing a stage in cameras.json
   does not execute it.
2. Original Prism, Tilt, DoubleTilt, Fisheye, Bokeh, Barrel, Anamorphic,
   DoubleBlur, Blur, Justify, Color, Mixture, Txt and camera-specific Date
   semantics are not implemented by the current generic native recipe loop.
   Some manual tone controls exist, but are not exact original equivalents.
3. Stock-camera grain is KONO's procedural film grain, not the extracted
   texture. An explicitly selected frame set can use its source grain bitmap
   instead, with procedural grain disabled to avoid duplication.
4. NOMO grain defaults are intentionally overridden to 10 for normal cameras
   at default initialization. Saved per-camera user settings can override this.
   Ektar/Lith use separate defaults. This is not original preset fidelity.
5. Random variants exist; original intensity ranges are generally collapsed
   to catalog defaults rather than sampled exactly per shot. Random choice
   alone is not the original whole randomization contract.
6. Android frame placement prepares the photo inside its aperture BEFORE
   LUT/darkroom rendering and the other prepared overlay layers. Original
   recipes often frame AFTER processing the photo. This changes coordinate
   mapping and where spatial effects apply. Region frames normally retain the
   source canvas ratio rather than the artwork's intrinsic ratio; INS 70 is an
   explicit exception. INS A vertical-fit complaint remains open.
7. Universal frame sets transfer associated assets and decorative stages, but
   intentionally retain the selected color camera. They do not transfer every
   special lens/processing stage from the frame's original camera.

## Camera Inventory

Counts below describe extracted assets referenced by our current catalog,
not a claim that NOMO has no other downloaded or helper-generated artwork.
G=grain bitmap, D=dust, L=leak, V=vignette, F=frame, W=Water, B=Blend.
Every row has its original LUT available. "Base" means generic KONO rendering,
not full original parity; custom Name-mode helper behavior remains unverified.

| ID | Camera | Original recipe/artwork evidence | Current Android / gap |
|---|---|---|---|
| 0 | 135 B | Tone, grain, dust, vignette, prism, fade, highlights, date | Base; original prism/date not reproduced |
| 1 | INS W | Tone, grain, dust, vignette, prism, fade, highlights, tilt | Base; no dedicated frame in catalog; lens/layout helper audit needed |
| 2 | 135 M | Grain, dust, vignette, prism, fade, highlights, date, tilt | Base; original prism/tilt/date missing |
| 3 | INS 2 | Tone, grain, dust, vignette, tilt, prism, highlights | Base; no dedicated frame in catalog; lens/layout helper audit needed |
| 4 | 135 GR | Grain, dust, vignette, tilt, prism, fade, highlights | Base; original tilt/prism missing |
| 5 | FISHEYE | Name=INS_2, grain, fade, tilt | LUT/base; named fisheye behavior not established by local recipe |
| 6 | TOY K | G1; grain, vignette, prism, tilt | Bitmap available; stock grain procedural; prism/tilt missing |
| 7 | 135 Ti | Grain, vignette, fade, tilt | Base; original tilt missing |
| 8 | 135 SP | G1 D3; vignette, tilt | Dust variants available; grain procedural; tilt missing |
| 9 | TOY F | G1 D3 L6; vignette, prism, tilt | Dust/leak assets used; grain procedural; original lens stages missing |
| 10 | 135 LUNE | G1; vignette, prism, Sky, tilt | Sky-specific stage and lens stages not executed |
| 11 | 135 PANO | D3 V1; grain, tilt, prism | Artwork used; panorama-specific behavior needs helper audit |
| 12 | 135 T3 | Grain, vignette, tilt | Base; original tilt missing |
| 13 | CAM BOY | Name=Gameboy | LUT only/base; no dedicated Gameboy rendering route |
| 14 | TOY X | G1; vignette, prism, tilt | Grain procedural; original lens stages missing |
| 15 | TOY IR | G1; vignette, prism, highlights, tilt | LUT/tone approximation; original lens stages missing |
| 16 | 120 SG | Grain, tilt, prism | Base; original lens stages missing |
| 17 | BOOTH | Name=BOOTH1, grain, vignette | No dedicated booth assembly route in image processor |
| 18 | EATS | Vignette, grain, tilt | Base; original tilt missing |
| 19 | WETZLAR | D1; grain, vignette, prism, tilt | Dust available; original lens stages missing |
| 20 | Swirly | Tilt, vignette, ignored grain, fade | Generic base; distinctive swirl/helper behavior not ported |
| 21 | XWide | Name=XWIDE, vignette, grain | Generic base; wide-layout helper unverified |
| 22 | 135 M3 | G1 F1; Mixture range 980..1020 | Mixture not executed; frame picker disabled |
| 23 | Green Translucent | G1; grain, tilt | Grain procedural; tilt missing |
| 24 | ACTION | Name=BOOTH2; vignette, prism; ignored tilt/grain | No dedicated action/booth assembly route |
| 25 | ROMA | G1; vignette, grain | Beta 49: original panoramic output/preview ratios and stock grain with strength correction; random grain crop/flip and alternate stock states not yet verified |
| 26 | Rainbow | G1 D3; ignored stages; original helper classification/bloom/frame | Classification + tint partial port; bloom/frame/blur chain missing |
| 27 | Pen | D3; fade, prism, tilt, grain | Dust available; dedicated Pen/helper layout unverified |
| 28 | 135 Zoom | Vignette, tilt, grain, prism | Generic camera zoom; original processing behavior unverified |
| 29 | MOON | Vignette, grain | Base; no special route identified |
| 30 | VID 8 | Name=135_M; grain, dust, vignette, prism, date, tilt | Still LUT/base; not original video behavior |
| 31 | DUAL | Name=Dual; vignette, grain, tilt | No dedicated dual-image compositing route |
| 32 | 503CW | G1; grain, vignette, tilt, dust | Grain procedural; original tilt missing |
| 33 | Happiness | G1 D3; vignette, prism, tilt | Dust available; grain procedural; lens stages missing |
| 34 | WATCH | Name=Hublot; grain, fade, tilt | LUT/base; dedicated helper behavior unverified |
| 35 | #FR2 | G1; vignette, prism, tilt | Grain procedural; original lens stages missing |
| 36 | 135 M6 | Grain, vignette, tilt | Base; original tilt missing |
| 37 | minilux | Grain, vignette, tilt, Sharpen | Manual sharpen available; exact original sharpen/tilt not established |
| 38 | 135 A | G1 D3; vignette, prism | Dust available; grain procedural; prism missing |
| 39 | 67 | G1 D3; grain, vignette | Dust available; grain procedural |
| 40 | 1234 | Name=1234, Order=true; V1; tilt, prism, grain | Vignette available; sequence/order helper not reproduced |
| 41 | LF | Name=Glass, Order=true | LUT/base; original Glass helper not reproduced |
| 42 | INS A | V1 F1 W3; DoubleTilt, Fisheye, Color, prism, LUT, grain | Water blend fixed beta38; frame fit open; special lens/color chain missing |
| 43 | 135 TC | D3; grain, vignette, LUT; dust strength 1..4 | Dust available, exact randomized strength unverified |
| 44 | Swirly 2 | Bokeh, vignette, grain, LUT | Bokeh missing; generic color/grain only |
| 45 | 2.35 | Barrel, Anamorphic, grain, vignette, LUT | Distortion stages missing; original geometry not established |
| 46 | INS 70 | V1 F1 W1; DoubleBlur, LUT | Square content + PNG/JPG implemented; DoubleBlur missing |
| 48 | 135 P | D3 B4; prism, LUT, grain, Justify; mirror/autorotate flags | Random border/dust implemented; flags/Justify not faithful |
| 49 | McDonald's | G1 F1; faddon-box references, Date, Txt, RotateBack | Main frame active; box asset absent; lettering/date chain missing |
| 50 | Lunar Rabbits | G1 F1; same special recipe family as McDonald's | Main frame active; box asset absent; lettering/date chain missing |
| 51 | 620 B | G1 D3 F6; prism, tilt, Blur, LUT | Random frames/dust implemented; original Blur/lens stages missing |
| 52 | 120 M7 | G1; Exposure, HighlightSuppress, AtmosphericHaze, LUT, tilt | Tone approximation; exact suppression/haze/tilt not reproduced |
| 53 | Pink Translucent | G1 V5; Barrel, LUT, prism, tilt | Vignette assets available; original distortion/lens stages missing |

## Special Cameras: Separate Processing Work

Confirmed recipe/helper evidence, not merely camera names:

| Camera(s) | Why special | Progress |
|---|---|---|
| Rainbow | Image-dependent color decision; two blur branches; bloom-strip sampling; custom frames | Decision equations recovered/implemented; output tints approximate; rest pending |
| 135 M3 | Mixture compositor with unusual 980..1020 range | Asset present; trace/port pending; picker disabled |
| INS A | DoubleTilt + Fisheye + keyed Color + Water + aperture frame | Water shader corrected; fitting and remaining stages pending |
| INS 70 | DoubleBlur + Water + square photo in portrait instant-paper artwork | Square/transparent export implemented; original DoubleBlur pending |
| Swirly 2 | Explicit Bokeh stage | Native port pending |
| 2.35 | Explicit Barrel + Anamorphic stages | Native port pending |
| Pink Translucent | Explicit Barrel stage | Native distortion pending |
| McDonald's / Lunar Rabbits | Orientation-dependent box/text/date + custom frame | Main frame implemented; missing assets/text and exact coordinate behavior pending |
| 135 P | Random frame, autorotate/mirror, Justify | Variant selection done; exact transforms/Justify pending |
| 620 B | Six instant frames, heavy Blur/tilt, random dust strength | Frames/dust selection done; blur and strength parity pending |
| 120 M7 | Dedicated HighlightSuppress + AtmosphericHaze | Native exact implementations pending |
| CAM BOY | Name=Gameboy dispatch | Investigate helper; not a full Gameboy port |
| BOOTH / ACTION | Name=BOOTH1 / BOOTH2 dispatch | Investigate capture/layout helpers; not a full booth port |
| DUAL | Name=Dual dispatch | Investigate original multi-image composition |
| LF | Name=Glass, Order=true dispatch | Investigate original helper chain |
| 1234 | Name=1234, Order=true dispatch | Investigate original sequence/order behavior |

FISHEYE, PANO, XWide, Pen, WATCH and VID 8 also need dedicated helper audits.
Their names or Name fields suggest special behavior, but this audit does not
claim to have recovered all original features or frame artwork for them.

KONO-only routes must not be confused with NOMO parity: Ektar 100 is an
explicit approximation; Lith Print is our darkroom study. Single Use Lab/SPK
is a separate optional route, not an original NOMO camera implementation.

## Progress Checklist / Next Work

| Task | Status | Priority | Evidence / next verification |
|---|---|---|---|
| Inventory all 53 active NOMO catalog cameras | Done | High | Table above; cameras.json |
| Validate all referenced files and region syntax | Done | High | audit-camera-assets.mjs: 55/55 including custom studies |
| Separate assets-present from rendering parity | Done | High | Native recipe loop and defaults traced |
| Associate Frames sets with source decorative textures | Implemented | High | test-frame-sets.mjs; seven grouped sets |
| Random frame selection for 135 P / 620 B | Implemented, partial parity | High | Four / six variants; exact transforms still pending |
| INS A original Water blend | Implemented | High | Original GPUImage shader; test-nomo-water.mjs; beta38 |
| INS A vertical fitting complaint | Open | High | Need affected shot; intrinsic-ratio/stage-coordinate audit |
| INS 70 square + transparent exterior export | Implemented | High | test-ins70.mjs; user-approved contour; beta37 |
| INS 70 full DoubleBlur processing | Pending | Medium | Original two-pass recipe exists |
| M3 Mixture compositor | Pending | Medium | FRAME_GOALS.md |
| Rainbow decision classification | Implemented, partial parity | Medium | KonoRainbow.java; original decision equations |
| Rainbow original blur/bloom/frames/config | Pending / missing dependencies | Medium | RAINBOW_ORIGINAL_PROCESSING.md |
| Missing faddon-box for McDonald's / Lunar | Blocked on asset recovery | Medium | Referenced but absent; do not invent art |
| Native Prism/Tilt/Bokeh/Fisheye/Barrel/Anamorphic | Pending | Medium | Explicit stages not executed by generic recipe loop |
| Preserve original stage ordering/coordinate systems | Pending | High | Current preparation-before-LUT mismatch |
| Recover older Name-dispatch camera helpers/artwork | Pending | Medium | BOOTH/Gameboy/Dual/Glass/etc. |
| Fixed-input original-vs-KONO photographic comparisons | Pending | High | Asset checks cannot certify visual fidelity |
| Mac-to-APK parity | Separate pending goal | Medium | MAC_APK_PARITY_GOAL.md |

## Evidence And Maintenance

Primary evidence: web/nomo-cameras/cameras.json and its specificPath files;
android/app/src/main/java/com/konocam/app/KonoImageProcessor.java,
KonoGpuProcessor.java, KonoRainbow.java; web/app.js, web/overlayCatalog.js.
Original decompilation: sibling analysis/jadx/sources. Detailed camera notes:
NOMO_135_P_MAPPING.md, FRAME_GOALS.md, NOMO_FRAME_CHUNK_THREE.md,
RAINBOW_ORIGINAL_PROCESSING.md, INS_A_WATER_BLEND.md.

When updating a task, record: camera, original evidence, implemented stages,
remaining differences, tests, device visual verification and APK version.
Historical chunk notes may describe older disable rules; current source and
this dated audit take precedence. Do not erase remaining differences.

# NOMO Camera Parity Audit And Progress

Updated 2026-12-08. Scope includes the native photo stage port in the working tree.
This is a living checklist. Update evidence, status and verification below as
work proceeds; do not mark a camera complete just because its assets exist.
This checklist now includes the beta 39 implementation follow-up.

The Dec 9 audit uses the actual installed NOMO 1.8.8 APK and REA. See the
local `outputs/nomo-parity-1.8.8/NOMO-1.8.8-PARITY.md` handoff under
`Jelly Modded phone` for current registry coverage, newly verified special
camera behavior, and the original drawable/icon extraction manifest.

## Summary

- Catalog: 53 NOMO cameras. Ektar 100 and Lith Print were removed from the picker;
  legacy recipe decoding remains for existing photos.
- Lonesome (47) was intentionally removed, not accidentally omitted.
- The prior 55-record audit passed referenced-file and region-syntax checks;
  the two removed study records are no longer active catalog entries.
- 28 NOMO cameras have camera-specific decorative bitmap references.
- Seven frame sets are exposed: 135 M3, INS A, INS 70, 135 P, McDonald's,
  Lunar Rabbits, 620 B. Stock M3 renders its Mixture stage. Universal selection stays disabled in the web picker.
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
   grain, dust, leaks, vignette, Frame, Blend and Water. The native photo
   port adds GPU lens, blur, color and tone stages driven by the camera recipe.
2. [The stage port report](NOMO_STAGE_PORT_REPORT.md) records the recovered
   math, approximation boundaries, camera coverage and skipped assets.
3. Stock-camera grain is KONO's procedural film grain, not the extracted
   texture. An explicitly selected frame set can use its source grain bitmap
   instead, with procedural grain disabled to avoid duplication.
4. NOMO grain defaults are intentionally overridden to 10 for normal cameras
   at default initialization. Saved per-camera user settings can override this.
   Ektar/Lith use separate defaults. This is not original preset fidelity.
5. Random variants exist; original intensity ranges are generally collapsed
   to catalog defaults rather than sampled exactly per shot. Random choice
   alone is not the original whole randomization contract.
6. The new ordered recipe path develops the photo before placing it in its
   frame aperture. Procedural grain and manual tone controls stay coupled to
   the KONO LUT and darkroom passes. Region frames retain their KONO canvas
   rules. INS A vertical fit remains open for comparison.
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
| 0 | 135 B | Tone, grain, dust, vignette, prism, fade, highlights, date | Prism and recovered LCD date artwork active. |
| 1 | INS W | Tone, grain, dust, vignette, prism, fade, highlights, tilt | Prism and Tilt active. No dedicated frame in the catalog. |
| 2 | 135 M | Grain, dust, vignette, prism, fade, highlights, date, tilt | Prism, Tilt and recovered LCD date artwork active. |
| 3 | INS 2 | Tone, grain, dust, vignette, tilt, prism, highlights | Tilt and Prism active. No dedicated frame in the catalog. |
| 4 | 135 GR | Grain, dust, vignette, tilt, prism, fade, highlights | Tilt and Prism active. |
| 5 | FISHEYE | Name=INS_2, grain, fade, tilt | Listed Tilt active. The dedicated fisheye helper is outside this Name audit. |
| 6 | TOY K | G1; grain, vignette, prism, tilt | Prism and Tilt active. Stock grain is procedural. |
| 7 | 135 Ti | Grain, vignette, fade, tilt | Tilt active. |
| 8 | 135 SP | G1 D3; vignette, tilt | Tilt and dust variants active. Stock grain is procedural. |
| 9 | TOY F | G1 D3 L6; vignette, prism, tilt | Prism, Tilt and dust/leak assets active. Stock grain is procedural. |
| 10 | 135 LUNE | G1; vignette, prism, Sky, tilt | Prism, Sky gradient/LUT and Tilt active. |
| 11 | 135 PANO | D3 V1; grain, tilt, prism | Tilt, Prism and artwork active. The panorama helper still needs comparison. |
| 12 | 135 T3 | Grain, vignette, tilt | Tilt active. |
| 13 | CAM BOY | Name=Gameboy | CAM BOY photo helper requires two unavailable paper layers. |
| 14 | TOY X | G1; vignette, prism, tilt | Prism and Tilt active. Stock grain is procedural. |
| 15 | TOY IR | G1; vignette, prism, highlights, tilt | Prism and Tilt active. Color remains KONO LUT/tone. |
| 16 | 120 SG | Grain, tilt, prism | Tilt and Prism active. |
| 17 | BOOTH | Name=BOOTH1, grain, vignette | No dedicated booth assembly route in image processor |
| 18 | EATS | Vignette, grain, tilt | Tilt active. |
| 19 | WETZLAR | D1; grain, vignette, prism, tilt | Prism, Tilt and dust asset active. |
| 20 | Swirly | Tilt, vignette, ignored grain, fade | Tilt active. The original Swirly helper is still pending. |
| 21 | XWide | Name=XWIDE, vignette, grain | XWIDE native center crop uses the recovered 65/24 ratio. |
| 22 | 135 M3 | G1 F1; Mixture range 980..1020 | Stock Mixture compositor active with approximate range mapping. Universal picker disabled. |
| 23 | Green Translucent | G1; grain, tilt | Tilt active. Stock grain is procedural. |
| 24 | ACTION | Name=BOOTH2; vignette, prism; ignored tilt/grain | Prism active. The ignored Tilt and booth layout are skipped. |
| 25 | ROMA | G1; vignette, grain | Beta 49: original panoramic output/preview ratios and stock grain with strength correction; random grain crop/flip and alternate stock states not yet verified |
| 26 | Rainbow | G1 D3; ignored stages; original helper classification/bloom/frame | Classification + tint partial port; bloom/frame/blur chain missing |
| 27 | Pen | D3; fade, prism, tilt, grain | Prism, Tilt and dust variants active. Dedicated Pen layout is unverified. |
| 28 | 135 Zoom | Vignette, tilt, grain, prism | Tilt and Prism active. Preview zoom behavior remains a separate feature. |
| 29 | MOON | Vignette, grain | Base; no special route identified |
| 30 | VID 8 | Name=135_M; grain, dust, vignette, prism, date, tilt | Prism, Tilt and LCD date artwork apply to stills. Video behavior remains separate. |
| 31 | DUAL | Name=Dual; vignette, grain, tilt | Tilt active on single photos. Dual-image layout is outside this port. |
| 32 | 503CW | G1; grain, vignette, tilt, dust | Tilt active. Stock grain is procedural. |
| 33 | Happiness | G1 D3; vignette, prism, tilt | Prism, Tilt and dust asset active. Stock grain is procedural. |
| 34 | WATCH | Name=Hublot; grain, fade, tilt | Tilt active. Watch-specific generation depends on capture state. |
| 35 | #FR2 | G1; vignette, prism, tilt | Prism and Tilt active. Stock grain is procedural. |
| 36 | 135 M6 | Grain, vignette, tilt | Tilt active. |
| 37 | minilux | Grain, vignette, tilt, Sharpen | Tilt active. Sharpen uses the existing KONO control. |
| 38 | 135 A | G1 D3; vignette, prism | Prism and dust variants active. Stock grain is procedural. |
| 39 | 67 | G1 D3; grain, vignette | Dust available; grain procedural |
| 40 | 1234 | Name=1234, Order=true; V1; tilt, prism, grain | Prism active. Tilt value is zero and sequence layout is outside this port. |
| 41 | LF | Name=Glass, Order=true | Glass helper depends on mode-specific LUTs, masks and artwork. |
| 42 | INS A | V1 F1 W3; DoubleTilt, Fisheye, Color, prism, LUT, grain | DoubleTilt, Prism, Fisheye and keyed Color active. Water is retained. Aperture comparison remains open. |
| 43 | 135 TC | D3; grain, vignette, LUT; dust strength 1..4 | Dust available, exact randomized strength unverified |
| 44 | Swirly 2 | Bokeh, vignette, grain, LUT | Swirly Bokeh approximation active. |
| 45 | 2.35 | Barrel, Anamorphic, grain, vignette, LUT | Barrel and anamorphic flare approximation active. |
| 46 | INS 70 | V1 F1 W1; DoubleBlur, LUT | DoubleBlur active before the square photo is placed. Existing PNG/JPG export is retained. |
| 48 | 135 P | D3 B4; prism, LUT, grain, Justify; mirror/autorotate flags | Prism and seeded Blend transforms active. Justify needs the missing reflection asset. |
| 49 | McDonald's | G1 F1; faddon-box references, Date, Txt, RotateBack | Prism, Tilt, recovered date artwork and the main frame active. Box/text artwork is absent. |
| 50 | Lunar Rabbits | G1 F1; same special recipe family as McDonald's | Prism, Tilt, recovered date artwork and the main frame active. Box/text artwork is absent. |
| 51 | 620 B | G1 D3 F6; prism, tilt, Blur, LUT | Prism, Tilt and Blur active before frame placement. Exact dust strength is unverified. |
| 52 | 120 M7 | G1; Exposure, HighlightSuppress, AtmosphericHaze, LUT, tilt | HighlightSuppress, AtmosphericHaze and Tilt active. Manual exposure stays in the KONO color pass. |
| 53 | Pink Translucent | G1 V5; Barrel, LUT, prism, tilt | Barrel, Prism, Tilt and vignette assets active. |

## Special Cameras: Separate Processing Work

Confirmed recipe/helper evidence, not merely camera names:

| Camera(s) | Why special | Progress |
|---|---|---|
| Rainbow | Image-dependent color decision; two blur branches; bloom-strip sampling; custom frames | Decision equations recovered/implemented; output tints approximate; rest pending |
| 135 M3 | Mixture compositor with unusual 980..1020 range | Native stock compositor implemented with approximate scale mapping. Universal picker disabled. |
| INS A | DoubleTilt + Fisheye + keyed Color + Water + aperture frame | Native stages active. Fisheye projection is approximate and aperture fit needs comparison. |
| INS 70 | DoubleBlur + Water + square photo in portrait instant-paper artwork | Dual Gaussian compositing active before frame placement. Square/transparent export retained. |
| Swirly 2 | Explicit Bokeh stage | Bounded swirl approximation implemented |
| 2.35 | Explicit Barrel + Anamorphic stages | Barrel ported. Anamorphic flare is approximate. |
| Pink Translucent | Explicit Barrel stage | Original Barrel math ported |
| McDonald's / Lunar Rabbits | Orientation-dependent box/text/date + custom frame | Main frame and date active. Missing box/text assets and exact rotate-back coordinates remain open. |
| 135 P | Random frame, autorotate/mirror, Justify | Seeded frame rotation and independent mirrors active. Reflection asset missing for Justify. |
| 620 B | Six instant frames, heavy Blur/tilt, random dust strength | Blur active. Frame and dust selection retained. Exact dust strength is unverified. |
| 120 M7 | Dedicated HighlightSuppress + AtmosphericHaze | Native curves and haze chain active. Comparison pending. |
| CAM BOY | Name=Gameboy dispatch | Still helper depends on unavailable paper artwork |
| BOOTH / ACTION | Name=BOOTH1 / BOOTH2 dispatch | Investigate capture/layout helpers; not a full booth port |
| DUAL | Name=Dual dispatch | Investigate original multi-image composition |
| LF | Name=Glass, Order=true dispatch | Traced mode-dependent LUTs and artwork. No self-contained mode recovered. |
| 1234 | Name=1234, Order=true dispatch | Investigate original sequence/order behavior |

FISHEYE, PANO, Pen, WATCH and VID 8 still have dedicated helper work. XWide uses its recovered output ratio.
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
| Random frame selection for 135 P / 620 B | Implemented, partial parity | High | Four / six variants. 135 P seeded mirror and autorotate now share the PNG mask transform. |
| INS A original Water blend | Implemented | High | Original GPUImage shader; test-nomo-water.mjs; beta38 |
| INS A vertical fitting complaint | Open | High | Need affected shot; intrinsic-ratio/stage-coordinate audit |
| INS 70 square + transparent exterior export | Implemented | High | test-ins70.mjs; user-approved contour; beta37 |
| INS 70 full DoubleBlur processing | Implemented | Medium | Dual Gaussian passes and blend weight from Ins70Helper |
| M3 Mixture compositor | Implemented, approximate | Medium | Native stock composition. Universal picker and comparisons pending. |
| Rainbow decision classification | Implemented, partial parity | Medium | KonoRainbow.java; original decision equations |
| Rainbow original blur/bloom/frames/config | Pending / missing dependencies | Medium | RAINBOW_ORIGINAL_PROCESSING.md |
| Missing faddon-box for McDonald's / Lunar | Blocked on asset recovery | Medium | Referenced but absent; do not invent art |
| Native Prism/Tilt/Bokeh/Fisheye/Barrel/Anamorphic | Implemented, partial parity | Medium | See NOMO_STAGE_PORT_REPORT.md for original math and approximations |
| Preserve original stage ordering/coordinate systems | Implemented, partial parity | High | Recipe-ordered photo passes and late frames. KONO darkroom ordering is retained. |
| Recover older Name-dispatch camera helpers/artwork | Partial | Medium | XWide ratio ported. CAM BOY and LF depend on missing assets. |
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

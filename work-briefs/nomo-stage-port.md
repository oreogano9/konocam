# Brief: port the missing NOMO lens/effect stages into KONO CAM's native photo pipeline

Repo: kono-android-beta (this folder). Original NOMO app decompile (read-only reference):
../analysis/jadx/sources (obfuscated; GLSL shader strings and the stage dispatch live there, e.g.
sources/Oooo0OO/*, sources/o00OO0/*, sources/o000000O/*, and
sources/com/blink/academy/nomo/bean/combination/SpecificsBean.java).

## Context
- Styles = web/nomo-cameras/cameras.json (53 cameras). Each has filters[] stages ({type, params, value, raw}).
- Native processing: android/app/src/main/java/com/konocam/app/KonoImageProcessor.java (generic recipe loop,
  prepareOverlays ~684-770, processPayload), KonoGpuProcessor.java (FRAGMENT_SHADER, LUT atlas), KonoFilmResponse.java.
- Audit of gaps: docs/NOMO_CAMERA_PARITY_PROGRESS.md. Today the generic loop only runs LUT, tone, grain, dust, leak,
  vignette, Frame, Blend, Water. All other stage types are ignored.

## Do (in priority order)
1. **Prism** (27 cameras, `Value` 1..5) and **Tilt** (36 cameras, `Value` 1..5): find the original implementations
   in the decompile and port them faithfully (same math, same parameter scaling). These are shared stages: one
   implementation each, driven by the stage value.
2. **Barrel** (2.35: v1=0.06,v2=0.0; Pink Translucent: v1=0.015,v2=0.01) and **Anamorphic** (2.35: v1,v2,v3=0.8).
3. **Fisheye** (INS A: v=3,zoom=1.3), **DoubleTilt** (INS A: v1=3,v2=30,light2=0.65), **Color** keyed (INS A).
4. **Bokeh** (Swirly 2), **Blur** (620 B: v=20), **DoubleBlur** (INS 70: v1=5,v2=20,v2a=0.7).
5. **HighlightSuppress** (120 M7: v=10), **AtmosphericHaze** (120 M7: v=5), **Sky** (135 LUNE: +4).
6. **Mixture** (135 M3: ImageNames=[frame], ValueMin 980 / ValueMax 1020) — the frame compositor.
7. **Justify** (135 P: v=5~10) and the 135 P mirror/autorotate flags if the original makes it clear.
8. **Date** stamp (135 B, 135 M, VID 8, …: Value 10) — only if the original look (font/colour/position) is
   recoverable from the decompile or assets; otherwise skip and say so.
9. Name-dispatch cameras: check `Name=Gameboy` (CAM BOY), `Glass` (LF), `Hublot` (WATCH), `XWIDE`. Port only
   single-image helpers that are self-contained. Skip multi-shot layouts (BOOTH1/BOOTH2, Dual, 1234/Order).

Do NOT do: McDonald's/Lunar Rabbits `Txt`/`faddon-box` (art is missing: do not invent art), Rainbow blur/bloom/frames
(missing dependencies), anything that needs new artwork.

## Rules
- Prefer the original math. Where the decompile is unclear, write the closest faithful approximation and mark it
  "approximation" in the report. Never invent a stage that a camera's recipe does not list.
- Respect the original stage order of each camera's filters[] where possible (document if you can't).
- Run on the GPU path when practical (KonoGpuProcessor) — geometry warps (barrel/fisheye/anamorphic) as a separate
  pass is fine. Keep the CPU fallback working. Keep it fast: photos are up to 12 MP; camera sample thumbnails are
  320 px and use the same processPayload path, so effects must scale with image size (express radii in fractions
  of the long edge, like the original).
- Styles whose recipes don't list a stage must render byte-for-byte as before.
- Add JVM unit tests (android/app/src/test/java/com/konocam/app/) for parameter parsing and any pure math.
- Verify: `node scripts/run-android-gradle.mjs :app:compileReleaseJavaWithJavac` and
  `node scripts/run-android-gradle.mjs :app:testReleaseUnitTest` both pass. Do not install to a phone, do not commit,
  do not touch web/ UI code or the camera controller.
- Update the table in docs/NOMO_CAMERA_PARITY_PROGRESS.md.
- Write docs/NOMO_STAGE_PORT_REPORT.md: for every stage type — ported from original (name the decompiled file/class),
  approximated (why), or skipped (why) — plus which cameras change.

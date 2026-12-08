# Clean Print Edges, Faster SD Strip, Landscape Editor - 1.0.6-beta.9

Published on 2026-11-12: https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: d30ba53674d7c88d0b75097aeede3460866c451125f6dd07ac52ded2a086aa87
Size 128668449 bytes. Signed with the existing KONO key; packaged web modules
match source. Public manifest version/hash and GitHub asset size verified.
Stable (1.0.5) is unchanged. Archived in the KONO CAM iCloud folder under
Test APK - Clean Print Edges and Landscape SD Editor - v1.0.6-beta.9.

Code 98. Beta only.

## Transparent PNG edges

- 135 P: new film-strip matte. Everything light (or transparent) outside the
  dark film border is removed, with opacity following darkness so the rough
  film edge stays smooth. Edge pixels use the film's dark color instead of
  colors recovered from the tinted photo (removed the yellow/white fringe).
  Transparent artwork only counts as matte in a 1.5% band at the canvas edge,
  so the photo window can't be reached.
- All computed print mattes (135 P, INS A, 620 B) now run at output resolution
  (capped at 2048 px) instead of 512 px, removing the blocky stepped edges.
- 620 B's slightly warm drop shadow is now kept as a soft translucent shadow
  (shadow tint tolerance 22; the print paper is clearly more tinted).
- Full-size device checks: 135 P border band has 0% leftover white
  (was 2-8%); `p135FullSizePngBordersAreClean` and `printFullSizePngsForReview`.

## Faster SD photo strip

- RAW: one 512 KB header read gives orientation and the embedded preview
  (Sony 1616 x 1080). Android's EXIF reader is no longer run on RAW streams.
- JPEG: uses the embedded MPF preview when present (common on camera JPEGs),
  otherwise decodes at a quarter size instead of half. Not verified on a real
  Sony JPEG (none available); falls back safely.
- Strip previews are ~1280 px (sharp at phone width), loaded about 1.5 screens
  ahead, and cached for 3 days instead of 30 minutes. Cache key `strip-v4`.

## Landscape SD editor

- In landscape the photo now uses the full screen height (about 290 of 390 px
  on a typical phone, up from about 160 px) with the controls in a narrow
  column beside it and Save at the bottom. Header and status are compact.
  Portrait layout is unchanged. CSS only; checked with a mock page at
  844 x 390, not yet on a phone.

## Verification

Web: 34 module regression scripts plus INS 70, GitHub update and bundled
settings checks. Native: 120 unit tests. Emulator: frame audit (3 tests, incl.
full-size 135 P/INS A/620 B), 21 image-processor and 4 preview-session tests
pass. SD speed is not measured on a phone yet.

# SD Editing, Frame Geometry and Clean Cut-outs - 1.0.6-beta.8

Published and verified on 2026-11-12:
https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: db9ff8aee269e0156c4465dee2b07c2fee8424d9f99471f3abac7bf89c161555
Size 128651825 bytes. Signed with the existing KONO key; packaged web modules
match the tested source. The anonymous manifest and APK digest were verified.
Stable (1.0.5) is unchanged. No phone installation performed. Archived in the
KONO CAM iCloud folder under
Test APK - SD Editing and Frame Geometry - v1.0.6-beta.8.

Code 97. Beta only.

## SD card

- Photos list newest first. Sorting uses card **file modification dates**, not
  EXIF capture dates (no RAW is opened just to sort). Directories stay first.
- The photo strip uses a full-width preview (~1600 px). JPEG/PNG decode the
  photo itself; RAW uses the camera's large embedded preview (Sony ARW:
  1616 x 1080) instead of the 160 x 120 EXIF thumbnail that looked blurry.
  Cache key `strip-v3` regenerates old thumbnails. Development still decodes
  real sensor data.
- Editor matches KONO: black surface, KONO typography/accent, primary Save.
- Hold the photo to see the unedited original (decoded RAW for RAW files);
  release returns to the current edit. Quick taps and scrolling do not trigger
  it; holding never saves, imports or changes style.
- Saving later edits works. "Source already imported" is now separate from
  "this draft already saved". Following the gallery-edit convention, a new SD
  edit **replaces the KONO gallery photo in place** (original, capture time,
  favorite and cloud identity kept) and exports a **new Android Photos copy**
  per saved version (`kono-sd-<hash>-rN`); earlier Photos copies stay.
  Each draft has an id, so repeated Save/retry never duplicates records.

## Frames

- McDonald's (49) and Lunar Rabbits (50): developed exactly as before, then the
  finished image is cropped to the photo opening (3567 x 2674 of 4032 x 3024
  on the landscape canvas; orientation-aware). Global frame overrides are not
  cropped. Applies to capture, gallery/SD drafts, samples, previews and
  double exposure.
- 135 P (48), INS A (42) and 620 B (51) follow the photo's orientation: a
  landscape original gets the print/frame artwork turned a quarter instead of a
  portrait crop. Previews/drafts no longer force the portrait artwork canvas.
  INS 70 intentionally stays a portrait print.
- 620 B: the caption was removed from one artwork variant (frame-010,
  "Press. Wait. Believe."); the other five keep theirs. The original artwork
  remains in git history.

## Transparent PNG companions

- 135 P PNGs were broken: cleared pixels were written as opaque black, so the
  white border stayed. Fixed.
- Soft drop shadows around prints are kept as real translucent shadows instead
  of an opaque gray outline.
- A device audit (`KonoFrameAuditInstrumentedTest`) renders every framed camera
  and variant in landscape and portrait, checking orientation, opening fill and
  PNG cut-out, and writes a contact sheet.

## Previews

- Normal camera samples and temporary Preview styles (including SD) develop in
  the displayed order, visible cameras first, and re-prioritize after scrolling.
  Only cameras whose geometry changed (42, 48, 49, 50, 51) refresh samples.

## Verification

Web: 34 module regression scripts plus INS 70, GitHub update and bundled
settings checks. Native: 116 unit tests. Emulator (KONO_Mac_Test): 58 of 60
instrumented tests pass, including all image-processor and frame-audit tests.
The 2 failing tests (performance lifecycle/camera matrix, video record) need a
working camera, which this emulator doesn't have; the video-developer test is
flaky only in the full run and passes alone. Not yet tested on a physical
phone or with a real SD card reader.

# Full Resolution Photos - 1.0.6-beta.18

Published on 2026-11-21: https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: f40eec9e50d563968b817c72cf7e932d8c8ce276ee54cee68dfe245a9e5127f4
Size 128692837 bytes. Signed with the existing KONO key. Public manifest
version/hash verified. Stable (1.0.5) is unchanged. Archived in the KONO CAM
iCloud folder under Test APK - Full Resolution Photos - v1.0.6-beta.18.

Code 107. Beta only.

## Full-resolution photos (new setting, on by default)

Settings > "Full resolution (whole sensor, e.g. 48 MP)". Turned on with this
update for everyone who has not touched it.

- Developed photos use the whole sensor: on the Jelly Star 8000 x 5333 (the
  film 3:2 crop of the 8000 x 6000 sensor), instead of 2800 px (default) or
  4032 px (highest quality). Saved at JPEG quality 100.
- Lifts every size cap: the memory-class cap, the 4032 px cap, the 1200 px cap
  for complex frame layouts, and frame cameras no longer stop at their
  artwork's own size. Native processing never upscales past the capture, so
  phones with smaller sensors simply get their own full size.
- The see-through PNG companion of frame cameras (INS A, 620 B, 135 P...) stays
  at 12 MP (4032 px): a 48 MP PNG would add ~10 s per photo and be huge.
- The camera asks CameraX for its highest still size when the setting is on.
- If a full-resolution develop runs out of memory, the photo is developed again
  at 12 MP and marked `reducedFromFullResolution`; the full-size original is
  kept either way.
- Half-size saving is disabled while full resolution is on.

Tested: emulator instrumented test develops an 8000 x 6000 JPEG to 8000 x 5333
(7.6 s on the emulator, GPU path), 12 MP path unchanged; processor, frame-audit
and orientation tests pass (27). Not yet timed on a real phone.

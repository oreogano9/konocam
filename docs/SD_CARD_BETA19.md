# 12 MP Default and Optional Full Resolution - 1.0.6-beta.19

Published on 2026-11-21: https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: 98163c96a7926fe36609031c554723de898ba687cb3cf6774795304ba43a1fcb
Size 128692857 bytes. Signed with the existing KONO key. Public manifest
version/hash verified. Stable (1.0.5) is unchanged. Archived in the KONO CAM
iCloud folder under Test APK - 12 MP Default and Optional Full Resolution - v1.0.6-beta.19.

Code 108. Beta only.

## 12 MP by default; full resolution is opt-in

Before/after tests on real Jelly Star photos (normal and fully zoomed 70 mm):
48 MP adds only modest detail on sharp 28 mm shots and very little on zoomed,
night or blurry ones, for ~3x the develop time and ~10x the file size.

- "Full resolution (whole sensor, e.g. 48 MP)" is now off unless turned on
  (beta.18 had it on for everyone who had not touched it; they now get 12 MP).
- Normal photos develop at 12 MP (4032 px) on phones with a 256 MB+ memory
  class, e.g. the Jelly Star (was 2800 px). Bitmap pixels are in native memory
  on every supported Android, so the old memory-class caps only stay for very
  small phones: <=128 MB 2200 px, <=192 MB 2800 px.
- Complex frame layouts keep their 1200 px cap unless full resolution is on.

Checked on the Jelly Star (memory class 256 MB): processor and full-resolution
instrumented tests pass (22); 12 MP develop ~0.9 s.

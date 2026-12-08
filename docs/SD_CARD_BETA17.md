# Bigger Ringed Viewfinder and Stable Mac Sync - 1.0.6-beta.17

Published on 2026-11-15: https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: f8a8fd332c2df79d247cb7ec5c29214d75c0539d4c6a332caefe29a187a8f62d
Size 128692069 bytes. Signed with the existing KONO key. Public manifest
version/hash verified. Stable (1.0.5) is unchanged. Archived in the KONO CAM
iCloud folder under Test APK - Bigger Ringed Viewfinder and Stable Mac Sync - v1.0.6-beta.17.

Code 106. Beta only. Pairs with KONO Mac Mods 1.6.

## Bigger viewfinder, cut along its ring

- The small viewfinder on the camera body is back to 2x (beta.13-16: 1.55x).
- It is cut along the eyepiece's own pill-shaped outer ring instead of a
  rectangle, so the real body, its edge rails and texture show around it
  (before, the body-edge rails were hidden and the bezel was chopped flat at
  the body edge).
- It moves inward until the ring sits inside the body-edge rails, and 20 art
  units down so it clears the double-exposure button. Only the body is under
  it; the double-exposure button, frame-counter dial and battery stay on top.
- The live view window moves and scales with it.

## Mac hand-off no longer crashes the app

The phone logged repeated "app not responding" errors on the Mac hand-off
broadcast: the receiver held the broadcast open for a whole batch, which on a
slower phone ran past Android's broadcast limit, and closing that dialog killed
the app. The receiver now returns at once and works on its own thread; results
go to `status-<nonce>.json` as before. KONO Mac Mods 1.6 waits up to 10 min for
a batch import/export.

Also (Mac Mods 1.5): folders adb pushes are made readable for the app, which on
some phones could not open them and imported nothing.

Checked on a Jelly Star: screenshot of the new viewfinder; after the fix, a
Mac download batch imported 11/12 (the 12th was already being downloaded by the
phone) with no "not responding" errors (4 between 13:13 and 13:48 before).

# Gallery Without Black Flashes - 1.0.6-beta.15

Published on 2026-11-15: https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: 84b09c8c1970e20e225944ddd58d8a88b8481f223b5ffa46ac8c2f3f86a79428
Size 128692137 bytes. Signed with the existing KONO key. Public manifest
version/hash verified. Stable (1.0.5) is unchanged. Archived in the KONO CAM
iCloud folder under Test APK - Gallery Without Black Flashes - v1.0.6-beta.15.

Code 104. Beta only.

## Gallery black flashes and the "flung" image (fixed)

Found with screen recordings on the Jelly Star (release build, large gallery
while ~2,600 cloud photos were downloading).

- Swiping to the gallery: when the swipe completed, the camera body snapped
  back to rest first and then the gallery slide started over, so the gallery
  (and viewfinder still) flew across the screen. The slide now continues from
  where the finger left the body.
- Back from a scrolled gallery: the returning gallery lost its scroll box
  (overflow fell back to visible), jumped to the top and re-rendered its first
  rows empty: 2-3 black frames. It now keeps overflow hidden, which keeps the
  scroll position.
- Any gallery refresh (cloud photos arriving, edits) rebuilt every card, so a
  visible gallery flashed placeholders then black. Cards whose photo already
  shows are now reused unchanged; only changed items rebuild. Cards still
  waiting for a thumbnail no longer show the broken-image text.

Before: 7 black runs in 23 switches. After: 0 in 20 (scrolled returns, fast,
slow and quick-back swipes).

Not changed: a cold return (camera idle > 20 s) still shows the dark camera
area for ~0.1-0.3 s while the camera restarts.

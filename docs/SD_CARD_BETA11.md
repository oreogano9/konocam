# Frame Windows, SD Versions, Landscape Strip - 1.0.6-beta.11

Published on 2026-11-12: https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: ca1f56c78408abdfc6a1867567ff17c26592622f798b3529dac77e9f174b4a83
Size 128670173 bytes. Signed with the existing KONO key; packaged web modules
match source. Public manifest version/hash and GitHub asset size verified.
Stable (1.0.5) is unchanged. Archived in the KONO CAM iCloud folder under
Test APK - Frame Windows SD Versions Landscape Strip - v1.0.6-beta.11.

Code 100. Beta only.

## Frame windows (no gaps)

- The photo placement now reads each artwork's real transparent window
  (`transparentWindow`) and covers both it and the recipe opening with a 0.3%
  hidden bleed (`photoPlacement`). 620 B's window was up to 4 px (of 2000)
  larger than its recipe opening, leaving thin gaps.
- McDonald's / Lunar crop to the real window, which is 8-13 px inside the
  recipe opening, so no frame border sliver remains at full resolution.
- Device test `photoFillsTheArtworkWindowWithoutGaps`: INS A, all six 620 B
  frames and McDonald's, landscape and portrait, full size.

## SD saves: every version is its own gallery entry

- Saving a new look of an already imported card photo now adds a new KONO
  gallery entry (`sd-<hash>-v<N>`) instead of replacing the earlier one.
  Retrying the same draft returns the saved entry (no duplicates). Each
  version exports to Photos under its own stable name (`sdExportName`), and
  export targets that exact version (`captureId`).
- Device test `sdVersionsAreSeparateEntriesNewestFirst`.

## Landscape SD photo strip

- Like the gallery: the header becomes a rail on the phone's physical top
  edge (left, or right when turned the other way), photos fill the rest at
  full height and scroll sideways. Folder entries turn 90 degrees anticlockwise
  and stay narrow. Thumbnails prefetch in both directions.

## Known, not caused by these changes

- `KonoGalleryStoreInstrumentedTest.cachedIndexPagesWritesFindsAndDeletesWithoutAFullRescan`
  fails on a clean emulator (index rebuilt twice instead of once). It never
  calls the new code; needs its own look.

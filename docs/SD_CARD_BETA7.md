# SD Photo Choices, Favorites and INS 70 Fit - 1.0.6-beta.7

Published and verified on 2026-11-12:
https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: 29f1e67598e9e9d5880af06a8528f12071eabd8d9bad3054d59ca42f252e892f
The signed APK uses the existing KONO key; packaged web assets match tested
source. GitHub asset size/digest and the anonymous manifest were verified.
Stable is unchanged. No phone installation performed. APK, matching manifest,
sanitized source and notes are archived in the existing KONO CAM iCloud folder
under Test APK - SD Photo Choices and INS 70 Fit - v1.0.6-beta.7.

Code 96. Beta only. The SD editor's Change style list now uses the existing
camera ratings and the same sorting helper as Cameras: rating descending,
then name and stable camera identity. Favorite names show one to three stars.
No new favorite store, settings or cloud format was added.

Each SD browser opening asks whether to show JPEG/PNG (faster), RAW, or Both.
After approving a new folder the same choice appears before its first scan.
Filtering occurs natively before paging and thumbnail requests, so JPEG mode
does not load paired RAW files. Directories remain visible for navigation.
Nothing is imported or developed merely by choosing a format. Back/Close can
cancel the choice, and the next opening asks again.

INS 70's artwork opening is 1831 by 1881 pixels in its 2138 by 2585 canvas,
not exactly square. The old photo placement used the smaller dimension to
place a square, leaving vertical white gaps. It now proportionally covers the
full opening with centered cropping, never stretching. Frame artwork, paper,
output canvas proportions and transparent PNG coverage remain unchanged.
This shared placement applies to capture and gallery/SD development. Old
flattened exports are not rewritten; re-develop from the original to fix them.
Only INS 70 sample identities are invalidated to refresh affected previews.

Ratings refresh when opening the SD browser, not during an active session,
so incoming changes cannot jump the list while choosing. All styles remain
available below favorites. Current-camera selection is unchanged.

All 33 application module regression scripts pass, including favorite order,
star labels, stable session ordering, reopening after ratings change, format
choice before scanning, paging, cancellation and approved-folder handling.
103 native unit tests pass, including JPEG/RAW/PNG format filtering.
All 18 Android image-processor instrumented tests pass in an isolated read-only
emulator session, including checking every opening edge with square, portrait
and landscape source images. INS 70 sizing and targeted-cache tests pass.
Real-phone/card verification remains pending; no phone was connected or changed.

Includes the beta.6 single-column photo strip and slow-read interaction fixes.
RAW opening still performs full development before the editor is ready; an
instant embedded-preview editor has not been added in this release.

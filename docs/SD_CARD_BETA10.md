# SD Editor Fit, Rotation, Overlays and Back - 1.0.6-beta.10

Published on 2026-11-12: https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: 7df586348160c20e9fa0b9c18dbbd7a26b17b2fcdc1ae5ea35673fa7d24b8897
Size 128669725 bytes. Signed with the existing KONO key; packaged web modules
match source. Public manifest version/hash and GitHub asset size verified.
Stable (1.0.5) is unchanged. Archived in the KONO CAM iCloud folder under
Test APK - SD Editor Fit Overlays and Back - v1.0.6-beta.10.

Code 99. Beta only.

## SD editor

- Fits the screen: the photo takes only the space left after header, status
  and controls, so controls are always visible without scrolling (portrait).
  Landscape keeps the full-height photo with a side column.
- Rotation: when SD photos open from the camera page (card watcher), the
  gallery opens underneath first so the screen rotates like the gallery.
  Requires gallery rotation to be enabled in Settings.
- Overlay choice: new Overlay button (Camera default / None / any frame),
  using the gallery frame picker. Choosing one re-develops the current look.
  Starts from the camera's current overlay choice.
- Android Back: editor -> photo strip -> parent folder -> close SD photos;
  also closes the overlay picker.
- Preview styles: the SD editor stays visible until the style strip is
  ready, so the camera page no longer flashes in between.

## Cameras

- Minilux (camera-37): default exposure +0.15 (slight lift). User-set
  exposure still wins. Only Minilux samples refresh. Minilux GR unchanged.

## Verification

Web: 34 module regression scripts (new overlay/Back/preview hand-off tests)
plus INS 70, GitHub update and bundled settings checks. Layout checked with a
mock page at 390 x 844 and 844 x 390. No native changes since beta.9.
Not yet tested on a phone.

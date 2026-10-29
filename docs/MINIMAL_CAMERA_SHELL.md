# Minimal Physical Camera Shell

Beta 51 introduces the approved compact-camera-back artwork, with a tiny live
eyepiece, film label inserts, white/red flash indicator, and camera-switch icon.
Original generated PNG resolution is retained; no JPEG conversion.

Existing native preview resync, shutter, flash, facing and zoom handlers remain.
The large blank body is the invisible on-screen shutter target. The film window
cycles zoom. Rainbow uses its dedicated film insert; other cameras select one
of the cyan/magenta/yellow inserts deterministically. These labels are artwork,
not actual film ISO or exposure metadata.

The shell uses the app's stable portrait coordinate space, with landscape art
rotated clockwise. Square and panoramic previews fit within the eyepiece.
The existing full-screen mode is unchanged. Settings can disable Minimal
physical camera shell to return to the previous adaptive shell.

Device visual verification remains necessary for generated asset alignment and
native compositing. No changes to photo processing or capture quality.

## Beta 52 corrections

- Initialize shell after app state is ready rather than from an early load event.
- Exempt shell artwork from native-camera image hiding.
- Accept small eyepiece preview rectangles instead of falling back to full-screen.
- Keep shooting screen brightness at maximum. Android brightness is window-wide;
  ambient light changes only artwork brightness, never exposure or live-feed pixels.
- Light sensor runs only while foreground shooting brightness is requested;
  missing light sensors retain the moderate fixed artwork brightness fallback.
- Rightward swipe at the start of landscape gallery returns to camera, including
  swipes started on photo cards. Normal scrolling away from the edge remains.
- `node scripts/test-minimal-shell.mjs` exercises swipe and initialization rules.
- Physical phone validation was explicitly deferred at the user's request.
# Beta 53 - Larger Eyepiece

The minimal shell eyepiece and live-preview aperture are enlarged by 4/3 to
match the supplied larger-window reference. A clipped copy of the original
PNG scales only the eyepiece, preserving the camera body and existing controls.
Preview aspect-ratio fitting remains unchanged for square and panoramic stocks.
No image-processing or full-screen-preview changes. Physical phone verification
is pending; this release is published to AWS without installing on a phone.
# Beta 55 - Compact Gallery Controls

Gallery photo-count text is hidden. Camera and Settings use white inline SVG
icons with accessible labels and 44px minimum targets. Import is under
Settings > Gallery. Cloud status uses accent-colored upload/download arrows,
progress numbers, and a floppy-disk APK-update icon; idle status is hidden.
Errors and paused-state details remain accessible as indicator labels/tooltips
and in Settings. No change to transfer scheduling or gallery data.

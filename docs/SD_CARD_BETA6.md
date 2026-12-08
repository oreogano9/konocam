# SD Browser Responsiveness and Photo Strip - 1.0.6-beta.6

Code 95. Beta only. Keeps existing photos, settings and import history.

Published and verified on 2026-11-12:
https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: 8c60844e986ec48043f454a358d41b70fad71d4bbdac8e50b9f758af8c88c3db
Signed with the existing KONO key. Packaged sources match the tested versions;
GitHub assets and anonymous update manifest were verified. Stable is unchanged.
APK, manifest, sanitized source and notes are archived in the existing KONO CAM
iCloud folder under Test APK - Responsive SD Photo Strip - v1.0.6-beta.6.

## Interaction Fix

A regression test reproduced an SD read remaining unresolved while Close was
silently ignored. The old busy guard intercepted navigation and made the
entire header inert. A hold-menu selection also left the menu covering the
loading screen until the full read finished.

Back and Close now remain usable during reads/development. Cancelling invalidates
that UI operation; late completion/error cannot reopen its editor, alter a newer
operation's controls or change the current status. A Save already submitted to
native storage may still finish after closing; closing does not undo a saved
gallery item. The hold menu hides immediately when its action starts.

## Data Path

- Thumbnail IO no longer shares the normal gallery queue or the selected-photo
  read queue. Slow previews cannot hold up opening a photo or normal gallery
  operations. SD maps are concurrency-safe and read-hash validation is separate
  from immutable listed-entry metadata.
- RAW thumbnails use embedded EXIF previews instead of provider loadThumbnail,
  which can unexpectedly invoke expensive full RAW development. Unsupported
  embedded previews may remain blank; full-quality opening is unchanged.
- Full photo bytes are cached in app-private temporary files and passed as file
  URLs rather than a large base64 Capacitor message. The WebView fetches the
  actual bytes; it does not promote a thumbnail to the source. Temporary source
  copies older than 30 minutes are cleaned during the next source preparation.
- Final developing, source-resolution choices, camera effects and export
  quality are unchanged. Duplicate import receipts remain intact.

## Layout

One vertical column of full-width photos, proportional height, small gaps,
no visible filenames and no bounding cards. Folder names and navigation remain;
photo filenames are still accessible labels. Old thumbnail-cache identities
were invalidated for the larger strip.

## Verification

Regression coverage includes a never-returning read, Close/Back during IO,
immediate hold-menu dismissal, late completion while another read is pending,
file-URL transport, preserved import/export retries, and strip CSS geometry.
All 33 application module scripts pass. Native Java compilation and 102 unit
tests pass. Signed release and packaged-asset validation also passed.
No phone is visible to ADB, so the exact reader/provider behavior
reported by the user remains unverified on hardware.

## Phone Test

1. Update to beta.6, open the SD browser and scroll the single photo strip.
2. Hold a photo and select Edit with current camera. The menu should disappear
   immediately; Back/Close must work even while opening/developing.
3. Reopen, develop one photo and Save. Confirm it in KONO and Android Photos.
   If it still locks up, obtain a live phone trace before assuming another cause.

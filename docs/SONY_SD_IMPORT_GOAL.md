# Sony a6400 SD Card Import

Latest: beta.7/code96 adds the JPEG/PNG vs RAW vs Both choice before card
scanning and favorite-first editor styles, and fixes INS 70's vertical gaps.
Published/verified on GitHub beta on 2026-11-12. 103 native tests, 33 app scripts
and 18 Android image-processor instrumented tests pass. See
[SD_CARD_BETA7.md](SD_CARD_BETA7.md). Phone/card verification is still pending.

Latest follow-up: beta.6/code95 fixes blocked Back/Close during slow reads,
dismisses the hold menu immediately, isolates thumbnail IO, uses local-file
source transport and displays a one-column borderless strip. Published to
GitHub beta on 2026-11-12. See [SD_CARD_BETA6.md](SD_CARD_BETA6.md). The beta.5
implementation record below is retained as history; real-card testing remains
pending because no phone is visible to ADB.

Status: implemented and published to GitHub beta as 1.0.6-beta.5/code94.
102 native unit tests and 33 application regression scripts pass; real-card
hardware verification remains pending. Added 2026-10-05. Updated 2026-11-12.

Release: https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: 00dc40018ef569cfc0374ba2af918299c10514588f5a6d3be3e45ccf9c1bb5e6
Signed with the existing KONO key. The publisher verified the uploaded APK size
and GitHub SHA-256 digest. Stable remains 1.0.5. No phone installation performed.
Archived APK, manifest, sanitized source and notes in the existing KONO CAM
iCloud project, under Test APK - SD Card Browser and Import History - v1.0.6-beta.5.
The archived APK matches the release manifest hash; no signing keys were copied.

## Implementation Handoff, 2026-11-12

- Native mounted-volume/approved-tree status and a foreground-only four-second
  watcher open the browser after insertion/availability. First use or a different
  card asks for read-only Android folder permission. Capture/video/viewer/style
  browser/settings activity defers automatic opening. Permission cancellation
  does not repeatedly prompt while that connection remains unchanged.
- RAW/JPEG/PNG from Sony or other sources are supported by the browser. Existing
  64 MB/decoder limits remain. Card sources are never written or deleted.
- SHA-256 of original bytes (before RAW decoding) identifies imports across
  renames and reconnections. A deterministic captureId in the atomic gallery
  record covers a crash before the persistent receipt is committed. The local
  receipt persists even if the developed gallery record is later deleted.
- Explicit Save uses the existing native gallery writer; Photos export reuses
  duplicate-safe synced-file export with a content-addressed filename. PNG MIME
  handling was generalized in that helper for transparent companions. An
  incomplete Photos export can be retried after reopening without another KONO
  record. Imported photos can still be previewed, but further saved edits use
  their normal KONO gallery entry rather than duplicate import.
- Verified: 102 native unit tests (including SD formats/content identity),
  native Java compilation, all 33 application module regression scripts,
  GitHub updater/publisher tests, app.js syntax and diff whitespace.

The earlier Context Mode Node runtime blocker is resolved (Node 26.13.1).
GitHub beta was confirmed at 1.0.6-beta.4/code93 before versioning this release
as 1.0.6-beta.5/code94. Only beta was published; stable stays unchanged. No phone
is visible to ADB, so there is no physical card test or phone installation in
this pass. Publication used scripts/publish-github-update.mjs after signed
build and packaged-source verification.

## Current Request

Sony a6400 cards are the main use case, not a restriction: other supported
photographs are welcome. Automatically open the card-photo browser when the
approved card becomes available; do not silently develop/import every file.
Developed photos belong in the normal KONO gallery and Android Photos, using
the existing save/export route. Never change card originals.

Persist successful imports across app exits, card reconnections and renames.
Use a stable content identity rather than filenames or document URIs alone.
Do not mark an unfinished operation as imported; retain Photos-export retry
state so retrying does not create another KONO gallery record. Browsing and
temporary style previews are not imports. Decide whether JPEG/RAW companions
are shown together without incorrectly treating different source bytes as a
duplicate.

## Source Inspection, 2026-11-12

- `KonoSdPhotos.java` reads the user-approved Storage Access Framework tree,
  lists folders and RAW/JPEG files in batches of 100, and generates thumbnails.
  It currently excludes PNG and has no durable import ledger.
- `KonoNativeBridgePlugin.java` exposes manual folder selection and retains
  read-only URI permission. No card-mount/USB-attachment detection was found
  in the inspected native source.
- `web/sdCardBrowser.js` provides browsing and developing. Its saved-item state
  prevents duplicate retry only within the current edit, not across sessions.
- `web/app.js` already writes developed results to the normal KONO gallery and
  attempts Android Photos export, retaining the local record if export fails.
- The physical connection type, filesystem, mounted volume, reader identity
  and actual device behavior are NOT verified yet. ADB inspection was blocked:
  the local Context Mode hook requires Node >=24.15.0 but runs 24.6.0; the
  sandbox also prevents starting the ADB server. No device changes/build made.

## Next Hardware Checks

Confirm wireless ADB authorization and inspect USB host/reader devices, Android
storage volumes and document-provider roots while the card is connected. Check
whether it is mass storage through a USB-C/OTG reader, an internal removable
volume, or a camera connection exposing PTP/MTP; do not assume these paths are
interchangeable. Compare connected/disconnected states and verify read-only
listing and persisted permission without altering card data. Record filesystem
and representative folder/file counts, without copying photo contents or
publishing private filenames.

Official permission reference:
https://developer.android.com/training/data-storage/shared/documents-files

## Original Import Requirements

Detect a mounted SD card/card reader containing Sony a6400 photographs, with
Android storage access granted by the user. Let the user choose an inclusive
capture-date/time range before importing. Start with JPEGs; ignore paired ARW
files unless RAW support is explicitly enabled in a later pass.

Use EXIF capture time where available, document timezone handling, and disclose
fallback to file modification time. Persist an import ledger and stable content
identity so reconnects, renames, and repeated scans do not import duplicates.
Imports should be resumable, show progress, tolerate card removal, and never
modify or delete source files. Apply the selected KONO import processing route.

Verify on a real Sony card: RAW+JPEG pairs, repeated insertion, overlapping date
ranges, cancellation/restart, card removal mid-copy, and identically named files
with different contents. Android may require the storage picker on first use;
automatic detection must not be confused with automatic permission access.

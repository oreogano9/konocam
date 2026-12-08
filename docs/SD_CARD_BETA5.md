# SD / USB Card Browser - 1.0.6-beta.5

Version code 94. Beta only; stable is unchanged.

## Included

- Automatically open the SD-photo browser when a mounted removable card becomes
  available while KONO is foregrounded. Capture, video, settings and other
  editing/browsing screens defer opening until safe. A background app does not
  launch itself over another app; detection resumes when KONO returns.
- First use requests Android's read-only folder permission. Select the photo
  directory (for example DCIM), not a restricted volume root. A new card or
  revoked permission may require approval again. Cancelling does not repeatedly
  prompt for the same connection.
- Browse RAW/JPEG/PNG, including non-Sony photos. Supported RAW decoding and
  the existing 64 MB input limit still apply. Card originals remain unchanged.
- Save developed results to KONO and Android Photos, including transparent PNG
  companions for supported frames. Saved capture dates/order are preserved.
- Content-based import receipts persist across exits, renames and reconnections.
  Duplicate source bytes cannot create another import. JPEG/RAW pairs have
  different bytes and remain separate sources. Edit an existing KONO photo for
  another saved look; card-style previews do not import anything.
- A completed KONO save survives a Photos-export failure. Reopen the original
  card photo to retry Photos export without creating another KONO item or
  duplicate completed phone-gallery export. Receipts remain after gallery
  deletion to avoid silently reimporting deleted work.

## Verification

102 native unit tests, Java compilation, 33 application module regression
scripts, GitHub update/publisher checks, JavaScript syntax and whitespace checks
passed. The release build is signed with the existing KONO key, and packaged
SD-browser/watcher/app code matches the tested source.

No phone is connected to ADB during delivery. Real reader/filesystem mount
behavior, Android picker permissions and actual card removal during processing
remain hardware tests; do not describe them as verified.

## Phone Test

1. Enable beta updates and install 1.0.6-beta.5. Keep KONO open and connect the
   card reader. Approve its photo directory when Android asks.
2. Open a JPEG or supported RAW/PNG, develop with a camera style and Save.
   Confirm it appears in KONO and the phone gallery.
3. Reconnect the card, reopen that same source and verify it is already imported.
   Capture a normal phone photo afterward to check the camera still works.

The original time-range/batch-import goal is not included in this incremental
browser release. Files are imported only on explicit Save, not all at insertion.

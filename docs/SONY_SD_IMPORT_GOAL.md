# Sony a6400 SD Card Import

Status: requested, not implemented. Added 2026-10-05.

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

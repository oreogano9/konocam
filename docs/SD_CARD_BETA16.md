# Mac Cloud Downloads - 1.0.6-beta.16

Published on 2026-11-15: https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: ca20c70048fd2b2a8439a7c3f40bb7338a5ae7ed9651a1ea4f3d7ff9b2d2abe0
Size 128692133 bytes. Signed with the existing KONO key. Public manifest
version/hash verified. Stable (1.0.5) is unchanged. Archived in the KONO CAM
iCloud folder under Test APK - Mac Cloud Downloads - v1.0.6-beta.16.

Code 105. Beta only. Pairs with KONO Mac Mods 1.3.

## Mac downloads the cloud backlog for the phone (new)

KONO Mac Mods 1.3 cloud stage now also works the download direction. Over USB:

1. The app writes `MacHandoff/inventory.json` (op=inventory): which shared
   photos it already holds (by cloud ETag), plus queued/deleted ids to skip.
2. The Mac lists `_shared/photos/` and `_deleted/`, downloads each missing
   photo's manifest and revision (6 in parallel), checks every SHA-256, and
   pushes batches of 12 to `MacHandoff/incoming/<id>/`.
3. The app (op=import) repeats every check its own download makes (ids,
   revision paths, transparent asset, shared start date, local edits/deletes,
   hashes), then commits through the same code as its own downloads
   (`importCloudPhoto`, split out of `pullGallery`). A transfer claim stops it
   racing the phone's own downloader.

Also: each hand-off reply goes to its own `status-<nonce>.json`, and export
no longer clears the incoming folder.

Tested on the Jelly Star: 12/12 imported in one batch (~108 s, about 5x the
phone's own download rate at the time), 441 were missing.

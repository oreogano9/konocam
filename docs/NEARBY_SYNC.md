# Nearby phone sync - Beta 83 / code 86

The user subsequently requested AWS publication, authorizing a signed Android build.

## Pairing and automatic reconnection

Nearby phone sync lives beside cloud-sync settings. Connect both phones to one Wi-Fi
network, or enable Android's normal hotspot and connect the other phone. Keep both
KONO apps open with matching saved AWS access/secret keys, bucket and gallery prefix.
Host on one phone, enter its six-digit code on the second and connect. The code is
stored privately on each device; it is not a synced setting. HMAC-SHA256 derives
the transport key from the saved AWS secret, scope and code; the six digits are
not a standalone encryption password. Credentials never travel over the local link.
Use Pause nearby sync to stop the listener/client. QR pairing is not implemented.

Wi-Fi callbacks, service discovery, gallery writes and resume trigger a check.
The client binds its socket to Wi-Fi and falls back to the current hotspot gateway
when the saved host address fails. A ten-second check remains as recovery, not the
only trigger. Paired foreground peers use a cancellable change wait to notice new
photos promptly. Android background/closed-app syncing is not implemented.

## Shared transfer behavior

- Nearby counters are included in the existing cloud status response and gallery
  upload/download arrows, including when cloud backup is disabled. APK indicators
  remain unchanged. Idle local sync has no gallery indicator.
- Cloud and nearby incoming transfers reserve photo IDs through the same store;
  they do not concurrently download and replace the same record. Local delivery
  never clears the independent AWS backup queue or reports a cloud receipt.
- Only photos captured in the last rolling seven days are transferred. Older local
  photos are not removed. Favorites and deletion markers still merge. The upload
  staging/commit endpoints also reject photos outside this window.
- Missing/newer jobs use a combined oldest-first incoming/outgoing queue, while
  galleries display newest first using capture timestamps and stable IDs.
- Protocol v4 reuses an encrypted connection for the session, supports 1 MiB chunks,
  and fsyncs completed staged assets before commit. Legacy peers keep 256 KiB chunks
  and single-request connections. Both phones must upgrade to Beta83 for the
  seven-day restriction; an older peer is rejected before normal transfers.
- File hashes are stored atomically in app-private `NearbyPhotoIndex.json`, keyed by
  file path and validated against size/mtime. The initial scan saves checkpoints
  between pages. Restart reuses unchanged hashes; edits rehash only changed files,
  and deleted paths are pruned. Corrupt cache data rebuilds, never trusts bad hashes.
- Unchanged paired galleries exchange a small generation/session probe instead of
  rebuilding or transferring complete manifests. Host restart invalidates the
  baseline; writes, favorites and new deletion markers advance it.
- Revision tie-breaks use stable IDs, dates and asset hashes, not downloaded filenames
  or metadata defaults. This avoids AWS/local naming changes causing resend loops.
- Active preparation/transfers keep the foreground app screen awake, but pause on
  capture/backgrounding. Completed local imports use the normal Gallery and Photos
  routes and queue eligible AWS backup. Photo quality is unchanged.

## Data and safety

- AES-256-GCM encrypted requests/responses with random per-message nonces. No
  unauthenticated HTTP endpoints or public photo paths.
- Completed photos only: processed files, originals, thumbnails, optional transparent
  companions and saved recipes. Videos, GIFs and unfinished captures are excluded.
- Transfers resume at chunk boundaries; validate full SHA-256 before metadata commit.
  App-private staging survives interruption. Each file is limited to 80 MiB.
- Preserve IDs; merge edits by saved revision with a deterministic hash tie-break.
  Favorites use existing timestamp/device-ID merging. Deletion records prevent
  deleted photos from returning and propagate to the existing cloud deletion queue.
- Local imports reuse Gallery storage, enqueue normal eligible AWS backup, and export
  to Photos. Existing AWS historical-date eligibility remains unchanged. Unchanged
  local photos are not recopied each poll; cloud deduplication is not newly optimized.
- Pause network activity on backgrounding or capture, and restore foreground sessions.
  Defer UI refresh while capturing, navigating or viewing a photo.

## Shared ordering

New captures persist the CameraX capture-start wall-clock timestamp as `capturedAt`,
`createdAt` and `orderAt`, before processing finishes. JPEGs and PNG companions have
UTC EXIF DateTimeOriginal, offset and millisecond tags. The durable journal retains
the timestamp for recovery; original pixels are not recompressed for metadata.
Imports use original EXIF dates when available, otherwise the known import time.
Edits retain the original capture date. Unknown historical capture times cannot be
reconstructed exactly, and capture-start is not a hardware sensor-clock measurement.

Carry dates through local descriptors and AWS manifests. Native and web galleries
sort descending by `capturedAt`, falling back to `orderAt`/`createdAt`, then ascending
by stable ID. Downloads and edits do
not assign a new ordering timestamp. This makes the same records sort identically;
it cannot reconstruct a lost original date or correct inaccurate device clocks.
AWS uploads/downloads also use oldest-first capture ordering. Changed cloud
manifests are fetched once for ordering, cached by cloud scope/ETag across capture
interruptions, then reused during download. AWS's existing
date eligibility is unchanged; the seven-day limit is nearby-only. Older galleries
may contain different unsynced records even when shared records have identical order.

## Zoom feedback

Zoom changes and camera/app wake announce the current 28/35/50 mm level with one,
two or three 65 ms maximum-amplitude pulses, spaced 170 ms apart. The existing zoom
haptics preference remains respected. Wake waits for camera readiness and ignores
duplicate resume callbacks; hidden/capture states cancel pulses. The old standalone
power-on tick is replaced, not added to the zoom count.

## Verification still required

JavaScript settings/ordering tests and native source safety guards are included.
Application regression scripts and native unit tests cover actual
AES-GCM roundtrips, wrong-key/corruption rejection, 1 MiB lossless chunks, stable
content revisions, cache stamp restoration, shared transfer reservations and
local/cloud gallery indicators. Source guards cover lifecycle and protocol wiring;
they do not replace an end-to-end two-phone test.
Beta83 device checks remain outstanding because no phone is connected. Real-device
instrumentation covers JPEG/PNG EXIF roundtrips, unchanged decoded pixels, preserved
PNG alpha, edit dates and journal recovery. Compilation is not device execution.
Test both phones: hotspot/home Wi-Fi routing, discovery,
pairing failures, interruption/resume, large galleries, simultaneous AWS work,
edit/favorite/delete conflicts, Photos exports, restart, and identical final ordering.
The full-screen double-exposure button is hidden; compact mode retains it.

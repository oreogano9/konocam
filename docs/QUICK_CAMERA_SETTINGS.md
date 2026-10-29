# Quick Camera Settings - Beta 1.0.6-beta.2

Release candidate: 1.0.6-beta.2 (91), 2026-10-19. User requested publication to
GitHub Beta. Stable 1.0.5 (89) must remain unchanged. No phone installation is
requested for this release.

## Panel and Controls

The fourth shooting gesture (left with phone upright; down in camera-relative
coordinates) opens a translucent modal over the live camera preview. It works
from compact and expanded shooting. Opening temporarily expands the preview;
closing restores the user's existing compact/full-screen preference. The panel
does not stop/restart the camera or switch to Gallery. Close with X, Back, or a
reverse swipe. Square tiles have white icons, short captions and accent active
states; Video is marked unavailable and deliberately does nothing.

Six tiles: Exposure, Flash, Zoom range, Out of focus, Low-light grain, Video.
Portrait is 2 columns by 3 rows; landscape is 3 columns by 2 rows, sized to the
rotated content area (including the portrait-locked Android WebView). On smaller
screens the grid can scroll rather than overlap controls. Flash reuses the
camera-body native toggle, updates both indicators, and rolls back its state if
the native request fails. Repeated tile taps are ignored while its action is
pending. Video remains a no-op.

- Exposure cycles Shadow priority -> Normal EV -> Highlight priority -> Shadow.
  Normal restores auto exposure. Shadow selects broad darker preview regions
  with +0.7 EV; Highlight retains broad brighter-region metering with -0.7 EV.
  Actual compensation is clamped to the device's supported range. The regular
  Settings selector uses the same value. Old highlight-on preferences migrate.
- Maximum zoom cycles 50 mm / 70 mm. Existing 28/35/50 steps remain; optional
  70 mm is a 2.5x digital crop and has four haptic pulses. Disabling the range
  while at 70 returns to 50. Default maximum remains 50.
- Out of focus uses the existing long-press lens-position lock and saved
  closest/far distance for every still capture. It runs after quality rebinding
  and waits the same 100 ms. Native capture resets focus on success/error.
  Fixed-focus/unsupported lenses reject instead of silently saving an ordinary
  shot. A subject at the forced focus distance may still be sharp.
- Low-light grain adds artificial grain as source-image mean brightness falls.
  Off by default: old recipes and all ordinary images remain unchanged. This is
  image-darkness-driven, not ISO/shutter-based night detection. Approx. 48x48
  samples are measured before artwork/frame insertion, so borders do not bias
  the estimate. Mid-bright/bright means >=0.45 keep baseline grain; the increase
  eases in toward mean 0.05, bounded at base * 1.8 + 2 (0-10 grain UI units).
  Existing grain textures remain unchanged; the extra grain is procedural.
  Original Rainbow keeps its protected original rendering route.

## Capture Quality and Softness

Regular Settings > Shooting has Higher quality at 50/70 mm, not a quick tile.
Off by default. When enabled, 50/70 request the existing maximum-quality capture
path (highest available resolution, JPEG quality 100 instead of 96). 28/35 keep
normal capture unless the global Highest capture quality toggle is enabled.
Maximum capture quality overrides half-size processing for that shot, subject
to existing safe processing caps. It cannot recover optical detail lost to
digital crop, and quality rebinding/capture may be slower.

Focus softness remains a separate opt-in processed effect, before grain and
artwork: 28 mm 0.03%, 35 mm 0.05%, 50/70 mm 0.07% of long edge. Native queued
recipes retain the exact amount; old amount-less recipes retain 0.06%.
Generic samples use 28 mm softness so changing shooting zoom doesn't regenerate
the entire sample cache. Dark-grain toggle participates in sample recipe keys
only when enabled. Temporary edits and queued captures preserve their flag.

All real preferences persist locally and are included in existing timestamped
settings sync. There is no persisted Video state or recording action.

## Timestamp Audit

Native still capture records `System.currentTimeMillis()` at CameraX
`onCaptureStarted`. This is a millisecond-resolution wall-clock callback time,
not proof of sub-millisecond sensor exposure timing or a corrected phone clock.

- Pending originals retain `capturedAt` separately from processing time and
  recover it after restart. Deferred development passes that timestamp to the
  Gallery writer and Photos exporter.
- The writer stores `createdAt`, `capturedAt`, and `orderAt` from capture time;
  saves original and finished JPEG/PNG EXIF DateTimeOriginal, DateTimeDigitized,
  DateTime, all three subsecond tags, and all three +00:00 offset tags.
- Dates are intentionally UTC with explicit offsets, not local wall time
  mislabeled as UTC. Timestamp-aware viewers can display local time. Viewers
  ignoring offsets may show the UTC clock hour instead.
- Editing preserves the previous capture timestamp. MediaStore DATE_TAKEN is
  set to capture time for normal capture and exported synced images. RAW
  originals are not EXIF-rewritten. Imports use their original date if present,
  otherwise the import-time fallback.
- Existing instrumentation test captureTimestampSurvivesJpegPngAndEditing
  verifies JPEG, PNG, originals, milliseconds, UTC offset, and editing retention.

No timestamp rewrite was needed for the audited normal capture path. No phone
was connected for a fresh file audit. Device round-trip, gallery ordering,
preview compositing, metering behavior and physical defocus remain to verify.

## Verification

55 runnable JS suites and 94 native unit tests passed. Android instrumentation
sources compile, but were not run on a phone. Five obsolete baseline UI harness
failures and the device/performance runners remain excluded from the JS batch.
Native checks required regenerating incomplete Groovy script, derived transform,
and test-worker caches; old cache folders were preserved recoverably under
`/private/tmp/kono-gradle-*-cache-20261019`. No application sources or signing
material were removed. The APK is signed with the existing release key, archived
with sanitized source in iCloud, and published only to GitHub Beta.

Targeted JS tests cover four gesture directions across orientations, popup
controls, placeholder Video, persistence/migration, zoom limits, all four
haptic counts, quality policy precedence, recipe snapshots, and native defocus
after rebinding. Pure native tests cover shadow-cell selection, softness radii,
and bounded dark-grain strength. Do not substitute those for device checks.

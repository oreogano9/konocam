# Settings cloud sync checkpoint (2026-10-04)

## Beta 29: live application

Incoming changed keys now invoke `konoSettingsSyncApply` instead of reloading
the WebView. Existing capture/save safety checks defer application while busy.
Theme/accent and settings controls update in place; gallery changes refresh
layout; selected camera/effect changes use the existing camera selection and
effect control paths. Camera/preview updates do not close the app. Explicit
removals sync, but untouched zero-time null records no longer erase choices.

Sync regressions, live-hook smoke checks, Android unit tests, signed release
build, and USB installation/launch passed. Two-phone live behavior still needs
the user test; these checks do not prove seamless behavior for every preference.

## Implemented

- `KonoSettingsSyncPlugin` retains atomic USB exchange files and uses a serial
  worker for AWS networking; UI-thread disk/network work is avoided.
- Existing encrypted AWS credentials are reused, never included in snapshots.
- S3 records live below the configured prefix at
  `_settings/devices/<installation-uuid>.json`.
- Every installation owns its object, avoiding concurrent whole-document writes
  between phones. Incoming preferences merge by timestamp, then device ID.
- Both Java and JavaScript restrict preference keys; gallery, permission state,
  diagnostics and credentials are excluded.
- Local changes trigger exchange on the next foreground poll. Unchanged cloud
  snapshots are polled at most every 30 seconds. Offline changes remain journaled.
- Hidden JS polling performs no native I/O. S3 settings requests also reject
  background mode and participate in existing connection cancellation.
- Device identity returns before network work so local change journaling can
  start immediately. Camera startup has the existing two-second upper wait bound.
- Incoming changes reload only when the capture-safe application hook permits it.
- AWS response dates provide bounded clock-offset correction for subsequent
  preference revisions. Malformed JSON records do not block valid device records.

## Verification and limitations

The JS regression suite covers revision ordering, deferred application,
unchanged values, hidden polling and preservation of pending changes. Android
unit tests and compilation passed after the allowlist and startup changes.
Clock-correction and malformed-record additions require final build validation.

Real AWS round-trip, two-phone races, boot application and offline recovery have
not yet been validated. No phone was connected at this checkpoint. This is not
release evidence and must not be described as fully verified cloud parity.

Remaining audit: verify coverage of every user-adjustable persistent setting,
clock skew across devices, malformed remote snapshots, lifecycle cancellation,
and packaging the current web sources before release. Existing revisions made
before server-time correction still reflect device clocks; extreme skew also
affects AWS request signing and needs explicit failure/recovery testing.

Do not publish an APK merely because compilation passes. Use isolated debug
storage for tests, preserve production photos/settings, then publish a verified
signed release and archive it in the curated iCloud app folder.
# Effect persistence coverage checkpoint

Startup now consumes the first snapshot exchange response immediately, rather
than discarding it and waiting for a subsequent poll. A simulated native-plugin
regression verifies that the first cloud response is applied before
startSettingsSync resolves, without reloading before app initialization.
The camera startup timeout remains two seconds: slow/offline cloud requests do
not block shooting indefinitely, and late responses use the existing capture-safe
reload path. Real AWS boot timing and two-phone verification remain required.

Manual effect controls now save per-camera overrides under
`kono-camera-effect-overrides`. Camera selection/startup and gallery preset recipe
construction restore validated values; reset clears the selected camera override.
Both JavaScript and native AWS allowlists include this preference. Script tests
cover restoration, camera isolation, out-of-range rejection, corrupt JSON, and
allowlist inclusion. Device restart and two-phone roundtrip remain unverified.
New edits use independent `kono-camera-effects:<camera-filename>` preferences,
with individual revisions, so edits to different cameras do not overwrite each
other's records. Both JS and native allowlists restrict filenames to 1..80 ASCII
letters, digits, underscores, or hyphens. Existing combined-map values remain
readable until that camera receives a new-style record. Reset writes an empty
record to prevent stale legacy values from reappearing. Concurrent edits to the
same camera still intentionally use newest-camera-record wins.

Regression tests cover dynamic incoming records, malformed-key rejection,
per-camera isolation, legacy fallback, and reset markers. Device/cloud roundtrip
verification for the new records is still outstanding.

## Live verification (2026-10-04)

- USB phone JELLYS0000015609 exposes its settings-only outgoing snapshot.
- Its production installation has an AWS device record: all 22 permitted
  entries matched the USB snapshot exactly. One extra legacy key was excluded.
- Only one device record exists in this prefix; this is upload evidence, not
  proof of two-phone convergence or boot restoration.
- Fixed untouched preferences being emitted as zero-time deletion records.
  Existing zero-time null records are removed locally and ignored on receipt;
  explicit timestamped removals remain synced. Regression tests passed.
- This last fix is source-only, not yet installed or published. Next tests:
  observe a user accent change reaching AWS, then restore it on a second phone,
  and test independent edits and offline/boot recovery while preserving data.

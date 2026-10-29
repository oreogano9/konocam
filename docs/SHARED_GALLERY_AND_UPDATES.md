# Shared Gallery And Android Updates

## Release 1.0.5-film-beta.19 (22)

Update availability is filtered against the installed version in native code
and the UI. Launch clears stale cached flags, preventing the just-installed
release from being offered again before the next network check.

Gallery sync now shows the number of cloud records checked, the active transfer
(Photo, Original, or Thumbnail), and file download percentage when S3 provides
its size. Unknown-size downloads show transferred MB instead. The count includes
already-synced records: it describes the sync pass, not only newly downloaded photos.
Progress updates are throttled to twice per second. Checks for APK updates run
before gallery downloads so a large gallery does not delay new update discovery.

Only photos created on or after 3 October 2026, midnight Europe/Rome
(2026-10-02T22:00:00Z), participate. Older local photos remain local.
Processing previews are not uploaded until development finishes.

Phones must enable Cloud Sync and use the same bucket, region, and prefix.
Default: `konrad-photo-portfolio-082237395700-eu-west-3-an`, `eu-west-3`,
`albums/KONO CAM/`. Credentials stay in Android Keystore-backed storage.
Credentials are not bundled in the APK.

Sync runs only with the app visibly in gallery mode. New photos, edited
results, originals, thumbnails, and recipes are downloaded into app storage.
Shared-gallery metadata is polled about every 30 seconds while in gallery.
Pending local edits are not overwritten by a download.

Deletion first writes a durable local queue and a cloud tombstone. It then
removes the shared index and photo objects. Other devices observe the tombstone,
remove their app-gallery copy, and cannot re-upload it. Android Photos exports
are deliberately not deleted. Offline deletions propagate on the next gallery sync.

## Updates

`_updates/latest.json` describes `_updates/latest.apk`. Both objects are private.
The app prompts for a newer version while in gallery. Downloads are bounded and
verified using SHA-256, package ID, version code, and the installed signing
certificate. Android still requires installation consent and permission to
install apps from KONO CAM. There is no silent installation.

Publishing uses a fixed APK key, not one APK per version. S3 bucket versioning,
if enabled, may retain historical object versions under its retention policy.

## Permissions And Verification

Device credentials need bucket ListBucket and GetObject, PutObject, DeleteObject
within the KONO CAM photo prefix; update objects need GetObject. Publishing
credentials additionally need PutObject for the update keys. Never distribute
AWS credentials with APKs or documentation.

Device and two-phone verification is required before declaring sync fully tested.
Test new capture, download on phone two, editing from its original, offline deletion,
reconnect deletion propagation, and update installation consent. Do not run old
cloud instrumentation tests against production app data: they clear test preferences.

# Independent photo favorites - Beta68

Fixes Ponytail finding 1: a stale image upload must not undo a newer favorite.

## Contract

- NativeGallery photo metadata carries favorite, favoriteUpdatedAt and
  favoriteDeviceId. A local edit chooses max(current clock, previous revision+1),
  so same-millisecond toggles and backward clock movements remain ordered.
- PhotoFavorites.json, outside NativeGallery, is an atomic local journal of
  eligible shared-photo favorite records. It survives offline restarts and
  protects local metadata from stale photo imports.
- AWS uses _favorites/devices/<favorite-device-uuid>.json under the configured
  gallery prefix. Each phone writes only its own snapshot object. Snapshots
  merge by favoriteUpdatedAt, then favoriteDeviceId, just like synced settings.
  A stale writer cannot replace another phone's object.
- Favorite writer identity derives from the package name and Android's scoped
  device ID, so restored preferences do not make two phones overwrite one
  snapshot. It falls back to the installation UUID if Android ID is unavailable.
  Existing photo/export identities are unchanged.
- UUIDs, boolean values, integral timestamps and safe timestamp bounds are
  validated. Remote objects are limited to 1 MiB. Unknown IDs retain their
  favorite record for later photo import; they do not create a photo.
- Existing eligible local metadata with a positive favorite timestamp is seeded
  into the journal. Incoming legacy manifests remain readable. New manifests
  carry favoriteDeviceId for compatibility.
- Import merges the image's favorite record with the local journal before
  committing image metadata. Favorites merge even when the image ETag did not
  change. Pending image edits remain protected by the existing queue guard.
- Favorite-only changes schedule metadata sync, not image enqueue. They do not
  create new image revisions or Photos exports. Image capture/edit processing is
  unchanged. This also removes the favorite-only transfer trigger from finding 3;
  it does not prune old image revisions already in AWS.

## Verification

Commands:

```
node scripts/test-photo-favorite-sync.mjs
node scripts/run-android-gradle.mjs :app:testDebugUnitTest
node scripts/run-android-gradle.mjs :app:compileDebugAndroidTestJavaWithJavac
```

Native policy unit tests cover stale arrivals, equal-timestamp device ties,
repeated values, rapid edits, clock rollback and malformed IDs/timestamps.
Integration guards cover the actual bridge/worker/store wiring and no image
enqueue for a favorite swipe.

KonoPhotoFavoriteInstrumentedTest uses isolated app-private files/preferences.
It exercises the real gallery journal across restart, stale photo import after
a favorite, newer remote unfavorite, arrival-order convergence and malformed
records. It compiles, but was not executed: no phone or emulator was available.

Native unit tests, Java instrumentation compilation, startup, capture, sample
race and temporary-preview regression checks passed during implementation.
The signed release build and archive are recorded in the continuation guide.
No live AWS write or two-phone verification was performed for this fix.

## Compatibility and remaining limits

Update both phones for independent favorite sync. An older phone does not read
the new namespace; this change cannot repair data already overwritten in the
past. Legacy manifests can seed records, but unmodified older clients still
display their own manifest-based favorite state.

Favorite ordering uses timestamps with monotonic local advancement, not a
globally authoritative real-time clock. Like existing settings sync, an offline
device with an incorrect clock can affect chronological ordering. Equal times
still converge deterministically.

The existing foreground sync scheduler remains in charge. An edit during an
active worker may be sent on the next eligible poll rather than instantly.
Other audit findings, including transparent companions and preview retries,
are not addressed here. AWS publishing is not part of this request.

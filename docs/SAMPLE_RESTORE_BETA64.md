# Beta 64: sample restoration and brightness

## Why samples appeared to develop again

Native sample files and AWS descriptors were durable, but the screen's display
map existed only in JS memory. Restarting produced pending cards. Serial lookup
also decrypted each camera LUT and rebuilt the full payload before discovering
that its artwork already existed. This was redundant lookup work, not proof that
each sample was actually being rendered again. AWS inspection found 160 sample
descriptors in the existing sample namespace.

## Changes

- Save a device-local display index; restore URLs before timers/network calls.
- Compare cheap recipe metadata before loading/decrypting a LUT. Existing sample
  keys and processing version are unchanged, preserving native and AWS outputs.
- Still validate native files and retry cloud sync. True native/cloud misses
  rebuild the full payload; changed recipes get a new content-addressed key.
- Keep temporary photo-style sessions isolated; they do not use this permanent
  default-sample display index.
- The first upgraded visit indexes pre-existing native artwork. Subsequent
  restarts restore it immediately, without decrypting every sample LUT.
- All foreground app pages request 100% brightness. Background releases the
  override. Camera body, battery and counter artwork use fixed 60% brightness.

## Verification

Sample tests cover immediate startup display, no full recipe on unchanged
restart, offline cache, cross-device reuse, lost-file recovery, recipe changes,
upload races and cloud authority. Brightness tests cover Gallery/Settings,
shooting, style previews, transitions and hidden/background state.
No debug phone is connected; device visual verification remains outstanding.

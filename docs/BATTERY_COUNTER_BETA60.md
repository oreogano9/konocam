# Battery, film counter, and durable camera samples

Release: 1.0.5-film-beta.60 / Android versionCode 63.

The signed APK was published to the existing private AWS update prefix and its
manifest/version/size verified. Size: 110,652,091 bytes. SHA-256:
`e64f0b0ddfdedd4f641062dc17a59cc1ec863910aaa5833bf61f1fd5f3848186`.
The existing release signer was reused, preserving in-place update compatibility.
APK and secret-free source are archived in the KONO CAM iCloud project folder.

## Battery

- All five windows use the identical approved window-5 PNG, with no individual
  rotation or mirroring. The centered 220% plastic crop matches the preview.
- Defaults: 14% Screen plastic above 8% seeded light texture, 40% glow,
  10px reach at the 480px preview scale, 50% charging-pulse minimum.
- Glow radius/spread scale with the rendered indicator. Shadows remain outside
  window bounds. Charging pulses only the last lit segment with a two-second
  ease-in-out opacity/strength/reach cycle. There is no within-band dimming.
- Native battery percentage and actual charging status remain the source of
  truth. Unknown/empty is unlit; five segments use existing red/orange/green
  thresholds. Low battery at <=10% takes priority; 100% does not pulse.
- Reduced motion is steady. Hidden/background indicators do not animate or
  subscribe to battery observation. The existing visibility toggle is retained.
- Appearance controls live in Settings > Appearance > Battery appearance.
  Defaults and subsequent changes persist and use the existing settings sync.

## Film counter

- Uses the approved handoff's seven partial-wheel PNGs and metadata, clipped
  directly on Canvas with the stationary scratched-plastic cover and 16% Screen
  haze. No per-frame pixel processing, number strips, or regenerated artwork.
- Position: body coordinates (1190,172), diameter 112 on the 1672x941 shell,
  between the enlarged viewfinder and the battery, independent of their toggles.
- Default enabled, 24 shots; Settings > Appearance > Film roll supports 24/36
  and explicit Load new roll. At zero the counter stays finished. Shooting is
  not blocked and there is no automatic new roll.
- Counts successful still-capture handoffs once. Failures, imports, edits and
  duplicate completions do not consume shots. An old capture cannot consume a
  newly loaded roll. Roll progress is device-local; visibility is synced.
- Spring animation uses the handoff's 850ms curve and destination sprite on the
  second animation frame, with continuous interrupted motion. Reduced motion
  settles immediately. Hiding cancels work, aborts artwork fetches, and releases
  decoded bitmaps. This is counter infrastructure, not a restrictive film mode.

## Sample regeneration fix

AWS inspection confirmed 152 immutable sample records already existed in
`albums/KONO CAM/_camera-samples/v1/samples/` on 2026-10-07. Cloud storage was
not being wiped. Sample sizing previously consulted the current shooting
camera's loaded frame textures. That could change the hash for another camera
without any recipe change, causing needless cache misses and regeneration.

Chooser sizing now uses only its source and camera identity. Native framed
insets still use their own frame canvas. The processing version is unchanged
so matching existing local/cloud renders remain reusable. Local results display
before a cloud request, identical cloud confirmations do not repaint cards,
and the native renderer checks for an existing durable result before processing.
An actual changed recipe/source or genuinely missing asset can still require
one new render. Old cache objects have not been deleted.

## Verification

- `npm run test:shell-indicators`: battery settings/boundaries/glow scaling;
  24/36 roll persistence, deduplication, failed/new-roll captures; every partial
  wheel boundary, second-frame swap, interruption and reduced motion; sample
  identity isolation, offline restart, cross-device cloud reuse, immediate local
  display; overlapping native captures and durable handoff regressions.
- Targeted camera-shell, settings-sync, preview-refinement, camera-browser,
  UI-cleanup, viewfinder, gallery-save and transition checks pass.
- Android debug unit tests pass; Android instrumented-test Java compiles.
- In-app browser checks used the real shell and indicator modules with mocked
  native battery data and successful capture events, including low/full/unknown,
  charging and rotated layout. Chrome was not used.
- No connected debug phone was available. Real-device visuals and the existing
  instrumented two-device sample tests were not executed. Simulated cross-device
  reuse tests are not a substitute for a physical-device check.

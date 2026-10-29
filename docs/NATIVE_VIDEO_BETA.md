# Native video - 1.0.6-beta.3 (92)

## Controls

- Open Quick Settings and enable Video. Only the full-screen viewfinder is used.
- Hold the viewfinder to start; release does not stop recording.
- Tap to pause/resume the same clip. Hold again to finish, including while paused.
- The corner dot is solid red while recording and outlined while paused. The counter excludes pauses.
- Exit with the corner X when idle. Back finishes an active recording; Back while idle exits Video.
- Hardware shutter down/up gestures use the same long-press and tap actions. Keys that only deliver a short press pause/resume; start with a viewfinder hold.
- Photo-mode viewfinder gestures and the saved compact/full-screen preference remain unchanged.

## Capture and development

CameraX records a normal native MP4 first, with a 30 fps target, FHD preferred and explicit HD/SD fallback. Front-camera recording is mirrored to match the composition. The selected zoom is applied by the camera; flash becomes a continuous torch during recording. Both recording and H.264 development request 16 Mbps; hardware may choose a supported fallback.

Microphone permission is requested on first recording. Denial permits silent recording, indicated beside the timer. Media3 preserves clip timing and the audio track, exporting H.264/AAC in MP4. There is no photo-per-frame decoding, Bitmap filtering, CPU YUV conversion or frame-rate reconstruction in the production route.

The shared KONO LUT, adjustments, film response, darkroom, optional pre-grain focus softness, vignette, leaks, blend/water artwork and dust run as GPU passes. Still-image GLSL is reused with explicit texture-coordinate adaptation. The working colour space remains non-linear SDR for the photo LUTs. Frame/static grain artwork is not used as video noise.

Animated video grain is a separate persisted Shooting setting, off by default. Enabling it uses a deterministic clip seed plus each frame's presentation timestamp; photo grain settings are unchanged.

This first Beta uses the photographic look without structural paper frames or special multi-photo/panoramic layouts. Rainbow, Minilux GR, 135 M3, BOOTH, Pen, 120 SG and ROMA are rejected explicitly rather than silently approximated. Single Use Lab uses its own LUT/effects route. Video is an Android feature; this change does not add an iOS recorder.

## Durability and responsiveness

- App-private `files/pending-videos/<id>/` contains the original and atomic recipe journal before recording starts. No credentials are included.
- On stop, CameraX restores still capture promptly. Video development is queued separately; UI does not wait for the whole export.
- Development is serial and foreground-only. A new recording or backgrounding cancels the current export, retaining its source for a retry. Resume continues the queue.
- Restart discovers valid interrupted recordings and retries ready jobs. Incomplete/corrupt recordings are retained, but an unfinalized MP4 cannot always be repaired after process death.
- Failed development preserves the original and retries on a later resume. A capture ID prevents duplicate Gallery entries if saving completed before interruption.
- Only a durable developed video is written to Gallery, Photos and the normal cloud queue. Originals and intermediate files never enter shared photo records.
- Raw files are deleted only after the durable Gallery copy exists. At least 128 MiB free storage is required to start; recording reserves 128 MiB. Very long clips can still require additional space to develop. Free space and resume if development fails.

## Regression fixes discovered during testing

- Declare video UI state before early camera startup reads it.
- Install the Gallery rotation anchor after DOM bindings initialize, not from a load event that can fire during top-level await.
- Accept synchronous Capacitor listener handles as well as Promise-based registration in nearby sync. The previous assumption could abort all subsequent module setup.
- Explicitly select HD as a preferred fallback. A fallback relative to HD excludes HD itself on an HD-only camera.

## Verification

Targeted JavaScript suites, native unit tests and Android instrumentation cover controls, startup, settings sync, native recording, pause/resume, AAC audio, GPU export, frame counts, orientation, grain, softness and original retention. Emulator tests use synthetic camera/audio input, never either phone. Debug test helpers are excluded from release assets.

Final checks: 56 targeted JavaScript suites passed, 94 native unit tests passed, and all four video instrumentation tests passed on Android 15. Recording/paused screenshots were inspected. Status events are limited to four per second; timer-only updates do not rebuild camera layout.

A separate sideways recording rerun passed, waiting for the new clip's capture timestamp rather than an older recovered video. Exit is checked only after native finalization enables it.

Physical Jelly Star performance, long recordings, both landscape orientations and microphone-denial dialogs still require device verification. Legacy whole-app regex checks have unrelated existing failures, including checks against the older iOS implementation; these are not presented as passing.

## Release

Publish only to the public updates-only GitHub Beta release after checks. Stable is unchanged. APK and sanitized source are archived under the approved KONO CAM iCloud project folder, without signing keys or private configuration. Local iCloud placement does not prove server upload completion.

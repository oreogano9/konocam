# Android 16 Button Compatibility And Responsiveness

Test date: 2026-10-01. Device: Jelly Star EEA, Android 16.
Release: 1.0.5-film-beta.7, versionCode 10, com.konocam.app.

## Changes

- Recognize the Jelly Android 16 shortcut's MAIN/LAUNCHER intent with
  NEW_TASK|CLEAR_TOP, no source bounds, and a MainActivity target. Older
  blank-action shortcut intents remain supported.
- Normal cold/background launches still open the camera without taking a photo.
  Only an already-ready foreground camera treats the shortcut as a shutter.
- Support vendor key 401 directly on Jelly devices, if the firmware delivers it
  to the activity. Current shortcut configuration consumes it in system_server.
- Dispatch ready launch intents immediately rather than posting another UI task.
  Missing-plugin startup retries remain bounded.
- Log launch, shutter request, exposure, and JPEG capture timestamps under
  KonoShutter so sensor timing can be separated from development/save timing.
- Existing compile/target SDK is already 36. Back navigation already uses the
  AndroidX OnBackPressedDispatcher, rather than intercepting legacy back keys.

## Actual Physical Button Tests

Three separate physical presses per button, not injected key events.
Time is measured to the native exposure callback, not to a processed saved JPEG.

| Measurement | Red button | Volume down |
| --- | --- | --- |
| Physical down to exposure | 985, 977, 968 ms | 530, 495, 498 ms |
| App request to exposure | 315, 295, 288 ms | 357, 344, 346 ms |
| Native CameraX request to exposure | 273, 259, 257 ms | 287, 288, 294 ms |
| Native JPEG callback captureMs | 609, 562, 557 ms | 647, 662, 679 ms |
| Successful JPEG capture callbacks | 3/3 | 3/3 |

The phone's A85ShortcutFunction waits 501-503 ms after key-up before openApp.
That wait occurs before the application receives the intent. It accounts for
most of the difference between buttons. An ordinary app cannot remove it from
its own capture code. Direct key delivery would avoid that shortcut path, but
requires a firmware configuration that passes key 401 to the foreground app.
No undocumented system setting was changed during testing.

This is a six-shot spot check, not a statistically robust latency benchmark.
Scene, autofocus, exposure and device temperature can change capture timing.
No photo resolution, JPEG quality or effect settings were lowered.

## Validation

- Launch-intent policy regression tests and Android unit tests passed.
- Signed release assembly passed; update installed without clearing app data.
- Release lint passed with warnings (obsolete SDK guard and resource/icon
  hygiene); no lint errors were reported.
- Physical red and volume capture sequences worked on actual Android 16.
- Cold activity display measured 404 ms; this is not a camera-ready measurement.
- UI hierarchy confirms native `KONO camera ready` after the capture sequences.
- Generic `npm run check:web` stops at pre-existing iOS-focused long-press
  assertions. This Android-only checkout does not satisfy those iOS checks;
  do not present that command as passing.

Release shrinking remains disabled because the previous expanded native capture
callback produced a release verifier failure. Do not turn it back on without
testing the signed APK's native capture on a device.

## Direct-Key Follow-Up: Successful

Disabling double/long shortcuts did not remove the 501-503 ms firmware wait.
Selecting Shortcut keys > Func1 > Programmable key, with function None, did:
the physical vendor key 401 reached MainActivity directly. Confirmed settings:
`func1_programmable_key_enable=1`, `func1_programmable_key_function=0`,
`func1_shortcut_key_enable=0`, `func1_smartkey_ptt_app_enable=0`.

Four physical presses produced four exposure and JPEG capture callbacks.
System key-down to KONO down receipt: 9, 4, 9, 8 ms.
Physical key-down to exposure: 480, 767, 466, 466 ms.
The second press followed the first by only 1.31 seconds and waited for prior
capture work; do not interpret that as the removed firmware delay returning.
The other three reached exposure about 330 ms after KONO received key-up.
Native CameraX request-to-exposure remained 267-276 ms. The app's direct
gesture path waits for release to distinguish short presses from long presses.

This configuration no longer provides the system shortcut to launch KONO from
another app. Left enabled after the successful test. To restore launch behavior,
select Shortcut settings instead; the retained short-press assignment is KONO,
and long/double press are No operation. Prior flashlight/LED assignments are
backed up in `/private/tmp/kono-red-button-original-settings.txt`.

No APK change or photo-quality reduction was necessary for this improvement.
Do not emulate faster capture by reducing quality or by moving
the blackout/haptic earlier than the exposure callback. Keep real cold launch,
screen-lock resume and camera/gallery transitions in the regression matrix.

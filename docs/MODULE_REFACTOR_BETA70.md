# Application module refactor - Beta70

Date: 2026-10-09, Europe/Rome. Version: 1.0.5-film-beta.70 / code73.
This reorganizes existing logic; it is not a redesign or a processing rewrite.

## Boundaries

| Module | Owns | Dependencies |
|---|---|---|
| web/preferences.js | Preference keys, readers/writers, defaults, validation and favorite migration | Browser storage at call time; no startup storage reads |
| web/webRenderer.js | Existing shader strings, program compilation and fullscreen geometry | Explicit WebGL context and lookup program |
| web/colorMath.js | RGB/HSV/LAB conversion, channel distance and byte clamping | Standard math only |
| web/rainbowColor.js | Existing web Rainbow palette, classifier and soft-light math | colorMath; explicit fallback color |
| web/cloudSettings.js | Cloud settings form, progress icons, polling and update prompts | Explicit shared state, DOM nodes and coordinator callbacks |

61 existing functions moved out of app.js. Native capture, native image
processing, gallery storage, sync protocol and image recipes remain unchanged.
Camera/gallery lifecycle orchestration still lives in the coordinator; this is
a bounded refactor of five concerns, not a rewrite of every subsystem.

Cloud timers, revision tracking and prompt deduplication are private to one
controller instance. app.js creates it after state and before main(). The
extracted modules never import app.js, preventing coordinator import cycles.

WebGL setup now receives its context instead of reading a hidden global.
Rainbow's caller passes the existing overlaySelections fallback explicitly.
Shader strings were captured before extraction and verified byte-for-byte.
Buffer geometry and compile/link cleanup behavior are tested.

Repeated storage IO is shared inside preferences.js. Special cases remain:
legacy video-to-focus migration, accent normalization, favorite/rating merge,
random-camera selection guard, and error fallbacks. No storage key was renamed.
Validation remains guarded when storage or a validator throws.

## Size

- app.js: 12532 to 11642 line-split entries, 890 fewer in the coordinator.
- Using physical newline counts, coordinator plus the five modules totals
  12491 production lines versus 12531 before this pass: 40 fewer overall.
- New behavioral tests add code deliberately; this is not a claim of fewer
  total repository lines including tests and documentation.
- No production or test dependencies added. The cached Babel parser was used
  only as a local analysis tool; it is not imported by the application/tests.
- No APK-size or capture-speed improvement is claimed without measurements.

## Checks

Run npm run test:app-modules for the 23 relevant regression scripts. They cover
module linking, no import cycles, controller initialization order, persisted
defaults/validation/blocked storage, exact shaders, rendering geometry,
Rainbow equations, cloud icons/polling/dirty settings/update deduplication,
capture, gallery saves/rotation/import, ratings, haptics, Single Use Lab and
sample-cache reuse/races. Existing tests were updated to use moved APIs.

All 23 scripts passed. All 67 Android native unit tests passed. The signed
release build passed, with the existing update certificate. APK contents were
checked against app.js and each new module after the final build.

Final APK SHA-256:
23338e535efab07dc66eb0c789b5bfcc15095747c56f7f1e29d45e80a1837772.

## Delivery and remaining risk

Test APK and filtered source are archived in the existing KONO CAM iCloud
folder. No secrets/signing keys are included. No AWS publication or device
installation was requested. The previous test candidate is moved to recoverable
Trash only after the new archive hash is verified; stable64/65/67 remain.

No phone, emulator, real WebGL rendering or two-phone AWS test was available
for this pass. Shader-byte and mocked-context checks do not establish visual
GPU parity. The known broad check:web suite still has unrelated stale native
video/legacy layout assertions; this refactor does not silently disable them.

Next device check: launch cold, open Cameras, open a gallery photo, enter Preview
styles, return to shooting, and change a persisted setting before restarting.

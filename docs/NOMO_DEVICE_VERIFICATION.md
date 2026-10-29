# NOMO rendering checkpoint: 2026-10-04

Device: Jelly Star, Android 16, USB serial JELLYS0000015609.
Separate package: com.konocam.app.debug; production storage was not cleared.

Current web assets were copied and Android debug/test APKs rebuilt before
installation. AndroidJUnitRunner reported OK (5 tests), 0.53 seconds:

- nativeRainbowSelectsFromUneditedSourceAndUsesNativeBackend
- rainbowSoftLightIsFusedOnGpuAndOtherCamerasRemainUntinted
- originalNomoRegionsAndEffectAlphaUnitsArePreserved
- cameraLayersOnlySelectTheirOwnNamedArtwork
- transparentPngEdgesUseAlphaExactlyOnceInEveryBlendMode

These are focused pixel/recipe regression tests, not complete photographic parity
or performance evidence. Missing original Rainbow bloom/frame assets and its
spatial blur stages remain unresolved. Universal overlay UI/capture integration
and two-device AWS settings sync are not yet verified.

## Updated debug checkpoint

After adding expanded-viewfinder swipe access and the universal overlay picker,
web assets were copied, optimization completed, and the debug APK rebuilt and
installed through USB. Production package and data remain untouched.

The five rendering tests above and both KonoCameraControllerInstrumentedTest
flash configuration tests passed: OK (7 tests), 1.812 seconds on Android 16.
Script checks also passed for expanded-viewfinder swipe eligibility and tap
suppression, 32 camera/gallery transition invariants, the 90-variant overlay
catalog, and settings merge behavior. These script checks are not device UI tests.

The previous broad benchmark terminated on an ImageCaptureException saying
"Not bound to a valid Camera". Capture submission now runs on the main thread;
these focused tests do not establish that the lifecycle race is resolved.
Do not treat this checkpoint as a production release or complete goal verification.

## Isolated picker UI verification

The real catalog and artwork were loaded through scripts/overlay-browser-harness.html
in the local browser, without camera permission or persistent app preferences.
Verified opening, dark appearance, thumbnail loading, search for McDonald artwork,
None selection, and closing with the selected value preserved in the harness.
Added selected-card focus restoration after rerender; browser observation still
reported BODY focus, so keyboard focus restoration remains unverified.
This does not validate phone pull-down gestures, capture integration, mobile sizing,
or final-photo frame geometry.

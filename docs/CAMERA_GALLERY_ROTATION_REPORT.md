# Camera / Gallery Rotation Repair

2026-10-05, beta 44 / code 47, USB device JELLYS0000015609.

## Evidence

WindowManager showed the physical sensor remaining landscape while KONO
requested portrait during page changes. Native orientation commands resolve
before Android finishes resizing the window. Earlier return code revealed
the camera in landscape dimensions, then requested portrait after the reveal.
An animation class could also re-enable gallery rotation, and full-screen
restoration was explicitly blocked until that animation completed.

The user observed camera -> portrait gallery -> landscape gallery, then
landscape gallery -> small camera -> full-screen camera. Device recordings
confirmed intermediate gallery layouts and the framework snapshot animation.

## Changes

Explicit page intent controls orientation. A committed landscape return waits
for portrait dimensions to stay unchanged for 100 ms. Cancellation tokens
prevent obsolete returns after lifecycle resets; timeout restores the gallery.
Tentative landscape swipes no longer prewarm a portrait native preview.

The gallery remains opaque while contents are hidden during intermediate
layout. Preferred camera size is prepared underneath it before reveal, and
the native expanded-preview call confirms its UI-thread update. Warm and cold
returns share the reveal scheduler. Android's separate window snapshot spin
is suppressed; the app performs the page animation. A short black handoff
remains during window resizing.

## Verification

Signed release build, Android unit tests, JS syntax, handoff resize/cancel/
background/timeout scenarios, view-memory restoration, viewfinder gestures,
gallery rotation/gestures and transition checks passed. These are focused
checks, not a certification of every feature or legacy static invariant.

Device tests exercised repeated page changes in both camera sizes, including
quick and delayed returns. Final camera dimensions were 480 x 854; landscape
gallery dimensions were 854 x 480. Recordings/screenshots/logs are in
`/tmp/kono-beta44-jumpcut-transitions`. The final build is installed on the USB
phone with existing data intact and archived in iCloud. Subjective animation
feel and actively rotating the physical phone throughout a swipe still need
user feedback.

APK SHA-256: 3203c1c0f9ea055c13c4de7d8f6f8cca6617baa6c253f50127832cd964b4bb27.

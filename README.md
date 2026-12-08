# KONO CAM

Don't think, take photos.

## Android 1.0.6-beta.24 - Quiet Viewfinder and Exposure Swipe

Long-press to cycle the camera overlay, full-screen live view and Quiet live
view. Both shell-free views have a still-aspect selector and five landscape
exposure detents. The Cameras grid shows denser 4:3 previews, and Gallery
keeps an opaque surface during the camera handoff.
See [release notes](docs/QUIET_VIEWFINDER_BETA24.md).

## Android 1.0.6-beta.23 - Centered Viewfinder and Quick Controls

The full-screen still viewfinder is centered, with a narrower control strip.
Flash, Selfie, Out of Focus and Exposure Priority use quiet, transparent
controls. The strip also shows the current zoom in millimeters.
See [release notes](docs/CENTERED_VIEWFINDER_BETA23.md).

## Android 1.0.6-beta.22 - Direct Flash Only

Flash On uses one rear LED burst and a fresh exposure. It never falls back to
metered preflash. If the LED cannot turn on, capture stops instead of silently
taking an unlit photo. Flash Off is unchanged.

## Android 1.0.6-beta.21 - Full-Sensor Viewfinder and Gallery Reveal

Regular Android stills keep the full 4:3 sensor framing. In full-screen mode,
the live view sits against the phone's physical bottom edge, with Flash and
Selfie in a five-slot strip on the opposite side. New gallery shots show a
blurred preview that fades away once the developed thumbnail is ready.
See [release notes](docs/FULL_SENSOR_BETA21.md).

## Android 1.0.6-beta.20 - Gallery Transition and Fast Flash

The gallery stays visible when opened after a capture, including during
orientation changes. Full-screen still shooting has flash and selfie controls
on the phone's physical top edge. Rear flash uses a short LED burst and a fresh
exposure instead of waiting for a metering preflash, with a compatibility
fallback. See [SD_CARD_BETA20.md](docs/SD_CARD_BETA20.md).

## Android 1.0.6-beta.7 - SD Choices, Favorites and INS 70 Fit

The SD photo editor's style list shares camera favorites, star labels and the
same favorites-first ordering as Cameras. Ratings refresh on reopening without
moving choices mid-session. SD browsing asks for JPEG/PNG, RAW or Both before
loading photos. INS 70 now fills its slightly taller-than-square opening without
stretching or vertical gaps. See [SD_CARD_BETA7.md](docs/SD_CARD_BETA7.md).

## Android 1.0.6-beta.6 - Responsive SD Photo Strip

SD browsing uses one vertical, borderless photo strip without visible filenames.
Back/Close remain usable while opening or developing a card photo; the hold menu
hides immediately and cancelled work cannot take over a newer screen. Thumbnail
IO is separate from selected-photo reads and gallery work. Full-size sources use
temporary local-file transport instead of large base64 bridge messages.
Processing/export quality and existing import history are unchanged.
Details: [SD_CARD_BETA6.md](docs/SD_CARD_BETA6.md).

## Android 1.0.6-beta.5 - SD / USB Photos

Automatically opens the approved card's photo browser while KONO is foregrounded
and not busy shooting/editing. Supports RAW/JPEG/PNG from Sony or other sources.
Explicit Save develops into the normal KONO gallery and Android Photos; original
card files stay untouched. Content-based import history prevents repeat imports
across restarts, reconnections and renames, with resumable Photos export.

Verified: 102 native unit tests and 33 app regression scripts. Real card/reader
behavior still needs phone testing. This is beta only; stable is unchanged.
Details and test steps: [SD_CARD_BETA5.md](docs/SD_CARD_BETA5.md).

Earlier entries below are historical and may describe superseded behavior.

KONO CAM is a Capacitor analogue camera app with native iOS and Android capture, local gallery storage, NOMO-style camera filters, and AltStore distribution tooling.

The current Android stabilization build is intentionally still-photo only. GIF/video and Spektrafilm are not included on Android.

## Android Beta 65

Gallery header stays attached to the portrait physical edge: a left-side rail
in landscape, the opposite rail in reverse landscape. Icons turn in place.
Landscape photos use the full screen height except the small breathing gutters;
there is no top-bar or full-width status-row reservation. Portrait is unchanged.
Verified actual CSS in portrait and both landscape layouts in the in-app browser.
An upward swipe over any style card at the list's starting boundary returns;
native touch cancellation no longer loses this gesture. Rating holds remain.

## Android Beta 64

Every foreground page requests 100% screen brightness; camera case, battery and
counter artwork use 60% visual brightness. Background releases the override.
Camera sample display URLs and recipe identities now persist locally, so restarts
show existing artwork immediately and cache checks do not decrypt LUTs. Existing
native/AWS cache keys remain compatible; real misses still render full recipes.

## Android Beta 63

Stronger camera-wake haptic; unsupported sleep feedback removed. Both Cameras
and temporary photo-style browsing use continuous right-first rows without
four-card page gaps or a dialog outline. Swipe upward from the bottom edge at
the start to return. Sample images retain their fixed clockwise orientation.
The counter wheel starts with exposure feedback, while permanent shot counts
still require successful capture. Gallery header styling is unchanged.

## Android Beta 62

Cameras previews are permanently rotated 90 degrees clockwise, browsing runs
top-to-bottom, and the Cameras header/X are removed. Gallery retains the
portrait-sized title layout in landscape and keeps the focused photo through
rotation. See [completed UI requirements](docs/PENDING_UI_CHANGES.md).

## Android Beta 61

Cameras scrolls bottom-to-top in every orientation. The Gallery heading is
anchored top-left, with space reserved below it for photos. Battery and film
counter windows follow the camera body's brightness. See
[quick-update verification](docs/UI_FIXES_BETA61.md).

## Android Beta 60

Approved plastic battery windows, proportional glow, and last-segment charging
pulses now use real device battery data. Appearance adjustments persist. A
default-on 24/36-shot film counter sits between the viewfinder and battery;
Settings can load a new roll or hide it. It counts successful still captures
without restricting shooting. Camera sample keys no longer depend on the
shooting camera's loaded overlays, and local samples display before cloud checks.
See [verification and behavior](docs/BATTERY_COUNTER_BETA60.md).
The signed APK is published to AWS and archived with source in iCloud.

## Android Beta 59

Cameras now browses horizontally from the right in every orientation, keeping
sample photos unrotated. Gallery has a compact fixed header, reserved sync strip,
and hold actions for Favorite, Preview styles and Select. INS A frame previews
retain their portrait canvas; legacy shooting skins are removed. See
[verification and progress](docs/UI_CLEANUP_BETA59.md) for tests and device limitations.
The signed Beta 59 APK was archived and published to AWS. No device installation
was performed for that update.

## AltStore Source

Add this source in AltStore:

https://github.com/oreogano9/konocam/releases/latest/download/source.json

## Local iOS Build

Requires Node.js 22 or newer and Xcode for the iOS target.

```sh
npm install
npm run check:web
npm run ios:sync
```

Open the iOS project from:

```sh
ios/App/App.xcodeproj
```

## Local Android Build

Requires Node.js 22 or newer, Android SDK 36, and Java 21.

```sh
npm install
npm run android:check
npm run android:release
```

The signed installable APK is written to `dist/android/KONO-CAM.apk`. The first release build creates private files at `android/keystore.properties` and `android/keystore/kono-cam-release.jks`; back up both together and never commit them. The same key is required for every future update.

With an Android emulator or USB-debugging phone connected, run native photo tests with:

```sh
npm run android:test:device
```
# Beta 66: consistent temporary style orientation

Photo Preview styles now waits for the same portrait-locked Android layout as
the normal Cameras browser before displaying cards. Closing restores Gallery's
rotation policy. Temporary previews still use the shared Cameras scaffold and
do not write photos or cloud gallery records.
# Beta 67: startup recovery

Beta66 declared the temporary style orientation flag after main() started.
Android UI binding reads that flag synchronously, causing a ReferenceError
before camera/browser initialization. The flag now initializes with other
startup state before main(). test-startup-orientation.mjs checks source order
and executes the real orientation function to prevent recurrence.

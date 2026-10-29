# KONO CAM

Don't think, take photos.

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

# Gallery transition and fast flash - 1.0.6-beta.20

Code 109. Beta only.

- Gallery now owns its visibility once the camera is parked. Rotation and
  pointer cancellation cannot clear the only visible screen during or after the
  camera-to-gallery slide. Gallery contents remain visible as they reflow.
- A swipe queued behind capture uses the same gallery opener as a normal
  swipe, including the gallery load and sync-mode switch.
- Full-screen still shooting has flash and selfie buttons on the phone's
  physical top edge. They share the regular camera controls and do not take
  a shot when pressed. Compact, quick-settings and video layouts are unchanged.
- Flash-enabled Android still capture turns on the rear LED at shutter time
  and requests a fresh low-latency exposure as soon as the camera confirms the
  LED. It falls back to standard metered flash if the LED cannot be confirmed
  within 350 ms. The LED turns off on completion or failure, not after photo
  development. This is a short LED burst, not a synchronized xenon pulse.

The fresh exposure bypasses buffered ZSL frames that might predate the LED.
The JPEG quality and full-resolution settings remain in force. Flash-off
capture keeps its previous mode. Flash exposure is not metered on the fast
path, so close objects may appear brighter. Hardware latency and brightness
should be checked on the Jelly Star.

Verification: 36 app regression scripts and 122 native unit tests passed.
Android instrumentation tests compiled but were not run without a device.
The release APK was signed with the existing key, and its app.js, index.html
and styles.css match the tested source.

# Full-Sensor Viewfinder and Gallery Reveal - 1.0.6-beta.21

Android beta only, versionCode 110.

- Regular stills use 4:3 instead of a 3:2 crop. At full sensor resolution on
  the Jelly Star, that means up to 8000 x 6000. Presets with their own framing,
  such as INS 70 and ROMA, keep it. Video and iOS behavior are unchanged.
- In full-screen still shooting, the live view touches the phone's physical
  bottom edge and the top-edge strip has two icon-only controls, Flash and
  Selfie. The strip spans the remaining space and accommodates five slots.
- A small temporary thumbnail of a newly captured photo appears blurred
  during development. It stays visible until the finished thumbnail loads
  and then fades out over 280 ms. Reduced-motion preferences are respected.
  Temporary previews are not saved or synced; stale events are ignored.

Verified with 37 app regression scripts and Android unit tests. Native
instrumentation compiled; on-device layout and animation testing is pending.

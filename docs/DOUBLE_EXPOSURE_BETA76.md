# Beta 76 - Double exposure controls and gallery navigation

- Moved the compact double-exposure button between flash and viewfinder.
- Isolated its artwork and rotation from generic hover/disabled button styles.
- Locked toggle changes until native reset completes and stopped legacy touch navigation from handling button touches.
- Removed the separate capture-only gallery animation. Capture-time navigation now uses the normal single gallery transition, without queuing a second transition on acquisition completion.
- Warm camera shutdown retries while capture is still processing instead of abandoning its timer.

Verification: 25 application regression scripts passed, including concurrent toggle taps and repeated gallery navigation during acquisition. Signed Android release built for version code 79. Physical phone rendering and gestures remain unverified.

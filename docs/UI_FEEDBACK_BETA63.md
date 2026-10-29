# Beta 63: Cameras continuity and exposure feedback

- Wake vibration: 20 ms at amplitude 110, previously 10 ms at 45.
- Removed delayed screen-off vibrations.
- Cameras uses a continuous two-column grid, not separate full-height pages.
  Rows start at the right and continue without page-sized blank cells.
- Browser dialog has no outline/shadow; initial touch focus does not highlight
  a camera card. Keyboard focus indicators remain available.
- Upward drag of at least 60 px from the bottom 28 px at the starting edge closes
  Cameras. Away from that edge, native scrolling owns the gesture.
- Permanent samples and temporary photo-style previews use createCameraBrowser.
  They share layout, photo orientation and navigation; preview mode stays read-only.
- Counter starts an optimistic visual advance on native exposure feedback, the
  same native callback that drives the black shutter. JS delivery can trail the
  native animation slightly; it no longer waits for image processing/export.
  Failed captures restore the wheel without decrementing the stored roll.
- Gallery header/layout CSS was not edited for this update.

## Verification

Cameras, UI cleanup, preview refinement, battery, film-counter, cache reuse/race
and capture-pipeline tests pass. Android unit tests pass. No debug device is
connected, so phone visual/haptic verification remains outstanding.
The broader check:web chain stops on legacy GIF/video checks that conflict with
the existing still-photo-only Android build. Running the separate stability
invariant script also reports unmatched native/cloud/layout assertions; that
script is not a passing verification for this release. No unrelated features
were restored to satisfy these older static checks.

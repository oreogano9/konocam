# Full-screen visual level guide

Beta 34: white lines/ring/dot render at 30% opacity (8-bit alpha 77),
red alignment indicators at 60% (alpha 153). This also applies throughout
the morph animation; no opacity is applied to the camera image itself.

Morph correction: outer segments now follow true circular arcs at every
intermediate step. Arc sweep grows from zero to 180 degrees while tangent
orientation changes smoothly. This replaces pointwise line/semicircle blending
that produced a sheared, diamond-like negative space. Tests verify constant
curvature, mirror symmetry, endpoints and continuity. Phone visual test pending.

Center-line roll is mirrored relative to the sensor tilt; outer references and
up/down dot direction are unchanged. Tests cover portrait and both landscape
references, aligned snapping and the morph endpoint.

Mode transitions now morph over 360ms, reversible from their current progress:
each outer segment bends into a semicircle; the center becomes a rounded dot
and travels toward its axis-indicator position. Native Path/RectF objects are
reused on each draw. Near-axis roll is frozen to avoid unstable rotation.
Animations stop when the app window is hidden. Geometry has unit coverage.

Android-only visual guide, off by default, enabled in Settings. It appears
only in the expanded viewfinder. Three 26dp by 2dp white lines share style;
the outer lines remain fixed relative to the current portrait/landscape
orientation and the center line rotates by filtered horizon error.

Center becomes electric red at <=1 degree error. It remains red until
error exceeds 2 degrees to suppress flicker. Phones lying flat use the
circle-and-dot axis guide described below. Orientation follows projected
gravity, supporting both landscape directions and upside-down portrait.

Optional click fires on red entry, never repeatedly while held level.
When enabled in full screen it replaces the existing continuous level
haptic pulses. Outside full screen the existing haptic setting is unchanged.
Exposure feedback suppression still protects shutter feedback from level ticks.

Preferences `kono-visual-level` and `kono-visual-level-click` persist and
participate in AWS live sync. Native sensor registration follows existing
foreground/camera lifecycle. Display events are limited to 20Hz, with
immediate notification when entering the red zone.

Tests cover four orientations, entry-only clicks, rearming and both camera
axis directions. Beta 32 UI/device appearance has not been tested on USB.
# Native visibility correction

Current geometry: outer segments are fixed references; only the center moves
with roll. Segment centers are one segment length apart, touching at level.
The center snaps into alignment in the red tolerance zone.

Beta 32 adds a circle-and-dot mode within 35 degrees of pointing camera-up or
camera-down. It leaves that mode beyond 40 degrees to prevent flicker. The
dot follows the projected target axis, reaches center at alignment, becomes
red within 2 degrees (exits red beyond 3), and grows 45% over 180ms with a
decelerating animation. Existing optional entry-click applies in both modes.
Both modes remain full-screen only; sensor work stops in background.
Tests cover both axis directions, dot bounds, thresholds and one-shot entry.
No debug-phone installation or live device testing for this release, per user.

Device investigation confirmed the checkbox enabled but startup failed because
the legacy Android bridge returns a synchronous listener handle. Calling .catch
directly on that handle throws before sensor startup. Normalize with
Promise.resolve; scripts/test-visual-level-start.mjs covers both bridge forms.

Android now draws the three lines in a native View above the preview texture.
It is visible only with the setting enabled and expanded preview active.
The native drawing switches between horizon and camera-axis modes.
Web event rendering is suppressed for native-drawn
events to avoid duplicate guides. Sensor stop hides the native guide.

# Cameras and Gallery cleanup - beta 59

## Implemented

- Cameras starts at the right-hand end, with favorites first. Dragging right reveals
  later cameras to the left. The native horizontal scroll axis is unchanged by rotation.
- Camera samples and framed insets do not rotate. Names and stars follow orientation;
  camera ordering and scroll progress remain frozen during each visit.
- Camera rating and sample-picker actions are farther from the held finger, with
  screen-edge clamping and the existing once-per-target haptic response.
- INS A and other framed previews retain the artwork's canvas aspect ratio even for
  landscape originals. Photo content uses proportional cover cropping, not stretching.
  Preview caches are versioned to replace the old distorted outputs. Capture behavior
  is unchanged by this preview-only geometry flag.
- Leaving the sample picker removes its X tile and restores original thumbnails
  before revoking temporary URLs. Normal Gallery also guards against leaked X tiles.
- Gallery uses the same compact top header in both orientations, rotating only icons.
  Network indicators occupy a fixed bottom strip; activity cannot enlarge the header.
- Holding a gallery photo opens Favorite, Preview styles and Select actions. Moving
  before the hold cancels it; releasing on an action commits it. A stationary release
  does nothing. Preview styles is excluded for videos, GIFs and unfinished photos.
  Select preserves existing multi-select/deletion behavior; favorites remain binary
  and use the existing synced photo metadata, not camera ratings.
- The seven legacy camera PNG skins and previous adaptive test shell are removed
  from source and Android packaging. Their settings toggles are gone. The flat shell,
  full-screen shooting, photo frames, LUTs and effects remain intact. Previous iCloud
  release snapshots retain the original artwork.

## Verification

Targeted Node tests cover camera sorting, horizontal browsing in every orientation,
popup bounds, Gallery action eligibility, cancellation, haptics, picker cleanup,
sample sync races, camera/gallery gestures, battery and settings behavior.

Android unit tests run on the host. Device instrumentation includes a regression
for portrait frame canvases with landscape, portrait and square sources and EXIF
rotation. Instrumentation compilation does not constitute device execution.

No debugging phone was visible during this update. Chrome checks were stopped on
request; device visual and touch-inertia validation remain to be done on Android.

The full `check:web` command still fails its pre-existing iOS GIF/focus/video
invariants. The targeted Android/UI checks listed above pass independently.

Release: 1.0.5-film-beta.59, version code 62. Signed with the existing update key.
Archive the APK and source in the existing KONO CAM iCloud project, without secrets.
No AWS publication is authorized by this cleanup request.

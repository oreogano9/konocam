# Flat Camera Shell - Beta 57

The minimal camera shell uses newly generated full-resolution PNGs without the
right thumb grip. Two variants share the same viewfinder, film window and
controls: one with five transparent battery apertures, one with an uncut body.
The existing eyepiece enlargement and native preview geometry remain unchanged.

`cameraShellAssets.js` maps completed labels to 17 camera IDs. Rainbow retains
its existing label; uncovered cameras use generic labels, with yellow for B&W.
SVG source viewBoxes omit generated transparent padding without altering PNGs.
Changing cameras restores that camera's label. Tapping the film window retains
the temporary test randomizer; it does not change the processing preset or zoom.

## Battery

- Settings > Appearance > Camera battery indicator defaults on and persists in
  `kono-shell-battery`. The setting syncs; live battery readings do not.
- Bars use ceil(percent/20): 0-20 red (one), 21-40 orange (two), 41-60 orange
  (three), 61-80 green (four), 81-100 green (five). Empty bars stay black.
- At 10% and below the first red bar blinks every 1.4 seconds. Reduced-motion
  preference shows steady red. Unknown readings show empty bars, not fake 100%.
- Native Android uses the sticky battery broadcast and foreground-only receiver
  with Android 13+ registration flags. No polling loop or background battery work.
- Hidden/expanded camera views and the chooser stop observing the battery.
  Disabling the setting also swaps to the matching shell without battery holes.
- Browser-only previews use navigator.getBattery when available.

## Assets And Checks

Built-in imagegen generated the shell pair; originals remain in generated_images
and full-quality project PNGs. Body/film dimming remains fixed at 30%; the sensor
feed is not filtered. Code draws the battery bars and existing red flash circle.

Battery threshold, film mapping/bounds, settings sync and native lifecycle tests
pass, along with targeted gallery/camera regressions and Android unit tests.
Browser inspection confirms label placement and disabled-shell swapping.
No physical phone was tested; actual sensor/battery events require phone testing.
All canisters do not need to be finished for this release.

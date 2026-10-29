# Recovered Rainbow processing contract

Evidence comes from analysis/jadx/sources, not a photographic approximation.
Beta 39 corrects the native core: classification from the unedited source,
vignette before LUT, original grain texture before polynomial soft-light tint,
and dust afterwards. Rainbow bypasses KONO's creative film-response/darkroom
stages. Single Use Lab remains a separate route. This is partial parity, not
a complete reproduction; the web fallback is also not equivalent yet.

## Processing order

`o000000O/o000000.java` (RainbowHelper) classifies the unedited source before
rotating it by -90 degrees for the internal processing coordinate system.
Its final orientation also depends on texture/render transforms: copying the
internal rotation blindly into KONO would rotate saved photographs incorrectly.

1. Blur the source using configured tilt2, producing a separate bitmap.
2. Blur the source using configured tilt1.
3. Overlay-blend the tilt2 bitmap onto the tilt1 result at strength 1.
4. Apply vignette (Oooo0o), LUT (OooOo), then front grain (OooOo00).
5. Apply the selected color tint.
6. Overlay-blend film-bloom at an integer-random strength 0.20 through 0.30.
7. Apply dust (OooOOo).
8. Draw into the selected original frame artwork.

Those helper identities are now traced. Original grain uses aspect-dependent
center cropping and independent random mirrors; KONO's current texture placement
still needs matching. Original dust also requires geometry validation.
No exact tilt1/tilt2 numeric values have been recovered from the downloaded config.

## Configuration And Color Selection

RainbowCameraSupport (o0000o0O/Oooo0.java) loads Common/config.json or config.json.
The random key selects weekday (0), shuffle bag (1), or image classification (2).
The persisted original bag key is ranbow_camera_random_list. Image classification
uses a seven-color LAB palette; this classification palette is NOT the output
tint palette. Output tints are parsed from the #hex suffix of configured frame
filenames. Without that config, KONO's tint RGB values remain approximations.
Frame keys include img_sun, img_mon, img_tue, img_wed, img_fir (original typo),
and img_sat. Missing/invalid tilt values fall back to zero in the original code;
there is no evidence for guessed nonzero blur settings.

## Blur semantics

FilterHelper.Oooo0OO sets Gaussian sigma to tilt * 0.5 * 2.5.
GPUImageGaussianSelectiveBlurFilter uses exclusion radius 0, blend size 0.3,
center (0.5,0.5), and aspect ratio 1. The smoothstep mask is therefore fully
blurred throughout the image, including its center. It is not an edge-only blur.
The Gaussian implementation rounds sigma to an integer and derives an even kernel
radius using its 1/256 weight cutoff, with separable horizontal/vertical passes.

## Bloom semantics

VideoTools/o000O000.java uses the original overlay blend equation. It samples a
horizontal strip of width 0.1398067 from the film-bloom texture. Strip start is
random integer 0..100 divided by 100, multiplied by 0.8601933. It independently
chooses one of four horizontal/vertical mirror combinations. RainbowHelper flips
the loaded bloom texture vertically before using it.

## Frame geometry

Output width/height are twice the chosen artwork bitmap dimensions. The developed
image is drawn into x=96..1884, y=144..1974 (1788 by 1830), then the artwork is
drawn over the complete canvas. This is not exactly a square photo aperture.
Original artwork is required to establish final canvas dimensions and opacity.

## Remaining dependencies

Locate original downloaded Rainbow config, film-bloom texture, and selected
day/color frame textures. Then implement both blur passes and their overlay
combination on GPU, preserving the recovered stage order, random parameters,
kernel construction, and frame geometry. Validate against the original with
fixed inputs and controlled random seeds; measure Rainbow specifically on USB.

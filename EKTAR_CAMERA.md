# Ektar 100 camera study

Android film beta 3 adds `kono-ektar-100` (ID 1000) under KONO Film Studies.
This is an Ektar-inspired daylight rendering, NOT a measured 1:1 stock match.
Reference: https://www.kodak.com/en/still-film/product/professional/ektar-100-film/
Technical sheet: https://business.kodakmoments.com/sites/default/files/files/resources/e4046_ektar_100.pdf

Kodak describes fine grain, vivid saturated colors and high sharpness. Our
numerical recipe is a creative approximation, not values derived from the sheet.
The recipe keeps neutral grays neutral, increases color separation/saturation and
contrast, and uses the existing native beta highlight response with a later knee.
Native grain pitch is smaller, with strength 2/10 by default. Dust, leaks and
vignette are off; existing cameras retain their max-grain defaults.

The generated RGB LUT goes through the existing native capture and gallery-edit
paths. No Spektra, extra GPU pass, capture-resolution reduction, or new overlay.
Web fallback uses the same LUT but not the native beta film-response stage.
Mac companion parity for this new recipe is not included in this Android change.

Exact matching requires paired digital/film reference exposures, controlled
development and an agreed scanner/print transform. Do not advertise 1:1 parity.

Regression checks: `node scripts/test-ektar-camera.mjs`, `npm run check:web`,
and Android unit tests. Real-device visual calibration remains necessary.

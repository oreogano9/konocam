# Adaptive Camera Shell Test - Beta 48

Beta 48 uses a 40% black texture layer, halfway between the original texture
and beta 47's 80% darkening. Corner cropping and flash clipping fixes remain.
Square preview aperture is twice as wide and tall; the shutter moves below it
with a small gap. Standard and future panoramic aperture budgets do not grow.

Beta 47 removes the inherited pill-shaped clipping from the flash artwork.
The body texture is enlarged to crop away pale perimeter corners and darkened
with an 80% black layer. Browser study and Android use the same treatment.

The approved browser artwork is integrated into the real camera page. Existing
shutter, flash, camera switch, zoom, full-screen gesture and gallery handlers are
unchanged. The saved 349 x 597 layout provides reference control geometry.

The shell scales with the smaller viewport dimension. Lower controls anchor to
the bottom, upper controls to the top. The viewfinder remains centered and fits
inside a fixed aperture budget. INS 70 uses a square aperture; the existing
standard shooting path uses 2:3. Wide formats must fit this budget rather than
expand it. Further camera-specific preview formats should supply their aspect
ratio at the same fitting step.

Settings contains "Adaptive camera shell (test)". Disable it to restore the
legacy native PNG overlay. This choice persists locally. No capture processing,
cloud publication, or deletion of gallery data is involved in this update.

Checks: JavaScript syntax and camera/gallery transition checks passed. The full
check:web command stops on existing native GIF/focus/video source assertions;
this is not a passing full regression suite. Signed release build verified.

Artwork source: camera-shell-test in the Jelly Modded phone workspace. Generated
body, front/rear selfie switch and nine-slice viewfinder bezel are reused.

# ROMA - Beta 49

ROMA was already listed as camera-25 but had no dedicated output geometry.
Recovered original PhotoGenerator (analysis/jadx/sources/o000000O/OooO00o.java,
OooO0o) specifies short/long ratio 0.41841003 for still output and 0.42553192
for preview. CameraConfig confirms the preview ratio. Portrait holds produce
a narrow upright image; landscape holds produce the panoramic horizontal image.

Implemented: centered preview crop, full-screen native preview crop, still and
gallery-edit output sizing, original LUT, original 1600-ISO-GRAINSNAP texture
using overlay blending instead of additional procedural grain. Original
FilterHelper's ROMA grain strength correction subtracts .08, clamps nonzero
strength to a minimum .1, and preserves zero when disabled.

The existing grain setting remains user-controlled. Full original random grain
flip/crop geometry and alternative ROMA stock-switch states have not been
verified against NOMO on a device; this is not a claim of pixel-perfect parity.

Square adaptive aperture is now 80% of beta 48's width and height. Panoramic
apertures stay inside the original bounded area rather than growing toward
the shutter. Photo processing resolution is independent of preview size.

# INS A Water blend correction

Inspected the phone's new camera-42 photo (1791193125293) and original
decompiled NOMO implementation in analysis/jadx/sources/o000000O/o000oOoO.java.
Its filters.get(6) stage randomly selects one Water texture, passes v / 10
to VideoTools/oo0ooO (GPUImageSoftLightBlendFilter), not Screen.
INS A's v=10 therefore means full opacity; lowering opacity is not the fix.

For opaque photograph pixels, the original shader reduces to:
result = mix(base, base * base + 2 * overlay * base * (1 - base), opacity).
Middle gray is neutral, black and white stay unchanged. Screen instead lifts
black to the overlay's gray value. KONO now uses the original polynomial in
Android GPU, CPU fallback, and web editing. Frames retain their original alpha.
This correction applies to Water stages, including manually selected frame sets.
Previously saved photographs are not rewritten.

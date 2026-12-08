# Lightroom Effects prototype

Android: hold a finished still in Gallery, then slide to the
`Lr` action. The viewer shows progress while it develops a draft. Save uses the existing Gallery edit flow; looking
at the draft performs no Gallery, Photos or cloud writes. Capture is unchanged.

The reference is the saved KONO LAB custom camera named Lightroom Effects, not an
Adobe XMP preset. The Android pass uses the McDonald's LUT, its camera-grain pass
and the same soft-light water texture, 35% chroma and 53% tone, plus linear-light
halation, diffusion and density grain. The style does not use a structural frame.
The draft is limited to 2,560 px on the longest side to bound memory. Diffusion
and grain are approximations, not pixel-exact copies of KONO LAB.

The source is the currently displayed Gallery edit, including its style and crop,
not the clean original sidecar. The Android port still needs on-device visual and
latency comparison against KONO LAB before expanding it to capture or exports.

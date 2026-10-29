# Frame implementation goals

## 135 M3 Mixture compositor

- Trace the original NOMO Mixture implementation for camera-22.
- Decode ValueMin +980 / ValueMax +1020 and ImageNames [frame].
- Reproduce its compositing and parameter selection on Android, without
  treating it as an ordinary overlay or a replace=1 recipe.
- Support this artwork in the universal Frames picker and enable selection
  only when the required rendering is implemented.
- Verify portrait/landscape output, transparency, geometry and CPU/GPU
  parity using USB device tests before release.

Status: pending. Priority: medium. Estimated effort: medium, uncertain until
the original Mixture implementation is traced.

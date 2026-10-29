#!/usr/bin/env python3
"""Freeze Single Use Lab's measured Pro 400H spectral response for Android.

This generator intentionally imports the local Single Use Lab/Spektrafilm project
instead of duplicating its implementation. The generated 32-cube contains the
film -> Crystal Archive print -> scanner color response. Spatial lens, halation,
grain, scan finishing, and vibrancy remain native Android stages.
"""

from __future__ import annotations

import argparse
import sys
from dataclasses import replace
from pathlib import Path

import numpy as np


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--single-use-lab", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()

    source_root = args.single_use_lab.resolve()
    sys.path.insert(0, str(source_root / "src"))

    from disposable_camera_app.color import apply_vibrancy, reconstruct_scene  # noqa: PLC0415
    from disposable_camera_app.profiles import get_camera_profile  # noqa: PLC0415
    from disposable_camera_app.renderer import DisposableCameraRenderer  # noqa: PLC0415

    size = 32
    encoded = np.empty((size, size * size, 3), dtype=np.float64)
    for blue in range(size):
        for green in range(size):
            for red in range(size):
                encoded[green, blue * size + red] = (
                    red / (size - 1),
                    green / (size - 1),
                    blue / (size - 1),
                )

    profile = replace(
        get_camera_profile("pro-400h"),
        # Spatial stages are applied at photo resolution by Android, not across
        # neighboring cells in this color cube.
        halation_amount=0.0,
        scatter_amount=0.0,
        print_glare_percent=0.0,
        scanner_blur_px=0.0,
    )
    renderer = DisposableCameraRenderer()
    rendered = renderer._render_color_negative(
        reconstruct_scene(encoded),
        profile,
        seed=0,
        fast_preview=False,
        grain_intensity=0.0,
        lut_resolution=17,
    )
    # Keep the spectral stage's range deterministic; Android provides the
    # final scan shoulder and scene-relative exposure fit.
    rendered = apply_vibrancy(rendered, -0.20)
    result = np.rint(np.clip(rendered, 0.0, 1.0) * 255.0).astype(np.uint8)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_bytes(result.tobytes())
    print(f"Wrote {args.output} ({result.size} bytes)")


if __name__ == "__main__":
    main()

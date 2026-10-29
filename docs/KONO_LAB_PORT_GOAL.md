# Goal: On-demand KONO LAB preset port

Status: deferred backlog, very distant. Priority: lowest. Estimated effort: long.
Added at the user's request on 2026-10-09. Do not start automatically.

Port only Konak Memory (Saturated) from KONO LAB into KONO CAM as an
on-demand gallery long-press action. Aim for faithful LAB output from the
original image; do not add it to live shooting or the normal camera catalog.
Use an unsaved draft with explicit Save, preserving the original and metadata.

Audit: workspace outputs/KONO LAB - Konak Memory Integration Audit.md.
Preliminary estimate: 40-80 engineering hours including parity and phone tests;
pixel-for-pixel identity is not guaranteed. Start with a 3-5 hour parity prototype
only after the user explicitly resumes this goal.

Preferred investigation: shared C++ native core for Android/Linux, Mac bridge
reference renders, fixed settings/seeds/dimensions, stage-by-stage pixel tests,
and bounded-memory profiling. Evaluate Halide only if profiling warrants it.
Cloud hosting is an alternative, not an approved service deployment.

Before implementation, confirm permission to include LAB's Spektra-derived
profile data and applicable notices; the user just requested its removal
from the APK. No port, hosting purchase, or deployment is authorized by
recording this goal.

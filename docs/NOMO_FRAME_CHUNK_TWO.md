# Chunk 2: INS 70 and McDonald's

## INS 70 (46)

Original local recipe: `assets/46/res/Skin46/Common/specific.json`.
One frame: `film-for-photo.png`.
One water overlay: `process-020-water.png`.
One vignette: `process-010-vignette.png`.
No alternate names or random-mirror flags occur in those stages.
Do not add artificial random rotation or variants to these singleton stages.

## McDonald's (49)

Original local recipe: `assets/49/1/res/Skin1/specific.json`.
One frame: `mcdonald-photo.png`.
One grain bitmap: `1600-ISO-GRAINSNAP-color.png`.
Catalog recipe additionally references `faddon-box` in portrait/landscape
Blend stages. That asset is absent from the extracted camera folder and
catalog. It must not be replaced with arbitrary art.
The Android stock-frame disable exception remains unchanged; frame geometry
and restoring stock artwork are outside this random-selection chunk.

## Verification

`test-frame-chunk-two.mjs` verifies singleton frame names, picker membership,
INS 70's singleton water texture and the explicitly missing box asset.
No changed rendering behavior or completed original fidelity is claimed.
Next chunk: Lunar Rabbits and 620 B, including 620 B's six frame alternatives.

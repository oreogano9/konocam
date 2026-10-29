# INS 70 transparent export (beta 37)

Android INS 70 captures a centered square photograph. The approved physical paper frame remains portrait-shaped, with a square photograph centered in its nearly-square original opening; neither the photograph nor paper artwork is stretched. Full-screen shooting uses a centered square native preview with crop-to-fill, retaining the existing color/monochrome preview setting.

Capture/import processing saves the existing white-matted JPEG and an additional lossless transparent PNG to the phone's photo library. The PNG also remains a hidden companion of the single local app-gallery record. Local deletion removes both files. Preset-preview saves export both when the selected frame is INS 70.

The coverage asset isolates the physical paper and photographic opening from the exterior. Outside it, white-matte removal recovers the shadow's alpha and color, avoiding a white halo on dark backgrounds. Other frames are unchanged. Detection supports the packaged lossless WebP frame path and explicit selection of the INS 70 frame on another camera.

The photograph is square; the full image including the paper frame is not. Existing photos are not retroactively changed. Cloud sync still sends its normal developed JPEG and original; the companion PNG is local/export-only in this pass. Preset replacement keeps its existing local JPEG path.

Validation: scripts/test-ins70.mjs tests square sizing, other-camera isolation and companion deletion conventions. The approved coverage was pixel-tested for opaque paper/photo and transparent exterior; compositing the cutout onto white reconstructs the source exactly. Android release build and unit tests are required before handing off the APK. Device capture/render verification remains separate.

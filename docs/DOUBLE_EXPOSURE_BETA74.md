# Double exposure - Beta 74

## Behavior

- The new physical overlapping-frame button enables double exposure on every Android camera profile. It is purple when enabled; a small dot marks the second-shot stage. Hold the button for 650 ms to abandon a pending pair without deleting the saved first photograph. Minilux GR cannot be switched off with a tap.
- Each exposure is independently developed and saved through the existing capture, Gallery, Photos and cloud-queue route. After the second exposure, a third, combined photograph is saved. Individual raw originals remain attached to their separate Gallery records.
- The combination uses NOMO's actual Screen equation, `1 - (1 - A) * (1 - B)`, not a 50/50 average. Each photographic layer is lossless until the finished JPEG export. Structural frames are omitted from the layers and applied once, using the first shot's frame choice. The composite original is a lossless PNG and cloud sync preserves its format and pair metadata.
- The first shot appears as a 38%-opacity composition guide in the existing live-view aperture. Its capture orientation is retained; the second shot is rotated into the first shot's coordinate space and proportionally cover-cropped, never stretched. Guidance can be disabled in Shooting settings without discarding the pair. The guide is capped at 1024 pixels only for display; saved results retain the existing camera output resolution.
- Minilux GR uses saved 135 GR adjustments for its first, B&W exposure and saved Minilux adjustments for its second, color exposure. The Single Use Lab override does not replace these recipes. Cameras samples, temporary previews, imports and gallery drafts also use both recipes, on the supplied single source.

## Recovery And Isolation

The native private pair journal and first layer survive app restarts. Capture-ID checks prevent replaying the first shot as its own second exposure or duplicating a completed composite. Blend failures retain both Gallery photographs and the durable capture journal, queue a retry while idle, and block further pair captures until recovery or explicit cancellation. Ordinary captures retain their existing durable handoff and overlapping processing.

Pending unframed layers are app-private and are deleted on completion or cancellation; they are not separate Gallery records or cloud samples. A normal photo's raw-original sidecar is not modified. Changing camera profiles starts a new pair on the next double-exposure capture, retaining the previous individually saved shot.

## Sources And Assets

- Fujifilm X100F workflow: https://fujifilm-dsc.com/en-int/manual/x100f/shooting/multi-exp/index.html . This supplies the first-shot superimposition workflow, not the blend equation.
- Local NOMO shader: `analysis/jadx/sources/com/blink/academy/nomo/VideoTools/o000OOo.java`, original class `AFGPUImageDoubleExposureFilter`, uses Screen blending.
- Built-in image generation produced `web/assets/minimal-camera/double-exposure-button.png` and `double-exposure-button-on.png`. Off prompt: front-on circular black matte-plastic button, two overlapping rectangular frame outlines, transparent background. On prompt: preserve the exact physical button and icon, illuminate the icon and circular rim purple. Both original full-resolution PNGs are preserved.

## Verification And Delivery

Automated verification covers Screen math, replay decisions, mixed-camera stage selection, guide sizing, persisted guidance, pending-state restoration, unavailable/recovery guards and serial acquisition only in paired mode. The normal application regression suite and Android unit tests must pass before packaging.

25 JavaScript regression scripts and 71 native tests passed. Signed Beta 74/code77 was published to the existing private AWS update path on the user's explicit request. The remote manifest, APK length and complete-object ETag match the local APK (SHA256 `b0e4010be8e7bd7195257c1bdfdaef8a8475dd4ca22074737517aa22268d0e73`). APK and filtered source are archived in iCloud; signing keys and credentials are excluded.

No Android debug device was connected during implementation. Live guide alignment, frame appearance, actual capture timings and complete paired-save/restart behavior still require physical-device verification. No Chrome tests were used. This build is a test candidate, not a device-validated stable release.

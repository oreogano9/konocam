# Android audit fixes: 2026-09-05

This is a targeted stability pass, not completion of every audit item.

## Implemented

- Save has an operation lock and releases it on success or failure. A late save updates its gallery record without switching the viewer or clearing another draft.
- Native preview results carry the exact edit recipe. Saving an edit replaces the old recipe alongside the developed image, so subsequent cloud uploads describe the new effect.
- Capture journals store whether hardware zoom was applied. Processing no longer decides this using the current camera lifecycle state.
- Recovery scans only journals inherited from the previous process. It yields between photos, defers to current captures, and stops scheduling in the background.
- Camera-ready completion waits for PreviewView STREAMING, with an eight-second failure timeout and session cancellation guard.
- Gallery preload defers while capture is busy; the initial shutter no longer directly starts thumbnail/metadata preparation.
- Removed repeated delayed cloud-settings initialization from camera startup. An in-flight settings read cannot overwrite fields changed while it was loading.
- Routine debug events batch persistence over one second. Existing explicit lifecycle flushes remain synchronous.
- Status messages have a global, accessible toast outside the hidden settings panel.
- Cloud upload acknowledgements compare the queued revision before deleting it. Finishing an old upload cannot remove a newer queued edit.
- Release version is 1.0.1 (2), using the existing production package and signing key. Video remains disabled; photo resolution limits are unchanged.

## Verification

- Existing web invariant checks plus executable gallery Save race tests.
- Android unit tests and lint, including native Java compilation.
- Signed release APK build and signature verification.
- No phone is attached; first-frame startup, background/resume, cloud integration, and physical shutter timing still need device testing.

## Remaining audit work

- Decouple sensor acquisition from final processing and replace the pending shutter counter with immutable per-shot jobs. This pass does not promise immediate burst capture or fix queued-intention cancellation on close.
- Implement masonry-aware Infinite gallery virtualization.
- Make processing metrics disjoint and expose effective photo resolution/memory limits clearly.
- Cloud file snapshots must be made immutable during upload. Revision-safe acknowledgement prevents losing newer work, but does not yet make all remote objects one atomic revision.
- Full web fallback edit-recipe parity and bounded recovery retry/backoff need further work.

No GitHub or store publication was requested or performed.

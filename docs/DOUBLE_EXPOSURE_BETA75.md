# Double Exposure Corrections - Beta 75

## Corrections

1. The double-exposure button explicitly enables pointer events, overriding the physical camera body's inherited non-interactive artwork policy. Its existing assets, hit target and Minilux GR behavior are retained.
2. The first shot is saved durably with its full-resolution original and an inexpensive, unfiltered Gallery preview. The live guide comes from the sensor image, using bounded JPEG decoding, EXIF correction, matching mirror/zoom handling and a 1024-pixel display limit. No LUT, grain, artwork or full-size processing runs for that first-shot guide.
3. Full development waits for the second capture. Both individual photographs are then developed and exported; the third combined photograph is saved as before. Normal cameras Screen-blend the normalized unfiltered exposures and apply the first camera's saved recipe once afterward. Minilux GR still uses its distinct 135 GR / Minilux layers, but neither layer is developed before the second shot.
4. The guide is absolutely positioned inside the live-view aperture, overriding the generic relative-positioned artwork image rule. Compact, square and panoramic preview use proportional cover scaling; ordinary full-screen sensor preview uses contain scaling, matching native PreviewView. The saved capture angle is preserved without stretching.
5. The actual native exposure event, which also triggers the exposure vibration, hides the guide immediately on shot two. Late pending-state refreshes cannot restore it. A failed acquisition restores guidance for retry; interrupted second-shot recovery suppresses it while blocked.

## Persistence And Safety

The first-shot original and private pair journal survive restarts. An unfinished first Gallery record is explicitly marked processing, so AWS does not upload the cheap preview. The record is replaced with the developed full-quality photograph after shot two; its original, ID and capture ordering remain intact. Cancellation or changing to another paired camera develops the retained first image rather than leaving an orphaned unfinished record. Raw fallback also clears unfinished state if guide creation fails.

Beta 74 pending pairs migrate their guide from their separately saved original. Guide URLs include their format version to avoid reusing a cached filtered guide. A completed second-shot recovery cannot create a new first exposure. The 1024-pixel limit applies only to display previews, never the saved originals or full-quality final processing.

## Verification

The JavaScript regression suite exercises normal-camera toggling, inherited hit-test policy, absolute guide positioning, cover/contain sizing, immediate hide on exposure, stale-refresh suppression, acquisition-failure restoration and Minilux GR stage behavior. Native tests validate Screen mathematics and capture-ID replay decisions; native compilation checks the deferred-save route. No debug phone was connected, so actual display alignment, camera timing and complete Photos/restart behavior remain pending device verification. No Chrome tests or agents were used.

25 JavaScript regression scripts and 71 native tests passed. Signed Beta75/code78 was published to AWS; its remote manifest, object size and ETag match the local APK. SHA256: `de58ec0bd9fb273c350b2a97ddd67f08cbd43c086dc6a14eb7041494ea73e57b`. APK and 932 secret-free source files were verified in the iCloud test archive. The known-broken Beta74 test archive was moved to recoverable Trash; the three stable versions and pre-double-exposure Beta73 rollback were retained.

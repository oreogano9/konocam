# Android Performance Audit: 2026-10-01

## Method And Safety

USB-connected Jelly Star, Android 16 / SDK 36. Automated instrumentation runs
in `com.konocam.app.debug`, separate from the installed release. No data clear,
production reinstall, shared Photos writes, cloud uploads, or gallery writes.
Actual CameraX JPEG capture uses the existing capture configuration and JPEG
quality 96. Temporary originals are deleted after processing. Preset payloads
come from the real catalog, defaults, decrypted LUTs, and native stack payload
builder. Spektra is disabled, as requested previously. No photo quality changes.

Two passing suites:

- Capture matrix: 27 capture/render pairs plus 3 queued native captures (30 shots).
- Lifecycle: 3 warm gallery returns, 1 cold return, 3 background/resume cycles,
  plus an idle WebView frame probe. Camera shutdown asserted in all background cycles.

The debug-only interface is appended by `prepareDebugPerformanceAssets`; it is
not present in release/benchmark builds. It exposes preset preparation and UI
transitions, not an exported native receiver. Tests invoke the real native
camera internally, without manual shutter tapping.

Results directories (relative to this repository):

- `output/performance/2026-10-01T17-24-22.606Z`: passing capture suite.
- `output/performance/2026-10-01T17-28-30.318Z`: passing lifecycle suite.
- Earlier `17-20-22.960Z` was a failed harness run: module-scoped JS readiness was
  inaccessible before the debug-only interface existed; not an app startup failure.

Each passing run contains samples, percentile tables, instrumentation output,
periodic CPU/RAM/GPU snapshots, resource summaries, and before/after thermal data.

## Results

| Measurement | Result |
| --- | --- |
| Activity recreation to ready, 3 launches | median 2,453 ms; range 2,374-2,920 ms |
| Non-flash capture feedback | typically 425-532 ms |
| Sustained native JPEG completion | median 871 ms; range 858-987 ms |
| Sustained processing, 6 shots | mean 1,266.5 ms |
| Sustained capture + processing + test overhead | mean 2,283.5 ms |
| Flash capture feedback | median 3,763 ms; range 3,598-4,290 ms |
| Flash JPEG completion | median 4,358 ms |
| McDonald's native renderer, current 1200-pixel limit | mean processing 475.7 ms |
| Warm gallery return | median 265 ms |
| Cold gallery return | 1,217 ms, one sample |
| Background resume to shooting | median 1,234 ms; range 1,177-1,359 ms |
| Background process CPU during 3-second windows | 94 / 115 / 188 ms |
| Warm transition maximum rAF gap | 33.8 / 50.8 / 84.8 ms |
| Cold transition maximum rAF gap | 152.7 ms |

The full-size preset output in this device/configuration was 2800 x 1867;
McDonald's used the existing 1200 x 800 heavy-profile limit. These are current
app settings, not a newly introduced low-quality benchmark route.

### RAM, CPU And GPU

Periodic main-process samples during capture:

- PSS median **457.6 MiB**, peak **550.3 MiB**.
- Graphics accounting median **247.4 MiB**, peak **260.4 MiB**.
- GPU driver process-memory accounting median **230.6 MiB**, peak **231.5 MiB**.
- Main-process CPU sampled peak **383%**, or approximately 3.83 occupied cores,
  not 383% of the entire phone. Sample mean 121.7%; this includes startup/flash waits.
- Android attributed about **3,132 ms** of additional GPU-active work to the debug
  app UID across the sampled capture run. This is not reliable whole-GPU utilization.
- Direct Mali frequency counters are permission-denied; no root or permissions bypass.

Lifecycle-only run: PSS median **201.8 MiB**, peak **216.5 MiB**; graphics peak
**60.5 MiB**. The capture run's substantially larger graphics footprint warrants
inspection of large texture/bitmap lifetimes, not an automatic conclusion of a leak.

The phone was already at Android thermal status **3 (SEVERE)** before the capture
suite; every recorded capture remained at 3. Battery temperature at the start was
39 C. This is a hot-device result, NOT an unthrottled performance baseline.

### Calculations

For the six sustained processed shots:

- Decode/orientation/crop/resize: **683.8 ms = 54.0%** of processing.
- GPU/LUT/darkroom/readback interval: **241.8 ms = 19.1%**.
- Overlay preparation/drawing: **150.0 ms = 11.8%**.
- JPEG encode and uninstrumented remainder: **190.8 ms = 15.1%**.
- Processing-thread CPU / wall time: **88.9%**. There is substantial CPU-side work;
  a GPU-only rewrite is not established as the highest-payoff fix.
- Sequential capture-and-render throughput: about **0.44 photos/sec** in this
  deliberately serial harness. This is not the production durable-capture queue limit.
- Three queued CameraX requests completed after 921 / 1656 / 2342 ms relative to
  each request; their 100 ms spacing means the third finished about 2.54 seconds
  after burst start. All succeeded, but queueing increases latency.
- Warm versus cold return saved about **952 ms (78%)** in these samples.
- If normalization alone became 25% faster, the model predicts about **171 ms**
  saved per processed shot. If GPU/LUT became 25% faster, about **60 ms**. These
  are arithmetic projections, not measured improvements.

First shader/renderer use took 874 ms versus 215 / 194 ms on the next two normal
shots. Compilation/initialization is a plausible contributor, not isolated proof:
temperature, image content, allocation, and CPU scheduling also differed.

## Prioritized No-Quality-Loss Work

1. Instrument decode, EXIF transform, center crop, and resize separately. Then
   combine orientation/mirroring/crop into one destination transform where
   pixel-equivalence tests confirm the same sampling. Avoid multiple large bitmaps.
2. Bound decoded overlay and GL texture lifetimes. Keep shader programs/LUTs warm
   while shooting, but trim large image buffers under memory pressure or sustained
   backgrounding, on the correct serialized GL executor. Do not clear them per shot.
3. Consider bounded JPEG output-buffer preallocation: current encoding capacity
   starts at the raw JPEG size even when processed output is much smaller.
   Benchmark growth costs versus retained allocation; encoded bytes must match.
4. Prewarm shader pipelines after camera readiness, only in foreground idle time.
   Avoid moving expensive compilation into startup or delaying an incoming shutter.
5. Record flash AE/preflash/AF events using Camera2 capture results. Flash's multi-
   second acquisition penalty is before effects processing; speed fixes must not
   disable flash, reduce quality, or falsely signal exposure earlier.
6. Inspect the cold-gallery-return frame stall. Schedule gallery DOM/thumbnail
   work outside reveal animation and camera binding; retain the existing short
   warm-return optimization without keeping the camera active in background.
7. Repeat under cooled, stable conditions with more repetitions, fixed scene and
   orientation, and an isolated profileable release build. Separate first-use and
   warmed runs; validate every optimization against photo bytes/dimensions and burst reliability.

## Limits

- Capture feedback includes main-thread dispatch and blackout callback scheduling.
  It is not the exact sensor exposure timestamp. Physical red-button firmware
  delay and short/long-press interpretation are not included in direct native tests.
- Activity launches are not cold-process launches. The installed release startup
  remains unmodified and was not cleared.
- Readiness and transition completion are polled at 100 ms intervals, so those
  measurements include polling and WebView/instrumentation overhead.
- Native capture and rendering are real, but full bridge queueing, fsync, local
  gallery writes, Photos export, cloud traffic, and deferred lab development are not
  exercised. McDonald's specialized bridge assembly is not covered by direct renderer timing.
- Most groups have 3 samples. Their p95 is effectively their maximum, not a
  statistically stable tail-latency estimate. Modes were not randomized.
- Background CPU includes the instrumentation process and framework maintenance;
  it does not establish continuous background processing. Camera was verified off.
- PSS/CPU exclude separate WebView-renderer and camera-service processes.
- rAF gaps measure WebView scheduling, not compositor deadlines or shader GPU duration.
- Final `gfxinfo` dumps happened after the instrumentation process exited and are
  unavailable. The passing lifecycle report uses the live rAF probe instead.
- ADB sampling adds overhead; thermal throttling and debug execution affect absolute times.

## Repeat

```sh
ANDROID_SERIAL=JELLYS0000015609 npm run android:perf
ANDROID_SERIAL=JELLYS0000015609 npm run android:perf:lifecycle
ANDROID_SERIAL=JELLYS0000015609 KONO_BENCH_REPETITIONS=10 npm run android:perf
npm run test:perf-tools
```

Keep the phone unlocked and stationary. Test photos remain private temporary files.
Do not run the old macrobenchmark's `pm clear` setup against your production package.
Nothing in this pass was pushed or published; the installed release is unchanged.

## Verification

Debug app and instrumentation APK build passed. Both automated device suites
passed. Resource-parser unit tests: 3 passed. Script syntax and `git diff --check`
passed. `npm run check:web` passed transition invariants but failed the existing
native long-press/GIF/video invariant checks; those features were not modified
by this performance-test pass. Do not describe the whole repository as fully verified.

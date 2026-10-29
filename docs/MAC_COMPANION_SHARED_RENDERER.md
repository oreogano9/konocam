# Mini Mac companion: reuse Android, do not port its look

Investigation and local prototype: 2026-10-21. A separate Mac companion and
renderer-only APK have now been built. No phone APK, installed Mac application,
physical phone or public release was changed. The initial investigation below
is retained as historical evidence.

## Implemented local prototype

App and source:
`/Users/konradparada/Documents/ChatGPT/Jelly Modded phone/kono-companion/`

The app is `dist/KONO Companion.app`. Its native Mac interface opens
RAW/JPEG/PNG, selects among 57 compiled APK camera recipes and associated frames,
previews actual Android output, and explicitly exports JPG plus transparent PNG
when supported. Originals are protected against export overwrite. Source
capture timestamps, subseconds and timezone tags are retained when present.

The new `android/companion-renderer` target compiles the app's existing image
classes, LibRaw and packaged artwork. Build-time recipe preparation reuses the
APK's actual compiler functions/defaults and LUT bytes. No second Core Image
implementation was added. The dedicated `KONO_Companion` AVD uses package
`com.konocam.renderer`, no internet permission and no gallery/cloud code.
App-private ADB file jobs never select an attached physical phone.

Four Swift tests, 57 recipe assertions, the worker geometry/isolation self-test
and nine complete render/export cases pass. Cases include synthetic JPEG/PNG,
synthetic Bayer DNG, INS A/INS 70/135 P/620 B frames, ROMA, FUNSAVER and Minilux
GR. Repeated output is byte-identical within this emulator. Capture date,
subseconds/timezone and transparent PNG alpha were checked. The Packwood Lake
reference rendered in INS A at 2688 × 4032; its reported first-render processing
time was 5826 ms, excluding boot, transfer and repeat verification. Native Mac
UI was visually checked. The fresh worker passes the portrait geometry check
that the old installed test APK failed; this does not establish the root cause
of that old artifact's failure.

See the companion's `README.md` for build/test commands and evidence paths.
The user chose **local only**, not iCloud. Remaining acceptance: real Sony ARW,
same-job physical-phone pixel comparison, and private per-photo/settings import.
Pipeline reuse is implemented; literal physical-phone pixel parity is not yet
proven. No AWS/GitHub release was published.

## Recommendation

A small native Mac interface backed by a headless local Android rendering worker is the strongest first route to APK parity. The interface handles files, camera/style selection, preview and explicit export. The Android worker owns all decoding and processing. There is no second Swift/Core Image implementation of the photographic look.

This is local processing: no AWS account, cloud upload, processing subscription or attached phone is required for the proposed emulator-backed mode. The worker must expose a file-based job API; controlling Android screen coordinates is not a production solution.

## Why the existing Mac app is not the reference

The installed app is `/Applications/✧ Fav Apps ✧/KONO CAM.app`. Its source is available at `/Users/konradparada/Documents/Codex/Misc2/Disposable-Camera/macos/KonoCompanion`.

`ImagePipeline.swift` and `AndroidFilmKernels.swift` implement the look separately using Core Image kernels, filters, color-cube decoding and image composition. Similar equations do not establish parity for decoding, rounding, sampling, grain, artwork transforms or processing order. The existing parity goal explicitly makes the Android APK authoritative.

## Reuse boundary

Keep these Android components as shared source, not copied forks:

1. `KonoRawDecoder`: the same LibRaw binary, camera white balance, sRGB conversion, quality and full-size settings. RAW must not go through Apple's demosaicer first.
2. `KonoImageProcessor`, `KonoImageNormalizer`, `KonoGpuProcessor` and their film/darkroom/softness helpers: normalization, effect order, LUTs, photographic effects and frame composition.
3. The same camera catalog, decrypted LUT bytes, artwork assets and camera recipe/default compilation as the APK. Do not maintain a separately translated preset table on Mac.
4. Saved native stack, intensity and overlay selections. Grain is derived from the recipe's grain selection; artwork choices/transforms are also seed-driven. Reopening an edit must reuse these rather than choose again.
5. Android export and metadata handling, including JPG plus transparent PNG companions where applicable. Preview and export use the same recipe; thumbnails are never promoted to final output.

Use a renderer-only build target that compiles these source files and packaged assets from the Android project. Do not ship a second full camera/gallery/AWS app merely to process files. Do not run camera capture, cloud sync or gallery-writing APIs in the worker.

The current Android decoder has 64 MB input / 32 MP RAW limits. Keep those visible for the first proof; raising them safely is a separate memory-validation task. Sony a6400 files fit the sensor-resolution limit, but actual RAW files still need testing.

## Small first interface

- Open or drag in RAW/JPEG/PNG. Keep the original untouched.
- Select a camera/style and optional frame; retain that selection's complete recipe and seed.
- View a fitted preview with processing/cancel state.
- Export explicitly to a user-chosen folder, with collision protection and optional PNG companion.

No cloud gallery, camera capture, video, account setup or background import is necessary for this companion's first version. Batch processing can follow the same serial worker queue after single-photo correctness is established.

## Local job boundary

The Mac launcher starts only its designated emulator and talks to its renderer via ADB/local transport. It must never silently select an attached physical phone. Files stay in a dedicated app-private job directory on Android and a private temporary directory on Mac.

A job references the original file, full APK-compiled recipe/LUT/artwork identity, output geometry, selected seeds and engine version. The result includes a preview or final JPG/PNG, processing backend, dimensions and capture metadata. Process jobs serially; token cancellation rejects stale previews. Job completion/error removes temporary source and output copies. The Android worker writes no ordinary KONO gallery records and cannot enqueue AWS/hotspot uploads.

Use explicit job identifiers and directory containment checks, bounded reads, atomic outputs and useful failure messages. Do not add an unauthenticated network listener or expose a renderer on the LAN. An ADB-mediated local file protocol is sufficient for the first version.

## What is verified on this Mac

Apple Silicon (`arm64`) and Apple's Hypervisor.Framework are available. The existing AVD `KONO_Mac_Test` is an Android 35 ARM64 image configured with 2 GB guest RAM. This is its guest allocation, not a measurement of total Mac memory consumption.

The emulator booted headlessly using the installed SDK. Its existing debug package is `1.0.6-beta.3-debug`, version code 92. Its installed release package is older (`1.0.6-beta.1`); the test run used only the debug target. No APK was rebuilt or installed. The debug APK already includes `libandroidraw.so` and `libraw.so` for ARM64.

Five existing instrumentation tests ran against that installed debug target:

| Check | Result |
| --- | --- |
| Camera LUT changes JPEG colors | Passed |
| Transparent edges apply alpha once across blend modes | Passed |
| Camera-region frame loads from packaged NOMO artwork | Passed |
| GPU darkroom matches its CPU flat-tone/orientation assertions | Passed |
| Packaged portrait artwork overrides landscape preview geometry | Failed at `KonoStylePreviewSessionsInstrumentedTest.java:91` |

The failure is a portrait-preview geometry assertion in the installed build. Its root cause has not been established, and it must not be dismissed as emulator behavior or assumed fixed by newer source. Resolve it using a fresh dedicated worker build before claiming frame parity.

The test body's reported runtime was 0.694 seconds for all five synthetic checks. That is not a full-resolution photo benchmark, cold-start time or proof of RAW throughput. A real Sony RAW and representative full-resolution JPEG/PNG have not been processed through a companion API yet.

Probe logs: `/private/tmp/kono-mac-renderer-probe.log` and `/private/tmp/kono-mac-renderer-tests.log`. These are temporary diagnostics, not application outputs.

## Meaning of 1:1

Reusing the actual Android source and assets gives pipeline/recipe parity without another visual approximation. It does not by itself prove identical decoded pixels on a phone and emulator: Android versions, GPU drivers, floating-point math, texture interpolation and JPEG encoding can differ. The APK has a CPU fallback, so record the backend and never silently compare a CPU result to a GPU result as if they were equivalent.

Lock the source bytes, engine/assets version, recipe, crop/output size, white balance and seeds. Compare decoded final pixels rather than JPEG file hashes, which also reflect metadata and encoding. Measure channel error and crop/frame geometry and inspect portrait/landscape/square cases, B&W, grain-heavy looks, INS A/INS 70/135 P/620 B and special recipes. Display comparisons must use sRGB color management; phone and Mac display hardware are a separate source of visible differences.

If literal bit-identical output from the physical phone is mandatory, a phone-backed rendering transport is a fallback, but then the Mac companion is no longer standalone. Do not market the emulator route as byte-identical without measured evidence.

## Original proposed milestone (now partially completed)

The renderer-only runner, native interface, JPEG/PNG/synthetic DNG rendering and
portrait-frame checks are implemented. Next acceptance work is a real Sony RAW
and the same-job comparison against a physical Android phone. Keep the phone
APK and existing Mac app unchanged during this proof.

## REA and references

The requested REA repository was inspected. REA is reserved for an opaque binary/behavior gap if one actually requires reverse engineering. The renderer, old Mac implementation and RAW decoder integration are already available as source, so no reverse-engineering install or binary decompilation was needed for this investigation.

- REA: https://github.com/morluto/rea
- Headless emulator launch: https://developer.android.com/studio/run/emulator-commandline
- Hardware acceleration: https://developer.android.com/studio/run/emulator-acceleration
- Local transport/ADB forwarding: https://developer.android.com/studio/run/emulator-networking-interconnect

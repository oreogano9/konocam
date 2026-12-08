# Mac Cloud Hand-off and Faster Develop - 1.0.6-beta.14

Published on 2026-11-15: https://github.com/oreogano9/kono-updates/releases/tag/beta
APK SHA-256: c41e87d8a34e91b3b3c085fdf7e3166d4d6a12b1793708322de9dfeff2d36884
Size 128691257 bytes. Signed with the existing KONO key. Public manifest
version/hash verified. Stable (1.0.5) is unchanged. Archived in the KONO CAM
iCloud folder under Test APK - Mac Cloud Hand-off and Faster Develop - v1.0.6-beta.14.

Code 103. Beta only. Stable (1.0.5) is unchanged.

## Mac takes over the cloud upload queue (new)

KONO Mac Mods 1.2 has a new import stage, "Upload the phone's cloud queue from
this Mac" (Settings > KONO CAM Cloud, on by default). With the phone on USB:

1. The Mac asks the app (adb broadcast to `KonoMacHandoffReceiver`) to export
   a batch: up to 12 queued photos / 200 MB, copied with their exact upload
   plan to `Android/data/com.konocam.app/files/MacHandoff/<id>/`. The plan is
   built by the same code the phone uploader uses (`buildUploadPlan`), so keys,
   manifest, recipe and hashes are identical.
2. The Mac pulls the batch, checks every file's size and SHA-256, uploads the
   revision files with its own `codex-album-uploader` AWS profile, re-checks
   the `_deleted/` tombstones, and only then publishes the photo manifest and
   the `_shared/photos/` entry.
3. The Mac reports the finished ids back; the phone clears each queue entry
   only if it is unchanged since the export, and writes the normal receipt
   (`uploadedBy: mac`). Edited-since-export photos stay queued.

Safety: the receiver needs `android.permission.DUMP`, which only adb shell
holds, so other apps cannot trigger it. No credentials go to or from the
phone; photos and originals stay on the phone. If cloud sync is off in the
app, the Mac leaves the queue alone.

Tested on the Jelly Star: a dry-run export and a real 2-photo batch, checked on
S3 (revision files, manifest, shared entry, content types), then a full drain
by the Mac Mods timer.

## Faster develop

The rotate/crop step in normalize took about 2.4 s for a 12 MP portrait shot:
the Canvas draw used anti-aliasing, which forces Skia's slow path. Now:

- An exact quarter turn / flip at 1:1 scale is done as tiled pixel moves on
  4 threads: about 0.25 s, pixel-identical to the old draw (instrumented test
  covers all 8 EXIF orientations, mirrored and not, odd sizes).
- Scaled draws keep bitmap filtering but drop the anti-alias flag (it only
  touched the outermost pixels; the photo always covers the canvas).

## Gallery black screen (fixed)

Measured on the Jelly Star: every camera -> gallery switch showed 130-165 ms of
solid black.

- A style rule hid the whole gallery during the slide whenever gallery
  rotation was enabled, even holding the phone upright. It now applies only
  when the gallery will actually rotate (entered sideways).
- The "orientation pending" state hid the gallery for a frame or two after
  every switch; same scoping.
- The gallery is now drawn quietly a few seconds after the camera is ready, and
  again at the start of a drag towards it, so the first visit is not empty.

After: 0 black frames in 8 consecutive switches and in the first switches
after a fresh launch.

## Phone measurements (Jelly Star, before this build's develop change)

- Camera -> gallery 0.16-0.19 s; warm return reveal starts after 22-150 ms;
  cold return ~1.1 s.
- Viewfinder snapshot 58-82 ms.
- Capture 1.4-1.5 s; normalize 1.1-1.5 s; colour 0.26-0.3 s; overlays
  0.12-0.17 s; gallery write 0.7-0.8 s; Photos export 0.17-0.24 s.

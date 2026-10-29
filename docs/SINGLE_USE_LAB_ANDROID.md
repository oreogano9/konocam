# Single Use Lab Android Route

## Behavior

Settings contains a persisted `Single Use Lab · Pro 400H processing` checkbox. It is off by default. When enabled, still capture, gallery preset previews, and Settings photo imports use the alternative developer. A capture snapshots the checkbox value at shutter time, so a queued photo cannot change routes later.

The route replaces the selected KONO camera's normal LUT, effects, and frame stack. Gallery metadata retains the selected camera identity so existing gallery behavior and preset selection continue to work.

## Port

The measured color response is generated from the local Single Use Lab project at `/Users/konradparada/Documents/Codex/Spektrafilm`. `scripts/export-single-use-lab-profile.py` runs its Pro 400H negative, Fuji Crystal Archive print, scanner, and `-20` vibrancy color stages over a 32-cube. The checked-in `pro-400h-32.rgb` lets Android run without Python or desktop dependencies.

Android applies the photo-resolution stages natively: 49% low-fi downscale, 15% one-element lens softness, 25% print glare with 70% roughness and 50% blur-inspired response, restrained halation, lens falloff, and 340% density-aware grain. The GPU route is primary; the bounded CPU fallback preserves LUT, scan shoulder, grain strength, and falloff.

This is a mobile port, not a pixel-identical desktop render. Scene-global desktop operations and large convolution kernels are represented by bounded native equivalents to keep full-resolution capture practical on the Jelly Star.

## Regeneration

```bash
/Users/konradparada/Documents/Codex/Spektrafilm/.venv/bin/python \
  scripts/export-single-use-lab-profile.py \
  --single-use-lab /Users/konradparada/Documents/Codex/Spektrafilm \
  --output android/app/src/main/assets/single-use-lab/pro-400h-32.rgb
```

Expected asset size is 98,304 bytes. Current SHA-256 is `cde8f51fa37f1e272f54dbfcfb2a0998ab3985cfbcf2745df6dfc23772c9e459`.

Single Use Lab/Spektrafilm is GPL-3.0 licensed. Review attribution and redistribution obligations before publishing builds containing its derived profile data.

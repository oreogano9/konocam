# KONO Cloud Photo Package

Version: 1

KONO cloud sync is non-destructive. The Android app uploads immutable source media and a developed rendition; the macOS companion downloads the source and applies a versioned edit recipe locally.

## Object Layout

```text
albums/KONO CAM/<photo-id>/original.jpg
albums/KONO CAM/<photo-id>/developed.jpg
albums/KONO CAM/<photo-id>/thumbnail.jpg
albums/KONO CAM/<photo-id>/recipe.json
albums/KONO CAM/<photo-id>/manifest.json
```

`manifest.json` is uploaded last. Clients must ignore a directory until this object exists and decodes successfully. Re-uploading any object is idempotent.

## Manifest

```json
{
  "schemaVersion": 1,
  "id": "7D56A8B2-24D1-4C81-A31F-223B06D72C6D",
  "createdAt": "2026-08-07T09:35:00Z",
  "updatedAt": "2026-08-07T09:35:00Z",
  "deviceId": "android-installation-id",
  "cameraName": "TOY X",
  "filterFilename": "camera-14",
  "width": 4032,
  "height": 2688,
  "mediaType": "photo",
  "originalKey": "albums/KONO CAM/<photo-id>/original.jpg",
  "developedKey": "albums/KONO CAM/<photo-id>/developed.jpg",
  "thumbnailKey": "albums/KONO CAM/<photo-id>/thumbnail.jpg",
  "recipeKey": "albums/KONO CAM/<photo-id>/recipe.json",
  "originalSHA256": "hex digest",
  "developedSHA256": "hex digest"
}
```

Only still photos are synchronized in version 1. Spektra is deliberately excluded.

## Edit Recipe

```json
{
  "schemaVersion": 1,
  "filterFilename": "camera-14",
  "filterIntensity": 1.0,
  "rotationQuarterTurns": 0,
  "overlaySeed": 0,
  "includesCameraDefaults": true,
  "konoEffects": {
    "nomoGrain": 5,
    "dust": 0,
    "lightLeak": 0,
    "vignette": 3,
    "disposableSoftness": 0
  },
  "crop": null,
  "adjustments": {
    "exposure": 0,
    "contrast": 0,
    "highlights": 0,
    "shadows": 0,
    "whites": 0,
    "blacks": 0,
    "saturation": 0,
    "temperature": 0,
    "tint": 0,
    "clarity": 0,
    "dehaze": 0,
    "sharpen": 0,
    "vignette": 0,
    "enhance": 0
  }
}
```

Crop coordinates are normalized to the rotated source image and use top-left origin:

```json
{ "x": 0.1, "y": 0.1, "width": 0.8, "height": 0.8 }
```

The recipe is a portable intent. Slight rendering differences between Android OpenGL and macOS Core Image are acceptable, but filter order and ranges must remain stable.

## Processing Order

1. Decode and normalize the original orientation.
2. Rotate in 90-degree increments.
3. Crop.
4. Apply the selected KONO camera LUT. Apply camera defaults only when `includesCameraDefaults` is false; otherwise use the explicit effect values in the recipe.
5. Apply manual tone/color controls.
6. Apply clarity, dehaze, sharpening, vignette, and Enhance.
7. Apply supported KONO overlays.
8. Encode the exported rendition with embedded sRGB color profile.

## Sync Rules

- Android writes its local app gallery first. Cloud upload is asynchronous and must never delay or invalidate capture.
- Android queues every still-photo package durably, but permits network transfer only while the gallery is open or while the app is in the background. Entering camera mode cancels active cloud work; an interrupted package remains queued for retry.
- Android uses retryable background work and uploads `manifest.json` last.
- macOS downloads manifests and thumbnails first. Originals/developed files are fetched only when opened or exported.
- macOS caches downloaded objects under Application Support and may operate offline after an object is cached.
- A Mac edit uploads a new `recipe.json`, optional `developed.jpg`, thumbnail, and finally an updated manifest. It never overwrites `original.jpg`.
- A Mac deletion first uploads `_deleted/<photo-id>.json`, then removes the photo package. Android checks this tombstone before queued uploads and historical backfill, so a deleted cloud photo cannot be reintroduced by the phone.
- Local Mac albums are stored independently of S3. An album can be linked to a local folder; its generated files are renumbered to match the current drag order on every sync.
- Credentials must not be committed. Production should use restricted Cognito credentials or a presigning API; direct IAM keys are supported only as a private prototype and must be scoped to this bucket/prefix.

## Minimum S3 Permissions

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject", "s3:ListBucket"],
      "Resource": [
        "arn:aws:s3:::BUCKET_NAME",
        "arn:aws:s3:::BUCKET_NAME/albums/KONO CAM/*"
      ]
    }
  ]
}
```

Do not grant bucket-administration permissions. `DeleteObject` is required by the Mac companion only for photo-package deletion and should remain restricted to the `albums/KONO CAM/*` object prefix.

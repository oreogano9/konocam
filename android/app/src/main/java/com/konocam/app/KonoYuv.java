package com.konocam.app;

import java.nio.ByteBuffer;

/** YUV_420_888 planes (any row/pixel stride) to tightly packed NV21, the layout YuvImage encodes. Pure. */
final class KonoYuv {
    private KonoYuv() { }

    static byte[] toNv21(int width, int height,
            ByteBuffer y, int yRowStride, int yPixelStride,
            ByteBuffer u, ByteBuffer v, int uvRowStride, int uvPixelStride) {
        byte[] out = new byte[width * height + 2 * ((width + 1) / 2) * ((height + 1) / 2)];
        int pos = 0;
        if (yPixelStride == 1 && yRowStride == width) {
            y.duplicate().get(out, 0, width * height);
            pos = width * height;
        } else {
            ByteBuffer ys = y.duplicate();
            byte[] row = new byte[yRowStride];
            for (int r = 0; r < height; r++) {
                ys.position(r * yRowStride);
                int length = Math.min(yRowStride, ys.remaining());
                ys.get(row, 0, length);
                for (int c = 0; c < width; c++) out[pos++] = row[c * yPixelStride];
            }
        }
        int chromaWidth = (width + 1) / 2, chromaHeight = (height + 1) / 2;
        ByteBuffer us = u.duplicate(), vs = v.duplicate();
        for (int r = 0; r < chromaHeight; r++) {
            int base = r * uvRowStride;
            for (int c = 0; c < chromaWidth; c++) {
                int index = base + c * uvPixelStride;
                out[pos++] = vs.get(index); // NV21 is V first, then U
                out[pos++] = us.get(index);
            }
        }
        return out;
    }

    /** EXIF orientation for a JPEG from a sensor mounted at sensorDegrees, phone turned displayDegrees. */
    static int exifOrientation(int sensorDegrees, int displayDegrees, boolean front) {
        int degrees = front ? (sensorDegrees + displayDegrees) % 360 : (sensorDegrees - displayDegrees + 360) % 360;
        switch (degrees) {
            case 90: return 6;   // ORIENTATION_ROTATE_90
            case 180: return 3;  // ORIENTATION_ROTATE_180
            case 270: return 8;  // ORIENTATION_ROTATE_270
            default: return 1;   // ORIENTATION_NORMAL
        }
    }
}

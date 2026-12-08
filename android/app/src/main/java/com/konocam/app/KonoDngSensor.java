package com.konocam.app;

import android.graphics.Bitmap;
import android.graphics.Rect;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Fast reader for the phone's own DNGs (uncompressed 16-bit Bayer, as written by Android's DngCreator).
 * Reads the sensor mosaic straight from the file, then demosaics only what is needed: a cheap half-size
 * image for framing, and a full-resolution Malvar-He-Cutler demosaic of just the cropped region.
 * Colour: black/white level, as-shot white balance, the DNG forward matrix to sRGB, sRGB gamma. The
 * fitted JPEG colour match runs afterwards, so this only has to be close, not perfect.
 * Anything unexpected throws, and the caller falls back to the platform decoder.
 */
final class KonoDngSensor {
    final int width, height;
    private final short[] cfa;
    /** Colour (0 R, 1 G, 2 B) at CFA position (y & 1) * 2 + (x & 1). */
    private final int[] pattern = new int[4];
    /** Per CFA position: raw value -> white-balanced, normalised value. */
    private final float[][] norm = new float[4][];
    /** White-balanced camera RGB -> linear sRGB. */
    private final float[] matrix;
    private static final int GAMMA_STEPS = 4096;
    private static final int[] GAMMA = new int[GAMMA_STEPS + 1];
    static {
        for (int i = 0; i <= GAMMA_STEPS; i++) {
            double v = i / (double)GAMMA_STEPS;
            v = v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
            GAMMA[i] = (int)Math.round(Math.max(0, Math.min(1, v)) * 255);
        }
    }
    /** XYZ (D50) -> linear sRGB (D65), Bradford adapted. */
    private static final float[] XYZ_D50_TO_SRGB = {
        3.1338561f, -1.6168667f, -0.4906146f,
        -0.9787684f, 1.9161415f, 0.0334540f,
        0.0719453f, -0.2289914f, 1.4052427f
    };

    private KonoDngSensor(int width, int height, short[] cfa, int[] pattern, float[] black, float white,
                          float[] neutral, float[] forward) {
        this.width = width;
        this.height = height;
        this.cfa = cfa;
        System.arraycopy(pattern, 0, this.pattern, 0, 4);
        float[] gain = new float[3];
        for (int c = 0; c < 3; c++) gain[c] = neutral != null && neutral[c] > 0 ? 1f / neutral[c] : 1f;
        // Normalise so green (usually ~1) is the reference; values over 1 clip to white.
        float g = gain[1];
        for (int c = 0; c < 3; c++) gain[c] /= g;
        for (int p = 0; p < 4; p++) {
            float[] table = new float[65536];
            float range = Math.max(1f, white - black[p]);
            float k = gain[pattern[p]] / range;
            for (int v = 0; v < 65536; v++) table[v] = Math.max(0f, (v - black[p]) * k);
            norm[p] = table;
        }
        matrix = forward == null ? new float[]{1, 0, 0, 0, 1, 0, 0, 0, 1} : multiply(XYZ_D50_TO_SRGB, forward);
    }

    // ---- parsing --------------------------------------------------------------------------------------

    static KonoDngSensor open(File file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r"); FileChannel channel = raf.getChannel()) {
            long size = channel.size();
            if (size < 64 || size > Integer.MAX_VALUE) throw new IOException("Bad DNG size");
            MappedByteBuffer map = channel.map(FileChannel.MapMode.READ_ONLY, 0, size);
            byte b0 = map.get(0), b1 = map.get(1);
            if (b0 == 'I' && b1 == 'I') map.order(ByteOrder.LITTLE_ENDIAN);
            else if (b0 == 'M' && b1 == 'M') map.order(ByteOrder.BIG_ENDIAN);
            else throw new IOException("Not a TIFF");
            if ((map.getShort(2) & 0xffff) != 42) throw new IOException("Not a TIFF");

            Ifd raw = null;
            float[] neutral = null, forward1 = null, forward2 = null;
            int illuminant1 = 0, illuminant2 = 0;
            ArrayDeque<Long> pending = new ArrayDeque<>();
            Set<Long> seen = new HashSet<>();
            pending.add(map.getInt(4) & 0xffffffffL);
            while (!pending.isEmpty() && seen.size() < 32) {
                long offset = pending.poll();
                if (offset < 8 || offset + 2 > size || !seen.add(offset)) continue;
                Ifd ifd = Ifd.read(map, (int)offset, size);
                if (ifd.photometric == 32803 && raw == null) raw = ifd;
                if (ifd.neutral != null) neutral = ifd.neutral;
                if (ifd.forward1 != null) forward1 = ifd.forward1;
                if (ifd.forward2 != null) forward2 = ifd.forward2;
                if (ifd.illuminant1 != 0) illuminant1 = ifd.illuminant1;
                if (ifd.illuminant2 != 0) illuminant2 = ifd.illuminant2;
                for (long sub : ifd.subIfds) pending.add(sub);
                if (ifd.next != 0) pending.add(ifd.next);
            }
            if (raw == null) throw new IOException("No CFA image");
            if (raw.compression != 1 || raw.bits != 16 || raw.samples != 1) {
                throw new IOException("Unsupported CFA layout (compression " + raw.compression + ", bits " + raw.bits + ")");
            }
            if (raw.cfaPattern == null || raw.width < 16 || raw.height < 16 || raw.stripOffsets == null) throw new IOException("Incomplete CFA tags");
            long pixels = (long)raw.width * raw.height;
            if (pixels > 64_000_000L) throw new IOException("Sensor too large");
            short[] cfa = new short[(int)pixels];
            int filled = 0;
            for (int s = 0; s < raw.stripOffsets.length && filled < cfa.length; s++) {
                long off = raw.stripOffsets[s];
                long bytes = raw.stripCounts != null && s < raw.stripCounts.length ? raw.stripCounts[s] : (cfa.length - filled) * 2L;
                int count = (int)Math.min(bytes / 2, cfa.length - filled);
                if (off < 0 || off + count * 2L > size) throw new IOException("Truncated DNG");
                ByteBuffer slice = map.duplicate().order(map.order());
                slice.position((int)off);
                slice.asShortBuffer().get(cfa, filled, count);
                filled += count;
            }
            if (filled < cfa.length) throw new IOException("Truncated CFA data");
            // Use the daylight (D65 = 21) calibration; the fitted JPEG match absorbs the rest.
            float[] forward = illuminant2 == 21 && forward2 != null ? forward2 : forward1 != null ? forward1 : forward2;
            if (raw.opcodes2 != null) applyGainMaps(raw.opcodes2, cfa, raw.width, raw.height, raw.black);
            return new KonoDngSensor(raw.width, raw.height, cfa, raw.cfaPattern, raw.black, raw.white, neutral, forward);
        }
    }

    private static final class Ifd {
        int width, height, bits = 16, samples = 1, compression = 1, photometric;
        long[] stripOffsets, stripCounts;
        long[] subIfds = new long[0];
        long next;
        int[] cfaPattern;
        float[] black = {0, 0, 0, 0};
        float white = 65535;
        float[] neutral, forward1, forward2;
        int illuminant1, illuminant2;
        byte[] opcodes2;

        static Ifd read(ByteBuffer map, int offset, long size) throws IOException {
            Ifd ifd = new Ifd();
            int count = map.getShort(offset) & 0xffff;
            if (offset + 2 + count * 12L + 4 > size) throw new IOException("Bad IFD");
            int repeatW = 2, repeatH = 2;
            byte[] cfaBytes = null;
            double[] blackValues = null;
            for (int n = 0; n < count; n++) {
                int e = offset + 2 + n * 12;
                int tag = map.getShort(e) & 0xffff, type = map.getShort(e + 2) & 0xffff;
                int items = map.getInt(e + 4);
                switch (tag) {
                    case 0x0100 -> ifd.width = (int)value(map, e, type, 0, size);
                    case 0x0101 -> ifd.height = (int)value(map, e, type, 0, size);
                    case 0x0102 -> ifd.bits = (int)value(map, e, type, 0, size);
                    case 0x0103 -> ifd.compression = (int)value(map, e, type, 0, size);
                    case 0x0106 -> ifd.photometric = (int)value(map, e, type, 0, size);
                    case 0x0115 -> ifd.samples = (int)value(map, e, type, 0, size);
                    case 0x0111 -> ifd.stripOffsets = longs(map, e, type, items, size);
                    case 0x0117 -> ifd.stripCounts = longs(map, e, type, items, size);
                    case 0x014A -> ifd.subIfds = longs(map, e, type, items, size);
                    case 0x828D -> { if (items >= 2) { repeatH = (int)value(map, e, type, 0, size); repeatW = (int)value(map, e, type, 1, size); } }
                    case 0x828E -> {
                        cfaBytes = new byte[Math.min(items, 16)];
                        for (int i = 0; i < cfaBytes.length; i++) cfaBytes[i] = (byte)value(map, e, 1, i, size);
                    }
                    case 0xC61A -> {
                        blackValues = new double[Math.min(items, 4)];
                        for (int i = 0; i < blackValues.length; i++) blackValues[i] = value(map, e, type, i, size);
                    }
                    case 0xC61D -> ifd.white = (float)value(map, e, type, 0, size);
                    case 0xC628 -> { if (items >= 3) ifd.neutral = floats(map, e, type, 3, size); }
                    case 0xC65A -> ifd.illuminant1 = (int)value(map, e, type, 0, size);
                    case 0xC65B -> ifd.illuminant2 = (int)value(map, e, type, 0, size);
                    case 0xC741 -> {
                        int at = items <= 4 ? e + 8 : map.getInt(e + 8);
                        if (at > 0 && at + (long)items <= size) { ifd.opcodes2 = new byte[items]; for (int i = 0; i < items; i++) ifd.opcodes2[i] = map.get(at + i); }
                    }
                    case 0xC714 -> { if (items >= 9) ifd.forward1 = floats(map, e, type, 9, size); }
                    case 0xC715 -> { if (items >= 9) ifd.forward2 = floats(map, e, type, 9, size); }
                    default -> {}
                }
            }
            ifd.next = map.getInt(offset + 2 + count * 12) & 0xffffffffL;
            if (cfaBytes != null && repeatW == 2 && repeatH == 2 && cfaBytes.length >= 4) {
                ifd.cfaPattern = new int[4];
                for (int i = 0; i < 4; i++) {
                    int c = cfaBytes[i] & 0xff;
                    if (c > 2) throw new IOException("Unsupported CFA colour " + c);
                    ifd.cfaPattern[i] = c;
                }
            }
            if (blackValues != null && blackValues.length > 0) {
                for (int i = 0; i < 4; i++) ifd.black[i] = (float)blackValues[blackValues.length == 4 ? i : 0];
            }
            return ifd;
        }

        private static int typeSize(int type) {
            return switch (type) { case 1, 2, 6, 7 -> 1; case 3, 8 -> 2; case 4, 9, 11 -> 4; case 5, 10, 12 -> 8; default -> 1; };
        }

        /** The index-th value of an entry, whatever its numeric type. */
        static double value(ByteBuffer map, int entry, int type, int index, long size) throws IOException {
            int items = map.getInt(entry + 4);
            int unit = typeSize(type);
            long total = (long)unit * Math.max(1, items);
            int base = total <= 4 ? entry + 8 : map.getInt(entry + 8);
            long at = base + (long)index * unit;
            if (at < 0 || at + unit > size) throw new IOException("Tag out of range");
            int p = (int)at;
            return switch (type) {
                case 1, 7 -> map.get(p) & 0xff;
                case 6 -> map.get(p);
                case 3 -> map.getShort(p) & 0xffff;
                case 8 -> map.getShort(p);
                case 4 -> map.getInt(p) & 0xffffffffL;
                case 9 -> map.getInt(p);
                case 11 -> map.getFloat(p);
                case 12 -> map.getDouble(p);
                case 5 -> { long d = map.getInt(p + 4) & 0xffffffffL; yield d == 0 ? 0 : (map.getInt(p) & 0xffffffffL) / (double)d; }
                case 10 -> { int d = map.getInt(p + 4); yield d == 0 ? 0 : map.getInt(p) / (double)d; }
                default -> map.get(p) & 0xff;
            };
        }

        static long[] longs(ByteBuffer map, int entry, int type, int items, long size) throws IOException {
            if (items <= 0 || items > 100_000) throw new IOException("Bad tag count");
            long[] out = new long[items];
            for (int i = 0; i < items; i++) out[i] = (long)value(map, entry, type, i, size);
            return out;
        }

        static float[] floats(ByteBuffer map, int entry, int type, int n, long size) throws IOException {
            float[] out = new float[n];
            for (int i = 0; i < n; i++) out[i] = (float)value(map, entry, type, i, size);
            return out;
        }
    }

    /**
     * DNG OpcodeList2 GainMaps: the lens-shading (vignetting) correction Android stores per Bayer channel.
     * Applied once to the mosaic, in place, on black-subtracted values. Big-endian by spec.
     */
    private static void applyGainMaps(byte[] ops, short[] cfa, int width, int height, float[] black) {
        ByteBuffer b = ByteBuffer.wrap(ops).order(ByteOrder.BIG_ENDIAN);
        if (b.remaining() < 4) return;
        int count = b.getInt();
        for (int n = 0; n < count && b.remaining() >= 16; n++) {
            int id = b.getInt(); b.getInt(); b.getInt(); int length = b.getInt();
            int next = b.position() + length;
            if (id == 9 && length >= 76) {
                int top = b.getInt(), left = b.getInt(), bottom = b.getInt(), right = b.getInt();
                b.getInt(); b.getInt();
                int rowPitch = b.getInt(), colPitch = b.getInt();
                int pointsV = b.getInt(), pointsH = b.getInt();
                double spacingV = b.getDouble(), spacingH = b.getDouble(), originV = b.getDouble(), originH = b.getDouble();
                int planes = b.getInt();
                if (pointsV >= 1 && pointsH >= 1 && (long)pointsV * pointsH * planes * 4 <= b.remaining()) {
                    float[] grid = new float[pointsV * pointsH];
                    for (int i = 0; i < grid.length; i++) { grid[i] = b.getFloat(); for (int p = 1; p < planes; p++) b.getFloat(); }
                    applyGainMap(cfa, width, height, black, top, left, Math.min(bottom, height), Math.min(right, width),
                        Math.max(1, rowPitch), Math.max(1, colPitch), pointsV, pointsH, spacingV, spacingH, originV, originH, grid);
                }
            }
            if (next > b.limit()) break;
            b.position(next);
        }
    }

    private static void applyGainMap(short[] cfa, int width, int height, float[] black, int top, int left, int bottom, int right,
                                     int rowPitch, int colPitch, int pointsV, int pointsH, double spacingV, double spacingH,
                                     double originV, double originH, float[] grid) {
        int rows = (bottom - top + rowPitch - 1) / rowPitch;
        IntStream.range(0, Math.max(0, rows)).parallel().forEach(r -> {
            int y = top + r * rowPitch;
            float[] line = new float[pointsH];
            double fv = ((y / (double)height) - originV) / spacingV;
            fv = Math.max(0, Math.min(pointsV - 1, fv));
            int v0 = Math.min((int)fv, Math.max(0, pointsV - 2)), v1 = Math.min(v0 + 1, pointsV - 1);
            float tv = (float)(fv - v0);
            for (int h = 0; h < pointsH; h++) line[h] = grid[v0 * pointsH + h] + (grid[v1 * pointsH + h] - grid[v0 * pointsH + h]) * tv;
            float blackLevel = black[(y & 1) * 2 + (left & 1)];
            for (int x = left; x < right; x += colPitch) {
                double fh = ((x / (double)width) - originH) / spacingH;
                fh = Math.max(0, Math.min(pointsH - 1, fh));
                int h0 = Math.min((int)fh, Math.max(0, pointsH - 2)), h1 = Math.min(h0 + 1, pointsH - 1);
                float gain = line[h0] + (line[h1] - line[h0]) * (float)(fh - h0);
                int i = y * width + x;
                float v = ((cfa[i] & 0xffff) - blackLevel) * gain + blackLevel;
                cfa[i] = (short)Math.max(0, Math.min(65535, Math.round(v)));
            }
        });
    }

    // ---- developing ----------------------------------------------------------------------------------

    private static float[] multiply(float[] a, float[] b) {
        float[] out = new float[9];
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) {
            out[r * 3 + c] = a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c];
        }
        return out;
    }

    private int argb(float r, float g, float b) {
        r = Math.max(0f, Math.min(1f, r)); g = Math.max(0f, Math.min(1f, g)); b = Math.max(0f, Math.min(1f, b));
        float[] m = matrix;
        float lr = m[0] * r + m[1] * g + m[2] * b;
        float lg = m[3] * r + m[4] * g + m[5] * b;
        float lb = m[6] * r + m[7] * g + m[8] * b;
        return 0xff000000 | (gamma(lr) << 16) | (gamma(lg) << 8) | gamma(lb);
    }

    private static int gamma(float v) {
        if (!(v > 0f)) return 0;
        if (v >= 1f) return 255;
        return GAMMA[(int)(v * GAMMA_STEPS + 0.5f)];
    }

    /** Half-size image (one pixel per 2x2 Bayer quad), for framing only. */
    Bitmap halfSize() {
        int w = width / 2, h = height / 2;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        int band = 32;
        IntStream.range(0, (h + band - 1) / band).parallel().forEach(chunk -> {
            int y0 = chunk * band, y1 = Math.min(h, y0 + band);
            int[] rows = new int[w * (y1 - y0)];
            float[] rgb = new float[3];
            for (int y = y0; y < y1; y++) {
                int sy = y * 2;
                for (int x = 0; x < w; x++) {
                    int sx = x * 2;
                    rgb[0] = rgb[1] = rgb[2] = 0;
                    for (int q = 0; q < 4; q++) {
                        int px = sx + (q & 1), py = sy + (q >> 1);
                        int p = (py & 1) * 2 + (px & 1);
                        rgb[pattern[p]] += norm[p][cfa[py * width + px] & 0xffff];
                    }
                    rows[(y - y0) * w + x] = argb(rgb[0], rgb[1] * 0.5f, rgb[2]);
                }
            }
            synchronized (out) { out.setPixels(rows, 0, w, 0, y0, w, y1 - y0); }
        });
        return out;
    }

    private float at(int x, int y) {
        if (x < 0) x = -x; else if (x >= width) x = 2 * width - 2 - x;
        if (y < 0) y = -y; else if (y >= height) y = 2 * height - 2 - y;
        return norm[(y & 1) * 2 + (x & 1)][cfa[y * width + x] & 0xffff];
    }

    /**
     * Full-resolution Malvar-He-Cutler demosaic of {@code region} (sensor coordinates). With {@code lut}
     * (33^3 RGB, as KonoRawDeveloper.fitLut makes) the colour match is applied in the same parallel pass.
     */
    Bitmap develop(Rect region, float[] lut) {
        Rect r = new Rect(Math.max(0, region.left), Math.max(0, region.top), Math.min(width, region.right), Math.min(height, region.bottom));
        int w = r.width(), h = r.height();
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("Empty region");
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        int band = 16;
        IntStream.range(0, (h + band - 1) / band).parallel().forEach(chunk -> {
            int y0 = chunk * band, y1 = Math.min(h, y0 + band);
            int[] rows = new int[w * (y1 - y0)];
            for (int oy = y0; oy < y1; oy++) {
                int y = r.top + oy;
                boolean inside = y >= 2 && y < height - 2;
                for (int ox = 0; ox < w; ox++) {
                    int x = r.left + ox;
                    float c, n1, s1, w1, e1, n2, s2, w2, e2, nw, ne, sw, se;
                    if (inside && x >= 2 && x < width - 2) {
                        int i = y * width + x;
                        float[] tc = norm[(y & 1) * 2 + (x & 1)], th = norm[(y & 1) * 2 + ((x + 1) & 1)];
                        float[] tv = norm[((y + 1) & 1) * 2 + (x & 1)], td = norm[((y + 1) & 1) * 2 + ((x + 1) & 1)];
                        c = tc[cfa[i] & 0xffff];
                        w1 = th[cfa[i - 1] & 0xffff]; e1 = th[cfa[i + 1] & 0xffff];
                        n1 = tv[cfa[i - width] & 0xffff]; s1 = tv[cfa[i + width] & 0xffff];
                        w2 = tc[cfa[i - 2] & 0xffff]; e2 = tc[cfa[i + 2] & 0xffff];
                        n2 = tc[cfa[i - 2 * width] & 0xffff]; s2 = tc[cfa[i + 2 * width] & 0xffff];
                        nw = td[cfa[i - width - 1] & 0xffff]; ne = td[cfa[i - width + 1] & 0xffff];
                        sw = td[cfa[i + width - 1] & 0xffff]; se = td[cfa[i + width + 1] & 0xffff];
                    } else {
                        c = at(x, y);
                        w1 = at(x - 1, y); e1 = at(x + 1, y); n1 = at(x, y - 1); s1 = at(x, y + 1);
                        w2 = at(x - 2, y); e2 = at(x + 2, y); n2 = at(x, y - 2); s2 = at(x, y + 2);
                        nw = at(x - 1, y - 1); ne = at(x + 1, y - 1); sw = at(x - 1, y + 1); se = at(x + 1, y + 1);
                    }
                    int colour = pattern[(y & 1) * 2 + (x & 1)];
                    float red, green, blue;
                    float cross2 = n2 + s2 + w2 + e2, diag = nw + ne + sw + se;
                    if (colour == 1) {
                        green = c;
                        // Colour of the horizontal neighbours vs the vertical ones.
                        float horizontal = (5 * c + 4 * (w1 + e1) - (w2 + e2) - diag + 0.5f * (n2 + s2)) * 0.125f;
                        float vertical = (5 * c + 4 * (n1 + s1) - (n2 + s2) - diag + 0.5f * (w2 + e2)) * 0.125f;
                        if (pattern[(y & 1) * 2 + ((x + 1) & 1)] == 0) { red = horizontal; blue = vertical; }
                        else { red = vertical; blue = horizontal; }
                    } else {
                        green = (4 * c + 2 * (n1 + s1 + w1 + e1) - cross2) * 0.125f;
                        float other = (6 * c + 2 * diag - 1.5f * cross2) * 0.125f;
                        if (colour == 0) { red = c; blue = other; } else { blue = c; red = other; }
                    }
                    int p = argb(red, green, blue);
                    rows[(oy - y0) * w + ox] = lut == null ? p : KonoRawDeveloper.lookup(p, lut);
                }
            }
            synchronized (out) { out.setPixels(rows, 0, w, 0, y0, w, y1 - y0); }
        });
        return out;
    }
}

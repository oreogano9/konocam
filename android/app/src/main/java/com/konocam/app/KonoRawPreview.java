package com.konocam.app;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/**
 * Finds the largest JPEG preview a TIFF-based RAW (ARW, NEF, CR2, DNG...) embeds, by walking its IFDs.
 * Used only for the SD photo strip; development always decodes real sensor data (KonoRawDecoder).
 */
final class KonoRawPreview {
    private KonoRawPreview() {}

    /** {offset, length} of the largest embedded JPEG referenced from the header, or null. */
    static long[] largestJpeg(byte[] header, long fileSize) {
        if (header == null || header.length < 8) return null;
        boolean little;
        if (header[0] == 'I' && header[1] == 'I') little = true;
        else if (header[0] == 'M' && header[1] == 'M') little = false;
        else return null;
        if (u16(header, 2, little) != 42) return null;
        long[] best = null;
        ArrayDeque<Long> pending = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        pending.add(u32(header, 4, little));
        while (!pending.isEmpty() && seen.size() < 64) {
            long ifd = pending.poll();
            if (ifd < 8 || ifd + 2 > header.length || !seen.add(ifd)) continue;
            int count = u16(header, (int) ifd, little);
            if (ifd + 2 + count * 12L + 4 > header.length) continue;
            long jpegOffset = -1, jpegLength = -1, stripOffset = -1, stripLength = -1;
            int compression = -1;
            for (int n = 0; n < count; n++) {
                int entry = (int) ifd + 2 + n * 12;
                int tag = u16(header, entry, little), type = u16(header, entry + 2, little);
                long items = u32(header, entry + 4, little);
                long value = type == 3 && items == 1 ? u16(header, entry + 8, little) : u32(header, entry + 8, little);
                switch (tag) {
                    case 0x0201 -> jpegOffset = value;
                    case 0x0202 -> jpegLength = value;
                    case 0x0103 -> compression = (int) value;
                    case 0x0111 -> { if (items == 1) stripOffset = value; }
                    case 0x0117 -> { if (items == 1) stripLength = value; }
                    case 0x014a -> {
                        // SubIFDs: one offset inline, or an array of offsets.
                        if (items == 1) pending.add(value);
                        else for (long k = 0; k < Math.min(items, 8); k++) {
                            long at = value + k * 4;
                            if (at + 4 <= header.length) pending.add(u32(header, (int) at, little));
                        }
                    }
                    case 0x8769 -> pending.add(value);
                    default -> { }
                }
            }
            best = larger(best, jpegOffset, jpegLength, fileSize);
            // Old-style JPEG strips (compression 6/7) in a single strip are also previews.
            if (compression == 6 || compression == 7) best = larger(best, stripOffset, stripLength, fileSize);
            long next = u32(header, (int) ifd + 2 + count * 12, little);
            if (next != 0) pending.add(next);
        }
        return best;
    }

    /** EXIF orientation from IFD0 of a TIFF-based RAW header (1 = normal when absent). */
    static int orientation(byte[] header) {
        if (header == null || header.length < 8) return 1;
        boolean little;
        if (header[0] == 'I' && header[1] == 'I') little = true;
        else if (header[0] == 'M' && header[1] == 'M') little = false;
        else return 1;
        long ifd = u32(header, 4, little);
        if (ifd < 8 || ifd + 2 > header.length) return 1;
        int count = u16(header, (int) ifd, little);
        for (int n = 0; n < count; n++) {
            int entry = (int) ifd + 2 + n * 12;
            if (entry + 12 > header.length) break;
            if (u16(header, entry, little) == 0x0112) {
                int value = u16(header, entry + 8, little);
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }

    /** {offset, length} of the largest secondary image in a JPEG's MPF (APP2) index, e.g. Sony's preview. */
    static long[] mpfPreview(byte[] head, long fileSize) {
        if (head == null || head.length < 4 || (head[0] & 255) != 0xFF || (head[1] & 255) != 0xD8) return null;
        int at = 2;
        while (at + 4 <= head.length && (head[at] & 255) == 0xFF) {
            int marker = head[at + 1] & 255;
            if (marker == 0xDA || marker == 0xD9) break;
            int length = u16(head, at + 2, false);
            if (length < 2) break;
            if (marker == 0xE2 && at + 12 <= head.length && head[at + 4] == 'M' && head[at + 5] == 'P' && head[at + 6] == 'F' && head[at + 7] == 0) {
                int base = at + 8;
                if (base + 8 > head.length) return null;
                boolean little = head[base] == 'I';
                long ifd = base + u32(head, base + 4, little);
                if (ifd + 2 > head.length) return null;
                int count = u16(head, (int) ifd, little);
                for (int n = 0; n < count; n++) {
                    int entry = (int) ifd + 2 + n * 12;
                    if (entry + 12 > head.length) return null;
                    if (u16(head, entry, little) != 0xB002) continue;
                    long bytes = u32(head, entry + 4, little), values = base + u32(head, entry + 8, little);
                    long[] best = null;
                    for (long k = 0; k + 16 <= bytes && values + k + 16 <= head.length; k += 16) {
                        int e = (int) (values + k);
                        long size = u32(head, e + 4, little), offset = u32(head, e + 8, little);
                        if (offset == 0) continue; // the primary image
                        best = larger(best, base + offset, size, fileSize);
                    }
                    return best;
                }
                return null;
            }
            at += 2 + length;
        }
        return null;
    }

    static boolean isJpeg(byte[] data) {
        return data != null && data.length > 3 && (data[0] & 255) == 0xFF && (data[1] & 255) == 0xD8 && (data[2] & 255) == 0xFF;
    }

    private static long[] larger(long[] best, long offset, long length, long fileSize) {
        if (offset <= 0 || length < 1024 || length > 24L * 1024 * 1024) return best;
        if (fileSize > 0 && offset + length > fileSize) return best;
        return best == null || length > best[1] ? new long[] {offset, length} : best;
    }

    private static int u16(byte[] b, int at, boolean little) {
        return little ? (b[at] & 255) | (b[at + 1] & 255) << 8 : (b[at] & 255) << 8 | (b[at + 1] & 255);
    }

    private static long u32(byte[] b, int at, boolean little) {
        return little
            ? (b[at] & 255L) | (b[at + 1] & 255L) << 8 | (b[at + 2] & 255L) << 16 | (b[at + 3] & 255L) << 24
            : (b[at] & 255L) << 24 | (b[at + 1] & 255L) << 16 | (b[at + 2] & 255L) << 8 | (b[at + 3] & 255L);
    }
}

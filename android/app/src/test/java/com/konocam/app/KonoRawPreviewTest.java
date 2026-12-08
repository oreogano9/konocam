package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class KonoRawPreviewTest {
    /** Little-endian TIFF: IFD0 points at a big preview, IFD1 at a tiny thumbnail (Sony layout). */
    private static byte[] tiff(long bigOffset, long bigLength, long smallOffset, long smallLength) {
        byte[] b = new byte[512];
        b[0] = 'I'; b[1] = 'I'; put16(b, 2, 42); put32(b, 4, 8);
        put16(b, 8, 2);
        entry(b, 10, 0x0201, 4, 1, bigOffset); entry(b, 22, 0x0202, 4, 1, bigLength);
        put32(b, 34, 100);
        put16(b, 100, 2);
        entry(b, 102, 0x0201, 4, 1, smallOffset); entry(b, 114, 0x0202, 4, 1, smallLength);
        put32(b, 126, 0);
        return b;
    }

    @Test public void picksTheLargestEmbeddedPreview() {
        long[] found = KonoRawPreview.largestJpeg(tiff(40_000, 400_000, 2_000, 9_000), 30_000_000);
        assertArrayEquals(new long[] {40_000, 400_000}, found);
        found = KonoRawPreview.largestJpeg(tiff(2_000, 9_000, 40_000, 400_000), 30_000_000);
        assertArrayEquals(new long[] {40_000, 400_000}, found);
    }

    @Test public void rejectsPreviewsOutsideTheFileAndNonTiffData() {
        assertArrayEquals(new long[] {2_000, 9_000}, KonoRawPreview.largestJpeg(tiff(40_000, 400_000, 2_000, 9_000), 100_000));
        assertNull(KonoRawPreview.largestJpeg(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0}, 10));
        assertNull(KonoRawPreview.largestJpeg(null, 0));
    }

    @Test public void stripPreviewsStayAtLeastFullPhoneWidth() {
        assertEquals(4, KonoSdPhotos.stripSampleSize(6000, 4000));   // 1500 px: a quarter of the decode work
        assertEquals(1, KonoSdPhotos.stripSampleSize(1616, 1080));   // embedded previews are never upscaled
        assertEquals(4, KonoSdPhotos.stripSampleSize(9504, 6336));
        assertTrue(9504 / KonoSdPhotos.stripSampleSize(9504, 6336) >= KonoSdPhotos.STRIP_LONG_SIDE);
    }

    @Test public void rawOrientationComesFromTheHeader() {
        byte[] b = tiff(40_000, 400_000, 2_000, 9_000);
        assertEquals(1, KonoRawPreview.orientation(b));
        put16(b, 8, 3); entry(b, 34, 0x0112, 3, 1, 6); put32(b, 46, 100);
        assertEquals(6, KonoRawPreview.orientation(b));
        assertEquals(1, KonoRawPreview.orientation(new byte[] {1, 2}));
    }

    @Test public void findsSonyStyleMpfPreviewInJpegHeader() {
        byte[] j = new byte[400];
        j[0] = (byte) 0xFF; j[1] = (byte) 0xD8;
        // APP1 (EXIF placeholder), then APP2 MPF.
        j[2] = (byte) 0xFF; j[3] = (byte) 0xE1; j[4] = 0; j[5] = 10;
        int app2 = 14;
        j[app2] = (byte) 0xFF; j[app2 + 1] = (byte) 0xE2; j[app2 + 2] = 0; j[app2 + 3] = (byte) 120;
        j[app2 + 4] = 'M'; j[app2 + 5] = 'P'; j[app2 + 6] = 'F'; j[app2 + 7] = 0;
        int base = app2 + 8;
        j[base] = 'I'; j[base + 1] = 'I'; put16(j, base + 2, 42); put32(j, base + 4, 8);
        int ifd = base + 8;
        put16(j, ifd, 1);
        entry(j, ifd + 2, 0xB002, 7, 32, 50);             // two MP entries at base+50
        int values = base + 50;
        put32(j, values + 4, 9_000_000); put32(j, values + 8, 0);         // primary image
        put32(j, values + 20, 350_000); put32(j, values + 24, 9_100_000); // preview
        assertArrayEquals(new long[] {base + 9_100_000L, 350_000}, KonoRawPreview.mpfPreview(j, 12_000_000));
        assertNull("Truncated or absent MPF falls back", KonoRawPreview.mpfPreview(j, 5_000_000));
        assertNull(KonoRawPreview.mpfPreview(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xDA}, 10));
    }

    private static void entry(byte[] b, int at, int tag, int type, long count, long value) {
        put16(b, at, tag); put16(b, at + 2, type); put32(b, at + 4, count); put32(b, at + 8, value);
    }
    private static void put16(byte[] b, int at, int v) { b[at] = (byte) v; b[at + 1] = (byte) (v >> 8); }
    private static void put32(byte[] b, int at, long v) { for (int i = 0; i < 4; i++) b[at + i] = (byte) (v >> (8 * i)); }
}

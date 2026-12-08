package com.konocam.app;

import org.junit.Test;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class KonoBufferRingTest {
    @Test public void evictsAndClosesOldestWhenFull() {
        List<String> closed = new ArrayList<>();
        KonoBufferRing<String> ring = new KonoBufferRing<>(3, closed::add);
        for (int i = 1; i <= 5; i++) ring.add(i * 100L, "f" + i);
        assertEquals(3, ring.size());
        assertEquals(List.of("f1", "f2"), closed);
        assertEquals(500L, ring.newestTimestamp());
        assertEquals(300L, ring.oldestTimestamp());
    }

    @Test public void takesFrameClosestToThePress() {
        KonoBufferRing<String> ring = new KonoBufferRing<>(5, item -> { });
        ring.add(1_000, "a"); ring.add(1_050, "b"); ring.add(1_100, "c");
        KonoBufferRing.Frame<String> frame = ring.takeClosest(1_060, Long.MIN_VALUE);
        assertEquals("b", frame.item);
        assertEquals("Taken frames leave the ring (caller closes them)", 2, ring.size());
    }

    @Test public void neverPicksAFrameFromBeforeTheArm() {
        KonoBufferRing<String> ring = new KonoBufferRing<>(5, item -> { });
        ring.add(1_000, "stale"); ring.add(2_000, "armed");
        assertEquals("armed", ring.takeClosest(1_010, 1_500).item);
        assertNull(new KonoBufferRing<String>(2, item -> { }).takeClosest(5, 0));
    }

    @Test public void rawTwinIsMatchedByExactTimestamp() {
        KonoBufferRing<String> raw = new KonoBufferRing<>(3, item -> { });
        raw.add(10, "r10"); raw.add(20, "r20");
        assertNull(raw.takeExact(15));
        assertEquals("r20", raw.takeExact(20).item);
        assertEquals(1, raw.size());
    }

    @Test public void knowsWhenThePressMomentHasArrived() {
        KonoBufferRing<String> ring = new KonoBufferRing<>(3, item -> { });
        assertFalse(ring.hasFrameAtOrAfter(10));
        ring.add(9, "a");
        assertFalse(ring.hasFrameAtOrAfter(10));
        ring.add(11, "b");
        assertTrue(ring.hasFrameAtOrAfter(10));
    }

    @Test public void clearClosesEverything() {
        List<String> closed = new ArrayList<>();
        KonoBufferRing<String> ring = new KonoBufferRing<>(3, closed::add);
        ring.add(1, "a"); ring.add(2, "b");
        ring.clear();
        assertEquals(0, ring.size());
        assertEquals(List.of("a", "b"), closed);
    }

    @Test public void pressMapsBackOnTheSensorClock() {
        assertEquals(5_000_000_000L - 120_000_000L, KonoBufferRing.pressToSensorNs(1_000, 1_120, 5_000_000_000L));
        assertEquals("A press stamped in the future maps to now", 7L, KonoBufferRing.pressToSensorNs(2_000, 1_000, 7L));
    }

    @Test public void packedPlanesBecomeNv21() {
        // 2x2 image: Y = 1..4, U = 9, V = 7, planar (pixel stride 1).
        byte[] nv21 = KonoYuv.toNv21(2, 2, ByteBuffer.wrap(new byte[]{1, 2, 3, 4}), 2, 1,
            ByteBuffer.wrap(new byte[]{9}), ByteBuffer.wrap(new byte[]{7}), 1, 1);
        assertArrayEquals(new byte[]{1, 2, 3, 4, 7, 9}, nv21);
    }

    @Test public void paddedRowsAndInterleavedChromaAreHandled() {
        // 2x2 image, Y rows padded to 4 bytes; chroma interleaved (pixel stride 2) like most phones.
        ByteBuffer y = ByteBuffer.wrap(new byte[]{1, 2, 0, 0, 3, 4, 0, 0});
        ByteBuffer u = ByteBuffer.wrap(new byte[]{9, 7});   // U V
        ByteBuffer v = ByteBuffer.wrap(new byte[]{7, 9});   // V U (same memory, offset by one)
        byte[] nv21 = KonoYuv.toNv21(2, 2, y, 4, 1, u, v, 4, 2);
        assertArrayEquals(new byte[]{1, 2, 3, 4, 7, 9}, nv21);
    }

    @Test public void exifOrientationFollowsSensorAndPhoneTurn() {
        assertEquals(6, KonoYuv.exifOrientation(90, 0, false));    // back camera, portrait
        assertEquals(1, KonoYuv.exifOrientation(90, 90, false));   // back camera, landscape left
        assertEquals(3, KonoYuv.exifOrientation(90, 270, false));  // back camera, landscape right... 180
        assertEquals(8, KonoYuv.exifOrientation(270, 0, true));    // front camera, portrait
    }
}

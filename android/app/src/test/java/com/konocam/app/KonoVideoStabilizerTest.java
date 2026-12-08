package com.konocam.app;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

public class KonoVideoStabilizerTest {
    @Test public void tracksSmallShiftsAndRejectsUnrelatedFrames() {
        int width = 120, height = 90;
        byte[] first = new byte[width * height], second = new byte[first.length];
        new Random(17).nextBytes(first);
        for (int y = 3; y < height; y++) for (int x = 0; x < width - 2; x++) {
            second[(y - 3) * width + x + 2] = first[y * width + x];
        }
        KonoVideoStabilizer.Shift shift = KonoVideoStabilizer.estimate(first, second, width, height);
        assertNotNull(shift);
        assertEquals(2, shift.x(), .2);
        assertEquals(-3, shift.y(), .2);
        new Random(71).nextBytes(second);
        assertNull(KonoVideoStabilizer.estimate(first, second, width, height));
        assertNull(KonoVideoStabilizer.estimate(new byte[first.length], second, width, height));
    }

    @Test public void keepsPansAndCutsButReducesJitterWithinCropCap() {
        List<KonoVideoStabilizer.Point> points = new ArrayList<>();
        for (int i = 0; i < 9; i++) points.add(new KonoVideoStabilizer.Point(i * 67_000L, i * .008f, 0, 0));
        for (var point : KonoVideoStabilizer.smooth(points)) assertEquals(0, point.x(), .000001);
        points.set(4, new KonoVideoStabilizer.Point(268_000L, .15f, 0, 0));
        var offsets = KonoVideoStabilizer.smooth(points);
        assertEquals(-.025, offsets.get(4).x(), .000001);
        assertTrue(KonoVideoStabilizer.smooth(points, 2).get(4).x() < offsets.get(4).x());
        assertTrue(KonoVideoStabilizer.interpolate(offsets, 280_000).x() < 0);
        points.set(4, new KonoVideoStabilizer.Point(268_000L, .15f, 0, 1));
        assertEquals(0, KonoVideoStabilizer.smooth(points).get(4).x(), .000001);
    }

    @Test public void estimatesRowReadoutOnlyWhenItAlsoFitsHeldOutFrames() {
        assertEquals(3, KonoVideoStabilizer.DEFAULT_STRENGTH, 0);
        List<KonoRollingShutter.Pair> skewed = testPairs(.6f), clean = testPairs(0);
        var correction = KonoRollingShutter.calibrate(skewed,288,216,()->false);
        assertNotNull(correction);
        assertEquals(1,correction.axis());
        assertEquals(.6f,correction.fraction(),.2f);
        assertNull(KonoRollingShutter.calibrate(clean,288,216,()->false));
    }

    private static List<KonoRollingShutter.Pair> testPairs(float readout) {
        List<KonoRollingShutter.Pair> pairs = new ArrayList<>();
        for(int i=1;i<125;i++) {
            double t=(i-1)*.48, u=i*.48;
            List<KonoRollingShutter.Match> matches = new ArrayList<>();
            for(int y=-90;y<=90;y+=30)for(int x=-120;x<=120;x+=40) {
                float scan=readout*y/216;
                float px=x+(float)(9*Math.sin(t)+scan*9*.48*Math.cos(t));
                float qx=x+(float)(9*Math.sin(u)+scan*9*.48*Math.cos(u));
                matches.add(new KonoRollingShutter.Match(px,y,qx,y));
            }
            pairs.add(new KonoRollingShutter.Pair(i*33_333L,33_333L,matches,KonoRollingShutter.fit(matches)));
        }
        return pairs;
    }
}

package com.konocam.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class KonoLevelGuideTest {
    @Test public void visualGuideAdaptsToAllOrientationsAndClicksOnlyOnEntry() {
        for (float[] gravity : new float[][] {{0,1,0},{0,-1,0},{1,0,0},{-1,0,0}}) {
            KonoLevelGuide guide = new KonoLevelGuide();
            guide.update(gravity[0],gravity[1],gravity[2]);
            assertTrue(guide.visualValid());assertTrue(guide.isRed());assertTrue(guide.enteredRed());
            assertEquals(0,guide.tiltDegrees(),0.001);
            guide.update(gravity[0],gravity[1],gravity[2]);
            assertTrue(!guide.enteredRed());
        }
    }
    @Test public void visualGuideRearmsAfterLeavingLevelAndUsesBubbleWhenFlat() {
        KonoLevelGuide guide=new KonoLevelGuide();
        guide.update(0,1,0);assertTrue(guide.enteredRed());
        for(int i=0;i<40;i++)guide.update(.2f,.98f,0);
        assertTrue(!guide.isRed());
        int entries=0;
        for(int i=0;i<40;i++) {
            guide.update(0,1,0);
            if(guide.enteredRed())entries++;
        }
        assertEquals(1,entries);
        assertTrue(guide.isRed());
        guide.reset();guide.update(0,0,1);
        assertTrue(guide.visualValid());assertTrue(guide.bubbleMode());assertTrue(guide.isRed());
    }
    @Test public void bubbleCentersForBothCameraAxisDirectionsAndClicksOnce() {
        for (float z : new float[] {-1, 1}) {
            KonoLevelGuide guide = new KonoLevelGuide();
            guide.update(0, 0, z);
            assertTrue(guide.bubbleMode());assertTrue(guide.isRed());assertTrue(guide.enteredRed());
            assertEquals(0, guide.bubbleX(), .001);assertEquals(0, guide.bubbleY(), .001);
            guide.update(0, 0, z);assertTrue(!guide.enteredRed());
        }
    }
    @Test public void bubblePointsTowardTheSelectedAxisAndStaysInsideRing() {
        KonoLevelGuide down = new KonoLevelGuide();
        KonoLevelGuide up = new KonoLevelGuide();
        down.update(.2f, .1f, .97f);up.update(.2f, .1f, -.97f);
        assertTrue(down.bubbleMode());assertTrue(!down.isRed());
        assertTrue(down.bubbleX() < 0);assertTrue(down.bubbleY() > 0);
        assertEquals(-down.bubbleX(), up.bubbleX(), .001);
        assertEquals(-down.bubbleY(), up.bubbleY(), .001);
        assertTrue(Math.hypot(down.bubbleX(), down.bubbleY()) <= 1);
    }
    @Test public void bubbleModeHasHysteresisAndRearmsWhenOffAxis() {
        KonoLevelGuide guide = new KonoLevelGuide();
        guide.update(0,0,1);
        for(int i=0;i<40;i++) guide.update(.05f,0,.999f);
        assertTrue(guide.isRed());
        for(int i=0;i<40;i++) guide.update(.08f,0,.997f);
        assertTrue(!guide.isRed());
        int entries=0;
        for(int i=0;i<40;i++) {guide.update(0,0,1);if(guide.enteredRed())entries++;}
        assertEquals(1,entries);
        for(int i=0;i<40;i++) guide.update(.62f,0,.785f);
        assertTrue(guide.bubbleMode());
        for(int i=0;i<40;i++) guide.update(.70f,0,.714f);
        assertTrue(!guide.bubbleMode());
        for(int i=0;i<40;i++) guide.update(.62f,0,.785f);
        assertTrue(!guide.bubbleMode());
    }
    @Test public void hysteresisPreventsRedChatterNearThreshold() {
        KonoLevelGuide guide=new KonoLevelGuide();
        guide.update(0,1,0);
        for(int i=0;i<40;i++)guide.update(.025f,1,0);
        assertTrue(guide.isRed());assertTrue(!guide.enteredRed());
        for(int i=0;i<40;i++)guide.update(.04f,1,0);
        assertTrue(!guide.isRed());
        for(int i=0;i<40;i++)guide.update(.025f,1,0);
        assertTrue(!guide.isRed());
    }
    @Test
    public void ticksFastAtPortraitLevel() {
        KonoLevelGuide guide = new KonoLevelGuide();
        long interval = guide.update(0.0f, 0.98f, 0.12f);
        assertEquals(KonoLevelGuide.FAST_INTERVAL_MS, interval);
    }

    @Test
    public void ticksFastAtLandscapeLevel() {
        KonoLevelGuide guide = new KonoLevelGuide();
        long interval = guide.update(0.98f, 0.0f, 0.12f);
        assertEquals(KonoLevelGuide.FAST_INTERVAL_MS, interval);
    }

    @Test
    public void ignoresPhoneLyingFlat() {
        KonoLevelGuide guide = new KonoLevelGuide();
        assertEquals(-1, guide.update(0.01f, 0.01f, 0.99f));
    }

    @Test
    public void staysSilentOutsideNearLevelZone() {
        KonoLevelGuide guide = new KonoLevelGuide();
        assertEquals(-1, guide.update(0.2f, 0.98f, 0.1f));
    }

    @Test
    public void cadenceAcceleratesCloserToLevel() {
        KonoLevelGuide nearGuide = new KonoLevelGuide();
        KonoLevelGuide closerGuide = new KonoLevelGuide();
        long nearInterval = nearGuide.update(0.10f, 0.995f, 0.05f);
        long closerInterval = closerGuide.update(0.03f, 0.999f, 0.05f);

        assertTrue(nearInterval > closerInterval);
        assertTrue(nearInterval <= KonoLevelGuide.SLOW_INTERVAL_MS);
        assertTrue(closerInterval >= KonoLevelGuide.FAST_INTERVAL_MS);
    }
}

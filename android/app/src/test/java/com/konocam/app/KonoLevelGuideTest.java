package com.konocam.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class KonoLevelGuideTest {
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

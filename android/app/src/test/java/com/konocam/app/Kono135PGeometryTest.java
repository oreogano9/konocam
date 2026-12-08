package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class Kono135PGeometryTest {
    private static final double ART = 2000.0 / 3000.0; // 135 P frame-010..040 are 2000 x 3000 portrait.

    @Test public void previewCanvasFollowsSourceOrientation() {
        assertEquals(1.5, KonoImageProcessor.sourceOrientedRatio(ART, 6000, 4000), 1e-9);
        assertEquals(ART, KonoImageProcessor.sourceOrientedRatio(ART, 4000, 6000), 1e-9);
        assertEquals("Unknown or square sources keep the artwork aspect", ART, KonoImageProcessor.sourceOrientedRatio(ART, 0, 0), 1e-9);
        assertEquals(ART, KonoImageProcessor.sourceOrientedRatio(ART, 1000, 1000), 1e-9);
    }

    @Test public void autorotateArtworkTurnsOnlyWhenOrientationsDiffer() {
        assertTrue(KonoImageProcessor.needsQuarterTurn(true, 2000, 3000, 1536, 1024));
        assertFalse(KonoImageProcessor.needsQuarterTurn(true, 2000, 3000, 1024, 1536));
        assertFalse("Non-autorotating artwork never turns", KonoImageProcessor.needsQuarterTurn(false, 2000, 3000, 1536, 1024));
        assertFalse(KonoImageProcessor.needsQuarterTurn(true, 2000, 3000, 1024, 1024));
        assertFalse(KonoImageProcessor.needsQuarterTurn(true, 2000, 2000, 1536, 1024));
    }

    @Test public void insAOpeningTurnsWithTheArtwork() {
        // INS A region 1344|139|147|2016|208|405 normalized; turned clockwise it lands on a 2016 x 1344 canvas.
        float[] region = {139f / 1344f, 208f / 2016f, (1344f - 139f - 147f) / 1344f, (2016f - 208f - 405f) / 2016f};
        float[] turned = KonoImageProcessor.quarterTurnRegion(region);
        assertEquals(405f / 2016f, turned[0], 1e-6);  // thick bottom strip becomes the left strip
        assertEquals(139f / 1344f, turned[1], 1e-6);
        assertEquals(region[3], turned[2], 1e-6);
        assertEquals(region[2], turned[3], 1e-6);
        assertTrue(KonoImageProcessor.rotatesWithSource("assets/42/res/Skin42/filters/blend.png"));
        assertTrue(KonoImageProcessor.rotatesWithSource("assets/51/res/Skin51/Common/frame-030.png"));
        assertFalse("INS 70 stays a portrait print on purpose", KonoImageProcessor.rotatesWithSource("assets/46/res/Skin46/Common/film-for-photo.png"));
        assertFalse(KonoImageProcessor.rotatesWithSource("assets/49/res/Skin49/Common/mcdonald-photo.png"));
    }
}

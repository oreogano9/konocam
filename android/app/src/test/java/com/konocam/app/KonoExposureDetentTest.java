package com.konocam.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class KonoExposureDetentTest {
    private static final String[] DIAL = {"highlight-7","highlight-6","highlight-5","highlight-4","highlight-max",
        "highlight-plus","highlight","normal","shadow","shadow-plus","shadow-max"};

    @Test public void everyDetentIsItsOwnStepOnAnyCamera() {
        for (float step : new float[] {1f/6, 1f/3, .5f, 1f}) {
            int previous = Integer.MIN_VALUE;
            for (String mode : DIAL) {
                int index = KonoHighlightMetering.detentIndex(mode, step);
                assertTrue(mode + " at step " + step, index > previous);
                previous = index;
            }
        }
    }

    @Test public void fineStepsKeepPointSevenStops() {
        assertEquals(.667f, KonoHighlightMetering.detentEv("shadow", 1f/6), .01f);
        assertEquals(-1.333f, KonoHighlightMetering.detentEv("highlight-plus", 1f/6), .01f);
        assertEquals(0f, KonoHighlightMetering.detentEv("normal", 1f/3), 0f);
        assertEquals(2.1f, KonoHighlightMetering.detentEv("shadow-max", 0f), .001f);
    }
}

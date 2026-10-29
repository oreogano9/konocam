package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class KonoFocusSoftnessTest {
    @Test public void zoomAmountsScaleAndRejectInvalidPayloadValues() {
        assertEquals(1.2096f,KonoFocusSoftness.sigma(4032,3024,.03),.00001f);
        assertEquals(2.016f,KonoFocusSoftness.sigma(4032,3024,.05),.00001f);
        assertEquals(2.8224f,KonoFocusSoftness.sigma(4032,3024,.07),.00001f);
        assertEquals(KonoFocusSoftness.sigma(4032,3024,.07),KonoFocusSoftness.sigma(3024,4032,.07),0);
        assertEquals(0,KonoFocusSoftness.sigma(4032,3024,-1),0);
        assertEquals(2.8224f,KonoFocusSoftness.sigma(4032,3024,100),.00001f);
        assertEquals(2.4192f,KonoFocusSoftness.sigma(4032,3024,Double.NaN),.00001f);
    }
    @Test public void fixedPercentageScalesWithLongEdgeNotOrientation() {
        assertEquals(2.4192f, KonoFocusSoftness.sigma(3024,4032), .00001f);
        assertEquals(KonoFocusSoftness.sigma(4032,3024), KonoFocusSoftness.sigma(3024,4032), 0);
        assertEquals(.6144f, KonoFocusSoftness.sigma(1024,768), .00001f);
    }
    @Test public void gaussianPreservesBrightnessAndHasBoundedSymmetricSupport() {
        for (int size : new int[]{1,1024,4032,16384}) {
            float[] weights = KonoFocusSoftness.kernel(KonoFocusSoftness.sigma(size,size));
            double sum = weights[0];
            for (int i = 1; i < weights.length; i++) {
                sum += 2 * weights[i];
                assertTrue(weights[i] >= 0 && weights[i] <= weights[i-1]);
            }
            assertEquals(1, sum, .000001);
        }
        assertEquals(1, KonoFocusSoftness.kernel(0)[0], 0);
    }
}

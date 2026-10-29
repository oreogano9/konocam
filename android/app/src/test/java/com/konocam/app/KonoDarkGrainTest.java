package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class KonoDarkGrainTest {
    @Test public void normalAndBrightPhotosKeepTheirGrain() {
        for(float mean:new float[]{.45f,.6f,1})assertEquals(6,KonoDarkGrain.grain(6,mean),0);
        assertEquals(6,KonoDarkGrain.grain(6,Float.NaN),0);
    }
    @Test public void grainRisesSmoothlyAndStaysBoundedAsImageDarkens() {
        double previous=6;
        for(float mean=.45f;mean>=0;mean-=.01f) {
            double grain=KonoDarkGrain.grain(6,mean);
            assertTrue(grain>=previous-.00001 && grain<=12.80001);
            previous=grain;
        }
        assertTrue(KonoDarkGrain.grain(0,.1f)>0);
        assertEquals(KonoDarkGrain.grain(6,0),KonoDarkGrain.grain(6,-1),0);
    }
}

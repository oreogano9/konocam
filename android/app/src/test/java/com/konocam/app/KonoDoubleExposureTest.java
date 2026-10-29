package com.konocam.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class KonoDoubleExposureTest {
    @Test public void screenHasBlackIdentityAndWhiteSaturation() {
        for(int i=0;i<256;i++) {
            assertEquals(i,KonoDoubleExposure.screen(i,0));
            assertEquals(i,KonoDoubleExposure.screen(0,i));
            assertEquals(255,KonoDoubleExposure.screen(i,255));
        }
    }
    @Test public void screenMatchesNomoShaderRatherThanAverage() {
        assertEquals(192,KonoDoubleExposure.screen(128,128));
        assertEquals(160,KonoDoubleExposure.screen(64,128));
        for(int a=0;a<256;a++)for(int b=0;b<256;b++) {
            assertEquals(KonoDoubleExposure.screen(a,b),KonoDoubleExposure.screen(b,a));
            assertTrue(KonoDoubleExposure.screen(a,b)>=Math.max(a,b));
        }
    }
    @Test public void sameCaptureRecoveryDoesNotBecomeItsOwnSecondExposure() {
        assertEquals(0,KonoDoubleExposure.stage(null,null,"camera-4","first"));
        assertEquals(1,KonoDoubleExposure.stage("camera-4","first","camera-4","first"));
        assertEquals(2,KonoDoubleExposure.stage("camera-4","first","camera-4","second"));
    }
    @Test public void differentCameraStartsNewPairAndMixedCameraKeepsItsIdentity() {
        assertEquals(0,KonoDoubleExposure.stage("camera-4","first","camera-37","second"));
        assertEquals(2,KonoDoubleExposure.stage("minilux-gr","first","minilux-gr","second"));
    }
}

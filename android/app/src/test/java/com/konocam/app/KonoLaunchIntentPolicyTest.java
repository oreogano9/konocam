package com.konocam.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class KonoLaunchIntentPolicyTest {
    @Test
    public void normalLaunchDoesNotCapture() {
        assertFalse(KonoLaunchIntentPolicy.shouldCapture(false, false, false));
        assertFalse(KonoLaunchIntentPolicy.shouldCapture(false, false, true));
    }

    @Test
    public void jellyOrTaskerLaunchDoesNotCaptureBeforeCameraIsReady() {
        assertFalse(KonoLaunchIntentPolicy.shouldCapture(false, true, false));
    }

    @Test
    public void jellyOrTaskerLaunchCapturesWhenCameraIsReady() {
        assertTrue(KonoLaunchIntentPolicy.shouldCapture(false, true, true));
    }

    @Test
    public void dedicatedQuickShotLaunchCaptures() {
        assertTrue(KonoLaunchIntentPolicy.shouldCapture(true, false, false));
    }
}

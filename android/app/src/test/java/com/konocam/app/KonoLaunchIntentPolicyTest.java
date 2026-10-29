package com.konocam.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class KonoLaunchIntentPolicyTest {
    @Test
    public void recognizesOldAndAndroid16JellyButtonIntents() {
        assertTrue(KonoLaunchIntentPolicy.isProgrammableButton(null, true, true, true, false, false));
        assertTrue(KonoLaunchIntentPolicy.isProgrammableButton("", true, true, false, false, false));
        assertTrue(KonoLaunchIntentPolicy.isProgrammableButton("android.intent.action.MAIN", true, true, true, true, false));
    }

    @Test
    public void normalLauncherAndUnrelatedDevicesDoNotBecomeShutters() {
        assertFalse(KonoLaunchIntentPolicy.isProgrammableButton("android.intent.action.MAIN", true, false, true, true, false));
        assertFalse(KonoLaunchIntentPolicy.isProgrammableButton("android.intent.action.MAIN", true, true, true, true, true));
        assertFalse(KonoLaunchIntentPolicy.isProgrammableButton("android.intent.action.MAIN", true, true, false, true, false));
        assertFalse(KonoLaunchIntentPolicy.isProgrammableButton("android.intent.action.MAIN", true, true, true, false, false));
        assertFalse(KonoLaunchIntentPolicy.isProgrammableButton(null, false, true, true, false, false));
    }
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

package com.konocam.app;

import static org.junit.Assert.assertEquals;

import androidx.annotation.OptIn;
import androidx.camera.core.ExperimentalZeroShutterLag;
import androidx.camera.core.ImageCapture;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@OptIn(markerClass = ExperimentalZeroShutterLag.class)
public class KonoCameraControllerInstrumentedTest {
    @Test
    public void flashUsesFreshLowLatencyExposureWithoutChangingTheNormalMode() {
        assertEquals(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY, KonoCameraController.stillCaptureMode(false, true));
        assertEquals(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY, KonoCameraController.stillCaptureMode(true, true));
        assertEquals(ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG, KonoCameraController.stillCaptureMode(false, false));
        assertEquals(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY, KonoCameraController.stillCaptureMode(true, false));
    }

}

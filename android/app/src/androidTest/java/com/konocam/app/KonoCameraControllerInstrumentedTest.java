package com.konocam.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import android.view.Surface;

import androidx.annotation.OptIn;
import androidx.camera.core.ExperimentalZeroShutterLag;
import androidx.camera.core.ImageCapture;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@OptIn(markerClass = ExperimentalZeroShutterLag.class)
public class KonoCameraControllerInstrumentedTest {
    @Test
    public void repeatedFlashSettingsPreserveCaptureConfiguration() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ImageCapture capture = stillCapture();
            Object config = capture.getCurrentConfig();
            for (boolean enabled : new boolean[] {false, false, true, true, false, false}) {
                KonoCameraController.applyFlashMode(capture, enabled);
                assertEquals(enabled ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF,
                    capture.getFlashMode());
                assertEquals(96, capture.getJpegQuality());
                assertEquals(ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG, capture.getCaptureMode());
                assertEquals(Surface.ROTATION_90, capture.getTargetRotation());
                assertSame(config, capture.getCurrentConfig());
            }
        });
    }

    @Test
    public void flashSettingsAreAppliedToEachNewCaptureUseCase() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ImageCapture previousCapture = stillCapture();
            KonoCameraController.applyFlashMode(previousCapture, true);

            ImageCapture reboundCapture = stillCapture();
            KonoCameraController.applyFlashMode(reboundCapture, true);
            assertEquals(ImageCapture.FLASH_MODE_ON, reboundCapture.getFlashMode());

            reboundCapture.setFlashMode(ImageCapture.FLASH_MODE_AUTO);
            KonoCameraController.applyFlashMode(reboundCapture, false);
            assertEquals(ImageCapture.FLASH_MODE_OFF, reboundCapture.getFlashMode());
        });
    }

    private static ImageCapture stillCapture() {
        return new ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG)
            .setJpegQuality(96)
            .setTargetRotation(Surface.ROTATION_90)
            .setFlashMode(ImageCapture.FLASH_MODE_OFF)
            .build();
    }
}

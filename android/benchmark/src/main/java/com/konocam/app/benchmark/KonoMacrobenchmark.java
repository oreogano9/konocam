package com.konocam.app.benchmark;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.benchmark.macro.CompilationMode;
import androidx.benchmark.macro.FrameTimingMetric;
import androidx.benchmark.macro.Metric;
import androidx.benchmark.macro.StartupMode;
import androidx.benchmark.macro.StartupTimingMetric;
import androidx.benchmark.macro.TraceSectionMetric;
import androidx.benchmark.macro.junit4.MacrobenchmarkRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;

import android.view.KeyEvent;

import org.junit.Rule;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;

import kotlin.Unit;

@RunWith(AndroidJUnit4.class)
public class KonoMacrobenchmark {
    private static final String PACKAGE_NAME = "com.konocam.app";
    private static final long CAMERA_TIMEOUT_MS = 20_000;
    private static final long PROCESSING_TIMEOUT_MS = 30_000;

    @Rule
    public final MacrobenchmarkRule benchmarkRule = new MacrobenchmarkRule();

    @Before
    public void clearTargetState() {
        UiDevice device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        try {
            device.executeShellCommand("pm clear " + PACKAGE_NAME);
        } catch (Exception error) {
            throw new IllegalStateException("Unable to clear benchmark target state", error);
        }
    }

    @Test
    public void coldStartupUntilNativeCameraReady() {
        List<Metric> metrics = Arrays.asList(
            new StartupTimingMetric(),
            new TraceSectionMetric("KonoCameraReady", TraceSectionMetric.Mode.Sum.INSTANCE)
        );
        benchmarkRule.measureRepeated(
            PACKAGE_NAME,
            metrics,
            new CompilationMode.Partial(),
            StartupMode.COLD,
            5,
            scope -> {
                grantCameraPermission(scope.getDevice());
                scope.pressHome();
                return Unit.INSTANCE;
            },
            scope -> {
                scope.startActivityAndWait();
                waitForDescription(scope.getDevice(), "KONO camera ready", CAMERA_TIMEOUT_MS);
                return Unit.INSTANCE;
            }
        );
    }

    @Test
    public void shutterUntilDurableAndProcessed() {
        List<Metric> metrics = Arrays.asList(
            new FrameTimingMetric(),
            new TraceSectionMetric("KonoCaptureDurable", TraceSectionMetric.Mode.Sum.INSTANCE),
            new TraceSectionMetric("KonoCaptureProcessed", TraceSectionMetric.Mode.Sum.INSTANCE)
        );
        benchmarkRule.measureRepeated(
            PACKAGE_NAME,
            metrics,
            new CompilationMode.Partial(),
            null,
            5,
            scope -> {
                grantCameraPermission(scope.getDevice());
                scope.startActivityAndWait();
                waitForDescription(scope.getDevice(), "KONO camera ready", CAMERA_TIMEOUT_MS);
                return Unit.INSTANCE;
            },
            scope -> {
                UiDevice device = scope.getDevice();
                takePhotoWithHardwareKey(device);
                return Unit.INSTANCE;
            }
        );
    }

    @Test
    public void openAndScrollGallery() {
        List<Metric> metrics = Arrays.asList(
            new FrameTimingMetric(),
            new TraceSectionMetric("KonoGalleryPage", TraceSectionMetric.Mode.Sum.INSTANCE)
        );
        benchmarkRule.measureRepeated(
            PACKAGE_NAME,
            metrics,
            new CompilationMode.Partial(),
            null,
            5,
            scope -> {
                grantCameraPermission(scope.getDevice());
                seedBenchmarkGallery(scope.getDevice(), 90);
                // A previous measured iteration ends in Gallery. Exercise the real
                // background/resume contract so every setup returns to a ready camera.
                scope.pressHome();
                scope.startActivityAndWait();
                waitForDescription(scope.getDevice(), "KONO camera ready", CAMERA_TIMEOUT_MS);
                takePhotoWithHardwareKey(scope.getDevice());
                return Unit.INSTANCE;
            },
            scope -> {
                UiDevice device = scope.getDevice();
                int centerX = device.getDisplayWidth() / 2;
                // The live-view hit target intentionally blocks swipe recognition. Use the
                // unobstructed edge of the camera workspace, matching a valid user gesture.
                int galleryOpenX = device.getDisplayWidth() * 95 / 100;
                device.swipe(galleryOpenX, device.getDisplayHeight() * 3 / 4, galleryOpenX, device.getDisplayHeight() / 4, 28);
                assertTrue("Gallery did not open", device.wait(Until.gone(By.desc("KONO camera ready")), CAMERA_TIMEOUT_MS));
                device.swipe(centerX, device.getDisplayHeight() * 3 / 4, centerX, device.getDisplayHeight() / 4, 24);
                device.waitForIdle();
                return Unit.INSTANCE;
            }
        );
    }

    private static void waitForDescription(UiDevice device, String description, long timeoutMs) {
        assertNotNull(description + " was not reached", device.wait(Until.findObject(By.desc(description)), timeoutMs));
    }

    private static void takePhotoWithHardwareKey(UiDevice device) {
        assertTrue("Camera hardware key was not accepted", device.pressKeyCode(KeyEvent.KEYCODE_CAMERA));
        waitForDescription(device, "KONO photo processing", CAMERA_TIMEOUT_MS);
        waitForDescription(device, "KONO camera ready", PROCESSING_TIMEOUT_MS);
    }

    private static void grantCameraPermission(UiDevice device) {
        try {
            device.executeShellCommand("pm grant " + PACKAGE_NAME + " android.permission.CAMERA");
        } catch (Exception error) {
            throw new IllegalStateException("Unable to grant camera permission for benchmark", error);
        }
    }

    private static void seedBenchmarkGallery(UiDevice device, int count) {
        try {
            String output = device.executeShellCommand(
                "am broadcast -W -n " + PACKAGE_NAME + "/.KonoBenchmarkGalleryReceiver"
                    + " -a com.konocam.app.SEED_BENCHMARK_GALLERY --ei count " + count
            );
            assertTrue("Unable to seed benchmark gallery: " + output, output.contains("result=0"));
        } catch (Exception error) {
            throw new IllegalStateException("Unable to seed benchmark gallery", error);
        }
    }
}

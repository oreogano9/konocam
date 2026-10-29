package com.konocam.app;

import static org.junit.Assert.*;

import android.os.Debug;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.getcapacitor.JSObject;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Opt-in real-camera measurements; no Photos export, cloud upload, or gallery writes. */
@RunWith(AndroidJUnit4.class)
public class KonoPerformanceInstrumentedTest {
    private MainActivity activity;
    private final JSONArray samples = new JSONArray();

    @Test
    public void automatedLifecycleAndTransitions() throws Exception {
        JSONObject report = new JSONObject().put("device", android.os.Build.MODEL)
            .put("sdk", android.os.Build.VERSION.SDK_INT).put("samples", samples);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(value -> activity = value);
            waitJs("Boolean(window.__konoPerformance?.isShooting())", 30000);
            js("window.__konoPerformance.startFrames()");
            SystemClock.sleep(2500);
            samples.put(new JSONObject(js("window.__konoPerformance.stopFrames()" )).put("mode", "idle-frames"));
            for (int i = 0; i < 4; i++) {
                js("window.__konoPerformance.startFrames()");
                long started = SystemClock.elapsedRealtime();
                js("window.__konoPerformance.openGallery()");
                waitJs("window.__konoPerformance.isGallery()", 10000);
                long openMs = elapsed(started);
                SystemClock.sleep(i == 3 ? 4200 : 400);
                started = SystemClock.elapsedRealtime();
                js("window.__konoPerformance.openCamera()");
                waitJs("window.__konoPerformance.isShooting()", 15000);
                long returnMs = elapsed(started);
                SystemClock.sleep(200);
                samples.put(new JSONObject(js("window.__konoPerformance.stopFrames()"))
                    .put("mode", i == 3 ? "cold-gallery-return" : "warm-gallery-return")
                    .put("openMs", openMs).put("returnMs", returnMs));
            }
            Field field = KonoNativeBridgePlugin.class.getDeclaredField("cameraController");
            field.setAccessible(true);
            KonoCameraController camera = (KonoCameraController) field.get(activity.getBridge().getPlugin("KonoNativeBridge").getInstance());
            for (int i = 0; i < 3; i++) {
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
                SystemClock.sleep(1000);
                AtomicReference<Boolean> active = new AtomicReference<>();
                onMain(() -> active.set(camera.isActive()));
                assertFalse("Camera still active in background", active.get());
                long cpu = android.os.Process.getElapsedCpuTime();
                SystemClock.sleep(3000);
                long backgroundCpuMs = android.os.Process.getElapsedCpuTime() - cpu;
                long started = SystemClock.elapsedRealtime();
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
                waitJs("window.__konoPerformance.isShooting()", 15000);
                samples.put(new JSONObject().put("mode", "resume").put("readyMs", elapsed(started))
                    .put("backgroundCpuMs", backgroundCpuMs).put("backgroundWindowMs", 3000));
            }
            report.put("passed", true);
        } catch (Exception | AssertionError error) {
            report.put("passed", false).put("error", error.toString());
            throw error;
        } finally {
            File output = new File(InstrumentationRegistry.getInstrumentation().getTargetContext()
                .getExternalFilesDir(null), "kono-performance.json");
            Files.write(output.toPath(), report.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    @Test
    public void automatedFullQualityCameraMatrix() throws Exception {
        int repetitions = Integer.parseInt(InstrumentationRegistry.getArguments().getString("repetitions", "3"));
        assertTrue("Repetitions must be between 1 and 20", repetitions > 0 && repetitions <= 20);
        JSONObject report = new JSONObject().put("device", android.os.Build.MODEL)
            .put("sdk", android.os.Build.VERSION.SDK_INT).put("samples", samples)
            .put("scope", "isolated debug app; production CameraX and processor; no gallery/export/cloud")
            .put("feedbackNote", "feedback callback includes main-thread dispatch; not physical sensor timestamp");
        File reportFile = new File(InstrumentationRegistry.getInstrumentation().getTargetContext()
            .getExternalFilesDir(null), "kono-performance.json");
        try {
            for (int launch = 0; launch < 3; launch++) {
                long started = SystemClock.elapsedRealtime();
                try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                    scenario.onActivity(value -> activity = value);
                    waitJs("Boolean(window.__konoPerformance?.isReady())", 30000);
                    samples.put(new JSONObject().put("mode", "activity-launch").put("readyMs", elapsed(started)));
                }
                SystemClock.sleep(750);
            }
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                scenario.onActivity(value -> activity = value);
                waitJs("Boolean(window.__konoPerformance?.isReady())", 30000);
                KonoNativeBridgePlugin plugin = (KonoNativeBridgePlugin) activity.getBridge()
                    .getPlugin("KonoNativeBridge").getInstance();
                Field field = KonoNativeBridgePlugin.class.getDeclaredField("cameraController");
                field.setAccessible(true);
                KonoCameraController camera = (KonoCameraController) field.get(plugin);
                KonoImageProcessor processor = new KonoImageProcessor(activity);
                try {
                    String[] modes = {"normal", "zoom35", "zoom50", "focusClosest", "flash", "bnw", "overlay"};
                    for (String mode : modes) {
                        JSObject payload = prepare(mode);
                        onMain(() -> {
                            camera.setFlashEnabled(mode.equals("flash"));
                            camera.setCropFactor(mode.equals("zoom35") ? 1.25 : mode.equals("zoom50") ? 50.0 / 28 : 1);
                        });
                        if (mode.equals("focusClosest")) {
                            CountDownLatch focus = new CountDownLatch(1);
                            AtomicReference<Exception> failure = new AtomicReference<>();
                            camera.setFocusLock("closest", (state, error) -> { failure.set(error); focus.countDown(); });
                            assertTrue("Focus timeout", focus.await(10, TimeUnit.SECONDS));
                            if (failure.get() != null) throw failure.get();
                        }
                        SystemClock.sleep(500);
                        for (int i = 0; i < repetitions; i++) {
                            captureAndProcess(camera, processor, payload, mode, i);
                        }
                        if (mode.equals("focusClosest")) {
                            onMain(camera::resetFocus);
                        }
                    }
                    onMain(() -> { camera.setFlashEnabled(false); camera.setCropFactor(1); });
                    JSObject payload = prepare("normal");
                    for (int i = 0; i < 6; i++) captureAndProcess(camera, processor, payload, "sustained", i);
                    // Queue actual full-quality CameraX requests without waiting for processing.
                    CountDownLatch burst = new CountDownLatch(3);
                    AtomicReference<Exception> burstFailure = new AtomicReference<>();
                    for (int i = 0; i < 3; i++) {
                        File raw = File.createTempFile("kono-burst-", ".jpg", activity.getCacheDir());
                        long started = SystemClock.elapsedRealtime();
                        camera.capture(raw, null, (file, ms, error) -> {
                            synchronized (samples) {
                                samples.put(new JSObject().put("mode", "queued-burst").put("jpegMs", elapsed(started))
                                    .put("bytes", raw.length()).put("success", error == null));
                            }
                            if (error != null) burstFailure.set(error);
                            raw.delete();
                            burst.countDown();
                        });
                        SystemClock.sleep(100);
                    }
                    assertTrue("Burst timeout", burst.await(30, TimeUnit.SECONDS));
                    if (burstFailure.get() != null) throw burstFailure.get();
                } finally { processor.release(); }
            }
            report.put("passed", true);
        } catch (Exception | AssertionError error) {
            report.put("passed", false).put("error", error.toString());
            throw error;
        } finally {
            Files.write(reportFile.toPath(), report.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Log.i("KonoPerformance", "Report: " + reportFile);
        }
    }

    private JSObject prepare(String mode) throws Exception {
        String name = mode.equals("bnw") ? "135 GR" : mode.equals("overlay") ? "McDonald" : "135 B";
        String script = "window.__konoPerfPayload=null; window.__konoPerfError=null;"
            + "window.__konoPerformance.prepare(" + JSONObject.quote(name) + ")"
            + ".then(p=>window.__konoPerfPayload=p).catch(e=>window.__konoPerfError=String(e)); true";
        js(script);
        waitJs("Boolean(window.__konoPerfPayload || window.__konoPerfError)", 30000);
        assertEquals("Preset preparation failed", "null", js("window.__konoPerfError"));
        return new JSObject(js("window.__konoPerfPayload"));
    }

    private void captureAndProcess(KonoCameraController camera, KonoImageProcessor processor,
                                   JSObject payload, String mode, int iteration) throws Exception {
        File raw = File.createTempFile("kono-performance-", ".jpg", activity.getCacheDir());
        CountDownLatch captured = new CountDownLatch(1);
        AtomicReference<Exception> failure = new AtomicReference<>();
        long started = SystemClock.elapsedRealtime();
        long[] feedbackMs = {-1};
        try {
            camera.capture(raw, capturedAt -> feedbackMs[0] = elapsed(started), (file, ms, error) -> {
                failure.set(error); captured.countDown();
            });
            assertTrue("Capture timeout", captured.await(30, TimeUnit.SECONDS));
            if (failure.get() != null) throw failure.get();
            long jpegMs = elapsed(started);
            byte[] input = Files.readAllBytes(raw.toPath());
            byte[] lut = Base64.decode(payload.getString("lutBase64"), Base64.DEFAULT);
            long processStarted = SystemClock.elapsedRealtime();
            long cpuStarted = Debug.threadCpuTimeNanos();
            KonoImageProcessor.Result result = processor.process(input, lut, payload.getDouble("intensity"),
                payload.getInt("width"), payload.getInt("height"), 1, false,
                new JSObject(payload.getJSONObject("effects").toString()),
                new JSObject(payload.getJSONObject("filter").toString()),
                new JSObject(payload.getJSONObject("overlaySelections").toString()));
            long processingMs = elapsed(processStarted);
            Debug.MemoryInfo memory = new Debug.MemoryInfo();
            Debug.getMemoryInfo(memory);
            JSONObject row = new JSONObject().put("mode", mode).put("iteration", iteration)
                .put("at", System.currentTimeMillis()).put("startedElapsedMs", started)
                .put("camera", payload.getJSONObject("filter").getString("name"))
                .put("feedbackMs", feedbackMs[0]).put("jpegMs", jpegMs).put("processingMs", processingMs)
                .put("processingCpuMs", (Debug.threadCpuTimeNanos() - cpuStarted) / 1000000)
                .put("normalizeMs", result.decodeMs).put("gpuAndLutMs", result.lutMs)
                .put("jpegDecodeMs", result.jpegDecodeMs).put("transformMs", result.transformMs)
                .put("overlayMs", result.overlayMs)
                .put("encodeAndOtherMs", Math.max(0, processingMs - result.decodeMs - result.lutMs - result.overlayMs))
                .put("totalMs", elapsed(started)).put("inputBytes", input.length).put("outputBytes", result.data.length)
                .put("width", result.width).put("height", result.height).put("backend", result.backend)
                .put("pssKb", memory.getTotalPss()).put("nativeHeapBytes", Debug.getNativeHeapAllocatedSize());
            if (android.os.Build.VERSION.SDK_INT >= 29) row.put("thermalStatus", activity.getSystemService(PowerManager.class).getCurrentThermalStatus());
            samples.put(row);
            Log.i("KonoPerformance", row.toString());
            assertTrue("Empty output", result.data.length > 1000);
        } finally { raw.delete(); }
    }

    private String js(String script) throws Exception {
        CountDownLatch returned = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        onMain(() -> activity.getBridge().getWebView().evaluateJavascript(script, value -> { result.set(value); returned.countDown(); }));
        assertTrue("WebView timeout", returned.await(10, TimeUnit.SECONDS));
        return result.get();
    }

    private void waitJs(String expression, long timeout) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + timeout;
        while (SystemClock.elapsedRealtime() < deadline) {
            if ("true".equals(js(expression))) return;
            SystemClock.sleep(100);
        }
        fail("Timed out: " + expression);
    }

    private static long elapsed(long start) { return SystemClock.elapsedRealtime() - start; }
    private static void onMain(Runnable action) { InstrumentationRegistry.getInstrumentation().runOnMainSync(action); }
}

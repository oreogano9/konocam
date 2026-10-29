package com.konocam.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.getcapacitor.JSObject;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.file.Files;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class KonoPendingCaptureStoreInstrumentedTest {
    @Test
    public void rawWrittenBeforeJournalTransitionIsStillRecoverable() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoPendingCaptureStore store = new KonoPendingCaptureStore(context);
        KonoPendingCaptureStore.PendingCapture pending = store.create(new JSObject().put("cameraName", "Interrupted Capture"));

        try {
            Files.write(pending.rawFile.toPath(), new byte[] { 9, 8, 7 });
            KonoPendingCaptureStore.PendingCapture recovered = new KonoPendingCaptureStore(context).listRecoverable().stream()
                .filter(candidate -> pending.id.equals(candidate.id))
                .findFirst()
                .orElseThrow();
            assertEquals("capturing", recovered.metadata.optString("state"));
            assertEquals(3, recovered.rawFile.length());
            store.complete(recovered);
        } finally {
            store.discard(pending);
        }
    }

    @Test
    public void capturedRawSurvivesStoreRecreationUntilExplicitCompletion() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoPendingCaptureStore store = new KonoPendingCaptureStore(context);
        KonoPendingCaptureStore.PendingCapture pending = store.create(
            new JSObject().put("cameraName", "Durability Test").put("captureId", "capture-test")
        );

        try {
            Files.write(pending.rawFile.toPath(), new byte[] { 1, 2, 3, 4, 5 });
            pending.exposureAt = 1791680523123L;
            store.markCaptured(pending);

            KonoPendingCaptureStore restartedStore = new KonoPendingCaptureStore(context);
            List<KonoPendingCaptureStore.PendingCapture> recoverable = restartedStore.listRecoverable();
            KonoPendingCaptureStore.PendingCapture recovered = recoverable.stream()
                .filter(candidate -> pending.id.equals(candidate.id))
                .findFirst()
                .orElseThrow();

            assertTrue(recovered.rawFile.isFile());
            assertEquals(5, recovered.rawFile.length());
            assertEquals("captured", recovered.metadata.optString("state"));
            assertEquals("Durability Test", recovered.payload().optString("cameraName"));
            assertEquals(pending.exposureAt, recovered.payload().getLong("capturedAt"));

            restartedStore.markFailed(recovered, new IllegalStateException("test failure"));
            KonoPendingCaptureStore.PendingCapture retried = new KonoPendingCaptureStore(context).listRecoverable().stream()
                .filter(candidate -> pending.id.equals(candidate.id))
                .findFirst()
                .orElseThrow();
            assertEquals(1, retried.metadata.optInt("attempts"));
            assertTrue(retried.rawFile.isFile());

            restartedStore.complete(retried);
            assertFalse(retried.rawFile.exists());
            assertFalse(retried.metadataFile.exists());
        } finally {
            store.discard(pending);
        }
    }
}

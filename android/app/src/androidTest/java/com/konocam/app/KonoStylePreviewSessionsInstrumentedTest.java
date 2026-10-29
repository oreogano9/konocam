package com.konocam.app;

import static org.junit.Assert.*;
import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.getcapacitor.JSObject;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.nio.file.Files;

@RunWith(AndroidJUnit4.class)
public class KonoStylePreviewSessionsInstrumentedTest {
    private Context context() { return InstrumentationRegistry.getInstrumentation().getTargetContext(); }

    @Test public void reuseExpiryIntegrityAndTraversal() throws Exception {
        KonoStylePreviewSessions cache = new KonoStylePreviewSessions(context());
        byte[] source = {1, 2, 3};
        String identity = "test-" + System.nanoTime();
        JSObject session = cache.create(source, identity);
        String id = session.getString("sessionId"), key = "a".repeat(64);
        assertEquals(id, cache.create(source, identity).getString("sessionId"));
        assertEquals(session.getLong("expiresAt"), cache.create(source, identity).getLong("expiresAt"));
        assertArrayEquals(source, cache.readSource(id));
        assertTrue(cache.get(id, key).optBoolean("missing"));
        assertFalse(cache.put(id, key, new byte[]{4}, new byte[]{5}).optBoolean("missing"));
        assertNotNull(cache.get(id, key).getString("frameFileUrl"));
        assertNull(cache.put(id, key, new byte[]{6}, null).getString("frameFileUrl"));
        assertThrows(Exception.class, () -> cache.readSource("../Gallery"));
        assertThrows(Exception.class, () -> cache.get(id, "../source.bin"));
        assertThrows(Exception.class, () -> cache.put(id, key, new byte[0], null));
        File directory = new File(context().getCacheDir(), "KonoStylePreviews/" + id);
        File metadata = new File(directory, "session.json");
        JSONObject meta = new JSONObject(new String(Files.readAllBytes(metadata.toPath()), java.nio.charset.StandardCharsets.UTF_8));
        meta.put("expiresAt", 1);
        Files.write(metadata.toPath(), meta.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThrows(Exception.class, () -> cache.readSource(id));
        assertThrows(Exception.class, () -> cache.get(id, key));
        assertThrows(Exception.class, () -> cache.put(id, key, new byte[]{7}, null));
        File sentinel = new File(context().getCacheDir(), "style-preview-sentinel-" + System.nanoTime());
        Files.write(sentinel.toPath(), new byte[]{9});
        Files.createSymbolicLink(new File(directory, "external").toPath(), sentinel.toPath());
        cache.cleanupExpired(System.currentTimeMillis());
        assertFalse(directory.exists());
        assertTrue(sentinel.exists());
        Files.delete(sentinel.toPath());
    }

    private JSObject frame(String region) throws Exception {
        return new JSObject().put("filters", new JSONArray().put(new JSONObject().put("type", "frame")
            .put("params", new JSONObject().put("region", region))));
    }

    @Test public void portraitFrameAndFallbackCloneDoNotMutateCapturePayload() throws Exception {
        KonoImageProcessor processor = new KonoImageProcessor(context());
        JSObject payload = new JSObject().put("width", 1500).put("height", 1000);
        JSObject result = processor.framePreviewPayload(payload, frame("600|20|20|900|30|30"), 1024);
        assertEquals(683, result.optInt("width"));
        assertEquals(1024, result.optInt("height"));
        assertEquals(1500, payload.optInt("width"));
        assertFalse(payload.has("filter"));
        JSObject fallback = processor.framePreviewPayload(payload, new JSObject(), 1024);
        assertEquals(1024, fallback.optInt("width"));
        assertEquals(683, fallback.optInt("height"));
        processor.release();
    }

    @Test public void ins70InputRemainsSquareBeforeProcessorExpansion() throws Exception {
        KonoImageProcessor processor = new KonoImageProcessor(context());
        JSObject filter = frame("2138|100|100|2585|100|500");
        filter.put("overlayAssets", new JSObject().put("frame", new JSONArray()
            .put("assets/46/res/Skin46/Common/film-for-photo.png")));
        JSObject result = processor.framePreviewPayload(new JSObject().put("width", 1800).put("height", 1200), filter, 1024);
        assertEquals(1024, result.optInt("width"));
        assertEquals(1024, result.optInt("height"));
        processor.release();
    }

    @Test public void packagedPortraitArtworkOverridesLandscapePhotoAndRegionFallback() throws Exception {
        KonoImageProcessor processor = new KonoImageProcessor(context());
        JSObject filter = frame("900|20|20|600|20|20");
        filter.put("overlayAssets", new JSObject().put("frame", new JSONArray()
            .put("assets/46/res/Skin46/Common/film-for-photo.webp")));
        // A non-INS70 frame effect uses the same asset solely to verify bounds, without its special expansion.
        filter.getJSObject("overlayAssets").put("frame", new JSONArray()
            .put("assets/46/res/Skin46/Common/exterior-coverage.png"));
        JSObject result = processor.framePreviewPayload(new JSObject().put("width", 1800).put("height", 1200), filter, 1024);
        assertTrue(result.optInt("height") > result.optInt("width"));
        assertEquals(1024, result.optInt("height"));
        processor.release();
    }
}

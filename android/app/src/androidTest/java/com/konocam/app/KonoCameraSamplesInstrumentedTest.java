package com.konocam.app;

import static org.junit.Assert.*;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.getcapacitor.JSObject;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;

@RunWith(AndroidJUnit4.class)
public class KonoCameraSamplesInstrumentedTest {
    @Test public void cacheSurvivesRestartAndMissingBlobIsNeverAdvertised() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoCameraSamples cache = new KonoCameraSamples(context);
        String key = KonoCameraSamples.hash(("sample-test-" + System.nanoTime()).getBytes(StandardCharsets.UTF_8));
        byte[] main = { 4, 5, 6 }, frame = { 7, 8, 9 }, source = { 1, 2, 3 };
        String sourceHash = cache.storeSource(source).getString("sourceHash");
        File root = new File(context.getFilesDir(), KonoCameraSamples.DIRECTORY);
        try {
            assertTrue(cache.get(key).getBool("missing"));
            cache.put(key, main, frame, sourceHash);
            KonoCameraSamples restarted = new KonoCameraSamples(context);
            JSObject item = restarted.get(key);
            assertFalse(item.getBool("missing"));
            assertEquals(sourceHash, item.getString("sourceHash"));
            assertTrue(item.getString("fileUrl").startsWith("file://"));
            assertNotNull(item.getString("frameFileUrl"));
            assertArrayEquals(source, restarted.readSource(sourceHash));
            // A partial descriptor commit retains recovery via the persisted queue.
            Files.delete(KonoCameraSamples.scoped(root, "descriptors/" + key + ".json").toPath());
            assertFalse(restarted.get(key).getBool("missing"));
            Files.write(KonoCameraSamples.blobFile(root, KonoCameraSamples.hash(main)).toPath(), new byte[] { 4, 5, 7 });
            assertTrue(restarted.get(key).getBool("missing"));
            cache.put(key, main, null, sourceHash);
            assertNull(cache.get(key).getString("frameFileUrl"));
        } finally {
            for (String dir : new String[] { "descriptors", "pending" }) {
                Files.deleteIfExists(KonoCameraSamples.scoped(root, dir + "/" + key + ".json").toPath());
            }
        }
    }

    @Test public void invalidRemoteDescriptorCannotPublishOrEscapeCache() throws Exception {
        String key = "a".repeat(64), hash = "b".repeat(64);
        JSONObject descriptor = new JSONObject().put("schema", 1).put("key", key).put("sourceHash", hash)
            .put("mainSHA256", hash).put("mainSize", 1).put("mainType", "image/jpeg");
        KonoCameraSamples.validateDescriptor(descriptor, key, hash);
        assertThrows(Exception.class, () -> KonoCameraSamples.validateDescriptor(descriptor, key, "c".repeat(64)));
        descriptor.put("mainSHA256", "../../gallery/photo");
        assertThrows(Exception.class, () -> KonoCameraSamples.validateDescriptor(descriptor, key, hash));
        descriptor.put("mainSHA256", hash).put("mainSize", KonoCameraSamples.IMAGE_LIMIT + 1);
        assertThrows(Exception.class, () -> KonoCameraSamples.validateDescriptor(descriptor, key, hash));
    }

    @Test public void favoritePreviewNeverEntersTheCloudQueue() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoCameraSamples cache = new KonoCameraSamples(context);
        String key = KonoCameraSamples.hash(("private-favorite-" + System.nanoTime()).getBytes(StandardCharsets.UTF_8));
        String source = "c".repeat(64);
        File root = new File(context.getFilesDir(), KonoCameraSamples.DIRECTORY);
        File descriptor = KonoCameraSamples.scoped(root, "descriptors/" + key + ".json");
        try {
            cache.put(key, new byte[]{9, 8, 7}, null, source, true);
            assertTrue(KonoCameraSamples.readDescriptor(root, key).getBoolean("localOnly"));
            assertFalse(KonoCameraSamples.scoped(root, "pending/" + key + ".json").exists());
            assertFalse(KonoCloudSyncManager.syncCameraSample(context, key, source, root).getBool("synced"));
        } finally {
            Files.deleteIfExists(descriptor.toPath());
        }
    }
}

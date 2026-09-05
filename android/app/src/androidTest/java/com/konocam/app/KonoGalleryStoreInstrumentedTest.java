package com.konocam.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.getcapacitor.JSObject;

import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class KonoGalleryStoreInstrumentedTest {
    @Test
    public void photoRecordKeepsOriginalAndDeletesOnlyAppFiles() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.konocam.app.debug", context.getPackageName());
        KonoGalleryStore store = new KonoGalleryStore(context);
        int baseline = total(store);
        byte[] original = jpeg(96, 64, Color.rgb(220, 40, 30));
        byte[] processed = jpeg(64, 96, Color.rgb(20, 80, 220));
        JSObject item = null;

        try {
            item = store.write(
                processed,
                original,
                "instrumented-photo.jpg",
                "Test Camera",
                new JSObject().put("orientation", "portrait").put("filterFilename", "camera-test")
            );
            assertEquals(baseline + 1, total(store));
            assertEquals("photo", item.optString("mediaType"));
            assertEquals(64, item.optInt("width"));
            assertEquals(96, item.optInt("height"));
            assertEquals("camera-test", item.optString("filterFilename"));

            File processedFile = file(item.optString("fileUrl"));
            File originalFile = file(item.optString("originalFileUrl"));
            File thumbnailFile = file(item.optString("thumbnailFileUrl"));
            assertTrue(processedFile.isFile());
            assertTrue(originalFile.isFile());
            assertTrue(thumbnailFile.isFile());
            assertArrayEquals(original, Files.readAllBytes(originalFile.toPath()));

            byte[] replacement = jpeg(120, 80, Color.rgb(30, 200, 90));
            item = store.replace(
                item.optString("fileUrl"),
                item.optString("originalFileUrl"),
                replacement,
                "instrumented-reprocessed.jpg",
                "Replacement Camera",
                new JSObject().put("filterFilename", "camera-replacement")
            );
            assertEquals("camera-replacement", item.optString("filterFilename"));
            assertEquals("Replacement Camera", item.optString("cameraName"));
            assertEquals(120, item.optInt("width"));
            assertEquals(80, item.optInt("height"));
            assertArrayEquals(original, Files.readAllBytes(originalFile.toPath()));

            JSONArray page = store.list(0, 120).getJSONArray("items");
            assertNotNull(page);
            boolean found = false;
            for (int index = 0; index < page.length(); index++) {
                JSObject listed = JSObject.fromJSONObject(page.getJSONObject(index));
                if (item.optString("id").equals(listed.optString("id"))) found = true;
            }
            assertTrue(found);

            assertTrue(store.delete(item.optString("fileUrl")));
            assertFalse(processedFile.exists());
            assertFalse(originalFile.exists());
            assertFalse(thumbnailFile.exists());
            assertEquals(baseline, total(store));
            item = null;
        } finally {
            if (item != null) store.delete(item.optString("fileUrl"));
        }
    }

    @Test
    public void listCountsExistingSupportedMediaOnly() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoGalleryStore store = new KonoGalleryStore(context);
        int baseline = total(store);
        File directory = new File(context.getFilesDir(), "NativeGallery");
        String movingId = UUID.randomUUID().toString().toUpperCase();
        String missingId = UUID.randomUUID().toString().toUpperCase();
        File movingFile = new File(directory, movingId + "-old-video.mp4");
        File movingMetadata = new File(directory, movingId + ".json");
        File missingMetadata = new File(directory, missingId + ".json");

        try {
            Files.write(movingFile.toPath(), new byte[] { 0, 1, 2, 3 });
            Files.write(
                movingMetadata.toPath(),
                metadata(movingId, movingFile, "video").toString(2).getBytes(StandardCharsets.UTF_8)
            );
            Files.write(
                missingMetadata.toPath(),
                metadata(missingId, new File(directory, missingId + "-missing.jpg"), "photo")
                    .toString(2)
                    .getBytes(StandardCharsets.UTF_8)
            );
            assertEquals(baseline + 1, total(store));
        } finally {
            movingFile.delete();
            movingMetadata.delete();
            missingMetadata.delete();
        }
    }

    @Test
    public void cachedIndexPagesWritesFindsAndDeletesWithoutAFullRescan() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoGalleryStore store = new KonoGalleryStore(context);
        int baseline = total(store);
        int rebuildsAfterInitialPage = store.indexRebuildCountForTests();
        String captureId = "index-" + UUID.randomUUID();
        JSObject first = null;
        JSObject second = null;

        try {
            first = store.write(
                jpeg(80, 60, Color.rgb(30, 60, 90)),
                null,
                "index-first.jpg",
                "Index One",
                new JSObject().put("captureId", captureId)
            );
            second = store.write(
                jpeg(60, 80, Color.rgb(90, 60, 30)),
                null,
                "index-second.jpg",
                "Index Two",
                new JSObject().put("captureId", captureId + "-two")
            );

            JSObject firstPage = store.list(0, 1);
            JSObject secondPage = store.list(1, 1);
            assertEquals(baseline + 2, firstPage.optInt("total"));
            assertEquals(1, firstPage.getJSONArray("items").length());
            assertEquals(1, secondPage.getJSONArray("items").length());
            assertEquals(first.optString("id"), store.findByCaptureId(captureId).optString("id"));
            assertEquals(rebuildsAfterInitialPage, store.indexRebuildCountForTests());

            assertTrue(store.delete(second.optString("fileUrl")));
            second = null;
            assertEquals(baseline + 1, total(store));
            assertTrue(store.findByCaptureId(captureId + "-two") == null);
            assertEquals(rebuildsAfterInitialPage, store.indexRebuildCountForTests());
        } finally {
            if (first != null) store.delete(first.optString("fileUrl"));
            if (second != null) store.delete(second.optString("fileUrl"));
        }
    }

    private static JSObject metadata(String id, File media, String mediaType) {
        return new JSObject()
            .put("id", id)
            .put("filename", media.getName())
            .put("fileUrl", Uri.fromFile(media).toString())
            .put("originalFileUrl", Uri.fromFile(media).toString())
            .put("thumbnailFileUrl", Uri.fromFile(media).toString())
            .put("cameraName", "Old media")
            .put("createdAt", System.currentTimeMillis())
            .put("mediaType", mediaType);
    }

    private static int total(KonoGalleryStore store) throws Exception {
        return store.list(0, 120).optInt("total", -1);
    }

    private static File file(String url) {
        return new File(Uri.parse(url).getPath());
    }

    private static byte[] jpeg(int width, int height, int color) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, output));
        bitmap.recycle();
        return output.toByteArray();
    }
}

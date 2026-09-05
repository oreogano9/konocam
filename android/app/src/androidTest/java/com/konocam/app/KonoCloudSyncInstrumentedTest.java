package com.konocam.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.getcapacitor.JSObject;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;

@RunWith(AndroidJUnit4.class)
public class KonoCloudSyncInstrumentedTest {
    @Test
    public void photoWritesQueueWithoutStartingUploadsInCameraMode() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.getSharedPreferences("kono-cloud-sync", Context.MODE_PRIVATE).edit().clear().commit();
        KonoCloudSyncManager sync = new KonoCloudSyncManager(context);
        KonoGalleryStore gallery = new KonoGalleryStore(context);
        gallery.setItemWriteListener(sync::enqueue);
        int baseline = sync.status().optInt("queued", -1);
        JSObject item = null;

        try {
            item = gallery.write(jpeg(), jpeg(), "cloud-test.jpg", "Cloud Test", new JSObject().put("filterFilename", "camera-0"));
            JSObject status = sync.status();
            assertEquals(baseline + 1, status.optInt("queued"));
            assertEquals(KonoCloudSyncManager.MODE_CAMERA, status.optString("mode"));
            assertTrue(!status.optBoolean("enabled"));
            assertTrue(!status.optBoolean("uploading"));
            assertEquals(0, status.optInt("uploadTotal"));
            assertEquals(0, status.optInt("uploadCompleted"));

            sync.setMode(KonoCloudSyncManager.MODE_GALLERY);
            assertEquals(KonoCloudSyncManager.MODE_GALLERY, sync.status().optString("mode"));
            sync.setMode(KonoCloudSyncManager.MODE_CAMERA);
            assertEquals(KonoCloudSyncManager.MODE_CAMERA, sync.status().optString("mode"));
        } finally {
            if (item != null) {
                gallery.delete(item.optString("fileUrl"));
                new File(context.getFilesDir(), "CloudUploadQueue/" + item.optString("id") + ".json").delete();
            }
        }
    }

    @Test
    public void existingPhotosAreBackfilledOnceAndEditsInvalidateReceipt() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.getSharedPreferences("kono-cloud-sync", Context.MODE_PRIVATE).edit().clear().commit();
        KonoCloudSyncManager sync = new KonoCloudSyncManager(context);
        KonoGalleryStore gallery = new KonoGalleryStore(context);
        JSObject item = null;

        try {
            item = gallery.write(jpeg(), jpeg(), "cloud-backfill-test.jpg", "Cloud Backfill", new JSObject().put("filterFilename", "camera-0"));
            String id = item.optString("id");
            File queue = new File(context.getFilesDir(), "CloudUploadQueue/" + id + ".json");
            File receipt = new File(context.getFilesDir(), "CloudUploadReceipts/" + id + ".json");
            queue.delete();
            receipt.delete();

            assertTrue(sync.backfillExistingPhotosForTests() >= 1);
            assertTrue(queue.isFile());
            assertEquals(0, sync.backfillExistingPhotosForTests());

            queue.delete();
            File receiptParent = receipt.getParentFile();
            assertTrue(receiptParent.isDirectory() || receiptParent.mkdirs());
            assertTrue(receipt.createNewFile());
            sync.enqueue(item);
            assertTrue(queue.isFile());
            assertTrue(!receipt.exists());
        } finally {
            if (item != null) {
                gallery.delete(item.optString("fileUrl"));
                new File(context.getFilesDir(), "CloudUploadQueue/" + item.optString("id") + ".json").delete();
                new File(context.getFilesDir(), "CloudUploadReceipts/" + item.optString("id") + ".json").delete();
            }
        }
    }

    private static byte[] jpeg() {
        Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.rgb(80, 120, 160));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output));
        bitmap.recycle();
        return output.toByteArray();
    }
}

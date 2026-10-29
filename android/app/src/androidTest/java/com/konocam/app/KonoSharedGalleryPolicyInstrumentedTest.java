package com.konocam.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class KonoSharedGalleryPolicyInstrumentedTest {
    @Test public void cutoffIsInclusiveAndNeverIncludesOldPhotos() throws Exception {
        JSONObject item = new JSONObject().put("mediaType", "photo");
        item.put("createdAt", KonoCloudSyncManager.SHARED_START_MS - 1);
        assertFalse(KonoCloudSyncManager.eligible(item));
        item.put("createdAt", KonoCloudSyncManager.SHARED_START_MS);
        assertTrue(KonoCloudSyncManager.eligible(item));
        item.put("createdAt", KonoCloudSyncManager.SHARED_START_MS + 1);
        assertTrue(KonoCloudSyncManager.eligible(item));
    }

    @Test public void nonPhotosAndMissingDatesAreNotShared() throws Exception {
        assertFalse(KonoCloudSyncManager.eligible(new JSONObject()));
        JSONObject item = new JSONObject().put("createdAt", KonoCloudSyncManager.SHARED_START_MS);
        assertTrue(KonoCloudSyncManager.eligible(item));
        for (String type : new String[] {"video", "gif"}) {
            item.put("mediaType", type);
            assertFalse(KonoCloudSyncManager.eligible(item));
        }
    }
}

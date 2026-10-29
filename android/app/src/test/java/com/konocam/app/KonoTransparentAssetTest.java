package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class KonoTransparentAssetTest {
    @Test public void legacyJpegOnlyManifestRemainsValid() {
        assertTrue(KonoCloudSyncManager.validTransparentAsset("photos/a/revisions/b/","",""));
    }
    @Test public void pngRequiresExactRevisionPathAndChecksum() {
        String root="photos/a/revisions/b/",hash="a".repeat(64);
        assertTrue(KonoCloudSyncManager.validTransparentAsset(root,root+"transparent.png",hash));
        for(String path:new String[]{"photos/other/transparent.png",root+"../transparent.png",root+"source.jpg",root+"nested/transparent.png"})
            assertFalse(KonoCloudSyncManager.validTransparentAsset(root,path,hash));
        assertFalse(KonoCloudSyncManager.validTransparentAsset(root,root+"transparent.png",""));
        assertFalse(KonoCloudSyncManager.validTransparentAsset(root,root+"transparent.png","z".repeat(64)));
        assertFalse(KonoCloudSyncManager.validTransparentAsset(root,"",hash));
    }
}

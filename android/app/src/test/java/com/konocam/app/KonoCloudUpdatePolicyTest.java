package com.konocam.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class KonoCloudUpdatePolicyTest {
    @Test public void backgroundAlwaysPausesAndCameraRespectsPreference() {
        assertFalse(KonoCloudUpdatePolicy.allowTransfers("background", true));
        assertFalse(KonoCloudUpdatePolicy.allowTransfers("background", false));
        assertFalse(KonoCloudUpdatePolicy.allowTransfers("camera", false));
        assertTrue(KonoCloudUpdatePolicy.allowTransfers("camera", true));
        assertTrue(KonoCloudUpdatePolicy.allowTransfers("gallery", false));
    }
    @Test public void cachedSameOrOlderVersionNeverPrompts() {
        assertEquals(0, KonoCloudUpdatePolicy.availableVersion(21, 21));
        assertEquals(0, KonoCloudUpdatePolicy.availableVersion(20, 21));
        assertEquals(0, KonoCloudUpdatePolicy.availableVersion(0, 21));
    }
    @Test public void genuinelyNewerVersionIsOffered() {
        assertEquals(22, KonoCloudUpdatePolicy.availableVersion(22, 21));
    }
}

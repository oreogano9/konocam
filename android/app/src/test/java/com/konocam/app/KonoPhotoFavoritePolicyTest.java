package com.konocam.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class KonoPhotoFavoritePolicyTest {
    private static final String A = "00000000-0000-0000-0000-000000000001";
    private static final String B = "00000000-0000-0000-0000-000000000002";

    @Test public void restoredPreferencesCannotCloneDeviceSnapshotIdentity() {
        String first = KonoPhotoFavoritePolicy.deviceId("com.konocam.app", "phone-a");
        assertEquals(first, KonoPhotoFavoritePolicy.deviceId("com.konocam.app", "phone-a"));
        assertNotEquals(first, KonoPhotoFavoritePolicy.deviceId("com.konocam.app", "phone-b"));
        assertTrue(KonoPhotoFavoritePolicy.validId(first));
    }

    @Test public void newerFavoriteSurvivesStalePhotoUpload() {
        assertTrue(KonoPhotoFavoritePolicy.newer(100, A, 0, B));
        assertFalse(KonoPhotoFavoritePolicy.newer(0, B, 100, A));
        assertFalse(KonoPhotoFavoritePolicy.newer(99, B, 100, A));
    }

    @Test public void concurrentDevicesConvergeRegardlessOfArrivalOrder() {
        assertTrue(KonoPhotoFavoritePolicy.newer(100, B, 100, A));
        assertFalse(KonoPhotoFavoritePolicy.newer(100, A, 100, B));
        assertFalse(KonoPhotoFavoritePolicy.newer(100, B, 100, B));
        assertTrue(KonoPhotoFavoritePolicy.newer(101, A, 100, B));
    }

    @Test public void rapidTogglesAndBackwardClockRemainMonotonic() {
        assertEquals(101, KonoPhotoFavoritePolicy.nextRevision(100, 100));
        assertEquals(101, KonoPhotoFavoritePolicy.nextRevision(50, 100));
        assertEquals(200, KonoPhotoFavoritePolicy.nextRevision(200, 100));
    }

    @Test public void malformedCloudIdentitiesAndTimestampsAreRejected() {
        assertTrue(KonoPhotoFavoritePolicy.validRevision(1, A));
        assertTrue(KonoPhotoFavoritePolicy.validRevision(KonoPhotoFavoritePolicy.MAX_REVISION, B));
        assertFalse(KonoPhotoFavoritePolicy.validRevision(0, A));
        assertFalse(KonoPhotoFavoritePolicy.validRevision(-1, A));
        assertFalse(KonoPhotoFavoritePolicy.validRevision(Long.MAX_VALUE, A));
        assertFalse(KonoPhotoFavoritePolicy.validRevision(10, "../device"));
        assertFalse(KonoPhotoFavoritePolicy.validId(null));
        assertThrows(IllegalArgumentException.class,
            () -> KonoPhotoFavoritePolicy.nextRevision(1, KonoPhotoFavoritePolicy.MAX_REVISION));
    }
}

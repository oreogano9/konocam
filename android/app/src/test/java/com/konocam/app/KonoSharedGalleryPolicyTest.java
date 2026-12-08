package com.konocam.app;

import static org.junit.Assert.*;
import java.time.Instant;
import org.junit.Test;

public class KonoSharedGalleryPolicyTest {
    @Test public void cutoffMatchesRomeMidnight() {
        assertEquals(Instant.parse("2026-10-02T22:00:00Z").toEpochMilli(), KonoSharedGalleryPolicy.START_MS);
    }
    @Test public void eligibilityIsInclusiveAndPhotoOnly() {
        long start = KonoSharedGalleryPolicy.START_MS;
        assertFalse(KonoSharedGalleryPolicy.eligible(start - 1, "photo"));
        assertTrue(KonoSharedGalleryPolicy.eligible(start, "photo"));
        assertTrue(KonoSharedGalleryPolicy.eligible(start + 1, "photo"));
        assertFalse(KonoSharedGalleryPolicy.eligible(0, "photo"));
        assertFalse(KonoSharedGalleryPolicy.eligible(start, "gif"));
        assertFalse(KonoSharedGalleryPolicy.eligible(start, "video"));
        assertFalse(KonoSharedGalleryPolicy.eligible(start, null));
    }
    @Test public void onlyFavoritesUploadForNow() {
        assertTrue(KonoSharedGalleryPolicy.FAVORITES_ONLY);
        assertTrue(KonoSharedGalleryPolicy.uploadAllowed(true));
        assertFalse(KonoSharedGalleryPolicy.uploadAllowed(false));
    }
}

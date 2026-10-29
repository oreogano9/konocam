package com.konocam.app;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class KonoCloudProgressTest {
    @Test public void countAndTransferProgressAreVisible() {
        assertEquals("Syncing shared gallery 2/16 - Original 50%", KonoCloudProgress.format(2, 16, "Original", 50, 100));
        assertEquals("Syncing shared gallery 16/16 - Checking photos", KonoCloudProgress.format(16, 16, "Checking photos", 0, 0));
    }
    @Test public void unknownSizeAndBoundsAreHandled() {
        assertEquals("Syncing shared gallery 0/0 - Photo", KonoCloudProgress.format(-1, -1, "Photo", 0, -1));
        assertEquals("Syncing shared gallery 0/1 - Photo 1.0 MB", KonoCloudProgress.format(0, 1, "Photo", 1048576, -1));
        assertEquals("Syncing shared gallery 0/1 - Photo 100%", KonoCloudProgress.format(0, 1, "Photo", 120, 100));
    }
}

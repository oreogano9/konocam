package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class KonoDevelopmentPolicyTest {
    @Test public void waitsFiveSecondsAfterLatestShot() {
        assertEquals(5000, KonoDevelopmentPolicy.delayMs(true, false, 1000, 1000));
        assertEquals(1, KonoDevelopmentPolicy.delayMs(true, false, 1000, 5999));
        assertEquals(0, KonoDevelopmentPolicy.delayMs(true, false, 1000, 6000));
        assertEquals(4000, KonoDevelopmentPolicy.delayMs(true, false, 5500, 6500));
    }
    @Test public void galleryFlushesImmediately() {
        assertEquals(0, KonoDevelopmentPolicy.delayMs(true, true, 1000, 1001));
    }
    @Test public void backgroundNeverStartsWork() {
        assertEquals(Long.MAX_VALUE, KonoDevelopmentPolicy.delayMs(false, true, 1000, 9000));
        assertEquals(Long.MAX_VALUE, KonoDevelopmentPolicy.delayMs(false, false, 1000, 9000));
    }
    @Test public void returningToCameraRestoresIdleGate() {
        assertEquals(4500, KonoDevelopmentPolicy.delayMs(true, false, 1000, 1500));
    }
}

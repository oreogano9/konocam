package com.konocam.app;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class KonoLevelRotationTest {
    @Test public void screenReferenceCounterRotatesBothSensorDirections() {
        assertEquals(-90, KonoLevelRotation.screenReference(90), .001);
        assertEquals(90, KonoLevelRotation.screenReference(-90), .001);
        assertEquals(0, KonoLevelRotation.screenReference(0), .001);
    }
    @Test public void quarterTurnsFollowBothDirections() {
        assertEquals(90, KonoLevelRotation.targetNear(0,90), .001);
        assertEquals(-90, KonoLevelRotation.targetNear(0,-90), .001);
        assertEquals(0, KonoLevelRotation.targetNear(90,0), .001);
    }
    @Test public void wrappingNeverSpinsTheLongWay() {
        assertEquals(181, KonoLevelRotation.targetNear(179,-179), .001);
        assertEquals(-181, KonoLevelRotation.targetNear(-179,179), .001);
        assertEquals(360, KonoLevelRotation.targetNear(350,0), .001);
    }
    @Test public void interruptedRotationRetargetsFromItsCurrentPosition() {
        assertEquals(-90, KonoLevelRotation.targetNear(35,-90), .001);
    }
}

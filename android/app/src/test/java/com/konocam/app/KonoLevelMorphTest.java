package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class KonoLevelMorphTest {
    @Test public void centerTiltIsMirroredInPortraitAndLandscape() {
        for (float orientation : new float[] {0, 90, -90, 180}) {
            assertEquals(orientation - 12, KonoLevelMorph.centerAngle(orientation,12,false,0), .001);
            assertEquals(orientation + 12, KonoLevelMorph.centerAngle(orientation,-12,false,0), .001);
            assertEquals(orientation, KonoLevelMorph.centerAngle(orientation,12,true,0), .001);
            assertEquals(0, KonoLevelMorph.centerAngle(orientation,12,false,1), .001);
        }
    }
    @Test public void startsWithGaplessStraightSegments() {
        assertEquals(-39, KonoLevelMorph.x(true, 0, 0), .001);
        assertEquals(-13, KonoLevelMorph.x(true, 1, 0), .001);
        assertEquals(13, KonoLevelMorph.x(false, 0, 0), .001);
        assertEquals(39, KonoLevelMorph.x(false, 1, 0), .001);
        for (boolean left : new boolean[] {true, false}) {
            for (int i = 0; i <= 32; i++) assertEquals(0, KonoLevelMorph.y(left, i / 32f, 0), .001);
        }
    }
    @Test public void finishesAsTwoJoinedSemicircles() {
        for (boolean left : new boolean[] {true, false}) {
            for (int i = 0; i <= 32; i++) {
                float x = KonoLevelMorph.x(left, i / 32f, 1);
                float y = KonoLevelMorph.y(left, i / 32f, 1);
                assertEquals(28, Math.hypot(x, y), .001);
            }
        }
        assertEquals(KonoLevelMorph.y(true, 0, 1), KonoLevelMorph.y(false, 1, 1), .001);
        assertEquals(KonoLevelMorph.y(true, 1, 1), KonoLevelMorph.y(false, 0, 1), .001);
    }
    @Test public void intermediateShapeIsContinuousAndReversible() {
        for (boolean left : new boolean[] {true, false}) {
            for (int i = 0; i <= 32; i++) {
                float u = i / 32f;
                assertTrue(Float.isFinite(KonoLevelMorph.y(left, u, .5f)));
                assertEquals(KonoLevelMorph.x(left,u,.5f),KonoLevelMorph.x(left,u,.50001f),.001);
            }
        }
    }
    @Test public void intermediateSegmentsRemainCircularNotSheared() {
        for(float p : new float[] {.001f,.1f,.25f,.5f,.75f,.99f}) {
            double sweep = Math.PI * p;
            double radius = KonoLevelMorph.mix(26,(float)Math.PI*28,p)/sweep;
            for(boolean left : new boolean[] {true,false}) {
                double rotation = (left ? -1 : 1) * sweep / 2;
                double cx = (left ? -1 : 1)*KonoLevelMorph.mix(26,28,p) - radius*Math.sin(rotation);
                double cy = radius*Math.cos(rotation);
                for(int i=0;i<=32;i++) {
                    double x=KonoLevelMorph.x(left,i/32f,p);
                    double y=KonoLevelMorph.y(left,i/32f,p);
                    assertEquals(radius,Math.hypot(x-cx,y-cy),.003);
                    assertEquals(-x,KonoLevelMorph.x(!left,1-i/32f,p),.001);
                    assertEquals(y,KonoLevelMorph.y(!left,1-i/32f,p),.001);
                }
            }
        }
    }
}

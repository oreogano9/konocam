package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class KonoDarkroomTest {
    @Test public void grainHasNoFourPixelLatticeAndChangesWithSeed() {
        double[] phases=new double[4];
        double variance=0, repeated=0, different=0;
        int count=256*256;
        for(int y=0;y<256;y++) for(int x=0;x<256;x++) {
            float n=KonoDarkroom.grainNoise(x+.5f,y+.5f,4,51);
            float neighbor=KonoDarkroom.grainNoise(x+4.5f,y+.5f,4,51);
            float other=KonoDarkroom.grainNoise(x+.5f,y+.5f,4,52);
            phases[x%4]+=n;
            variance+=n*n; repeated+=n*neighbor; different+=Math.abs(n-other);
        }
        for(double phase:phases) assertEquals(0,phase/(count/4),.025);
        assertTrue(Math.abs(repeated/variance)<.20);
        assertTrue(different/count>.1);
    }
    @Test public void neutralsStayNeutralAndOrdered() {
        float previous=-1;
        for(int i=0;i<=255;i++) {
            float v=i/255f;
            float[] c={v,v,v};
            KonoDarkroom.apply(c,v,0,1,7,1,1,0,false);
            assertEquals(c[0],c[1],0); assertEquals(c[1],c[2],0);
            assertTrue(c[0]>=previous); previous=c[0];
        }
    }
    @Test public void adjacencyIsBoundedAndZeroOnFlatAreas() {
        float[] flat={.3f,.3f,.3f}, brightNeighbor=flat.clone(), darkNeighbor=flat.clone();
        KonoDarkroom.apply(flat,.3f,0,1,0,0,0,0,false);
        KonoDarkroom.apply(brightNeighbor,1,0,1,0,0,0,0,false);
        KonoDarkroom.apply(darkNeighbor,0,0,1,0,0,0,0,false);
        assertTrue(brightNeighbor[0]<flat[0]); assertTrue(darkNeighbor[0]>flat[0]);
        assertTrue(darkNeighbor[0]-brightNeighbor[0]<.02f);
    }
    @Test public void lithKeepsOrderedTonesWithWarmHighlights() {
        float previous=-1;
        for(int i=0;i<=255;i++) {
            float v=i/255f; float[] c={v,v,v};
            KonoDarkroom.apply(c,v,0,1,0,0,0,0,true);
            assertTrue(c[0]>=previous); previous=c[0];
            assertTrue(c[0]>=c[1] && c[1]>=c[2]);
        }
    }
    @Test public void sampledGrainIsRepeatableBoundedAndUnbiased() {
        double sum=0, sumSquare=0;
        for(int y=0;y<128;y++) for(int x=0;x<128;x++) {
            float[] c={.3f,.3f,.3f}, clean=c.clone(), repeat=c.clone();
            KonoDarkroom.apply(c,.3f,1,1.35f,51,x,y,0,false);
            KonoDarkroom.apply(repeat,.3f,1,1.35f,51,x,y,0,false);
            KonoDarkroom.apply(clean,.3f,0,1.35f,51,x,y,0,false);
            assertArrayEquals(c,repeat,0);
            assertEquals(c[0],c[1],0);
            double d=c[0]-clean[0]; sum+=d; sumSquare+=d*d;
            assertTrue(Math.abs(d)<.05);
        }
        assertEquals(0,sum/(128*128),.002);
        assertTrue(sumSquare/(128*128)>.000001);
    }
}

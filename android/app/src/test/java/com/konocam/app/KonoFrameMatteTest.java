package com.konocam.app;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class KonoFrameMatteTest {
    @Test public void exteriorOnlyNeverErasesEnclosedWhite() {
        int w=100;int[] art=new int[w*w];Arrays.fill(art,0xffffffff);
        for(int i=2;i<98;i++){art[2*w+i]=art[97*w+i]=0xff202020;art[i*w+2]=art[i*w+97]=0xff202020;}
        byte[] mask=KonoFrameMatte.coverage(art,w,w,false);
        assertEquals(0,mask[0]&255);assertEquals(255,mask[2*w+50]&255);
        assertEquals(255,mask[50*w+50]&255);
    }
    @Test public void whitePaperIsProtectedEvenWhenConnectedToMatte() {
        int[] art=new int[10000];Arrays.fill(art,0xffffffff);
        byte[] mask=KonoFrameMatte.coverage(art,100,100,true);
        assertEquals(0,mask[0]&255);assertEquals(255,mask[50*100+5]&255);
        assertEquals(255,mask[50*100+50]&255);
    }
    @Test public void blackFramesStayOpaque() {
        int[] art=new int[400];Arrays.fill(art,0xff000000);
        for(byte a:KonoFrameMatte.coverage(art,20,20,false))assertEquals(255,a&255);
    }
}

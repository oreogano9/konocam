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
    @Test public void dropShadowIsRemovedAndStopsAtPaper() {
        int w=100;int[] art=new int[w*w];java.util.Arrays.fill(art,0xffffffff);
        // Neutral shadow ramp 250 -> 120 from the left edge into the print, then beige paper.
        int[] ramp={250,230,200,160,120};
        for(int y=0;y<w;y++){for(int x=0;x<5;x++){int v=ramp[x];art[y*w+2+x]=0xff000000|(v<<16)|(v<<8)|v;}
            for(int x=7;x<w;x++)art[y*w+x]=0xfff5e6d8;}
        byte[] mask=KonoFrameMatte.coverage(art,w,w,false);
        int row=50*w;
        assertEquals(0,mask[row]&255);
        assertEquals("No drop shadow in the PNG",0,mask[row+4]&255);
        assertEquals(0,mask[row+6]&255);
        assertEquals("One soft pixel at the print edge",160,mask[row+7]&255);
        assertEquals("Paper stays opaque",255,mask[row+8]&255);
        assertEquals(255,mask[row+50]&255);
    }
    @Test public void filmMatteRemovesTexturedWhiteAndKeepsTheFilmEdgeAndWindow() {
        int w=60;int[] art=new int[w*w];java.util.Arrays.fill(art,0xffffffff);
        for(int y=0;y<w;y++)for(int x=0;x<w;x++){
            if(x>=10&&x<50&&y>=10&&y<50)art[y*w+x]=0xff050505;            // black film border
            if(x>=16&&x<44&&y>=16&&y<44)art[y*w+x]=0x00000000;            // transparent photo window
        }
        art[3*w+3]=0xffd2c8b4; art[5*w+40]=0xffb4b4b4;                   // textured specks in the white margin
        art[30*w+9]=0xff808080;                                           // soft edge pixel next to the border
        byte[] mask=KonoFrameMatte.filmCoverage(art,w,w);
        assertEquals(0,mask[0]&255);
        assertTrue("Textured margin specks are matte",(mask[3*w+3]&255)<100&&(mask[5*w+40]&255)<160);
        assertEquals("Film border stays",255,mask[30*w+12]&255);
        assertEquals("Photo window is never entered",255,mask[30*w+30]&255);
        int edge=mask[30*w+9]&255;
        assertTrue("Mid-gray edge pixel fades smoothly ("+edge+")",edge>150&&edge<255);
    }
    @Test public void filmMatteClearsTransparentCornersButNeverTheWindow() {
        int w=200;int[] art=new int[w*w];java.util.Arrays.fill(art,0xffffffff);
        for(int y=0;y<w;y++)for(int x=0;x<w;x++){
            if(x>=4&&x<196&&y>=4&&y<196)art[y*w+x]=0xff050505;
            if(x>=12&&x<188&&y>=12&&y<188)art[y*w+x]=0x00000000;
        }
        art[0]=0x00ffffff;art[1]=0x00ffffff;art[w]=0x00ffffff;            // transparent cut corner
        art[100*w+4]=0x00000000;art[100*w+5]=0x00000000;art[100*w+6]=0x00000000; // gap toward the window
        for(int x=4;x<12;x++)art[100*w+x]=0x00000000;
        byte[] mask=KonoFrameMatte.filmCoverage(art,w,w);
        assertEquals("Transparent corner is matte",0,mask[0]&255);
        assertEquals("Photo window never cleared",255,mask[100*w+100]&255);
        assertEquals(255,mask[50*w+50]&255);
    }
}

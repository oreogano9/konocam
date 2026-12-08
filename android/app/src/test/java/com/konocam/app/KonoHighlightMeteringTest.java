package com.konocam.app;

import static org.junit.Assert.*;
import java.util.Arrays;
import org.junit.Test;

public class KonoHighlightMeteringTest {
    @Test public void strongerPrioritiesAndZoneHysteresis() {
        assertEquals(-1.4f, KonoHighlightMetering.bias("highlight-plus"), .001f);
        assertEquals(1.4f, KonoHighlightMetering.bias("shadow-plus"), .001f);
        assertEquals(-2.1f, KonoHighlightMetering.bias("highlight-max"), .001f);
        assertEquals(-2.8f, KonoHighlightMetering.bias("highlight-4"), .001f);
        assertEquals(-3.5f, KonoHighlightMetering.bias("highlight-5"), .001f);
        assertEquals(-4.9f, KonoHighlightMetering.bias("highlight-7"), .001f);
        assertEquals(2.1f, KonoHighlightMetering.bias("shadow-max"), .001f);
        assertEquals(0f, KonoHighlightMetering.bias("normal"), .001f);
        int[] pixels = new int[48*36];
        Arrays.fill(pixels, 0xff303030);
        for (int y=0;y<9;y++) {
            Arrays.fill(pixels,y*48,y*48+8,0xffc0c0c0);
            Arrays.fill(pixels,y*48+8,y*48+16,0xffc8c8c8);
        }
        assertEquals(0,KonoHighlightMetering.priorityCell(pixels,true,0));
        for (int y=0;y<9;y++) Arrays.fill(pixels,y*48+8,y*48+16,0xffd0d0d0);
        assertEquals(1,KonoHighlightMetering.priorityCell(pixels,true,0));
    }
    @Test public void shadowPriorityFindsBroadDarkAreasNotOneBlackPixel() {
        int[] pixels=new int[48*36];Arrays.fill(pixels,0xffcccccc);
        pixels[0]=0xff000000;
        assertEquals(-1,KonoHighlightMetering.darkestCell(pixels));
        for(int y=9;y<18;y++)for(int x=32;x<40;x++)pixels[y*48+x]=0xff303030;
        assertEquals(10,KonoHighlightMetering.darkestCell(pixels));
        Arrays.fill(pixels,0xff202020);assertEquals(-1,KonoHighlightMetering.darkestCell(pixels));
    }
    @Test public void uniformAndDarkScenesUseNormalCenter() {
        int[] pixels = new int[48 * 36];
        Arrays.fill(pixels, 0xffeeeeee);
        assertEquals(-1, KonoHighlightMetering.brightestCell(pixels));
        Arrays.fill(pixels, 0xff202020);
        assertEquals(-1, KonoHighlightMetering.brightestCell(pixels));
    }

    @Test public void broadHighlightWinsButSingleHotPixelDoesNot() {
        int[] pixels = new int[48 * 36];
        Arrays.fill(pixels, 0xff404040);
        pixels[0] = 0xffffffff;
        assertEquals(-1, KonoHighlightMetering.brightestCell(pixels));
        for (int y = 9; y < 18; y++) {
            for (int x = 32; x < 40; x++) pixels[y * 48 + x] = 0xffeeeeee;
        }
        assertEquals(10, KonoHighlightMetering.brightestCell(pixels));
        assertEquals(0.75f, KonoHighlightMetering.x(10), 0.001f);
        assertEquals(0.375f, KonoHighlightMetering.y(10), 0.001f);
    }

    @Test public void meteredHighlightStaysChosenAfterAeDarkensIt() {
        // After AE meters the bright cell it sits near mid-grey (120), below the 160 needed to pick it.
        // It is still the brightest area, so it must stay chosen instead of flipping back to the centre.
        int[] pixels = new int[KonoHighlightMetering.WIDTH * KonoHighlightMetering.HEIGHT];
        java.util.Arrays.fill(pixels, 0xff3c3c3c); // 60
        for (int y = 0; y < 9; y++) for (int x = 8; x < 16; x++) pixels[y * KonoHighlightMetering.WIDTH + x] = 0xff787878; // cell 1 = 120
        assertEquals(-1, KonoHighlightMetering.priorityCell(pixels, true, -1));
        assertEquals(1, KonoHighlightMetering.priorityCell(pixels, true, 1));
    }
}

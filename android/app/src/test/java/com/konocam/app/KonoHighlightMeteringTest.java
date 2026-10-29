package com.konocam.app;

import static org.junit.Assert.*;
import java.util.Arrays;
import org.junit.Test;

public class KonoHighlightMeteringTest {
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
}

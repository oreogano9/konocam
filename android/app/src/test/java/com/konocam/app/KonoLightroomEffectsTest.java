package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class KonoLightroomEffectsTest {
    @Test public void toneAndChromaMixSeparatelyWithoutDimmingTexture() {
        assertEquals(0xff999999, KonoLightroomEffects.mixedPixel(0xff646464, 0xffc8c8c8, 0xffc8c8c8));
        assertEquals(0xffa3a3a3, KonoLightroomEffects.mixedPixel(0xff646464, 0xffc8c8c8, 0xffd2d2d2));
        assertEquals(0xffa34a4a, KonoLightroomEffects.mixedPixel(0xff808080, 0xffff0000, 0xffff0000));
    }

    @Test public void haloBlurPreservesFlatLightAndSpreadsHighlightsSymmetrically() {
        float[] flat = {.5f, .5f, .5f, .5f, .5f, .5f};
        assertArrayEquals(flat, KonoLightroomEffects.gaussianBlur(flat, 3, 2, 1.5), 1e-6f);
        float[] halo = KonoLightroomEffects.gaussianBlur(new float[]{0, 0, 1, 0, 0}, 5, 1, 1);
        assertTrue(halo[1] > halo[0] && halo[2] > halo[1]);
        assertEquals(halo[1], halo[3], 1e-6f);
    }
}

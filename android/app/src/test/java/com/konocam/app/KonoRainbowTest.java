package com.konocam.app;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class KonoRainbowTest {
    @Test public void originalRouteDoesNotAddCreativeFilmResponse() {
        KonoFilmResponse film = KonoFilmResponse.forCamera("Rainbow");
        org.junit.Assert.assertTrue(film.originalRainbow);
        float[] rgb = {.13f, .57f, .96f};
        film.apply(rgb, 0, 1, 42, 10, 10, 100, 100);
        org.junit.Assert.assertArrayEquals(new float[]{.13f,.57f,.96f}, rgb, 0);
        org.junit.Assert.assertFalse(KonoFilmResponse.forCamera("135 B").originalRainbow);
        org.junit.Assert.assertFalse(KonoFilmResponse.forCamera("SPK - PRO 400H").originalRainbow);
    }
    @Test public void recoveredColorDecisionFixtures() {
        assertEquals(6,KonoRainbow.choose(100,100,(x,y)->0x7f1f74,2));
        assertEquals(6,KonoRainbow.choose(100,100,(x,y)->0x501428,2));
        assertEquals(2,KonoRainbow.choose(100,100,(x,y)->0x808080,2));
        assertEquals(1,KonoRainbow.choose(100,100,(x,y)->0xfabd24,2));
        assertEquals(0,KonoRainbow.choose(100,100,(x,y)->0xcd2d20,2));
        assertEquals(1,KonoRainbow.choose(100,100,(x,y)->x>=47&&x<53&&y>=47&&y<53?0xfabd24:0x808080,2));
        assertEquals(.455f,KonoRainbow.softLight(.5f,.2f),.000001f);
    }
    @Test public void encodedMaskReductionRetainsUniformColorsAtFullPhotoSize() {
        assertEquals(6,KonoRainbow.choose(1867,2800,(x,y)->0x7f1f74,2));
        assertEquals(6,KonoRainbow.choose(2800,1867,(x,y)->0x7f1f74,2));
    }
}

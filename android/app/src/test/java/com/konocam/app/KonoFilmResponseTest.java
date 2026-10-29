package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class KonoFilmResponseTest {
    @Test public void funsaverVariantsHaveExplicitFilmResponse() {
        KonoFilmResponse daylight=KonoFilmResponse.forCamera("FUNSAVER Daylight");
        KonoFilmResponse classic=KonoFilmResponse.forCamera("FUNSAVER Classic");
        KonoFilmResponse flash=KonoFilmResponse.forCamera("FUNSAVER Flash");
        assertTrue(daylight.grainSize<classic.grainSize);
        assertEquals(classic.grainSize,flash.grainSize,0);
        assertFalse(daylight.singleUseLab);
        assertFalse(flash.singleUseLab);
    }
    @Test public void ektarHasFineGrainAndNeutralResponse() {
        KonoFilmResponse film = KonoFilmResponse.forCamera("Ektar 100");
        assertTrue(film.grainSize < KonoFilmResponse.forCamera("135 B").grainSize);
        for (float v = 0; v <= 1; v += .01f) {
            float[] c = {v, v, v};
            film.apply(c, 0, .2f, 31, 90, 120, 1600, 2400);
            assertEquals(c[0], c[1], 0);
            assertEquals(c[1], c[2], 0);
            assertTrue(c[0] >= 0 && c[0] <= 1);
        }
    }
    @Test public void highlightsStayOrderedAboveWhiteAndPreserveHue() {
        KonoFilmResponse film=KonoFilmResponse.forCamera("135 B");
        float previous=0;
        for(float v=.7f;v<2.1f;v+=.05f) {
            float[] c={v,v*.8f,v*.6f};
            film.apply(c,0,0,0,0,0,1600,2400);
            assertTrue(c[0]>previous);
            assertTrue(c[0]<1);
            assertEquals(.8f,c[1]/c[0],.0001f);
            previous=c[0];
        }
    }
    @Test public void monochromeStaysNeutralAtEveryExposure() {
        KonoFilmResponse film=KonoFilmResponse.forCamera("135 GR");
        for(float ev=-2;ev<=2;ev+=.5f) for(int x=0;x<128;x++) {
            float[] c={.3f,.3f,.3f};
            film.apply(c,ev,1,43,x,23,1600,2400);
            assertEquals(c[0],c[1],0);
            assertEquals(c[1],c[2],0);
        }
    }
    @Test public void grainIsRepeatableAndRespondsToToneAndExposure() {
        double shadow=variance(.12f,0), highlight=variance(.85f,0), under=variance(.12f,-2);
        assertTrue(shadow>highlight*2);
        assertTrue(under>shadow*1.5);
        KonoFilmResponse film=KonoFilmResponse.forCamera("135 GR");
        float[] a={.3f,.3f,.3f},b=a.clone();
        film.apply(a,0,1,19,33,51,1600,2400);
        film.apply(b,0,1,19,33,51,1600,2400);
        assertArrayEquals(a,b,0);
    }
    @Test public void profilesDifferWithoutColoringBlackOrMidtoneSkin() {
        float[] warm={.12f,.12f,.12f}, cool=warm.clone();
        KonoFilmResponse.forCamera("135 B").apply(warm,0,0,0,0,0,1600,2400);
        KonoFilmResponse.forCamera("67").apply(cool,0,0,0,0,0,1600,2400);
        assertTrue(warm[0]>warm[2]); assertTrue(cool[2]>cool[0]);
        float[] skin={.65f,.5f,.4f}, original=skin.clone(), black={0,0,0};
        KonoFilmResponse.forCamera("135 B").apply(skin,0,0,0,0,0,1600,2400);
        KonoFilmResponse.forCamera("135 B").apply(black,-2,1,0,0,0,1600,2400);
        assertArrayEquals(original,skin,.0001f); assertArrayEquals(new float[3],black,0);
    }
    @Test public void singleUseLabProfileSelectsDedicatedMobileRoute() {
        KonoFilmResponse film=KonoFilmResponse.forCamera("SPK - PRO 400H");
        assertTrue(film.singleUseLab);
        assertEquals(3.4f,film.grainStrength,0);
        assertEquals(2.5f,film.grainSize,0);
    }
    private double variance(float tone,float exposure) {
        KonoFilmResponse film=KonoFilmResponse.forCamera("135 GR");
        double sum=0,squares=0;
        for(int i=0;i<4096;i++) {
            float[] c={tone,tone,tone};
            film.apply(c,exposure,1,13,i%64,i/64,1600,2400);
            sum+=c[0]; squares+=c[0]*c[0];
        }
        return squares/4096-Math.pow(sum/4096,2);
    }
}

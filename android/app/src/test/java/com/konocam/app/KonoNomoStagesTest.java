package com.konocam.app;

import org.junit.Test;

import java.util.Map;

import static com.konocam.app.KonoNomoStages.*;
import static org.junit.Assert.*;

public class KonoNomoStagesTest {
    private static final float EPS = .00001f;

    @Test
    public void readsBothRecipeFormatsAndSamplesInclusiveRanges() {
        assertEquals(4, value(Map.of("Value", "+4")::get, 0, 0), EPS);
        assertEquals(5, value(Map.of("v", "5~10")::get, 7.5f, 0), EPS);
        assertEquals(10, value(Map.of("v", "5~10")::get, 7.5f, -1), EPS);
        var mixture = Map.of("ValueMin", "+980", "ValueMax", "+1020");
        assertEquals(980, value(mixture::get, 1000, 0), EPS);
        assertEquals(1020, value(mixture::get, 1000, 40), EPS);
        assertEquals(2, value(Map.of("v", "Infinity")::get, 2, 0), EPS);
        assertEquals(0, value(Map.of("v", "0")::get, 4, 0), EPS);
    }

    @Test
    public void prismAndTiltKeepTheirOriginalValueScaling() {
        Effect prism = parse("Prism", 5, key -> null, 0);
        assertEquals(PRISM, prism.kind());
        assertEquals(.06f, prism.a(), EPS);
        assertEquals(.089299f, prism.b(), .0001f);
        assertEquals(4, prismTaps(.001f));
        assertEquals(8, prismTaps(.009f));
        assertEquals(16, prismTaps(.023f));
        assertEquals(32, prismTaps(.04f));
        assertEquals(3.5f, parse("Tilt", 4, Map.of("Value", "+4")::get, 0).a(), EPS);
        assertEquals(5, parse("Tilt", 10, Map.of("v", "10")::get, 0).a(), EPS);
        assertNull(parse("Tilt", 0, key -> null, 0));
        assertNull(parse("Prism", -1, key -> null, 0));
    }

    @Test
    public void parsesEachLensAndBlurParameterIndependently() {
        Effect barrel = parse("Barrel", 0, Map.of("v1", "0.015", "v2", "0.01")::get, 0);
        assertEquals(.015f, barrel.a(), EPS);
        assertEquals(.01f, barrel.b(), EPS);
        Effect fish = parse("Fisheye", 3, Map.of("zoom", "1.3")::get, 0);
        assertEquals(.3f, fish.a(), EPS);
        assertEquals(1.3f, fish.b(), EPS);
        Effect tilt = parse("DoubleTilt", 16.5f, Map.of("v1", "3", "v2", "30", "light2", ".65")::get, 0);
        assertEquals(new Effect(MIX, 1.5f, 15, -1, .65f), tilt);
        Effect blur = parse("DoubleBlur", 12.5f, Map.of("v1", "5", "v2", "20", "v2a", ".7")::get, 0);
        assertEquals(new Effect(MIX, 2.5f, 10, .7f, .5f), blur);
        assertEquals(10, parse("Blur", 20, key -> null, 0).a(), EPS);
        assertEquals(.8f, parse("Anamorphic", 0, Map.of("v3", ".8")::get, 0).a(), EPS);
    }

    @Test
    public void keyedColorSupportsNeutralAndTheOriginalKeyOrder() {
        var params = Map.of("blue", "6a6f9e", "cyan", "4e7780", "yellow", "7f8053", "red", "80605d");
        assertNull(parse("Color", 10, params::get, 0));
        assertNull(parse("Color", 10, params::get, 5));
        assertEquals(new Effect(COLOR, 1, 106/255f, 111/255f, 158/255f), parse("Color", 10, params::get, 1));
        assertEquals(new Effect(COLOR, 1, 78/255f, 119/255f, 128/255f), parse("Color", 10, params::get, 2));
        assertEquals(new Effect(COLOR, 1, 128/255f, 96/255f, 93/255f), parse("Color", 10, params::get, 3));
        assertEquals(new Effect(COLOR, 1, 127/255f, 128/255f, 83/255f), parse("Color", 10, params::get, 4));
    }

    @Test
    public void geometryHasAnIdentityCenterAndAStableCalibratedRim() {
        assertEquals(1, barrelScale(0, 0, 0), EPS);
        assertEquals(1, barrelScale(2, 0, 0), EPS);
        assertTrue(barrelScale(0, .06f, 0) < barrelScale(2, .06f, 0));
        assertTrue(barrelScale(2, .015f, .01f) > barrelScale(0, .015f, .01f));
        assertTrue(fisheyeScale(.49f, .3f, 1.3f) > fisheyeScale(0, .3f, 1.3f));
        assertEquals(fisheyeScale(.25f, .3f, 1) / 1.3f, fisheyeScale(.25f, .3f, 1.3f), EPS);
        assertEquals(1, fisheyeRimMix(596, -439), EPS);
        assertEquals(0, fisheyeRimMix(713, -194), EPS);
    }

    @Test
    public void p135MirrorAxesVaryIndependentlyOfArtworkIndex() {
        for (int art = 0; art < 4; art++) {
            assertEquals(1, KonoImageProcessor.nomoMirrorScale(art, false), EPS);
            assertEquals(1, KonoImageProcessor.nomoMirrorScale(art, true), EPS);
            assertEquals(-1, KonoImageProcessor.nomoMirrorScale(art + 4, false), EPS);
            assertEquals(1, KonoImageProcessor.nomoMirrorScale(art + 4, true), EPS);
            assertEquals(1, KonoImageProcessor.nomoMirrorScale(art + 8, false), EPS);
            assertEquals(-1, KonoImageProcessor.nomoMirrorScale(art + 8, true), EPS);
        }
    }

    @Test
    public void blurAndToneCurvesPreserveNeutralInputs() {
        for (float sigma : new float[] {0, 1, 2.5f, 10, 15}) {
            float[] weights = gaussian(sigma);
            float total = weights[0];
            float previous = 0;
            for (int i = 1; i < weights.length && weights[i + 1] > 0; i += 2) {
                assertTrue(weights[i] > previous);
                previous = weights[i];
                total += 2 * weights[i + 1];
            }
            assertEquals(1, total, EPS);
        }
        assertEquals(1, gaussian(0)[0], EPS);
        assertEquals(.72f, highlights(1)[255], EPS);
        assertEquals(.02f, hazeCurve(.5f)[0], EPS);
        assertEquals(.4f, softLight(.4f, .5f), EPS);
        assertNull(parse("Frame", 10, key -> null, 0));
    }
}

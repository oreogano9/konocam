package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class KonoFrameOpeningCropTest {
    // McDonald's / Lunar Rabbits region 4032|235|230|3024|175|175, normalized like parseFrameRegion.
    private static final float[] MCDONALDS = {235f / 4032f, 175f / 3024f, (4032f - 235f - 230f) / 4032f, (3024f - 175f - 175f) / 3024f};

    @Test public void landscapeArtworkSizeCropsToExactOpening() {
        assertArrayEquals(new int[] {235, 175, 3567, 2674}, KonoImageProcessor.frameOpeningCrop(4032, 3024, MCDONALDS));
    }

    @Test public void portraitAndSquareCanvasesCropWhereThePhotoWasPlaced() {
        int[] portrait = KonoImageProcessor.frameOpeningCrop(3024, 4032, MCDONALDS);
        assertEquals(Math.round(MCDONALDS[0] * 3024), portrait[0], 1);
        assertEquals(Math.round(MCDONALDS[1] * 4032), portrait[1], 1);
        assertTrue("Portrait stays portrait", portrait[3] > portrait[2]);
        int[] square = KonoImageProcessor.frameOpeningCrop(1000, 1000, MCDONALDS);
        assertTrue(square[0] + square[2] <= 1000 && square[1] + square[3] <= 1000);
        assertEquals(1000 - 58 - 57, square[2], 2);
    }

    @Test public void cropStaysInsideTinyCanvasesAndRejectsMissingRegions() {
        int[] tiny = KonoImageProcessor.frameOpeningCrop(80, 60, MCDONALDS);
        assertTrue(tiny[0] >= 0 && tiny[1] >= 0 && tiny[0] + tiny[2] <= 80 && tiny[1] + tiny[3] <= 60);
        assertNull(KonoImageProcessor.frameOpeningCrop(80, 60, null));
        assertNull(KonoImageProcessor.frameOpeningCrop(0, 60, MCDONALDS));
    }

    @Test public void onlyStockMcDonaldsAndLunarFramesCrop() {
        assertTrue(KonoImageProcessor.cropsToFrameOpening("assets/49/res/Skin49/Common/mcdonald-photo.png"));
        assertTrue(KonoImageProcessor.cropsToFrameOpening("assets/50/res/Skin50/Common/mcdonald-photo.webp"));
        assertFalse(KonoImageProcessor.cropsToFrameOpening("assets/42/res/Skin42/filters/blend.png"));
        assertFalse(KonoImageProcessor.cropsToFrameOpening("assets/46/res/Skin46/Common/film-for-photo.png"));
        assertFalse(KonoImageProcessor.cropsToFrameOpening(null));
    }

    /** 100 x 100 art, opaque except a transparent window x 20..79, y 10..89. */
    private static int alpha(int x, int y) { return x >= 20 && x < 80 && y >= 10 && y < 90 ? 0 : 255; }

    @Test public void measuresTheArtworksRealWindow() {
        float[] recipe = {0.22f, 0.12f, 0.55f, 0.75f};  // a bit smaller than the real window
        float[] window = KonoImageProcessor.transparentWindow(KonoFrameOpeningCropTest::alpha, 100, 100, recipe);
        assertArrayEquals(new float[] {0.20f, 0.10f, 0.60f, 0.80f}, window, 1e-6f);
        assertNull("Opaque center means no window", KonoImageProcessor.transparentWindow((x, y) -> 255, 100, 100, recipe));
        assertNull("Open edges are not a photo window", KonoImageProcessor.transparentWindow((x, y) -> 0, 100, 100, recipe));
    }

    @Test public void photoCoversRecipeOpeningAndWindowWithBleed() {
        float[] region = {0.22f, 0.12f, 0.55f, 0.75f}, window = {0.20f, 0.10f, 0.60f, 0.80f};
        float[] placed = KonoImageProcessor.photoPlacement(region, window);
        assertTrue(placed[0] < 0.20f && placed[1] < 0.10f);
        assertTrue(placed[0] + placed[2] > 0.80f && placed[1] + placed[3] > 0.90f);
        assertTrue("Bleed stays tiny", placed[0] > 0.19f && placed[0] + placed[2] < 0.81f);
        float[] regionOnly = KonoImageProcessor.photoPlacement(region, null);
        assertEquals(region[0] - 0.003f, regionOnly[0], 1e-6f);
    }
}

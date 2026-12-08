package com.konocam.app;

import java.util.Arrays;

/** Exterior coverage comes from artwork, never from the photographed image. */
final class KonoFrameMatte {
    static byte[] coverage(int[] artwork, int width, int height, boolean insA) {
        if (width <= 0 || height <= 0 || (long) width * height != artwork.length) throw new IllegalArgumentException("Invalid artwork dimensions");
        byte[] alpha = new byte[artwork.length];
        Arrays.fill(alpha, (byte) 255);
        int[] queue = new int[artwork.length];
        int head = 0, tail = 0;
        for (int i = 0; i < artwork.length; i++) {
            int x = i % width, y = i / width;
            if (x == 0 || y == 0 || x == width-1 || y == height-1) {
                if (outside(artwork[i], x, y, width, height, insA)) {alpha[i]=0;queue[tail++]=i;}
            }
        }
        while (head < tail) {
            int i = queue[head++], x = i % width, y = i / width;
            // Mark before queuing so each pixel is visited only once.
            if (x > 0) tail = visit(i-1, artwork, alpha, queue, tail, width, height, insA);
            if (x+1 < width) tail = visit(i+1, artwork, alpha, queue, tail, width, height, insA);
            if (y > 0) tail = visit(i-width, artwork, alpha, queue, tail, width, height, insA);
            if (y+1 < height) tail = visit(i+width, artwork, alpha, queue, tail, width, height, insA);
        }
        // Soft drop shadow: continue from the white exterior down into neutral pixels that keep getting
        // darker; stop where it brightens again (the print paper). Those pixels become black at the
        // opacity that reproduces them over white, so the PNG keeps the shadow instead of a gray outline.
        int exterior = tail;
        int[] level = new int[artwork.length];
        for (int n = 0; n < exterior; n++) level[queue[n]] = luma(artwork[queue[n]]);
        head = 0;
        while (head < tail) {
            int i = queue[head++], x = i % width, y = i / width;
            if (x > 0) tail = shadow(i, i-1, artwork, alpha, level, queue, tail, width, height, insA);
            if (x+1 < width) tail = shadow(i, i+1, artwork, alpha, level, queue, tail, width, height, insA);
            if (y > 0) tail = shadow(i, i-width, artwork, alpha, level, queue, tail, width, height, insA);
            if (y+1 < height) tail = shadow(i, i+width, artwork, alpha, level, queue, tail, width, height, insA);
        }
        // No drop shadow in the PNG: the white exterior and the shadow both become fully transparent.
        for (int n = 0; n < tail; n++) alpha[queue[n]] = 0;
        // One soft pixel where the shadow meets the print, so its anti-aliased (grayish) rim doesn't show.
        for (int n = exterior; n < tail; n++) {
            int i = queue[n], x = i % width, y = i / width;
            if (x > 0) soften(alpha, i-1);
            if (x+1 < width) soften(alpha, i+1);
            if (y > 0) soften(alpha, i-width);
            if (y+1 < height) soften(alpha, i+width);
        }
        return alpha;
    }

    /**
     * Film-strip frames (135 P): everything light that connects to the canvas edge outside the dark film border
     * is matte. Opacity follows darkness so the rough film edge stays smooth instead of stepping or leaving
     * textured white specks; transparent artwork (the photo window) is never entered.
     */
    private static void soften(byte[] alpha, int i) {
        if ((alpha[i] & 255) == 255) alpha[i] = (byte)160;
    }

    static byte[] filmCoverage(int[] artwork, int width, int height) {
        if (width <= 0 || height <= 0 || (long) width * height != artwork.length) throw new IllegalArgumentException("Invalid artwork dimensions");
        byte[] alpha = new byte[artwork.length];
        Arrays.fill(alpha, (byte) 255);
        int[] queue = new int[artwork.length];
        int head = 0, tail = 0;
        // Transparent artwork counts as matte only in a thin band at the canvas edge (cut film corners);
        // the photo window, deeper inside the dark border, can never be reached through it.
        int band = Math.max(2, Math.round(Math.max(width, height) * 0.015f));
        for (int i = 0; i < artwork.length; i++) {
            int x = i % width, y = i / width;
            if ((x == 0 || y == 0 || x == width-1 || y == height-1) && filmMatte(artwork[i], x, y, width, height, band)) {alpha[i] = 0; queue[tail++] = i;}
        }
        while (head < tail) {
            int i = queue[head++], x = i % width, y = i / width;
            if (x > 0 && alpha[i-1] == (byte)255 && filmMatte(artwork[i-1], x-1, y, width, height, band)) {alpha[i-1] = 0; queue[tail++] = i-1;}
            if (x+1 < width && alpha[i+1] == (byte)255 && filmMatte(artwork[i+1], x+1, y, width, height, band)) {alpha[i+1] = 0; queue[tail++] = i+1;}
            if (y > 0 && alpha[i-width] == (byte)255 && filmMatte(artwork[i-width], x, y-1, width, height, band)) {alpha[i-width] = 0; queue[tail++] = i-width;}
            if (y+1 < height && alpha[i+width] == (byte)255 && filmMatte(artwork[i+width], x, y+1, width, height, band)) {alpha[i+width] = 0; queue[tail++] = i+width;}
        }
        for (int n = 0; n < tail; n++) {
            int i = queue[n];
            alpha[i] = (artwork[i]>>>24) < 128 ? 0 : (byte) Math.max(0, Math.min(254, (255 - luma(artwork[i])) * 255 / (255 - FILM_EDGE)));
        }
        return alpha;
    }

    private static final int FILM_EDGE = 96;

    private static boolean filmMatte(int color, int x, int y, int w, int h, int band) {
        if ((color>>>24) < 128) return x < band || y < band || x >= w - band || y >= h - band;
        return luma(color) >= FILM_EDGE;
    }

    private static int shadow(int from, int i, int[] art, byte[] alpha, int[] level, int[] queue, int tail, int w, int h, boolean insA) {
        if (alpha[i] != (byte)255 || paper(i % w, i / w, w, h, insA)) return tail;
        int color = art[i], lum = luma(color);
        int r = (color>>16)&255, g = (color>>8)&255, b = color&255;
        // Shadows are near-gray (620 B's darkest shadow is slightly warm, ~16); print paper is clearly tinted (~29+).
        boolean neutral = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) <= 22;
        // Dark frame lines (135 P film edge) are artwork, not shadow; transparent openings are skipped.
        if ((color>>>24) < 250 || !neutral || lum < 70 || lum >= 250 || lum > level[from] + 2) return tail;
        alpha[i] = 0; level[i] = lum; queue[tail++] = i;
        return tail;
    }

    private static int luma(int color) {
        return (299*((color>>16)&255) + 587*((color>>8)&255) + 114*(color&255)) / 1000;
    }

    private static int visit(int i, int[] art, byte[] alpha, int[] queue, int tail, int w, int h, boolean insA) {
        if (alpha[i] == (byte)255 && outside(art[i], i%w, i/w, w, h, insA)) {alpha[i]=0;queue[tail++]=i;}
        return tail;
    }

    private static boolean paper(int x, int y, int w, int h, boolean insA) {
        double u=(x+.5)/w, v=(y+.5)/h;
        // shortcut: INS A protects measured paper bounds; use a traced mask if its artwork changes.
        return insA ? u>=.05 && u<=.945 && v>=.03 && v<=.97 : u>=.1 && u<=.9 && v>=.1 && v<=.9;
    }

    private static boolean outside(int color, int x, int y, int w, int h, boolean insA) {
        if (paper(x, y, w, h, insA)) return false;
        return ((color>>16)&255)>=245 && ((color>>8)&255)>=245 && (color&255)>=245;
    }
}

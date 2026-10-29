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
        for (int n = 0; n < tail; n++) {
            int i = queue[n], color = artwork[i];
            int min = Math.min((color>>16)&255, Math.min((color>>8)&255, color&255));
            alpha[i]=(byte)Math.min(254,(255-min)*16);
        }
        return alpha;
    }

    private static int visit(int i, int[] art, byte[] alpha, int[] queue, int tail, int w, int h, boolean insA) {
        if (alpha[i] == (byte)255 && outside(art[i], i%w, i/w, w, h, insA)) {alpha[i]=0;queue[tail++]=i;}
        return tail;
    }

    private static boolean outside(int color, int x, int y, int w, int h, boolean insA) {
        double u=(x+.5)/w, v=(y+.5)/h;
        // shortcut: INS A protects measured paper bounds; use a traced mask if its artwork changes.
        if (insA ? u>=.05 && u<=.945 && v>=.03 && v<=.97 : u>=.1 && u<=.9 && v>=.1 && v<=.9) return false;
        return ((color>>16)&255)>=245 && ((color>>8)&255)>=245 && (color&255)>=245;
    }
}

package com.konocam.app;

final class KonoHighlightMetering {
    static final int WIDTH = 48;
    static final int HEIGHT = 36;

    // Broad cell averages reject isolated specular pixels and sensor noise.
    static int brightestCell(int[] pixels) {
        return priorityCell(pixels, true);
    }

    static int darkestCell(int[] pixels) {
        return priorityCell(pixels, false);
    }

    private static int priorityCell(int[] pixels, boolean highlights) {
        int best = 14;
        int shadowCell = 14;
        int bestMean = -1;
        int darkest = 255;
        for (int cell = 0; cell < 24; cell++) {
            int sum = 0;
            int left = (cell % 6) * 8;
            int top = (cell / 6) * 9;
            for (int y = top; y < top + 9; y++) {
                for (int x = left; x < left + 8; x++) {
                    int color = pixels[y * WIDTH + x];
                    sum += (54 * ((color >> 16) & 255) + 183 * ((color >> 8) & 255) + 19 * (color & 255)) >> 8;
                }
            }
            int mean = sum / 72;
            if (mean < darkest) {darkest=mean;shadowCell=cell;}
            if (mean > bestMean) { bestMean = mean; best = cell; }
        }
        if (bestMean-darkest<30) return -1;
        return highlights ? (bestMean>=160 ? best : -1) : (darkest<=95 ? shadowCell : -1);
    }

    static float x(int cell) { return (cell % 6 + 0.5f) / 6f; }
    static float y(int cell) { return (cell / 6 + 0.5f) / 4f; }

    private KonoHighlightMetering() { }
}

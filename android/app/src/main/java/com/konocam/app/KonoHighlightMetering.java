package com.konocam.app;

final class KonoHighlightMetering {
    static final int WIDTH = 48;
    static final int HEIGHT = 36;

    // Broad cell averages reject isolated specular pixels and sensor noise.
    static int brightestCell(int[] pixels) {
        return priorityCell(pixels, true, -1);
    }

    static int darkestCell(int[] pixels) {
        return priorityCell(pixels, false, -1);
    }

    static float bias(String mode) {
        return switch (mode) {
            case "shadow-max" -> 2.1f;
            case "shadow-plus" -> 1.4f;
            case "shadow" -> .7f;
            case "highlight" -> -.7f;
            case "highlight-plus" -> -1.4f;
            case "highlight-max" -> -2.1f;
            case "highlight-4" -> -2.8f;
            case "highlight-5" -> -3.5f;
            case "highlight-6" -> -4.2f;
            case "highlight-7" -> -4.9f;
            default -> 0f;
        };
    }

    static int priorityCell(int[] pixels, boolean highlights, int previous) {
        int best = 14;
        int shadowCell = 14;
        int bestMean = -1;
        int darkest = 255;
        int previousMean = -1;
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
            if (cell == previous) previousMean = mean;
            if (mean < darkest) {darkest=mean;shadowCell=cell;}
            if (mean > bestMean) { bestMean = mean; best = cell; }
        }
        // Stay on the chosen cell while it is still (nearly) the brightest/darkest one. Only ranking counts
        // here, not absolute levels: metering a bright cell pulls it down to mid-grey, so an absolute
        // ">= 160" test to stay would drop it, the frame would brighten, and the loop would pump.
        if (previousMean >= 0 && bestMean - darkest >= 20 && (highlights
                ? bestMean - previousMean < 12
                : previousMean - darkest < 12)) return previous;
        if (bestMean-darkest<30) return -1;
        return highlights ? (bestMean>=160 ? best : -1) : (darkest<=95 ? shadowCell : -1);
    }

    static float x(int cell) { return (cell % 6 + 0.5f) / 6f; }
    static float y(int cell) { return (cell / 6 + 0.5f) / 4f; }

    private KonoHighlightMetering() { }
}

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

    /** Dial position of an exposure mode: +3 … -7, one per 0.7-stop detent. */
    static int detents(String mode) {
        return Math.round(bias(mode) / .7f);
    }

    /**
     * Compensation index for a dial position on a camera with the given AE step. Every detent gets its own
     * index (a 1-stop camera would otherwise round +0.7 and +1.4 to the same +1), as evenly as the step allows.
     */
    static int detentIndex(String mode, float step) {
        int n = detents(mode);
        if (n == 0 || !(step > 0f)) return 0;
        int even = Math.round(Math.abs(n) * .7f / step);
        return Integer.signum(n) * Math.max(Math.abs(n), even);
    }

    /** Stops a dial position asks for, snapped to the camera's real steps (the plain bias when unknown). */
    static float detentEv(String mode, float step) {
        return step > 0f ? detentIndex(mode, step) * step : bias(mode);
    }

    static float x(int cell) { return (cell % 6 + 0.5f) / 6f; }
    static float y(int cell) { return (cell / 6 + 0.5f) / 4f; }

    private KonoHighlightMetering() { }
}

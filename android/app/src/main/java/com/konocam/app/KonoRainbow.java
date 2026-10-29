package com.konocam.app;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntBinaryOperator;

/** Recovered NOMO color-decision equations. Downloaded frame/bloom art is separate. */
final class KonoRainbow {
    private KonoRainbow() {}
    private static final double[][] CLASSIFIER = {
        {.980,.741,.141}, {.682,.153,.431}, {.196,.541,.231},
        {.918,.522,.102}, {.012,.463,.706}, {.498,.122,.455}, {.804,.176,.125},
    };
    private static final double[][] LAB = new double[7][];
    private static final double[] SATURATION = new double[7];
    // These are the port's existing output tints; original downloaded config is absent.
    private static final int[] OUTPUT = {0xcd2d20,0xfabd24,0xae276e,0x328a3b,0xea851a,0x0376b4,0x7f1f74};
    static {
        for (int i = 0; i < 7; i++) {
            LAB[i] = lab(CLASSIFIER[i][0], CLASSIFIER[i][1], CLASSIFIER[i][2]);
            SATURATION[i] = saturation(CLASSIFIER[i][0], CLASSIFIER[i][1], CLASSIFIER[i][2]);
        }
    }

    static int choose(int width, int height, IntBinaryOperator pixel, int fallback) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Empty Rainbow source");
        int scaledHeight = Math.max(1, (int)(100L * height / width));
        int thumbnailHeight = scaledHeight + scaledHeight % 2;
        double[] average = new double[3];
        for (int y = 0; y < thumbnailHeight; y++) for (int x = 0; x < 100; x++) {
            int sx = Math.min(width - 1, (int)((x + .5) * width / 100));
            int sy = Math.min(height - 1, (int)((y + .5) * height / thumbnailHeight));
            int rgb = pixel.applyAsInt(sx, sy);
            for (int c = 0; c < 3; c++) average[c] += (rgb >> (16 - c * 8)) & 255;
        }
        for (int c = 0; c < 3; c++) average[c] /= 255.0 * 100 * thumbnailHeight;
        double luma = .299 * average[0] + .587 * average[1] + .114 * average[2];
        double[] balance = new double[3];
        for (int c = 0; c < 3; c++) balance[c] = average[c] > 0 ? 1 + .3 * (luma / average[c] - 1) : 1;
        float[] bins = new float[8];
        Map<Long, Integer> mask = new HashMap<>();
        for (int y = 0; y < thumbnailHeight; y++) for (int x = 0; x < 100; x++) {
            double sx = (x + .5) * width / 100 - .5;
            double sy = (y + .5) * height / thumbnailHeight - .5;
            int ix = (int)Math.floor(sx), iy = (int)Math.floor(sy);
            double fx = sx - ix, fy = sy - iy;
            int a = encodedAt(ix,iy,width,height,pixel,balance,mask);
            int b = encodedAt(ix+1,iy,width,height,pixel,balance,mask);
            int c = encodedAt(ix,iy+1,width,height,pixel,balance,mask);
            int d = encodedAt(ix+1,iy+1,width,height,pixel,balance,mask);
            int red = interpolate(a>>8,b>>8,c>>8,d>>8,fx,fy);
            int green = interpolate(a&255,b&255,c&255,d&255,fx,fy);
            for (int bin = 0; bin < 8; bin++) if (red < 255 * (bin + .5) / 7) {
                bins[bin] += green / 255f;
                break;
            }
        }
        int selected = 0;
        float weight = 0;
        for (int bin = 1; bin < 8; bin++) if (bins[bin] > weight) {
            selected = bin;
            weight = bins[bin];
        }
        return weight < 30 ? Math.floorMod(fallback,7) : selected == 7 ? 0 : selected;
    }

    private static int encodedAt(int x, int y, int width, int height, IntBinaryOperator pixel,
                                 double[] balance, Map<Long,Integer> mask) {
        x = Math.max(0,Math.min(width-1,x)); y = Math.max(0,Math.min(height-1,y));
        long key = (long)y * width + x;
        Integer cached = mask.get(key);
        if (cached != null) return cached;
        int rgb = pixel.applyAsInt(x,y);
        double r = byteValue(((rgb>>16)&255)*balance[0])/255.0;
        double g = byteValue(((rgb>>8)&255)*balance[1])/255.0;
        double b = byteValue((rgb&255)*balance[2])/255.0;
        double[] color = lab(r,g,b);
        double saturation = saturation(r,g,b), shift = .25;
        int index = 0;
        for (int i = 0; i < 7; i++) {
            double distance = Math.max(Math.abs(color[0]-LAB[i][0]),Math.max(Math.abs(color[1]-LAB[i][1]),Math.abs(color[2]-LAB[i][2])));
            if (distance < shift && Math.abs(saturation-SATURATION[i]) < .4) { shift = distance; index = i+1; }
        }
        double heavy = 1 - Math.hypot((x+.5)/width-.5,(y+.5)/height-.5);
        int result = (int)Math.round(index*255.0/7)<<8;
        result |= index == 0 ? 0 : (int)Math.round((1-shift/.25*.5)*heavy*255);
        mask.put(key,result);
        return result;
    }

    static float[] tint(int index) {
        int color = OUTPUT[Math.floorMod(index,7)];
        return new float[]{((color>>16)&255)/255f,((color>>8)&255)/255f,(color&255)/255f};
    }

    static float softLight(float base, float color) {
        return base * (.3f * base + .6f * color * (1-base)) + .7f * base;
    }

    private static int interpolate(int a,int b,int c,int d,double fx,double fy) {
        return (int)Math.round((a*(1-fx)+b*fx)*(1-fy)+(c*(1-fx)+d*fx)*fy);
    }
    private static int byteValue(double v) { return (int)Math.max(0,Math.min(255,Math.round(v))); }
    private static double saturation(double r,double g,double b) {
        double max = Math.max(r,Math.max(g,b));
        return max == 0 ? 0 : (max-Math.min(r,Math.min(g,b)))/max;
    }
    private static double[] lab(double r,double g,double b) {
        r=linear(r); g=linear(g); b=linear(b);
        double x=component((r*.4124+g*.3576+b*.1805)*100/95.047);
        double y=component(r*.2126+g*.7152+b*.0722);
        double z=component((r*.0193+g*.1192+b*.9505)*100/108.883);
        return new double[]{(116*y-16)/100*.78125,500*(x-y)/127,200*(y-z)/127};
    }
    private static double linear(double v) { return v>.04045 ? Math.pow((v+.055)/1.055,2.4) : v/12.92; }
    private static double component(double v) { return v>.008856 ? Math.pow(v,1.0/3) : 7.787*v+16.0/116; }
}

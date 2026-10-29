package com.konocam.app;

import android.graphics.Bitmap;

final class KonoDarkGrain {
    static float meanLuma(Bitmap image) {
        double sum=0;
        int count=0;
        int stepX=Math.max(1,image.getWidth()/48),stepY=Math.max(1,image.getHeight()/48);
        for(int y=stepY/2;y<image.getHeight();y+=stepY)for(int x=stepX/2;x<image.getWidth();x+=stepX) {
            int color=image.getPixel(x,y);
            sum+=(54*((color>>>16)&255)+183*((color>>>8)&255)+19*(color&255))/(256.0*255);
            count++;
        }
        return count==0?0:(float)(sum/count);
    }

    static double grain(double base, float mean) {
        if(!Float.isFinite(mean))return base;
        float darkness=Math.max(0,Math.min(1,(.45f-mean)/.4f));
        darkness=darkness*darkness*(3-2*darkness);
        return base+(base*.8+2)*darkness;
    }
}

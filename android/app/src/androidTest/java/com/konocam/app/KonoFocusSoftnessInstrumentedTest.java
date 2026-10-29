package com.konocam.app;

import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class KonoFocusSoftnessInstrumentedTest {
    @Test public void cpuAndGpuPreserveOrientationAndMatchAcrossSizeChanges() {
        KonoGpuProcessor gpu = new KonoGpuProcessor();
        try {
            for (int[] size : new int[][]{{1024,39},{39,1024},{1024,39}}) {
                int width=size[0],height=size[1];
                Bitmap source=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
                for(int y=0;y<height;y++)for(int x=0;x<width;x++) {
                    source.setPixel(x,y,Color.rgb(x<width/2?230:20,y<height/2?30:210,(x/3+y/3)%2==0?240:10));
                }
                Bitmap cpu=source.copy(Bitmap.Config.ARGB_8888,true);
                try {
                    gpu.applyFocusSoftness(source);
                    KonoFocusSoftness.applyCpu(cpu);
                    for(int y=0;y<height;y++)for(int x=0;x<width;x++) {
                        int a=source.getPixel(x,y),b=cpu.getPixel(x,y);
                        assertEquals(Color.red(b),Color.red(a),3);
                        assertEquals(Color.green(b),Color.green(a),3);
                        assertEquals(Color.blue(b),Color.blue(a),3);
                    }
                    assertTrue(Color.red(source.getPixel(0,0))>200);
                    assertTrue(Color.green(source.getPixel(0,0))<50);
                    assertTrue(Color.green(source.getPixel(0,height-1))>190);
                } finally {source.recycle();cpu.recycle();}
            }
        } finally {gpu.release();}
    }

    @Test public void bothRoutesPreserveConstantToneAndClampImageEdges() {
        Bitmap gpuImage=Bitmap.createBitmap(1024,17,Bitmap.Config.ARGB_8888);
        gpuImage.eraseColor(Color.rgb(85,127,190));
        Bitmap cpuImage=gpuImage.copy(Bitmap.Config.ARGB_8888,true);
        KonoGpuProcessor gpu=new KonoGpuProcessor();
        try {
            gpu.applyFocusSoftness(gpuImage);KonoFocusSoftness.applyCpu(cpuImage);
            for(Bitmap image:new Bitmap[]{gpuImage,cpuImage})for(int y=0;y<17;y++)for(int x=0;x<1024;x++) {
                int pixel=image.getPixel(x,y);
                assertEquals(85,Color.red(pixel),1);assertEquals(127,Color.green(pixel),1);assertEquals(190,Color.blue(pixel),1);
            }
        } finally {gpu.release();gpuImage.recycle();cpuImage.recycle();}
    }
}

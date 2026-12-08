package com.konocam.app;

import static org.junit.Assert.*;
import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.getcapacitor.JSObject;
import com.getcapacitor.PluginCall;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class KonoDoubleExposureInstrumentedTest {
    @Test public void disabledPairIsRejectedBeforeCameraAccess() {
        var error = new AtomicReference<String>();
        var call = new PluginCall(null, "KonoNativeBridge", "test", "captureAndSavePhotoStack",
                new JSObject().put("doubleExposure",true)) {
            @Override public void reject(String message) { error.set(message); }
        };
        new KonoNativeBridgePlugin().captureAndSavePhotoStack(call);
        assertEquals("Double exposure is currently disabled", error.get());
    }

    @Test public void stripBlendRotatesSecondExposureAndKeepsFirstDimensions() {
        Bitmap first=Bitmap.createBitmap(64,96,Bitmap.Config.ARGB_8888);
        first.eraseColor(Color.BLACK);
        Bitmap second=Bitmap.createBitmap(96,64,Bitmap.Config.ARGB_8888);
        int[] pixels=new int[96*64];
        for(int i=0;i<pixels.length;i++)pixels[i]=i%96<48?Color.RED:Color.GREEN;
        second.setPixels(pixels,0,96,0,0,96,64);
        Bitmap combined=KonoDoubleExposure.blend(first,second,90);
        try {
            assertSame(first,combined);
            assertTrue(second.isRecycled());
            assertEquals(64,combined.getWidth());
            assertEquals(96,combined.getHeight());
            assertEquals(Color.RED,combined.getPixel(32,18));
            assertEquals(Color.GREEN,combined.getPixel(32,75));
        } finally {combined.recycle();}
    }
}

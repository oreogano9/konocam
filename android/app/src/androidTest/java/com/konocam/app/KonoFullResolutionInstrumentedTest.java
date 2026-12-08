package com.konocam.app;

import android.content.Context;
import android.graphics.*;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.getcapacitor.JSObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.ByteArrayOutputStream;
import java.util.Random;
import static org.junit.Assert.*;

/** Regular photos preserve the complete 4:3 sensor frame at both resolutions. */
@RunWith(AndroidJUnit4.class)
public class KonoFullResolutionInstrumentedTest {
    private static long now() { return System.nanoTime() / 1_000_000; }

    private static byte[] sensorJpeg(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Random random = new Random(11);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        canvas.drawColor(Color.rgb(90, 110, 130));
        for (int i = 0; i < 3000; i++) {
            paint.setColor(Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)));
            canvas.drawCircle(random.nextInt(width), random.nextInt(height), 6 + random.nextInt(90), paint);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out);
        bitmap.recycle();
        return out.toByteArray();
    }

    private static byte[] identityLut() {
        byte[] lut = new byte[32 * 32 * 32 * 3];
        for (int g = 0; g < 32; g++) for (int b = 0; b < 32; b++) for (int r = 0; r < 32; r++) {
            int offset = ((g * 1024) + (b * 32) + r) * 3;
            lut[offset] = (byte) Math.round(r * 255f / 31f);
            lut[offset + 1] = (byte) Math.round(g * 255f / 31f);
            lut[offset + 2] = (byte) Math.round(b * 255f / 31f);
        }
        return lut;
    }

    @Test public void fortyEightMegapixelCaptureDevelopsAtFullSize() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        byte[] input = sensorJpeg(8000, 6000);
        KonoImageProcessor processor = new KonoImageProcessor(context);
        try {
            // Same 4:3 request the app makes with full resolution on, before clamping to the source.
            long started = now();
            KonoImageProcessor.Result full = processor.process(input, identityLut(), 1, 6144, 8192, 1, false,
                new JSObject(), new JSObject().put("name", "minilux").put("highestQuality", true), new JSObject());
            long fullMs = now() - started;
            assertEquals("full width", 8000, Math.max(full.width, full.height));
            assertEquals("full sensor height", 6000, Math.min(full.width, full.height));
            started = now();
            KonoImageProcessor.Result twelve = processor.process(input, identityLut(), 1, 3024, 4032, 1, false,
                new JSObject(), new JSObject().put("name", "minilux"), new JSObject());
            long twelveMs = now() - started;
            // 12 MP path as before: the 48 MP photo is decoded at half size (4000 px), never upscaled.
            assertTrue("12 MP path unchanged", Math.max(twelve.width, twelve.height) >= 4000 && Math.max(twelve.width, twelve.height) <= 4032);
            assertEquals("12 MP keeps 4:3", .75, (double) Math.min(twelve.width, twelve.height) / Math.max(twelve.width, twelve.height), .001);
            Log.i("KonoBench", "48MP develop " + full.width + "x" + full.height + " in " + fullMs + " ms (" + full.data.length / 1024 + " KB, backend " + full.backend
                + "); 12MP develop " + twelve.width + "x" + twelve.height + " in " + twelveMs + " ms");
        } finally { processor.release(); }
    }
}

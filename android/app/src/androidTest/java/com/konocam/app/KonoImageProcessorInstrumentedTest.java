package com.konocam.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import androidx.exifinterface.media.ExifInterface;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.getcapacitor.JSObject;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;

@RunWith(AndroidJUnit4.class)
public class KonoImageProcessorInstrumentedTest {
    @Test
    public void gpuContextAndUnchangedLutAreReusedAcrossPhotos() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoImageProcessor processor = new KonoImageProcessor(context);
        byte[] lut = identityLut();
        byte[] input = splitJpeg(64, 64, Color.rgb(80, 120, 160), Color.rgb(80, 120, 160));

        KonoImageProcessor.Result first = processor.process(
            input, lut, 1, 64, 64, 1, false,
            new JSObject(), new JSObject(), new JSObject()
        );
        KonoImageProcessor.Result second = processor.process(
            input, lut, 1, 64, 64, 1, false,
            new JSObject(), new JSObject(), new JSObject()
        );

        assertEquals("opengles2-film-beta-v1", first.backend);
        assertEquals("opengles2-film-beta-v1", second.backend);
        assertEquals(1, processor.gpuInitializationCountForTests());
        assertEquals(1, processor.gpuLutUploadCountForTests());
        processor.release();
    }

    @Test
    public void memoryClassSelectsSafePhotoBudget() {
        assertEquals(2200, KonoCameraController.photoMaxSideForMemoryClass(192));
        assertEquals(2800, KonoCameraController.photoMaxSideForMemoryClass(256));
        assertEquals(4032, KonoCameraController.photoMaxSideForMemoryClass(512));
    }

    @Test
    public void exifRotationProducesHorizontalPixels() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoImageProcessor processor = new KonoImageProcessor(context);
        File source = new File(context.getCacheDir(), "kono-exif-orientation-test.jpg");
        Files.write(source.toPath(), splitJpeg(80, 120, Color.RED, Color.BLUE));
        ExifInterface exif = new ExifInterface(source);
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(ExifInterface.ORIENTATION_ROTATE_90));
        exif.saveAttributes();

        try {
            KonoImageProcessor.Result result = processor.process(
                Files.readAllBytes(source.toPath()), identityLut(), 1, 120, 80, 1, false,
                new JSObject(), new JSObject(), new JSObject()
            );
            assertEquals("landscape", result.orientation);
            assertEquals(120, result.width);
            assertEquals(80, result.height);
            Bitmap output = BitmapFactory.decodeByteArray(result.data, 0, result.data.length);
            assertNotNull(output);
            assertEquals(120, output.getWidth());
            assertEquals(80, output.getHeight());
            output.recycle();
        } finally {
            source.delete();
        }
    }

    @Test
    public void frontCameraMirrorSwapsImageSides() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoImageProcessor processor = new KonoImageProcessor(context);
        byte[] input = splitJpeg(120, 80, Color.RED, Color.BLUE);
        KonoImageProcessor.Result result = processor.process(
            input, identityLut(), 1, 120, 80, 1, true,
            new JSObject(), new JSObject(), new JSObject()
        );
        Bitmap output = BitmapFactory.decodeByteArray(result.data, 0, result.data.length);
        assertNotNull(output);
        int left = output.getPixel(12, output.getHeight() / 2);
        int right = output.getPixel(output.getWidth() - 13, output.getHeight() / 2);
        assertTrue(Color.blue(left) > Color.red(left));
        assertTrue(Color.red(right) > Color.blue(right));
        output.recycle();
    }

    @Test
    public void cameraLutChangesPhotoColor() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoImageProcessor processor = new KonoImageProcessor(context);
        byte[] input = splitJpeg(80, 80, Color.rgb(220, 30, 20), Color.rgb(220, 30, 20));
        KonoImageProcessor.Result neutral = processor.process(
            input, identityLut(), 1, 80, 80, 1, false,
            new JSObject(), new JSObject(), new JSObject()
        );
        KonoImageProcessor.Result inverted = processor.process(
            input, invertedLut(), 1, 80, 80, 1, false,
            new JSObject(), new JSObject(), new JSObject()
        );
        Bitmap neutralBitmap = BitmapFactory.decodeByteArray(neutral.data, 0, neutral.data.length);
        Bitmap invertedBitmap = BitmapFactory.decodeByteArray(inverted.data, 0, inverted.data.length);
        assertNotNull(neutralBitmap);
        assertNotNull(invertedBitmap);
        int neutralPixel = neutralBitmap.getPixel(40, 40);
        int invertedPixel = invertedBitmap.getPixel(40, 40);
        int difference = Math.abs(Color.red(neutralPixel) - Color.red(invertedPixel))
            + Math.abs(Color.green(neutralPixel) - Color.green(invertedPixel))
            + Math.abs(Color.blue(neutralPixel) - Color.blue(invertedPixel));
        assertTrue(difference > 180);
        neutralBitmap.recycle();
        invertedBitmap.recycle();
    }

    @Test
    public void cameraSpecificRegionFrameLoadsFromPackagedNomoAssets() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoImageProcessor processor = new KonoImageProcessor(context);
        JSObject assets = new JSObject().put("frame", new JSONArray().put("assets/42/res/Skin42/filters/blend.png"));
        JSONObject frame = new JSONObject()
            .put("type", "Frame")
            .put("value", 10)
            .put("raw", "Frame:v=10,name=blend,region=1344|139|147|2016|208|405")
            .put("params", new JSONObject().put("region", "1344|139|147|2016|208|405"));
        JSObject filter = new JSObject()
            .put("id", 42)
            .put("overlayAssets", assets)
            .put("filters", new JSONArray().put(frame));
        byte[] input = splitJpeg(80, 120, Color.rgb(40, 210, 70), Color.rgb(40, 210, 70));
        JSObject effects = new JSObject().put(
            "nomoGrain",
            new JSObject().put("enabled", true).put("value", 1)
        );

        KonoImageProcessor.Result result = processor.process(
            input, identityLut(), 1, 80, 120, 1, false,
            effects, filter, new JSObject()
        );
        assertEquals("opengles2-film-beta-v1", result.backend);
        Bitmap output = BitmapFactory.decodeByteArray(result.data, 0, result.data.length);
        assertNotNull(output);
        int center = output.getPixel(output.getWidth() / 2, output.getHeight() / 2);
        int corner = output.getPixel(2, 2);
        assertTrue(Color.green(center) > Color.red(center) + 60);
        int difference = Math.abs(Color.red(center) - Color.red(corner))
            + Math.abs(Color.green(center) - Color.green(corner))
            + Math.abs(Color.blue(center) - Color.blue(corner));
        assertTrue(difference > 80);
        output.recycle();
    }

    private static byte[] splitJpeg(int width, int height, int leftColor, int rightColor) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) bitmap.setPixel(x, y, x < width / 2 ? leftColor : rightColor);
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 98, output));
        bitmap.recycle();
        return output.toByteArray();
    }

    private static byte[] identityLut() {
        return lut(false);
    }

    private static byte[] invertedLut() {
        return lut(true);
    }

    private static byte[] lut(boolean inverted) {
        byte[] lut = new byte[32 * 32 * 32 * 3];
        for (int green = 0; green < 32; green++) {
            for (int blue = 0; blue < 32; blue++) {
                for (int red = 0; red < 32; red++) {
                    int offset = ((green * 1024) + (blue * 32) + red) * 3;
                    lut[offset] = (byte)Math.round((inverted ? 31 - red : red) * 255f / 31f);
                    lut[offset + 1] = (byte)Math.round((inverted ? 31 - green : green) * 255f / 31f);
                    lut[offset + 2] = (byte)Math.round((inverted ? 31 - blue : blue) * 255f / 31f);
                }
            }
        }
        return lut;
    }
}

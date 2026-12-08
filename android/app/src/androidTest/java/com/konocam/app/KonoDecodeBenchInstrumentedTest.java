package com.konocam.app;

import android.graphics.*;
import android.util.Log;
import androidx.exifinterface.media.ExifInterface;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.ByteArrayOutputStream;
import java.util.Random;
import static org.junit.Assert.*;

/** The exact-turn fast path must be pixel-identical to the Canvas draw; also logs develop timing. */
@RunWith(AndroidJUnit4.class)
public class KonoDecodeBenchInstrumentedTest {
    private static long now() { return System.nanoTime() / 1_000_000; }

    private static Bitmap noise(int width, int height, int seed) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Random random = new Random(seed);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) row[x] = 0xff000000 | random.nextInt(0x1000000);
            bitmap.setPixels(row, 0, width, 0, y, width, 1);
        }
        bitmap.setHasAlpha(false);
        return bitmap;
    }

    private static Bitmap canvasReference(Bitmap source, int orientation, boolean mirrored) {
        Matrix transform = KonoImageNormalizer.orientationMatrix(orientation, mirrored);
        RectF bounds = new RectF(0, 0, source.getWidth(), source.getHeight());
        transform.mapRect(bounds);
        transform.postTranslate(-bounds.left, -bounds.top);
        Bitmap target = Bitmap.createBitmap(Math.round(bounds.width()), Math.round(bounds.height()), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(target);
        canvas.drawColor(Color.BLACK);
        canvas.drawBitmap(source, transform, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));
        return target;
    }

    private static void assertSamePixels(String label, Bitmap expected, Bitmap actual) {
        assertEquals(label + " width", expected.getWidth(), actual.getWidth());
        assertEquals(label + " height", expected.getHeight(), actual.getHeight());
        int[] a = new int[expected.getWidth()], b = new int[expected.getWidth()];
        for (int y = 0; y < expected.getHeight(); y++) {
            expected.getPixels(a, 0, a.length, 0, y, a.length, 1);
            actual.getPixels(b, 0, b.length, 0, y, b.length, 1);
            assertArrayEquals(label + " row " + y, a, b);
        }
    }

    @Test public void exactTurnMatchesCanvasForEveryOrientation() {
        Bitmap source = noise(301, 157, 3); // odd sizes, more rows than one tile in one direction only
        Bitmap tall = noise(97, 233, 4);
        for (Bitmap input : new Bitmap[] {source, tall}) {
            for (int orientation = 1; orientation <= 8; orientation++) {
                for (boolean mirrored : new boolean[] {false, true}) {
                    boolean landscape = input.getWidth() > input.getHeight();
                    boolean turned = orientation >= 5;
                    int w = landscape != turned ? Math.max(input.getWidth(), input.getHeight()) : Math.min(input.getWidth(), input.getHeight());
                    int h = landscape != turned ? Math.min(input.getWidth(), input.getHeight()) : Math.max(input.getWidth(), input.getHeight());
                    Bitmap actual = KonoImageNormalizer.normalize(input, w, h, 1.0, mirrored, orientation, false);
                    assertSamePixels("orientation " + orientation + " mirrored " + mirrored, canvasReference(input, orientation, mirrored), actual);
                    if (actual != input) actual.recycle();
                }
            }
        }
    }

    @Test public void timePortraitCaptureNormalize() {
        Bitmap photo = noise(4032, 3024, 7);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        photo.compress(Bitmap.CompressFormat.JPEG, 95, out);
        photo.recycle();
        byte[] jpeg = out.toByteArray();
        for (int round = 0; round < 3; round++) {
            long t = now();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            options.inMutable = true;
            Bitmap decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            long decode = now() - t;
            t = now();
            Bitmap turned = KonoImageNormalizer.normalize(decoded, 3024, 4032, 1.0, false, ExifInterface.ORIENTATION_ROTATE_90, false);
            long turn = now() - t;
            t = now();
            Bitmap old = canvasReference(decoded, ExifInterface.ORIENTATION_ROTATE_90, false);
            long oldTurn = now() - t;
            Log.i("KonoBench", "12MP portrait: decode " + decode + " ms, turn " + turn + " ms (old Canvas path " + oldTurn + " ms)");
            decoded.recycle(); turned.recycle(); old.recycle();
        }
    }
}

package com.konocam.app;

import static org.junit.Assert.*;
import android.graphics.*;
import android.os.SystemClock;
import android.util.Log;
import androidx.exifinterface.media.ExifInterface;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.getcapacitor.JSObject;
import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.nio.file.Files;

@RunWith(AndroidJUnit4.class)
public class KonoImageNormalizerInstrumentedTest {
    @Test
    public void fusedNormalizationMatchesLegacyAcrossExifMirrorZoomAndLab() {
        Bitmap source = patterned(257, 193);
        try {
            for (int orientation = 1; orientation <= 8; orientation++) {
                for (boolean mirrored : new boolean[]{false, true}) {
                    for (double crop : new double[]{1, 1.25, 50.0 / 28}) {
                        for (boolean lab : new boolean[]{false, true}) {
                            for (int[] size : new int[][]{{135,91}, {129,129}, {500,700}}) {
                                Bitmap expected = legacy(source, size[0], size[1], crop, mirrored, orientation, lab);
                                Bitmap actual = KonoImageNormalizer.normalize(source, size[0], size[1], crop, mirrored, orientation, lab);
                                try {
                                    assertEquals(expected.getWidth(), actual.getWidth());
                                    assertEquals(expected.getHeight(), actual.getHeight());
                                    assertSamplingEquivalent("EXIF=" + orientation + " mirror=" + mirrored + " crop=" + crop + " lab=" + lab,
                                        pixels(expected), pixels(actual));
                                } finally {
                                    if (expected != source) expected.recycle();
                                    if (actual != source) actual.recycle();
                                }
                                assertFalse("Caller-owned input recycled", source.isRecycled());
                            }
                        }
                    }
                }
            }
        } finally { source.recycle(); }
    }

    @Test
    public void identityReturnsOriginalAndExifCornersAreCorrect() {
        Bitmap source = Bitmap.createBitmap(new int[]{Color.RED, Color.GREEN, Color.BLUE, Color.WHITE, Color.BLACK, Color.YELLOW},
            2, 3, Bitmap.Config.ARGB_8888);
        try {
            assertSame(source, KonoImageNormalizer.normalize(source, 2, 3, 1, false, 1, false));
            Bitmap rotated = KonoImageNormalizer.normalize(source, 3, 2, 1, false, 6, false);
            try { assertArrayEquals(new int[]{Color.BLACK,Color.BLUE,Color.RED,Color.YELLOW,Color.WHITE,Color.GREEN}, pixels(rotated)); }
            finally { rotated.recycle(); }
        } finally { source.recycle(); }
    }

    @Test
    public void fixedFrameCanvasDoesNotFollowSourceOrientation() {
        for (int[] size : new int[][]{{900,600},{600,900},{800,800}}) {
            Bitmap source = patterned(size[0],size[1]);
            try {
                for (int orientation : new int[]{1,6,8}) {
                    Bitmap result = KonoImageNormalizer.normalize(source,300,450,1,false,orientation,false,true);
                    try {assertEquals(300,result.getWidth());assertEquals(450,result.getHeight());}
                    finally {if(result!=source)result.recycle();}
                }
                Bitmap capture = KonoImageNormalizer.normalize(source,300,450,1,false,1,false);
                try {assertEquals(size[0]>size[1],capture.getWidth()>capture.getHeight());}
                finally {if(capture!=source)capture.recycle();}
            } finally {source.recycle();}
        }
    }

    @Test
    public void controlledNormalizationTiming() throws Exception {
        Bitmap source = patterned(4096, 3072);
        JSONArray samples = new JSONArray();
        try {
            // Alternate ordering so warmup/thermal drift do not always favor the new route.
            for (int iteration = 0; iteration < 8; iteration++) {
                for (boolean fused : new boolean[]{iteration % 2 == 0, iteration % 2 != 0}) {
                    long start = SystemClock.elapsedRealtimeNanos();
                    Bitmap output = fused ? KonoImageNormalizer.normalize(source, 1867, 2800, 1, false, 6, false)
                        : legacy(source, 1867, 2800, 1, false, 6, false);
                    long ns = SystemClock.elapsedRealtimeNanos() - start;
                    samples.put(new JSObject().put("fused", fused).put("iteration", iteration).put("ms", ns / 1e6));
                    output.recycle();
                }
            }
        } finally { source.recycle(); }
        File output = new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getExternalFilesDir(null), "normalization-ab.json");
        Files.write(output.toPath(), samples.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Log.i("KonoPerformance", "normalization-ab=" + samples);
    }

    private static Bitmap legacy(Bitmap source, int requestedWidth, int requestedHeight, double crop,
                                 boolean mirrored, int orientation, boolean lab) {
        Matrix transform = new Matrix();
        switch (orientation) {
            case 6 -> transform.postRotate(90);
            case 3 -> transform.postRotate(180);
            case 8 -> transform.postRotate(270);
            case 2 -> transform.postScale(-1, 1);
            case 4 -> transform.postScale(1, -1);
            case 5 -> { transform.postRotate(90); transform.postScale(-1, 1); }
            case 7 -> { transform.postRotate(270); transform.postScale(-1, 1); }
        }
        if (mirrored) transform.postScale(-1, 1);
        Bitmap oriented = transform.isIdentity() ? source : Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), transform, true);
        int width = Math.max(1, requestedWidth), height = Math.max(1, requestedHeight);
        if ((oriented.getWidth() > oriented.getHeight()) != (width > height)) { int swap = width; width = height; height = swap; }
        double targetScale = Math.min(1.0, Math.max(oriented.getWidth(), oriented.getHeight()) / (double)Math.max(width, height));
        width = Math.max(1, (int)Math.round(width * targetScale));
        height = Math.max(1, (int)Math.round(height * targetScale));
        int drawWidth = lab ? Math.max(2, Math.round(width * 0.51f)) : width;
        int drawHeight = lab ? Math.max(2, Math.round(height * 0.51f)) : height;
        Bitmap output;
        if (oriented.getWidth() == drawWidth && oriented.getHeight() == drawHeight && Math.abs(crop - 1) < 0.0001) output = oriented;
        else {
            float scale = Math.max(drawWidth / (float)oriented.getWidth(), drawHeight / (float)oriented.getHeight()) * (float)Math.max(1, crop);
            Matrix matrix = new Matrix();
            matrix.postScale(scale, scale);
            matrix.postTranslate((drawWidth - oriented.getWidth() * scale) * 0.5f, (drawHeight - oriented.getHeight() * scale) * 0.5f);
            output = Bitmap.createBitmap(drawWidth, drawHeight, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(output);
            canvas.drawColor(Color.BLACK);
            canvas.drawBitmap(oriented, matrix, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));
        }
        if (oriented != source && oriented != output) oriented.recycle();
        if (lab && (output.getWidth() != width || output.getHeight() != height)) {
            Bitmap enlarged = Bitmap.createScaledBitmap(output, width, height, true);
            if (output != source && enlarged != output) output.recycle();
            output = enlarged;
        }
        return output;
    }

    private static int[] pixels(Bitmap image) {
        int[] pixels = new int[image.getWidth() * image.getHeight()];
        image.getPixels(pixels, 0, image.getWidth(), 0, 0, image.getWidth(), image.getHeight());
        return pixels;
    }

    private static void assertSamplingEquivalent(String label, int[] expected, int[] actual) {
        assertEquals(label, expected.length, actual.length);
        long squaredError = 0;
        int peak = 0;
        for (int i = 0; i < expected.length; i++) {
            assertEquals(label + " alpha", Color.alpha(expected[i]), Color.alpha(actual[i]));
            for (int shift : new int[]{0,8,16}) {
                int delta = Math.abs(((expected[i] >> shift) & 255) - ((actual[i] >> shift) & 255));
                peak = Math.max(peak, delta);
                squaredError += delta * delta;
            }
        }
        double rmse = Math.sqrt(squaredError / (expected.length * 3.0));
        assertTrue(label + " peak channel error=" + peak, peak <= 2);
        assertTrue(label + " RMSE=" + rmse, rmse <= 0.5);
    }

    private static Bitmap patterned(int width, int height) {
        Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) row[x] = Color.rgb((x * 7 + y * 13) % 256, (x * 19 + y * 3) % 256, (x * 5 + y * 23) % 256);
            image.setPixels(row, 0, width, 0, y, width, 1);
        }
        return image;
    }
}

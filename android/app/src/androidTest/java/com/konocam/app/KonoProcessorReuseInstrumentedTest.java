package com.konocam.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.opengl.EGL14;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.getcapacitor.JSObject;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

@RunWith(AndroidJUnit4.class)
public class KonoProcessorReuseInstrumentedTest {
    @Test
    public void readbackMatchesLegacyPixelsAcrossGrowthShrinkAndPartialChunks() throws Exception {
        KonoGpuProcessor gpu = new KonoGpuProcessor();
        byte[] lut = identityLut();
        // Odd widths, partial final chunks, orientation changes, and same-size reuse.
        int[][] sizes = {{97, 259}, {97, 129}, {193, 131}, {65, 133}, {131, 193}, {193, 131}};
        try {
            for (int[] size : sizes) {
                ByteBuffer previousBuffer = (ByteBuffer) field(gpu, "readbackBuffer");
                Object previousInts = field(gpu, "readbackInts");
                int[] previousPixels = (int[]) field(gpu, "readbackPixels");
                Bitmap actual = patternedBitmap(size[0], size[1]);
                Bitmap expected = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888);
                try {
                    gpu.process(actual, lut, 1, grainEffects(), KonoFilmResponse.forCamera("Ektar 100"), 17, null);
                    readWithLegacyAllocations(gpu, expected);
                    assertArrayEquals(pixels(expected), pixels(actual));
                    if (previousPixels != null && previousPixels.length >= size[0] * 128) {
                        assertSame(previousBuffer, field(gpu, "readbackBuffer"));
                        assertSame(previousInts, field(gpu, "readbackInts"));
                        assertSame(previousPixels, field(gpu, "readbackPixels"));
                    } else {
                        assertNotSame(previousBuffer, field(gpu, "readbackBuffer"));
                    }
                } finally {
                    actual.recycle();
                    expected.recycle();
                }
            }
        } finally {
            gpu.release();
        }
    }

    @Test
    public void releaseAndGpuFailureClearReadbackStorage() throws Exception {
        KonoGpuProcessor gpu = new KonoGpuProcessor();
        Bitmap image = patternedBitmap(33, 35);
        try {
            gpu.process(image, identityLut(), 1, new JSObject(), KonoFilmResponse.forCamera(""), 0, null);
            Object firstBuffer = field(gpu, "readbackBuffer");
            gpu.release();
            assertReadbackReleased(gpu);
            gpu.process(image, identityLut(), 1, new JSObject(), KonoFilmResponse.forCamera(""), 0, null);
            assertNotSame(firstBuffer, field(gpu, "readbackBuffer"));
            try {
                gpu.process(image, null, 1, new JSObject(), KonoFilmResponse.forCamera(""), 0, null);
                fail("Invalid LUT should fail and release GPU resources");
            } catch (IllegalArgumentException expected) {
                assertReadbackReleased(gpu);
            }
        } finally {
            image.recycle();
            gpu.release();
        }
    }

    @Test
    public void repeatedProcessingKeepsJpegBytesAndDimensions() throws Exception {
        KonoImageProcessor processor = new KonoImageProcessor(
            InstrumentationRegistry.getInstrumentation().getTargetContext()
        );
        Bitmap source = patternedBitmap(97, 259);
        byte[] input;
        try {
            ByteArrayOutputStream encoded = new ByteArrayOutputStream();
            assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 96, encoded));
            input = encoded.toByteArray();
        } finally {
            source.recycle();
        }
        byte[] lut = identityLut();
        JSObject filter = new JSObject().put("name", "Ektar 100");
        JSObject selections = new JSObject().put("grain", 17);
        try {
            KonoImageProcessor.Result first = processor.process(
                input, lut, 1, 97, 259, 1, false, grainEffects(), filter, selections
            );
            processor.process(input, lut, 1, 65, 131, 1, false, grainEffects(), filter, selections);
            KonoImageProcessor.Result repeated = processor.process(
                input, lut, 1, 97, 259, 1, false, grainEffects(), filter, selections
            );
            assertTrue(first.backend.startsWith("opengles2"));
            assertEquals(first.backend, repeated.backend);
            assertEquals(97, repeated.width);
            assertEquals(259, repeated.height);
            assertArrayEquals(first.data, repeated.data);
        } finally {
            processor.release();
        }
    }

    private static void assertReadbackReleased(KonoGpuProcessor gpu) throws Exception {
        assertNull(field(gpu, "readbackBuffer"));
        assertNull(field(gpu, "readbackInts"));
        assertNull(field(gpu, "readbackPixels"));
    }

    private static Object field(KonoGpuProcessor gpu, String name) throws Exception {
        Field field = KonoGpuProcessor.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(gpu);
    }

    // Read the same rendered framebuffer using the pre-reuse implementation.
    private static void readWithLegacyAllocations(KonoGpuProcessor gpu, Bitmap bitmap) throws Exception {
        EGLDisplay display = (EGLDisplay) field(gpu, "display");
        EGLSurface surface = (EGLSurface) field(gpu, "surface");
        EGLContext context = (EGLContext) field(gpu, "context");
        assertTrue(EGL14.eglMakeCurrent(display, surface, surface, context));
        try {
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            int rowsPerChunk = Math.max(1, Math.min(128, (2 * 1024 * 1024) / Math.max(4, width * 4)));
            ByteBuffer buffer = ByteBuffer.allocateDirect(width * rowsPerChunk * 4).order(ByteOrder.nativeOrder());
            int[] pixels = new int[width * rowsPerChunk];
            for (int outputY = 0; outputY < height; outputY += rowsPerChunk) {
                int rowCount = Math.min(rowsPerChunk, height - outputY);
                int glY = height - outputY - rowCount;
                buffer.clear();
                buffer.limit(width * rowCount * 4);
                GLES20.glReadPixels(0, glY, width, rowCount, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer);
                assertEquals(GLES20.GL_NO_ERROR, GLES20.glGetError());
                IntBuffer ints = buffer.order(ByteOrder.nativeOrder()).asIntBuffer();
                for (int destinationRow = 0; destinationRow < rowCount; destinationRow++) {
                    int sourceRow = rowCount - 1 - destinationRow;
                    int destinationOffset = destinationRow * width;
                    ints.position(sourceRow * width);
                    ints.get(pixels, destinationOffset, width);
                    for (int x = 0; x < width; x++) {
                        int index = destinationOffset + x;
                        int rgba = pixels[index];
                        pixels[index] = Color.argb((rgba >>> 24) & 0xff, rgba & 0xff, (rgba >>> 8) & 0xff, (rgba >>> 16) & 0xff);
                    }
                }
                bitmap.setPixels(pixels, 0, width, 0, outputY, width, rowCount);
            }
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        }
    }

    private static int[] pixels(Bitmap bitmap) {
        int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
        bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
        return pixels;
    }

    private static Bitmap patternedBitmap(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[y * width + x] = Color.rgb((x * 7 + y * 13) % 256, (x * 19 + y * 3) % 256, (x * 5 + y * 23) % 256);
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
        return bitmap;
    }

    private static JSObject grainEffects() {
        return new JSObject().put("nomoGrain", new JSObject().put("enabled", true).put("value", 5));
    }

    private static byte[] identityLut() {
        byte[] lut = new byte[32 * 32 * 32 * 3];
        for (int green = 0; green < 32; green++) {
            for (int blue = 0; blue < 32; blue++) {
                for (int red = 0; red < 32; red++) {
                    int offset = ((green * 1024) + (blue * 32) + red) * 3;
                    lut[offset] = (byte)Math.round(red * 255f / 31f);
                    lut[offset + 1] = (byte)Math.round(green * 255f / 31f);
                    lut[offset + 2] = (byte)Math.round(blue * 255f / 31f);
                }
            }
        }
        return lut;
    }
}

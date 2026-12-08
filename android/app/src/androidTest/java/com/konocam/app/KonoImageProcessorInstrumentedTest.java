package com.konocam.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class KonoImageProcessorInstrumentedTest {
    @Test
    public void ins70FillsTheEntireArtworkOpeningWithoutVerticalGaps() throws Exception {
        float[] region=KonoImageProcessor.parseFrameRegion(new JSONObject().put("region","2138|155|152|2585|163|541"));
        for(int[] size:new int[][]{{640,640},{640,320},{320,640}}) {
            Bitmap source=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
            source.eraseColor(Color.BLUE);
            Bitmap framed=KonoImageProcessor.placeIns70Photo(source,region);
            try {
                int left=(int)Math.ceil(region[0]*framed.getWidth())+1;
                int right=(int)Math.floor((region[0]+region[2])*framed.getWidth())-2;
                int top=(int)Math.ceil(region[1]*framed.getHeight())+1;
                int bottom=(int)Math.floor((region[1]+region[3])*framed.getHeight())-2;
                for(int x:new int[]{left,(left+right)/2,right})for(int y:new int[]{top,(top+bottom)/2,bottom})
                    assertEquals("Photo must fill every part of the INS 70 opening",Color.BLUE,framed.getPixel(x,y));
                assertEquals(Color.WHITE,framed.getPixel(0,0));
                assertEquals(Math.round(size[0]*2585f/2138f),framed.getHeight());
            } finally {framed.recycle();source.recycle();}
        }
    }
    @Test
    public void universalFrameOverrideRequiresAnExplicitNonemptyChoice() throws Exception {
        assertTrue(!KonoImageProcessor.hasUniversalOverlay(null));
        assertTrue(!KonoImageProcessor.hasUniversalOverlay(new JSONObject()));
        for (Object invalid : new Object[] {JSONObject.NULL, "", " ", false, 1, new JSONObject()}) {
            assertTrue(!KonoImageProcessor.hasUniversalOverlay(new JSONObject().put("universalOverlay", invalid)));
        }
        assertTrue(KonoImageProcessor.hasUniversalOverlay(new JSONObject().put("universalOverlay", "camera-49:frame:mcdonald-photo")));
        assertTrue(KonoImageProcessor.hasUniversalOverlay(new JSONObject().put("universalOverlay", "none")));
    }

    @Test
    public void legacySoftLightDoesNotLeakIntoFollowingGpuCalls() throws Exception {
        KonoGpuProcessor gpu=new KonoGpuProcessor();
        Bitmap baseline=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        Bitmap tinted=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        Bitmap following=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        baseline.eraseColor(Color.rgb(128,100,80));
        tinted.eraseColor(Color.rgb(128,100,80));
        following.eraseColor(Color.rgb(128,100,80));
        try {
            KonoFilmResponse film=KonoFilmResponse.forCamera("135 B");
            gpu.process(baseline,identityLut(),1,new JSObject(),film,7,null);
            gpu.process(tinted,identityLut(),1,new JSObject(),film,7,null,6);
            gpu.process(following,identityLut(),1,new JSObject(),film,7,null);
            float[] tint=KonoRainbow.tint(6);
            int p=baseline.getPixel(32,32), q=tinted.getPixel(32,32);
            assertEquals(Math.round(KonoRainbow.softLight(Color.red(p)/255f,tint[0])*255),Color.red(q),2);
            assertEquals(Math.round(KonoRainbow.softLight(Color.green(p)/255f,tint[1])*255),Color.green(q),2);
            assertEquals(Math.round(KonoRainbow.softLight(Color.blue(p)/255f,tint[2])*255),Color.blue(q),2);
            assertEquals(p,following.getPixel(32,32));
        } finally { baseline.recycle(); tinted.recycle(); following.recycle(); gpu.release(); }
    }

    @Test
    public void originalRainbowCorePreservesBaseAndMatchesOriginalTintEquation() throws Exception {
        KonoGpuProcessor gpu = new KonoGpuProcessor();
        Bitmap source = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        Bitmap tint = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        int base = Color.rgb(128, 100, 80);
        source.eraseColor(base);
        tint.eraseColor(Color.rgb(127, 31, 116));
        android.graphics.Matrix matrix = new android.graphics.Matrix();
        matrix.setScale(64, 64);
        try {
            KonoFilmResponse film = KonoFilmResponse.forCamera("Rainbow");
            gpu.process(source, identityLut(), 1, new JSObject(), film, 7, null);
            assertEquals(base, source.getPixel(32, 32));
            KonoGpuProcessor.OverlayLayer layer = new KonoGpuProcessor.OverlayLayer(
                tint, .3, KonoGpuProcessor.OverlayLayer.NOMO_SOFT_LIGHT, false, matrix);
            gpu.process(source, identityLut(), 1, new JSObject(), film, 7, List.of(layer), 6);
            int result = source.getPixel(32, 32);
            assertEquals(Math.round(KonoRainbow.softLight(128/255f, 127/255f)*255), Color.red(result), 2);
            assertEquals(Math.round(KonoRainbow.softLight(100/255f, 31/255f)*255), Color.green(result), 2);
            assertEquals(Math.round(KonoRainbow.softLight(80/255f, 116/255f)*255), Color.blue(result), 2);
        } finally {
            source.recycle(); tint.recycle(); gpu.release();
        }
    }

    @Test
    public void nativeRainbowSelectsFromUneditedSourceAndUsesNativeBackend() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoImageProcessor processor=new KonoImageProcessor(context);
        byte[] input=splitJpeg(100,100,Color.rgb(127,31,116),Color.rgb(127,31,116));
        try {
            KonoImageProcessor.Result result=processor.process(input,invertedLut(),1,100,100,1,false,
                new JSObject(),new JSObject().put("id",26).put("name","Rainbow"),new JSObject().put("rainbowFallback",2));
            assertEquals("opengles2-rainbow-color-v1",result.backend);
            assertTrue(result.data.length>0);
        } finally { processor.release(); }
    }

    @Test
    public void originalNomoRegionsAndEffectAlphaUnitsArePreserved() throws Exception {
        float[] region = KonoImageProcessor.parseFrameRegion(new JSONObject().put("region", "4032|235|230|3024|175|175"));
        assertNotNull(region);
        assertEquals(235 / 4032f, region[0], .000001f);
        assertEquals(175 / 3024f, region[1], .000001f);
        assertEquals(3567 / 4032f, region[2], .000001f);
        assertEquals(2674 / 3024f, region[3], .000001f);
        for (String invalid : List.of("NaN|1|1|20|1|1", "Infinity|1|1|20|1|1",
            "20|1|1|NaN|1|1", "20|-1|1|20|1|1", "20|11|10|20|1|1")) {
            assertNull(KonoImageProcessor.parseFrameRegion(new JSONObject().put("region", invalid)));
        }
        assertEquals(1, KonoImageProcessor.effectAlpha(new JSONObject().put("type", "Blend").put("value", 1)), 0);
        assertEquals(.6, KonoImageProcessor.effectAlpha(new JSONObject().put("type", "Blend").put("params", new JSONObject().put("v", .6).put("mode", "multiply"))), 0);
        assertEquals(1, KonoImageProcessor.effectAlpha(new JSONObject().put("type", "Blend").put("value", JSONObject.NULL)), 0);
        assertEquals(.6, KonoImageProcessor.effectAlpha(new JSONObject().put("type", "Water").put("value", 6)), 0);
        assertEquals(1, KonoImageProcessor.effectAlpha(new JSONObject().put("type", "Frame").put("value", 1)), 0);
    }

    @Test
    public void cameraLayersOnlySelectTheirOwnNamedArtwork() throws Exception {
        List<String> images = List.of("Skin47/tv-image-transparent.png", "Skin47/tv-image-noise.jpg", "Skin47/tv-background.png");
        JSONObject effect = new JSONObject().put("params", new JSONObject().put("name", "tv-image-noise"));
        assertEquals(List.of(images.get(1)), KonoImageProcessor.pathsForEffect(images, effect));
        effect.getJSONObject("params").put("name", "TV-BACKGROUND|tv-image-transparent.png");
        assertEquals(List.of(images.get(2), images.get(0)), KonoImageProcessor.pathsForEffect(images, effect));
        effect.getJSONObject("params").put("name", "missing-artwork");
        assertTrue(KonoImageProcessor.pathsForEffect(images, effect).isEmpty());
        assertEquals(images, KonoImageProcessor.pathsForEffect(images, new JSONObject()));
    }

    @Test
    public void transparentPngEdgesUseAlphaExactlyOnceInEveryBlendMode() throws Exception {
        KonoGpuProcessor gpu = new KonoGpuProcessor();
        KonoFilmResponse film = KonoFilmResponse.forCamera("Rainbow");
        Bitmap baseline = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        baseline.eraseColor(Color.rgb(84, 126, 168));
        Bitmap overlay = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        overlay.eraseColor(Color.argb(128, 200, 100, 50));
        for (int y = 0; y < 64; y++) for (int x = 0; x < 16; x++) overlay.setPixel(x, y, Color.TRANSPARENT);
        try {
            gpu.process(baseline, identityLut(), 1, new JSObject(), film, 7, null);
            int base = baseline.getPixel(32, 32);
            int[] baseChannels = { Color.red(base), Color.green(base), Color.blue(base) };
            int[] overlayChannels = { 200, 100, 50 };
            for (int mode = 0; mode <= 3; mode++) {
                Bitmap image = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
                image.eraseColor(Color.rgb(84, 126, 168));
                try {
                    gpu.process(image, identityLut(), 1, new JSObject(), film, 7,
                        List.of(new KonoGpuProcessor.OverlayLayer(overlay, .75, mode, false, null, false)));
                    int pixel = image.getPixel(32, 32);
                    int[] actual = { Color.red(pixel), Color.green(pixel), Color.blue(pixel) };
                    for (int channel = 0; channel < 3; channel++) {
                        double b = baseChannels[channel] / 255.0;
                        double o = overlayChannels[channel] / 255.0;
                        double blended = switch (mode) {
                            case 1 -> b * o;
                            case 2 -> 1 - (1 - b) * (1 - o);
                            case 3 -> b < .5 ? 2 * b * o : 1 - 2 * (1 - b) * (1 - o);
                            default -> o;
                        };
                        int expected = (int)Math.round((b + (blended - b) * (128 / 255.0) * .75) * 255);
                        assertEquals("mode=" + mode + " channel=" + channel, expected, actual[channel], 3);
                    }
                    assertEquals("Transparent artwork must not modify the photograph", baseline.getPixel(8, 32), image.getPixel(8, 32));
                } finally { image.recycle(); }
            }
        } finally { baseline.recycle(); overlay.recycle(); gpu.release(); }
    }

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

        assertEquals("opengles2-film-beta-v2-darkroom", first.backend);
        assertEquals("opengles2-film-beta-v2-darkroom", second.backend);
        assertEquals(1, processor.gpuInitializationCountForTests());
        assertEquals(1, processor.gpuLutUploadCountForTests());
        processor.release();
    }

    @Test
    public void memoryClassSelectsSafePhotoBudget() {
        assertEquals(2200, KonoCameraController.photoMaxSideForMemoryClass(128));
        assertEquals(2800, KonoCameraController.photoMaxSideForMemoryClass(192));
        assertEquals(4032, KonoCameraController.photoMaxSideForMemoryClass(256));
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
        assertEquals("opengles2-film-beta-v2-darkroom", result.backend);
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

    @Test public void darkroomGpuMatchesCpuFlatToneAndOrientation() throws Exception {
        KonoGpuProcessor gpu = new KonoGpuProcessor();
        Bitmap image = Bitmap.createBitmap(64,96,Bitmap.Config.ARGB_8888);
        image.eraseColor(Color.rgb(90,90,90));
        image.setPixel(3,4,Color.RED);
        KonoFilmResponse film=KonoFilmResponse.forCamera("Ektar 100");
        try {
            gpu.process(image,identityLut(),1,new JSObject(),film,7,null);
            float[] expected={90/255f,90/255f,90/255f};
            film.apply(expected,0,0,7,32,48,64,96);
            for(int i=0;i<3;i++) expected[i]=Math.round(expected[i]*255)/255f;
            KonoDarkroom.apply(expected,KonoDarkroom.luma(expected),0,.75f*.65f,7,32,48,0,false);
            assertEquals(Math.round(expected[0]*255),Color.red(image.getPixel(32,48)),2);
            assertTrue(Color.red(image.getPixel(3,4))>Color.green(image.getPixel(3,4))+100);
        } finally { image.recycle(); gpu.release(); }
    }

    @Test public void cpuDarkroomRetainsUneditedNeighborsAcrossRows() throws Exception {
        int width=80,height=130;
        Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        int[] original=new int[width*height];
        for(int y=0;y<height;y++) for(int x=0;x<width;x++) {
            int v=30+(x*7+y*13)%190;
            original[y*width+x]=Color.rgb(v,v,v);
        }
        image.setPixels(original,0,width,0,0,width,height);
        java.lang.reflect.Method method=KonoImageProcessor.class.getDeclaredMethod("applyDarkroom",Bitmap.class,JSObject.class,KonoFilmResponse.class,int.class);
        method.setAccessible(true);
        KonoFilmResponse film=KonoFilmResponse.forCamera("Ektar 100");
        try {
            method.invoke(null,image,new JSObject(),film,7);
            for(int y=0;y<height;y++) for(int x=0;x<width;x++) {
                float v=Color.red(original[y*width+x])/255f;
                float near=(Color.red(original[Math.max(0,y-1)*width+x])
                    +Color.red(original[Math.min(height-1,y+1)*width+x])
                    +Color.red(original[y*width+Math.max(0,x-1)])
                    +Color.red(original[y*width+Math.min(width-1,x+1)]))/(255f*4);
                float[] c={v,v,v};
                KonoDarkroom.apply(c,near,0,.75f*.65f,7,x,y,0,false);
                assertEquals(Math.round(c[0]*255),Color.red(image.getPixel(x,y)),1);
            }
        } finally { image.recycle(); }
    }

    @Test public void lithGpuProducesWarmMonochromePrint() throws Exception {
        KonoGpuProcessor gpu=new KonoGpuProcessor();
        Bitmap image=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        image.eraseColor(Color.rgb(180,180,180));
        try {
            gpu.process(image,identityLut(),1,new JSObject(),KonoFilmResponse.forCamera("Lith Print"),7,null);
            int p=image.getPixel(30,30);
            assertTrue(Color.red(p)>Color.green(p));
            assertTrue(Color.green(p)>Color.blue(p));
        } finally { image.recycle(); gpu.release(); }
    }

    @Test public void benchmarkSampledGrainAtPhotoResolution() throws Exception {
        KonoGpuProcessor gpu=new KonoGpuProcessor();
        Bitmap image=Bitmap.createBitmap(1867,2800,Bitmap.Config.ARGB_8888);
        JSObject effects=new JSObject();
        KonoFilmResponse film=KonoFilmResponse.forCamera("135 B");
        long[] off=new long[3], on=new long[3];
        try {
            for(int iteration=0;iteration<4;iteration++) for(int enabled=0;enabled<2;enabled++) {
                image.eraseColor(Color.rgb(110,130,150));
                effects.put("nomoGrain",new JSObject().put("enabled",enabled==1).put("value",enabled*10));
                long start=android.os.SystemClock.elapsedRealtime();
                gpu.process(image,identityLut(),1,effects,film,17,null);
                long elapsed=android.os.SystemClock.elapsedRealtime()-start;
                if(iteration>0) (enabled==0?off:on)[iteration-1]=elapsed;
            }
            java.util.Arrays.sort(off); java.util.Arrays.sort(on);
            android.util.Log.i("KonoDarkroomBenchmark","1867x2800 GPU+readback median: grainOff="+off[1]+"ms grainOn="+on[1]+"ms; emulator timings are NOT Jelly timings");
        } finally { image.recycle(); gpu.release(); }
    }

    private static JSObject mcdonaldsFilter(int id) throws Exception {
        JSONObject frame = new JSONObject().put("type", "Frame").put("value", 10)
            .put("raw", "Frame:v=10,name=mcdonald-photo,region=4032|235|230|3024|175|175")
            .put("params", new JSONObject().put("v", "10").put("name", "mcdonald-photo").put("region", "4032|235|230|3024|175|175"));
        return new JSObject().put("id", id)
            // Android packaging dedupes Lunar Rabbits' identical frame to the Skin49 file.
            .put("overlayAssets", new JSObject().put("frame", new JSONArray().put("assets/49/res/Skin49/Common/mcdonald-photo.png")))
            .put("filters", new JSONArray().put(frame));
    }

    @Test
    public void mcdonaldsAndLunarCropToTheOpeningAfterDevelopment() throws Exception {
        KonoImageProcessor processor = new KonoImageProcessor(InstrumentationRegistry.getInstrumentation().getTargetContext());
        float[] region = KonoImageProcessor.parseFrameRegion(new JSONObject().put("region", "4032|235|230|3024|175|175"));
        int green = Color.rgb(40, 210, 70);
        for (int id : new int[] {49, 50}) {
            for (int[] size : new int[][] {{400, 300}, {300, 400}, {320, 320}}) {
                KonoImageProcessor.Result result = processor.process(splitJpeg(size[0], size[1], green, green), identityLut(), 1,
                    size[0], size[1], 1, false, new JSObject(), mcdonaldsFilter(id), new JSObject());
                // Cropped to the artwork's real window: never larger than the recipe opening, at most ~1% smaller.
                int[] crop = KonoImageProcessor.frameOpeningCrop(size[0], size[1], region);
                assertTrue(result.width <= crop[2] && result.width >= crop[2] * 0.98);
                assertTrue(result.height <= crop[3] && result.height >= crop[3] * 0.98);
                Bitmap output = BitmapFactory.decodeByteArray(result.data, 0, result.data.length);
                try {
                    assertEquals(result.width, output.getWidth());
                    for (int[] p : new int[][] {{1, 1}, {output.getWidth() - 2, 1}, {1, output.getHeight() - 2},
                            {output.getWidth() - 2, output.getHeight() - 2}, {output.getWidth() / 2, output.getHeight() / 2}}) {
                        int c = output.getPixel(p[0], p[1]);
                        assertTrue("Only photo remains at " + p[0] + "," + p[1], Color.green(c) > Color.red(c) + 60);
                    }
                } finally { output.recycle(); }
                assertNull("Cropped results have no frame PNG companion", result.transparentData);
            }
        }
        // A global frame override keeps its full canvas even on camera 49.
        JSObject overridden = mcdonaldsFilter(49).put("universalOverlay", "camera-49:frame:mcdonald-photo");
        KonoImageProcessor.Result full = processor.process(splitJpeg(400, 300, green, green), identityLut(), 1,
            400, 300, 1, false, new JSObject(), overridden, new JSObject());
        assertEquals(400, full.width);
        assertEquals(300, full.height);
    }

    @Test
    public void p135FollowsSourceOrientationInPreviewsAndCaptures() throws Exception {
        KonoImageProcessor processor = new KonoImageProcessor(InstrumentationRegistry.getInstrumentation().getTargetContext());
        JSONArray art = new JSONArray();
        for (String n : new String[] {"010", "020", "030", "040"}) art.put("assets/48/res/Skin48/Common/frame-" + n + ".png");
        JSONObject blend = new JSONObject().put("type", "Blend").put("value", 1)
            .put("raw", "Blend:v=1.0,mode=normal,fillmode=fill,name=frame-010|frame-020|frame-030|frame-040,autorotate=1")
            .put("params", new JSONObject().put("v", "1.0").put("mode", "normal").put("fillmode", "fill")
                .put("name", "frame-010|frame-020|frame-030|frame-040").put("autorotate", "1").put("replace", "0"));
        JSObject filter = new JSObject().put("id", 48).put("overlayAssets", new JSObject().put("blend", art)).put("filters", new JSONArray().put(blend));
        JSObject landscape = processor.framePreviewPayload(new JSObject().put("width", 600).put("height", 400).put("filter", filter), filter, 1024);
        assertTrue("Landscape original stays landscape", landscape.getInt("width") > landscape.getInt("height"));
        JSObject portrait = processor.framePreviewPayload(new JSObject().put("width", 400).put("height", 600).put("filter", filter), filter, 1024);
        assertTrue("Portrait original stays portrait", portrait.getInt("height") > portrait.getInt("width"));
        int green = Color.rgb(40, 210, 70);
        for (int variant = 0; variant < 4; variant++) {
            for (int[] size : new int[][] {{300, 200}, {200, 300}}) {
                JSObject selections = new JSObject().put("stackTransform", variant).put("dust", variant);
                KonoImageProcessor.Result result = processor.process(splitJpeg(size[0], size[1], green, green), identityLut(), 1,
                    size[0], size[1], 1, false, new JSObject(), filter, selections);
                assertEquals(size[0] > size[1] ? "landscape" : "portrait", result.orientation);
                assertEquals(size[0], result.width);
                assertEquals(size[1], result.height);
                Bitmap output = BitmapFactory.decodeByteArray(result.data, 0, result.data.length);
                try {
                    int c = output.getPixel(output.getWidth() / 2, output.getHeight() / 2);
                    assertTrue("Photo stays visible inside the turned artwork", Color.green(c) > Color.red(c) + 40);
                } finally { output.recycle(); }
            }
        }
    }

    @Test
    public void insATurnsWithLandscapePhotosAndItsPngDropsTheWhiteBackground() throws Exception {
        KonoImageProcessor processor = new KonoImageProcessor(InstrumentationRegistry.getInstrumentation().getTargetContext());
        JSONObject frame = new JSONObject().put("type", "Frame").put("value", 10)
            .put("raw", "Frame:v=10,name=blend,region=1344|139|147|2016|208|405")
            .put("params", new JSONObject().put("v", "10").put("name", "blend").put("region", "1344|139|147|2016|208|405"));
        JSObject filter = new JSObject().put("id", 42)
            .put("overlayAssets", new JSObject().put("frame", new JSONArray().put("assets/42/res/Skin42/filters/blend.png")))
            .put("filters", new JSONArray().put(frame));
        JSObject preview = processor.framePreviewPayload(new JSObject().put("width", 600).put("height", 400).put("filter", filter), filter, 1024);
        assertTrue("Landscape INS A preview stays landscape", preview.getInt("width") > preview.getInt("height"));
        int green = Color.rgb(40, 210, 70);
        for (int[] size : new int[][] {{504, 336}, {336, 504}}) {
            KonoImageProcessor.Result result = processor.process(splitJpeg(size[0], size[1], green, green), identityLut(), 1,
                size[0], size[1], 1, false, new JSObject(), filter, new JSObject());
            assertEquals(size[0] > size[1] ? "landscape" : "portrait", result.orientation);
            Bitmap output = BitmapFactory.decodeByteArray(result.data, 0, result.data.length);
            assertNotNull("INS A keeps its transparent PNG companion", result.transparentData);
            Bitmap png = BitmapFactory.decodeByteArray(result.transparentData, 0, result.transparentData.length);
            try {
                int c = output.getPixel(output.getWidth() / 2, output.getHeight() / 2);
                assertTrue("Photo fills the opening center", Color.green(c) > Color.red(c) + 40);
                assertEquals(output.getWidth(), png.getWidth());
                assertEquals("White background outside the print is transparent", 0, Color.alpha(png.getPixel(1, 1)));
                assertEquals(0, Color.alpha(png.getPixel(png.getWidth() - 2, png.getHeight() - 2)));
                assertEquals("Photo stays opaque", 255, Color.alpha(png.getPixel(png.getWidth() / 2, png.getHeight() / 2)));
                // The print paper (thick strip) stays opaque: left strip when landscape, bottom strip when portrait.
                int px = size[0] > size[1] ? Math.round(png.getWidth() * 0.12f) : png.getWidth() / 2;
                int py = size[0] > size[1] ? png.getHeight() / 2 : Math.round(png.getHeight() * 0.88f);
                assertEquals("Print paper stays opaque", 255, Color.alpha(png.getPixel(px, py)));
            } finally { output.recycle(); png.recycle(); }
        }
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

package com.konocam.app;

import static org.junit.Assert.*;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.MediaExtractor;
import android.media.MediaMetadataRetriever;
import android.util.Base64;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.getcapacitor.JSObject;
import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class KonoVideoDeveloperInstrumentedTest {
    @Test public void gpuExportPreservesFramesOrientationAndOriginalUntilSave() throws Exception {
        for(boolean grain:new boolean[]{false,true})export(grain);
    }
    @Test public void animatedGrainUsesClipAndFrameTime() {
        assertEquals(KonoVideoShader.frameSeed(123,33333),KonoVideoShader.frameSeed(123,33333),0);
        assertNotEquals(KonoVideoShader.frameSeed(123,33333),KonoVideoShader.frameSeed(123,66666),0);
        assertNotEquals(KonoVideoShader.frameSeed(123,33333),KonoVideoShader.frameSeed(456,33333),0);
    }
    @Test public void failedDevelopmentKeepsOriginalAndRecipe() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        CountDownLatch complete=new CountDownLatch(1);AtomicReference<JSObject> outcome=new AtomicReference<>();
        KonoVideoDeveloper developer=new KonoVideoDeveloper(context,new KonoGalleryStore(context),item->false,event->{
            if("error".equals(event.optString("state"))){outcome.set(event);complete.countDown();}
        });
        File raw=developer.prepare(new JSObject().put("lutBase64","invalid").put("filter",new JSObject().put("name","135 GR")));
        try {
            KonoMovingCapture.FilteredVideoEncoder fixture=new KonoMovingCapture.FilteredVideoEncoder(raw,320,240,12);
            Bitmap frame=Bitmap.createBitmap(320,240,Bitmap.Config.ARGB_8888);frame.eraseColor(Color.GRAY);
            for(int i=0;i<4;i++)fixture.addFrame(frame,i*83_333L);
            fixture.finish();frame.recycle();developer.ready(raw);
            assertTrue(complete.await(60,TimeUnit.SECONDS));
            assertTrue(outcome.get().optBoolean("originalRetained"));
            assertTrue(raw.isFile());assertTrue(raw.length()>0);
            assertTrue(new File(raw.getParentFile(),"recipe.json").isFile());
        } finally {
            developer.close();
            for(File file:raw.getParentFile().listFiles())file.delete();raw.getParentFile().delete();
        }
    }
    private void export(boolean grain) throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoGalleryStore gallery=new KonoGalleryStore(context);
        CountDownLatch complete=new CountDownLatch(1);
        AtomicReference<JSObject> outcome=new AtomicReference<>();
        AtomicReference<String> captureId=new AtomicReference<>();
        AtomicReference<JSObject> preview=new AtomicReference<>();
        var progress=new java.util.concurrent.CopyOnWriteArrayList<Integer>();
        KonoVideoDeveloper developer=new KonoVideoDeveloper(context,gallery,item->false,event->{
            switch(event.optString("state")) {
                case "preview" -> {if(event.optString("captureId").equals(captureId.get()))preview.set(event);}
                case "progress" -> {if(event.optString("captureId").equals(captureId.get()))progress.add(event.optInt("percent"));}
                case "saved", "error" -> {
                    var item=event.optJSONObject("item");
                    if((item==null?event:item).optString("captureId").equals(captureId.get())){outcome.set(event);complete.countDown();}
                }
            }
        });
        File raw=null;JSObject item=null;
        try {
            raw=developer.prepare(new JSObject().put("filename","gpu-video-test.mp4").put("cameraName","135 GR")
                .put("lutBase64",Base64.encodeToString(identity(),Base64.NO_WRAP)).put("intensity",1)
                .put("filter",new JSObject().put("name","135 GR").put("focusSoftness",grain).put("focusSoftnessPercent",.07))
                .put("effects",new JSObject().put("nomoGrain",new JSObject().put("enabled",true).put("value",8)))
                .put("videoGrain",grain));
            KonoMovingCapture.FilteredVideoEncoder fixture=new KonoMovingCapture.FilteredVideoEncoder(raw,320,240,12);
            Bitmap image=Bitmap.createBitmap(320,240,Bitmap.Config.ARGB_8888);
            image.eraseColor(Color.rgb(100,110,120));
            android.graphics.Canvas canvas=new android.graphics.Canvas(image);
            android.graphics.Paint paint=new android.graphics.Paint();paint.setColor(Color.RED);canvas.drawRect(0,0,160,100,paint);
            paint.setColor(Color.BLUE);canvas.drawRect(160,140,320,240,paint);
            fixture.addFrame(image,0);
            paint.setColor(Color.GREEN);canvas.drawRect(0,0,160,100,paint);
            for(int i=1;i<12;i++)fixture.addFrame(image,i*83_333L);
            fixture.finish();image.recycle();
            assertTrue(raw.length()>0);
            int inputFrames=frames(raw);
            captureId.set("video-"+raw.getParentFile().getName());
            developer.cameraVisible(true);
            developer.playbackVisible(true);
            developer.ready(raw);
            Thread.sleep(600);
            assertTrue("Video work must yield to the camera",progress.isEmpty());
            developer.cameraVisible(false);
            Thread.sleep(600);
            assertTrue("Video work must also yield to playback",progress.isEmpty());
            developer.playbackVisible(false);
            assertTrue("Export timed out",complete.await(90,TimeUnit.SECONDS));
            JSObject event=outcome.get();assertEquals(event.toString(),"saved",event.optString("state"));
            item=event.getJSObject("item");
            assertNotNull("Queued video has a first-frame preview",preview.get());
            String dataUrl=preview.get().getString("previewDataUrl");
            assertNotNull(dataUrl);
            byte[] jpeg=Base64.decode(dataUrl.substring(dataUrl.indexOf(',')+1),Base64.DEFAULT);
            Bitmap thumbnail=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length);
            assertEquals(192,thumbnail.getWidth());assertEquals(144,thumbnail.getHeight());
            int thumbnailTop=thumbnail.getPixel(25,20);thumbnail.recycle();
            assertTrue("Use the red first frame, not the green frames after it",Color.red(thumbnailTop)>Color.green(thumbnailTop)+100);
            assertEquals(Integer.valueOf(0),progress.get(0));
            assertEquals(Integer.valueOf(99),progress.get(progress.size()-1));
            for(int i=1;i<progress.size();i++)assertTrue(progress.get(i)>=progress.get(i-1));
            File output=new File(android.net.Uri.parse(item.getString("fileUrl")).getPath());
            assertTrue(output.isFile());assertEquals(inputFrames,frames(output));
            try(MediaMetadataRetriever metadata=new MediaMetadataRetriever()) {
                metadata.setDataSource(output.getAbsolutePath());
                assertEquals("320",metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                assertEquals("240",metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                Bitmap decoded=metadata.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                int top=decoded.getPixel(50,40),bottom=decoded.getPixel(260,190);decoded.recycle();
                assertTrue("Red top-left must stay top-left",Color.red(top)>Color.blue(top)+100);
                assertTrue("Blue bottom-right must stay bottom-right",Color.blue(bottom)>Color.red(bottom)+100);
            }
            assertEquals(grain,item.optBoolean("videoAnimatedGrain"));
            assertTrue(item.optLong("capturedAt")>0);
        } finally {
            developer.close();
            if(item!=null)gallery.delete(item.getString("fileUrl"));
        }
    }
    private static int frames(File file) throws Exception {
        MediaExtractor extractor=new MediaExtractor();
        try {
            extractor.setDataSource(file.getAbsolutePath());
            for(int i=0;i<extractor.getTrackCount();i++)if(extractor.getTrackFormat(i).getString("mime").startsWith("video/")) {extractor.selectTrack(i);break;}
            int frames=0;while(extractor.getSampleTime()>=0){frames++;extractor.advance();}return frames;
        }finally{extractor.release();}
    }
    private static byte[] identity() {
        byte[] lut=new byte[32*32*32*3];
        for(int g=0;g<32;g++)for(int b=0;b<32;b++)for(int r=0;r<32;r++) {
            int i=(g*1024+b*32+r)*3;lut[i]=(byte)Math.round(r*255f/31);lut[i+1]=(byte)Math.round(g*255f/31);lut[i+2]=(byte)Math.round(b*255f/31);
        }
        return lut;
    }
}

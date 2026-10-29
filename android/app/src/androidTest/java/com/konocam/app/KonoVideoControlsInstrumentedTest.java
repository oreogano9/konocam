package com.konocam.app;

import static org.junit.Assert.*;
import android.os.SystemClock;
import android.media.MediaExtractor;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONTokener;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Real WebView gestures, CameraX recording and Media3 export; emulator/debug app only. */
@RunWith(AndroidJUnit4.class)
public class KonoVideoControlsInstrumentedTest {
    private MainActivity activity;
    @Test public void recordPauseResumeStopWithAudio() throws Exception {
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(value->activity=value);
            waitJs("Boolean(window.__konoPerformance?.isShooting())",30000);
            js("window.__videoPrepared=false;window.__konoPerformance.prepare('135 GR').then(()=>window.__videoPrepared=true)");
            waitJs("window.__videoPrepared",10000);
            js("window.__konoPerformance.openQuickSettings()");
            js("document.querySelector('[data-setting=video]').click()");
            waitJs("window.__konoPerformance.videoState().mode",5000);
            js("document.querySelector('#cameraPreviewGalleryButton').setPointerCapture=()=>{}");
            long captureStart=System.currentTimeMillis();
            gesture(true);waitJs("window.__konoPerformance.videoState().active",15000);
            screenshot("video-recording.png");
            SystemClock.sleep(1200);
            assertTrue("Release must not stop recording",new JSONObject(js("window.__konoPerformance.videoState()")).getBoolean("active"));
            gesture(false);waitJs("window.__konoPerformance.videoState().paused",5000);
            long pausedAt=new JSONObject(js("window.__konoPerformance.videoState()")).getLong("durationMs");
            screenshot("video-paused.png");
            SystemClock.sleep(1000);
            assertEquals(pausedAt,new JSONObject(js("window.__konoPerformance.videoState()")).getLong("durationMs"));
            gesture(false);waitJs("!window.__konoPerformance.videoState().paused",5000);
            SystemClock.sleep(1200);
            gesture(true);waitJs("!window.__konoPerformance.videoState().busy",10000);
            waitJs("Boolean(window.__konoPerformance.videoState().item) && window.__konoPerformance.videoState().item.capturedAt>="+captureStart,90000);
            JSONObject state=new JSONObject(js("window.__konoPerformance.videoState()"));
            JSONObject item=state.getJSONObject("item");
            assertEquals(state.toString(),"",state.getString("error"));
            assertTrue(item.optLong("videoDurationMs")>=2000);
            MediaExtractor extractor=new MediaExtractor();
            try {
                extractor.setDataSource(android.net.Uri.parse(item.getString("fileUrl")).getPath());
                boolean video=false,audio=false;
                for(int i=0;i<extractor.getTrackCount();i++) {
                    String mime=extractor.getTrackFormat(i).getString("mime");
                    video|="video/avc".equals(mime);audio|="audio/mp4a-latm".equals(mime);
                }
                assertTrue("H.264 output",video);assertTrue("AAC audio preserved",audio);
            }finally{extractor.release();}
            waitJs("!window.__konoPerformance.videoState().commandPending && !window.__konoPerformance.videoState().exitDisabled",10000);
            js("document.querySelector('.camera-video-controls button').click()");
            waitJs("!window.__konoPerformance.videoState().mode",5000);
        }
    }
    private void screenshot(String name) throws Exception {
        android.graphics.Bitmap image=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        try(java.io.FileOutputStream file=new java.io.FileOutputStream(new java.io.File(activity.getExternalFilesDir(null),name))) {
            assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,file));
        }finally{image.recycle();}
    }
    private void gesture(boolean hold) throws Exception {
        js("document.querySelector('#cameraPreviewGalleryButton').dispatchEvent(new PointerEvent('pointerdown',{pointerId:91,isPrimary:true,button:0,clientX:100,clientY:200,bubbles:true}))");
        SystemClock.sleep(hold?650:70);
        js("document.querySelector('#cameraPreviewGalleryButton').dispatchEvent(new PointerEvent('pointerup',{pointerId:91,isPrimary:true,button:0,clientX:100,clientY:200,bubbles:true}))");
    }
    private void waitJs(String expression,long timeout) throws Exception {
        long deadline=SystemClock.elapsedRealtime()+timeout;
        while(SystemClock.elapsedRealtime()<deadline) {
            if("true".equals(js(expression)))return;
            SystemClock.sleep(100);
        }
        fail("Timed out: "+expression+"; state="+js("window.__konoPerformance?.videoState()"));
    }
    private String js(String expression) throws Exception {
        CountDownLatch complete=new CountDownLatch(1);AtomicReference<String> result=new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->activity.getBridge().getWebView().evaluateJavascript(
            "JSON.stringify(eval("+JSONObject.quote(expression)+"))",value->{result.set(value);complete.countDown();}));
        assertTrue(complete.await(8,TimeUnit.SECONDS));
        Object value=new JSONTokener(result.get()).nextValue();
        return value==JSONObject.NULL?"null":String.valueOf(value);
    }
}

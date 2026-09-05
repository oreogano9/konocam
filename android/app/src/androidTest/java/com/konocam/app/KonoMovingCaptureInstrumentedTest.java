package com.konocam.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class KonoMovingCaptureInstrumentedTest {
    @Test
    public void gifEncoderProducesNormalAndBoomerangFiles() throws Exception {
        List<byte[]> frames = new ArrayList<>();
        frames.add(jpeg(Color.RED));
        frames.add(jpeg(Color.GREEN));
        frames.add(jpeg(Color.BLUE));

        byte[] normal = KonoMovingCapture.encodeGif(frames, 8, false);
        byte[] boomerang = KonoMovingCapture.encodeGif(frames, 8, true);

        assertEquals("GIF8", new String(normal, 0, 4, StandardCharsets.US_ASCII));
        assertEquals("GIF8", new String(boomerang, 0, 4, StandardCharsets.US_ASCII));
        assertTrue(boomerang.length > normal.length);
    }

    @Test
    public void videoEncoderProducesReadableBoundedMp4() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File output = new File(context.getCacheDir(), "instrumented-filtered-video.mp4");
        if (output.exists()) assertTrue(output.delete());
        KonoMovingCapture.FilteredVideoEncoder encoder = new KonoMovingCapture.FilteredVideoEncoder(output, 320, 240, 8);
        for (int index = 0; index < 6; index++) {
            Bitmap frame = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888);
            frame.eraseColor(index % 2 == 0 ? Color.rgb(220, 70, 40) : Color.rgb(30, 120, 210));
            encoder.addFrame(frame, index * 125_000L);
            frame.recycle();
        }
        encoder.finish();
        assertTrue(output.isFile());
        assertTrue(output.length() > 0);

        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(output.getAbsolutePath());
            assertEquals("320", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            assertEquals("240", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
        } finally {
            retriever.release();
            output.delete();
        }
    }

    private static byte[] jpeg(int color) {
        Bitmap bitmap = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output));
        bitmap.recycle();
        return output.toByteArray();
    }
}

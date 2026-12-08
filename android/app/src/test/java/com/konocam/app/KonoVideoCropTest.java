package com.konocam.app;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class KonoVideoCropTest {
    @Test public void quickVideoFitsTheCropInsideTheRecording() {
        assertEquals(new KonoVideoDeveloper.FrameSize(1440, 1080), KonoVideoDeveloper.cropSize(1920, 1080, 4.0 / 3));
        assertEquals(new KonoVideoDeveloper.FrameSize(1080, 1080), KonoVideoDeveloper.cropSize(1440, 1080, 1));
        assertEquals(new KonoVideoDeveloper.FrameSize(1440, 960), KonoVideoDeveloper.cropSize(1440, 1080, 1.5));
        assertEquals(new KonoVideoDeveloper.FrameSize(1920, 804), KonoVideoDeveloper.cropSize(1920, 1080, 2.39));
        assertEquals(new KonoVideoDeveloper.FrameSize(804, 1920), KonoVideoDeveloper.cropSize(1080, 1920, 2.39));
    }

    @Test public void classicVideoAndOldJobsKeepTheirDimensions() {
        assertEquals(new KonoVideoDeveloper.FrameSize(1080, 1920), KonoVideoDeveloper.cropSize(1080, 1920, 0));
        assertEquals(new KonoVideoDeveloper.FrameSize(1920, 1080), KonoVideoDeveloper.cropSize(1920, 1080, Double.NaN));
    }
}

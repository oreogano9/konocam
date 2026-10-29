package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class KonoSdPhotosTest {
    @Test public void supportedCardPhotosExcludeOtherFiles() {
        assertTrue(KonoSdPhotos.raw("DSC00123.ARW"));
        assertTrue(KonoSdPhotos.raw("camera.dng"));
        assertTrue(KonoSdPhotos.jpeg("DSC00123.JPG"));
        assertTrue(KonoSdPhotos.jpeg("image.jpeg"));
        for(String name:new String[]{"video.mp4","animation.gif","DSC.JPG.exe","notes.txt","jpeg"}) {
            assertFalse(KonoSdPhotos.raw(name));assertFalse(KonoSdPhotos.jpeg(name));
        }
    }
}

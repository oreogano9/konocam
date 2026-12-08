package com.konocam.app;

import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;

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
    @Test public void supportsOtherCamerasAndPngButNotVideos() {
        assertTrue(KonoSdPhotos.supported("DSC001.ARW"));
        assertTrue(KonoSdPhotos.supported("other-camera.NEF"));
        assertTrue(KonoSdPhotos.supported("scan.PNG"));
        assertTrue(KonoSdPhotos.supported("photo.JPEG"));
        assertFalse(KonoSdPhotos.supported("clip.MP4"));
        assertFalse(KonoSdPhotos.supported("photo.jpg.exe"));
    }
    @Test public void identityUsesOriginalBytesNotFilenameOrDecodedPixels() throws Exception {
        byte[] source="abc".getBytes(StandardCharsets.UTF_8);
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",KonoSdPhotos.contentHash(source));
        assertEquals(KonoSdPhotos.contentHash(source),KonoSdPhotos.contentHash(source.clone()));
        assertNotEquals(KonoSdPhotos.contentHash(source),KonoSdPhotos.contentHash("abd".getBytes(StandardCharsets.UTF_8)));
    }
    @Test public void formatChoiceFiltersBeforePagingAndRawPreviewWork() {
        assertTrue(KonoSdPhotos.matchesKind("DSC.JPG","jpeg"));
        assertTrue(KonoSdPhotos.matchesKind("scan.PNG","jpeg"));
        assertFalse(KonoSdPhotos.matchesKind("DSC.ARW","jpeg"));
        assertTrue(KonoSdPhotos.matchesKind("DSC.ARW","raw"));
        assertFalse(KonoSdPhotos.matchesKind("DSC.JPG","raw"));
        assertFalse(KonoSdPhotos.matchesKind("scan.PNG","raw"));
        assertTrue(KonoSdPhotos.matchesKind("DSC.ARW","all"));
        assertTrue(KonoSdPhotos.matchesKind("DSC.JPG","all"));
        assertFalse(KonoSdPhotos.matchesKind("video.mp4","all"));
        assertFalse(KonoSdPhotos.matchesKind("DSC.JPG","unknown"));
    }
    @Test public void cardDatesAreNewestFirstWithStableMissingDateFallback() {
        assertTrue(KonoSdPhotos.compareCardDate(200,"old-name",100,"new-name")<0);
        assertTrue(KonoSdPhotos.compareCardDate(0,"a",100,"z")>0);
        assertTrue(KonoSdPhotos.compareCardDate(-1,"a",0,"b")<0);
        assertTrue(KonoSdPhotos.compareCardDate(100,"a",100,"b")<0);
        assertEquals(0,KonoSdPhotos.compareCardDate(100,"same",100,"same"));
    }
    @Test public void sortingBeforePagingPutsNewestPhotosOnTheFirstPage() {
        java.util.List<Long> dates=new java.util.ArrayList<>();
        for(long i=1;i<=205;i++)dates.add(i);
        dates.sort((a,b)->KonoSdPhotos.compareCardDate(a,"",b,""));
        assertEquals(Long.valueOf(205),dates.get(0));
        assertEquals(Long.valueOf(106),dates.get(99));
        assertEquals(Long.valueOf(105),dates.get(100));
        assertEquals(Long.valueOf(1),dates.get(204));
    }
}

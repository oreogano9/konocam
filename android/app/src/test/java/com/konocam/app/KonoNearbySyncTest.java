package com.konocam.app;

import static org.junit.Assert.*;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import javax.crypto.AEADBadTagException;

public class KonoNearbySyncTest {
    @Test public void nearbySyncOnlyIncludesLastSevenDays() {
        long now=System.currentTimeMillis(),week=java.util.concurrent.TimeUnit.DAYS.toMillis(7);
        assertTrue(KonoNearbySync.recentPhoto(now-week,now));
        assertTrue(KonoNearbySync.recentPhoto(now,now));
        assertFalse(KonoNearbySync.recentPhoto(now-week-1,now));
        assertFalse(KonoNearbySync.recentPhoto(0,now));
    }
    @Test public void contentRevisionDoesNotDependOnMetadataOrMapInsertionOrder() throws Exception {
        java.util.Map<String,String> first=new java.util.LinkedHashMap<>(),second=new java.util.LinkedHashMap<>();
        first.put("fileUrl","processed");first.put("originalFileUrl","original");
        second.put("originalFileUrl","original");second.put("fileUrl","processed");
        String revision=KonoNearbySync.contentRevision("id",100,100,200,first);
        assertEquals(revision,KonoNearbySync.contentRevision("id",100,100,200,second));
        assertNotEquals(revision,KonoNearbySync.contentRevision("id",100,100,201,second));
        second.put("fileUrl","edited");
        assertNotEquals(revision,KonoNearbySync.contentRevision("id",100,100,200,second));
    }
    @Test public void cloudAndNearbyCannotDownloadTheSamePhotoConcurrently() {
        Object nearby=new Object(),cloud=new Object();String id="test-transfer";
        try {
            assertTrue(KonoGalleryStore.claimSyncTransfer(id,nearby));
            assertTrue(KonoGalleryStore.claimSyncTransfer(id,nearby));
            assertFalse(KonoGalleryStore.claimSyncTransfer(id,cloud));
            KonoGalleryStore.releaseSyncTransfer(id,cloud);
            assertFalse(KonoGalleryStore.claimSyncTransfer(id,cloud));
            KonoGalleryStore.releaseSyncTransfers(nearby);
            assertTrue(KonoGalleryStore.claimSyncTransfer(id,cloud));
        }finally{KonoGalleryStore.releaseSyncTransfers(nearby);KonoGalleryStore.releaseSyncTransfers(cloud);}
    }
    @Test public void cachedAssetsAreReusedUntilTheFileChanges() throws Exception {
        java.io.File file=java.io.File.createTempFile("nearby-cache",".jpg");
        try {
            KonoNearbySync.CachedAsset cached=new KonoNearbySync.CachedAsset(file,null);
            assertTrue(cached.matches(file));
            KonoNearbySync.CachedAsset restored=new KonoNearbySync.CachedAsset(cached.size,cached.modified,null);
            assertTrue(restored.matches(file));
            try(java.io.FileOutputStream out=new java.io.FileOutputStream(file)){out.write(new byte[]{1,2});}
            assertFalse(cached.matches(file));
            cached=new KonoNearbySync.CachedAsset(file,null);
            assertTrue(cached.matches(file));
            assertTrue(file.setLastModified(file.lastModified()+2000));
            assertFalse(cached.matches(file));
        } finally {file.delete();}
    }
    @Test public void hotspotGatewayRemainsAvailableWhenSavedHostIsStaleOrMissing() {
        assertEquals(java.util.Arrays.asList("192.168.1.117","10.23.78.181"),KonoNearbySync.hostCandidates("192.168.1.117","10.23.78.181"));
        assertEquals(java.util.Arrays.asList("10.23.78.181"),KonoNearbySync.hostCandidates("","10.23.78.181"));
        assertEquals(java.util.Arrays.asList("10.23.78.181"),KonoNearbySync.hostCandidates("10.23.78.181","10.23.78.181"));
        assertTrue(KonoNearbySync.hostCandidates("","").isEmpty());
    }
    @Test public void encryptedFramesRoundTripAndUseFreshNonces() throws Exception {
        byte[] key=new byte[32],plain="photo chunk and metadata".getBytes(StandardCharsets.UTF_8);
        byte[] first=KonoNearbySync.seal(key,plain),second=KonoNearbySync.seal(key,plain);
        assertArrayEquals(plain,KonoNearbySync.open(key,first));
        assertFalse(java.util.Arrays.equals(first,second));
    }
    @Test public void largerTransferChunksRemainLossless() throws Exception {
        byte[] key=new byte[32],plain=new byte[1024*1024];new java.util.Random(1).nextBytes(plain);
        assertArrayEquals(plain,KonoNearbySync.open(key,KonoNearbySync.seal(key,plain)));
    }
    @Test public void wrongCredentialsCannotReadFrames() throws Exception {
        byte[] key=new byte[32],wrong=new byte[32];wrong[0]=1;
        byte[] packet=KonoNearbySync.seal(key,new byte[]{1,2,3});
        try{KonoNearbySync.open(wrong,packet);fail("Wrong key accepted");}catch(AEADBadTagException expected){}
    }
    @Test public void corruptedOrMalformedFramesAreRejected() throws Exception {
        byte[] key=new byte[32],packet=KonoNearbySync.seal(key,new byte[]{1,2,3});packet[packet.length-1]^=1;
        try{KonoNearbySync.open(key,packet);fail("Corruption accepted");}catch(AEADBadTagException expected){}
        try{KonoNearbySync.open(key,new byte[5]);fail("Short frame accepted");}catch(java.io.IOException expected){}
        try{KonoNearbySync.seal(key,new byte[8*1024*1024]);fail("Oversized frame accepted");}catch(java.io.IOException expected){}
    }
    @Test public void editsConvergeRegardlessOfArrivalOrder() {
        assertTrue(KonoNearbySync.newer(200,"a",100,"z"));
        assertFalse(KonoNearbySync.newer(100,"z",200,"a"));
        assertTrue(KonoNearbySync.newer(200,"b",200,"a"));
        assertFalse(KonoNearbySync.newer(200,"a",200,"b"));
        assertFalse(KonoNearbySync.newer(200,"b",200,"b"));
    }
}

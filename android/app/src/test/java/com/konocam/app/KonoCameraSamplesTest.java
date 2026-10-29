package com.konocam.app;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class KonoCameraSamplesTest {
    @Test public void hashesAreCanonicalAndStrict() throws Exception {
        assertEquals("a".repeat(64), KonoCameraSamples.requireHash("A".repeat(64)));
        for (String invalid : new String[] { "../source", "a".repeat(63), "g".repeat(64), "a".repeat(64) + "\n", "" }) {
            assertThrows(IOException.class, () -> KonoCameraSamples.requireHash(invalid));
        }
        assertThrows(IOException.class, () -> KonoCameraSamples.requireHash(null));
    }

    @Test public void sha256MatchesKnownVector() throws Exception {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            KonoCameraSamples.hash("abc".getBytes(StandardCharsets.UTF_8)));
    }

    @Test public void emptyAndOversizeBytesAreRejected() {
        assertThrows(IOException.class, () -> KonoCameraSamples.requireBytes(null, 2));
        assertThrows(IOException.class, () -> KonoCameraSamples.requireBytes(new byte[0], 2));
        assertThrows(IOException.class, () -> KonoCameraSamples.requireBytes(new byte[3], 2));
    }

    @Test public void scopeRejectsTraversalAndSymlinkEscape() throws Exception {
        File root = Files.createTempDirectory("camera-samples-test").toFile();
        File outside = Files.createTempDirectory("camera-samples-outside").toFile();
        try {
            assertThrows(IOException.class, () -> KonoCameraSamples.scoped(root, "../outside.jpg"));
            Files.createSymbolicLink(new File(root, "escape").toPath(), outside.toPath());
            assertThrows(IOException.class, () -> KonoCameraSamples.scoped(root, "escape/source.jpg"));
            assertEquals(new File(root, "safe.jpg"), KonoCameraSamples.scoped(root, "safe.jpg"));
        } finally {
            Files.deleteIfExists(new File(root, "escape").toPath());
            Files.deleteIfExists(root.toPath());
            Files.deleteIfExists(outside.toPath());
        }
    }

    @Test public void fileIntegrityAndBoundedReadsDetectCorruption() throws Exception {
        File file = File.createTempFile("camera-sample", ".img");
        try {
            byte[] original = { 1, 2, 3, 4 };
            Files.write(file.toPath(), original);
            String hash = KonoCameraSamples.hash(original);
            assertTrue(KonoCameraSamples.verified(file, hash, 4, 4));
            assertFalse(KonoCameraSamples.verified(file, hash, 3, 4));
            assertFalse(KonoCameraSamples.verified(file, hash, 4, 3));
            assertThrows(IOException.class, () -> KonoCameraSamples.readBounded(file, 3));
            assertArrayEquals(original, KonoCameraSamples.readBounded(file, 4));
            Files.write(file.toPath(), new byte[] { 1, 2, 3, 5 });
            assertFalse(KonoCameraSamples.verified(file, hash, 4, 4));
        } finally { file.delete(); }
    }

    @Test public void settingsAllowlistAcceptsOnlyCameraRatingAndSampleKeys() {
        assertTrue(KonoCloudSyncManager.isSyncedSetting("kono-camera-rating:camera-4"));
        assertTrue(KonoCloudSyncManager.isSyncedSetting("kono-camera-sample:camera-spk-pro-400h"));
        assertFalse(KonoCloudSyncManager.isSyncedSetting("kono-camera-rating:camera-../secret"));
        assertTrue(KonoCloudSyncManager.isSyncedSetting("kono-camera-sample:spk-pro-400h"));
        assertFalse(KonoCloudSyncManager.isSyncedSetting("kono-camera-sample:"));
        assertFalse(KonoCloudSyncManager.isSyncedSetting("kono-camera-sample:camera-" + "a".repeat(80)));
        assertFalse(KonoCloudSyncManager.isSyncedSetting("kono-camera-rating:camera-4\n"));
    }
}

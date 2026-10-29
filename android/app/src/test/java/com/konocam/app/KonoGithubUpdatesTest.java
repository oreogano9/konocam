package com.konocam.app;

import org.junit.Test;
import java.net.URL;
import static org.junit.Assert.*;

public class KonoGithubUpdatesTest {
    @Test public void supportsExplicitChannelsOnly() {
        assertEquals("stable", KonoGithubUpdates.channel("stable"));
        assertEquals("beta", KonoGithubUpdates.channel("beta"));
        try { KonoGithubUpdates.channel("../main"); fail("Unsafe channel accepted"); }
        catch (IllegalArgumentException expected) {}
    }
    @Test public void confinesDownloadsToGithubHttps() throws Exception {
        assertTrue(KonoGithubUpdates.allowedUrl(new URL("https://github.com/oreogano9/kono-updates/releases/download/stable/latest.json")));
        assertTrue(KonoGithubUpdates.allowedUrl(new URL("https://release-assets.githubusercontent.com/asset?signature=test")));
        assertFalse(KonoGithubUpdates.allowedUrl(new URL("http://github.com/asset")));
        assertFalse(KonoGithubUpdates.allowedUrl(new URL("https://github.com.evil.example/asset")));
        assertFalse(KonoGithubUpdates.allowedUrl(new URL("https://github.com:8443/asset")));
        assertFalse(KonoGithubUpdates.allowedUrl(new URL("https://user@github.com/asset")));
    }
}

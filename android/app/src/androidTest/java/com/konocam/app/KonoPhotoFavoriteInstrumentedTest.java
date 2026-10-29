package com.konocam.app;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.getcapacitor.JSObject;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class KonoPhotoFavoriteInstrumentedTest {
    private static final String A = "00000000-0000-0000-0000-000000000001";
    private static final String B = "00000000-0000-0000-0000-000000000002";
    private File root;
    private Context context;
    private KonoGalleryStore store;
    private Object previousStore;
    private Field liveStore;
    private String preferencesPrefix;

    @Before public void setUp() throws Exception {
        Context base = InstrumentationRegistry.getInstrumentation().getTargetContext();
        root = Files.createTempDirectory(base.getCacheDir().toPath(), "favorite-test-").toFile();
        preferencesPrefix = "favorite-test-" + UUID.randomUUID();
        context = new ContextWrapper(base) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getFilesDir() { return root; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences(preferencesPrefix + name, mode);
            }
        };
        liveStore = KonoGalleryStore.class.getDeclaredField("liveStore");
        liveStore.setAccessible(true);
        previousStore = liveStore.get(null);
        store = new KonoGalleryStore(context);
    }

    @After public void tearDown() throws Exception {
        if (liveStore != null) liveStore.set(null, previousStore);
        if (context != null) context.deleteSharedPreferences(preferencesPrefix + "kono-cloud-sync");
        if (root != null) try (java.util.stream.Stream<java.nio.file.Path> files = Files.walk(root.toPath())) {
            for (java.nio.file.Path file : files.sorted(Comparator.reverseOrder()).collect(java.util.stream.Collectors.toList())) Files.delete(file);
        }
    }

    private JSObject photo() throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes);
        bitmap.recycle();
        JSObject item = store.write(bytes.toByteArray(), bytes.toByteArray(), "test.png", "Test", null);
        item.put("createdAt", Math.max(System.currentTimeMillis(), KonoSharedGalleryPolicy.START_MS + 1000));
        Files.write(metadata(item).toPath(), item.toString().getBytes(StandardCharsets.UTF_8));
        return item;
    }

    private File metadata(JSObject item) throws Exception {
        return new File(new File(root, "NativeGallery"), item.getString("id") + ".json");
    }

    private JSONObject record(boolean favorite, long revision, String owner) throws Exception {
        return new JSONObject().put("favorite", favorite).put("favoriteUpdatedAt", revision).put("favoriteDeviceId", owner);
    }

    @Test public void stalePhotoImportPreservesFavoriteAfterRestart() throws Exception {
        JSObject photo = photo();
        JSObject favorite = store.setFavorite(photo.getString("fileUrl"), true);
        long revision = favorite.getLong("favoriteUpdatedAt");
        store = new KonoGalleryStore(context);
        JSObject stale = new JSObject(photo.toString());
        stale.put("favorite", false).put("favoriteUpdatedAt", 1).put("favoriteDeviceId", B);
        assertTrue(store.importCloudRecord(stale));
        JSONObject saved = new JSONObject(new String(Files.readAllBytes(metadata(photo).toPath()), StandardCharsets.UTF_8));
        assertTrue(saved.getBoolean("favorite"));
        assertEquals(revision, saved.getLong("favoriteUpdatedAt"));
    }

    @Test public void remoteUnfavoriteSurvivesLaterStaleImageUpload() throws Exception {
        JSObject photo = photo();
        JSObject favorite = store.setFavorite(photo.getString("fileUrl"), true);
        long revision = favorite.getLong("favoriteUpdatedAt") + 1;
        assertTrue(store.mergeFavorites(new JSONObject().put(photo.getString("id"), record(false, revision, B))));
        assertTrue(store.importCloudRecord(favorite));
        JSONObject saved = new JSONObject(new String(Files.readAllBytes(metadata(photo).toPath()), StandardCharsets.UTF_8));
        assertFalse(saved.getBoolean("favorite"));
        assertEquals(B, saved.getString("favoriteDeviceId"));
    }

    @Test public void bothDeviceArrivalOrdersConvergeAndMalformedEntriesAreIgnored() throws Exception {
        JSONObject first = new JSONObject();
        JSONObject second = new JSONObject();
        KonoGalleryStore.mergeFavorite(first, A, record(true, 100, A));
        KonoGalleryStore.mergeFavorite(first, A, record(false, 100, B));
        KonoGalleryStore.mergeFavorite(second, A, record(false, 100, B));
        assertFalse(KonoGalleryStore.mergeFavorite(second, A, record(true, 100, A)));
        assertEquals(first.toString(), second.toString());
        assertFalse(first.getJSONObject(A).getBoolean("favorite"));
        assertFalse(KonoGalleryStore.mergeFavorite(first, "../photo", record(true, 200, B)));
        assertFalse(KonoGalleryStore.mergeFavorite(first, A, record(true, 200, "../owner")));
        JSONObject fractional = record(true, 200, A).put("favoriteUpdatedAt", 200.5);
        assertFalse(KonoGalleryStore.mergeFavorite(first, A, fractional));
    }
}

package com.konocam.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.getcapacitor.JSObject;

import org.json.JSONObject;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.util.TreeMap;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

final class KonoCloudSyncManager {
    static boolean validTransparentAsset(String root,String key,String hash) {
        return key.isBlank()?hash.isBlank():key.equals(root+"transparent.png") && hash.matches("[a-fA-F0-9]{64}");
    }
    static final String MODE_CAMERA = "camera";
    static final String MODE_GALLERY = "gallery";
    static final String MODE_BACKGROUND = "background";

    static final String PREFS = "kono-cloud-sync";
    private static final String UNIQUE_WORK = "kono-cloud-photo-sync";
    private static final String KEY_ALIAS = "kono-cloud-s3-secret";
    private static final String QUEUE_DIR = "CloudUploadQueue";
    private static final String RECEIPT_DIR = "CloudUploadReceipts";
    private static final String DELETED_DIR = "CloudDeletedPhotos";
    private static final String GALLERY_DIR = "NativeGallery";
    private static final String DEFAULT_BUCKET = "konrad-photo-portfolio-082237395700-eu-west-3-an";
    private static final String DEFAULT_REGION = "eu-west-3";
    private static final String DEFAULT_PREFIX = "albums/KONO CAM/";
    // Midnight 3 October 2026 in Europe/Rome; never slide this on app restart.
    static final long SHARED_START_MS = KonoSharedGalleryPolicy.START_MS;
    private static final String DELETE_QUEUE_DIR = "CloudDeleteQueue";

    private final Context context;
    private final SharedPreferences preferences;
    private final File queueDirectory;
    private final long installedVersionCode;
    private SharedPreferences.OnSharedPreferenceChangeListener stateListener;

    void setStateListener(Runnable callback) {
        if (stateListener != null) preferences.unregisterOnSharedPreferenceChangeListener(stateListener);
        stateListener = callback == null ? null : (prefs, key) -> callback.run();
        if (stateListener != null) preferences.registerOnSharedPreferenceChangeListener(stateListener);
    }

    boolean isUploadActive() {
        return preferences.getBoolean("enabled", false)
            && isAllowedMode(currentMode(), preferences)
            && preferences.getBoolean("uploadActive", false);
    }

    KonoCloudSyncManager(Context context) throws IOException {
        this.context = context.getApplicationContext();
        preferences = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!preferences.contains("syncedPhotosExportSince")) {
            preferences.edit().putLong("syncedPhotosExportSince", System.currentTimeMillis() - 2L * 24 * 60 * 60 * 1000).apply();
        }
        try {
            installedVersionCode = this.context.getPackageManager()
                .getPackageInfo(this.context.getPackageName(), 0).getLongVersionCode();
        } catch (PackageManager.NameNotFoundException error) {
            throw new IOException("Cannot determine installed app version", error);
        }
        queueDirectory = new File(this.context.getFilesDir(), QUEUE_DIR);
        if (!queueDirectory.exists() && !queueDirectory.mkdirs()) throw new IOException("Unable to create cloud upload queue");
        preferences.edit().putString("mode", MODE_CAMERA).putBoolean("uploadActive", false).apply();
        if (preferences.getLong("updateVersionCode", 0) <= installedVersionCode) {
            preferences.edit().putLong("updateVersionCode", 0).putString("updateVersion", "").putString("updateError", "").apply();
        }
    }

    JSObject configure(JSObject payload) throws Exception {
        String bucket = clean(payload.optString("bucket", preferences.getString("bucket", DEFAULT_BUCKET)));
        String region = clean(payload.optString("region", preferences.getString("region", DEFAULT_REGION)));
        String prefix = cleanPrefix(payload.optString("prefix", preferences.getString("prefix", DEFAULT_PREFIX)));
        String accessKey = clean(payload.optString("accessKey", preferences.getString("accessKey", "")));
        String sessionToken = payload.optString("sessionToken", "");
        String secret = payload.optString("secretKey", "");
        boolean enabled = payload.optBoolean("enabled", false);
        SharedPreferences.Editor edit = preferences.edit()
            .putBoolean("enabled", enabled)
            .putBoolean("allowCameraSync", payload.optBoolean("allowCameraSync", true))
            .putString("bucket", bucket)
            .putString("region", region)
            .putString("prefix", prefix)
            .putString("accessKey", accessKey);
        if (!secret.isBlank()) edit.putString("secret", encryptSecret(secret));
        if (!sessionToken.isBlank()) edit.putString("sessionToken", encryptSecret(sessionToken));
        edit.apply();
        if (enabled && isAllowedMode(currentMode(), preferences)) schedule();
        if (!enabled || !isAllowedMode(currentMode(), preferences)) { S3Client.cancelConnections(); WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK); }
        return status();
    }

    static byte[] nearbyKey(Context context, String code) throws Exception {
        SharedPreferences prefs=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        String secret=decryptSecret(prefs.getString("secret",""));
        String access=prefs.getString("accessKey","");
        if(secret.isBlank() || access.isBlank())throw new IOException("Save matching AWS credentials on both phones before nearby pairing");
        javax.crypto.Mac mac=javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        return mac.doFinal(("KONO-Nearby-v1|"+prefs.getString("bucket",DEFAULT_BUCKET)+"|"+prefs.getString("prefix",DEFAULT_PREFIX)+"|"+access+"|"+code).getBytes(StandardCharsets.UTF_8));
    }

    JSObject status() {
        String mode = currentMode();
        if (preferences.getBoolean("enabled", false) && isAllowedMode(mode, preferences)
            && !preferences.getBoolean("uploadActive", false)
            && System.currentTimeMillis() - preferences.getLong("lastSyncAttempt", 0) > 30_000) schedule();
        int queued = queueCount();
        boolean uploading = preferences.getBoolean("uploadActive", false) && isAllowedMode(mode, preferences) && queued > 0;
        return new JSObject()
            .put("enabled", preferences.getBoolean("enabled", false))
            .put("configured", configured())
            .put("allowCameraSync", preferences.getBoolean("allowCameraSync", true))
            .put("updateProgress", preferences.getString("updateProgress", ""))
            .put("updateReady", isUpdateReady())
            .put("sharedSince", SHARED_START_MS)
            .put("galleryRevision", preferences.getLong("galleryRevision", 0))
            .put("syncPhase", preferences.getString("syncPhase", ""))
            .put("updateVersion", preferences.getString("updateVersion", ""))
            .put("installedVersionCode", installedVersionCode)
            .put("updateVersionCode", KonoCloudUpdatePolicy.availableVersion(preferences.getLong("updateVersionCode", 0), installedVersionCode))
            .put("updateError", preferences.getString("updateError", ""))
            .put("bucket", preferences.getString("bucket", DEFAULT_BUCKET))
            .put("region", preferences.getString("region", DEFAULT_REGION))
            .put("prefix", preferences.getString("prefix", DEFAULT_PREFIX))
            .put("accessKey", preferences.getString("accessKey", ""))
            .put("hasSecret", !preferences.getString("secret", "").isBlank())
            .put("hasSessionToken", !preferences.getString("sessionToken", "").isBlank())
            .put("mode", mode)
            .put("queued", queued)
            .put("uploading", uploading)
            .put("uploadTotal", preferences.getInt("uploadTotal", 0))
            .put("uploadCompleted", preferences.getInt("uploadCompleted", 0))
            .put("lastSuccessAt", preferences.getLong("lastSuccessAt", 0))
            .put("lastError", preferences.getString("lastError", ""));
    }

    void setMode(String mode) {
        String safeMode = MODE_BACKGROUND.equals(mode) ? MODE_BACKGROUND : MODE_GALLERY.equals(mode) ? mode : MODE_CAMERA;
        preferences.edit().putString("mode", safeMode).apply();
        if (isAllowedMode(safeMode, preferences) && preferences.getBoolean("enabled", false)) {
            schedule();
        } else {
            S3Client.cancelConnections();
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK);
        }
    }

    private boolean isUpdateReady() {
        try {
            JSONObject release = new JSONObject(preferences.getString("preparedRelease", "{}"));
            File file = new File(context.getCacheDir(), "kono-latest.apk");
            return release.optLong("versionCode") > installedVersionCode
                && release.optLong("versionCode") == preferences.getLong("updateVersionCode", 0)
                && file.isFile() && file.length() == release.optLong("size");
        } catch (Exception ignored) { return false; }
    }

    void enqueue(JSObject item) {
        if (item == null || !"photo".equals(item.optString("mediaType", "photo"))) return;
        if (!eligible(item) || item.optBoolean("processing", false)) return;
        String id = clean(item.optString("id", ""));
        if (id.isBlank()) return;
        if (deletionMarker(context, id).exists()) return;
        File queueFile = new File(queueDirectory, id + ".json");
        try {
            synchronized (KonoCloudSyncManager.class) {
            File receipt = new File(new File(context.getFilesDir(), RECEIPT_DIR), id + ".json");
            if (receipt.exists() && !receipt.delete()) throw new IOException("Unable to invalidate cloud upload receipt");
            JSONObject queuedItem = new JSONObject(item.toString());
            queuedItem.put("uploadRevision", UUID.randomUUID().toString());
            writeAtomic(queueFile, queuedItem.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            if (preferences.getBoolean("enabled", false) && isAllowedMode(currentMode(), preferences)) schedule();
        } catch (Exception error) {
            preferences.edit().putString("lastError", "Queue: " + error.getMessage()).apply();
        }
    }

    private boolean configured() {
        return !preferences.getString("bucket", "").isBlank()
            && !preferences.getString("region", "").isBlank()
            && !preferences.getString("accessKey", "").isBlank()
            && !preferences.getString("secret", "").isBlank();
    }

    static synchronized String deviceId(Context context) throws IOException {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String id = prefs.getString("deviceId", "");
        if (KonoPhotoFavoritePolicy.validId(id)) return id;
        id = UUID.randomUUID().toString();
        if (!prefs.edit().putString("deviceId", id).commit()) throw new IOException("Unable to persist cloud device identity");
        return id;
    }

    static String favoriteDeviceId(Context context) throws IOException {
        String androidId = android.provider.Settings.Secure.getString(context.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
        // Restoring preferences on a second phone must not clone its snapshot writer identity.
        return androidId == null || androidId.isBlank() ? deviceId(context)
            : KonoPhotoFavoritePolicy.deviceId(context.getPackageName(), androidId);
    }

    void scheduleFavoriteSync() {
        if (preferences.getBoolean("enabled", false) && isAllowedMode(currentMode(), preferences)) schedule();
    }

    private String currentMode() {
        return preferences.getString("mode", MODE_CAMERA);
    }

    static boolean eligible(JSONObject item) {
        return KonoSharedGalleryPolicy.eligible(item.optLong("createdAt", 0), item.optString("mediaType", "photo"));
    }

    void queueDeletion(String fileUrl) throws Exception {
        File gallery = new File(context.getFilesDir(), GALLERY_DIR);
        File[] files = gallery.listFiles((dir, name) -> name.endsWith(".json"));
        if (files == null) return;
        for (File file : files) {
            JSONObject item = new JSONObject(new String(readAll(file), StandardCharsets.UTF_8));
            if (!fileUrl.equals(item.optString("fileUrl")) || !eligible(item)) continue;
            String id = item.getString("id");
            JSONObject marker = new JSONObject().put("id", id).put("createdAt", item.getLong("createdAt"))
                .put("deletedAt", System.currentTimeMillis());
            synchronized (KonoCloudSyncManager.class) {
                writeAtomic(new File(new File(context.getFilesDir(), DELETE_QUEUE_DIR), id + ".json"), marker.toString().getBytes(StandardCharsets.UTF_8));
                writeAtomic(deletionMarker(context, id), marker.toString().getBytes(StandardCharsets.UTF_8));
                new File(queueDirectory, id + ".json").delete();
            }
            if (preferences.getBoolean("enabled", false) && isAllowedMode(currentMode(), preferences)) schedule();
            return;
        }
    }

    File prepareLatestUpdate() throws Exception {
        JSONObject release = new JSONObject(preferences.getString("preparedRelease", "{}"));
        File output = new File(context.getCacheDir(), "kono-latest.apk");
        verifyUpdate(context, output, release);
        return output;
    }

    static void verifyUpdate(Context context, File output, JSONObject release) throws Exception {
        if (!output.isFile() || !sha256Hex(output).equalsIgnoreCase(release.getString("sha256"))) throw new IOException("Update is not downloaded and verified yet");
        PackageManager pm = context.getPackageManager();
        PackageInfo installed = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo update = pm.getPackageArchiveInfo(output.getAbsolutePath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (update == null || !context.getPackageName().equals(update.packageName)
            || update.getLongVersionCode() <= installed.getLongVersionCode()
            || update.getLongVersionCode() != release.getLong("versionCode")
            || update.signingInfo == null || installed.signingInfo == null
            || !Arrays.equals(update.signingInfo.getApkContentsSigners(), installed.signingInfo.getApkContentsSigners())) {
            output.delete();
            throw new IOException("Update package/version/signing certificate verification failed");
        }
    }

    private int queueCount() {
        File[] files = queueDirectory.listFiles((directory, name) -> name.endsWith(".json"));
        return files == null ? 0 : files.length;
    }

    private void schedule() {
        if (!configured()) return;
        Constraints constraints = new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(CloudUploadWorker.class)
            .setConstraints(constraints)
            .setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR, 10, java.util.concurrent.TimeUnit.SECONDS)
            .build();
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK, ExistingWorkPolicy.KEEP, request);
    }

    private String encryptSecret(String value) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey key;
        if (store.containsAlias(KEY_ALIAS)) {
            key = ((KeyStore.SecretKeyEntry)store.getEntry(KEY_ALIAS, null)).getSecretKey();
        } else {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            key = generator.generateKey();
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        byte[] packed = new byte[1 + cipher.getIV().length + encrypted.length];
        packed[0] = (byte)cipher.getIV().length;
        System.arraycopy(cipher.getIV(), 0, packed, 1, cipher.getIV().length);
        System.arraycopy(encrypted, 0, packed, 1 + cipher.getIV().length, encrypted.length);
        return Base64.encodeToString(packed, Base64.NO_WRAP);
    }

    private static String decryptSecret(String encoded) throws Exception {
        byte[] packed = Base64.decode(encoded, Base64.NO_WRAP);
        int ivLength = packed[0] & 0xff;
        byte[] iv = Arrays.copyOfRange(packed, 1, 1 + ivLength);
        byte[] encrypted = Arrays.copyOfRange(packed, 1 + ivLength, packed.length);
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey key = ((KeyStore.SecretKeyEntry)store.getEntry(KEY_ALIAS, null)).getSecretKey();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    }

    private static boolean isAllowedMode(String mode, SharedPreferences prefs) {
        return KonoCloudUpdatePolicy.allowTransfers(mode, prefs.getBoolean("allowCameraSync", true));
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }

    private static String cleanPrefix(String value) {
        String prefix = clean(value);
        while (prefix.startsWith("/")) prefix = prefix.substring(1);
        return prefix.isEmpty() || prefix.endsWith("/") ? prefix : prefix + "/";
    }

    private static void writeAtomic(File file, byte[] data) throws Exception {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("Unable to create " + parent.getName());
        File temporary = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(data);
            output.getFD().sync();
        }
        if (file.exists() && !file.delete()) throw new IOException("Unable to replace " + file.getName());
        if (!temporary.renameTo(file)) throw new IOException("Unable to commit " + file.getName());
    }

    int backfillExistingPhotosForTests() throws Exception {
        return backfillExistingPhotos(context);
    }

    private static int backfillExistingPhotos(Context context) throws Exception {
        File galleryDirectory = new File(context.getFilesDir(), GALLERY_DIR);
        File queueDirectory = new File(context.getFilesDir(), QUEUE_DIR);
        File receiptDirectory = new File(context.getFilesDir(), RECEIPT_DIR);
        File deletedDirectory = new File(context.getFilesDir(), DELETED_DIR);
        if (!galleryDirectory.isDirectory()) return 0;
        if (!queueDirectory.exists() && !queueDirectory.mkdirs()) throw new IOException("Unable to create cloud upload queue");
        if (!receiptDirectory.exists() && !receiptDirectory.mkdirs()) throw new IOException("Unable to create cloud upload receipts");
        if (!deletedDirectory.exists() && !deletedDirectory.mkdirs()) throw new IOException("Unable to create cloud deletion records");

        File[] metadataFiles = galleryDirectory.listFiles((directory, name) -> name.endsWith(".json"));
        if (metadataFiles == null) return 0;
        int added = 0;
        for (File metadataFile : metadataFiles) {
            try {
                JSONObject item = new JSONObject(new String(readAll(metadataFile), StandardCharsets.UTF_8));
                if (!"photo".equals(item.optString("mediaType", "photo"))) continue;
                if (!eligible(item) || item.optBoolean("processing", false)) continue;
                String id = clean(item.optString("id", ""));
                if (id.isBlank()) continue;
                File queueFile = new File(queueDirectory, id + ".json");
                File receiptFile = new File(receiptDirectory, id + ".json");
                if (queueFile.exists() || deletionMarker(context, id).exists()) continue;
                if (receiptFile.exists() && new JSONObject(new String(readAll(receiptFile), StandardCharsets.UTF_8)).optBoolean("shared", false)) continue;
                requireLocalPhoto(item.optString("fileUrl", ""));
                writeAtomic(queueFile, item.toString(2).getBytes(StandardCharsets.UTF_8));
                added += 1;
            } catch (Exception ignored) {
                // A corrupt or incomplete gallery record must not block valid older photos.
            }
        }
        return added;
    }

    private static void requireLocalPhoto(String fileUrl) throws Exception {
        Uri uri = Uri.parse(fileUrl);
        if (!"file".equalsIgnoreCase(uri.getScheme())) throw new IOException("Gallery photo is not local");
        File file = new File(uri.getPath());
        if (!file.isFile() || file.length() == 0) throw new IOException("Gallery photo is missing");
    }

    private static File deletionMarker(Context context, String id) {
        return new File(new File(context.getFilesDir(), DELETED_DIR), id + ".json");
    }

    private static JSONObject currentGalleryItem(Context context, JSONObject queued) throws Exception {
        String id = queued.getString("id");
        File metadata = new File(new File(context.getFilesDir(), GALLERY_DIR), id + ".json");
        if (!metadata.isFile()) throw new AbandonedUploadException("Gallery record no longer exists");
        JSONObject current = new JSONObject(new String(readAll(metadata), StandardCharsets.UTF_8));
        if (!"photo".equals(current.optString("mediaType", "photo"))) {
            throw new AbandonedUploadException("Gallery record is not a photo");
        }
        return current;
    }

    public static final class CloudUploadWorker extends Worker {
        public CloudUploadWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
            super(context, parameters);
        }

        @NonNull
        @Override
        public Result doWork() {
            Context context = getApplicationContext();
            SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (!preferences.getBoolean("enabled", false) || !isAllowedMode(preferences.getString("mode", MODE_CAMERA), preferences)) {
                return Result.success();
            }
            File directory = new File(context.getFilesDir(), QUEUE_DIR);
            int completed = 0;
            long transferGeneration = S3Client.cancellationGeneration.get();
            try {
                S3Client client = S3Client.from(preferences);
                preferences.edit().putLong("lastSyncAttempt", System.currentTimeMillis()).putBoolean("uploadActive", true).putString("lastError", "").apply();
                syncDeletes(context, preferences, client);
                syncFavorites(context, preferences, client);
                checkUpdate(context, preferences, client);
                pullGallery(context, preferences, client);
                backfillExistingPhotos(context);
                preferences.edit().putString("syncPhase", "").apply();
                while (true) {
                    File[] queue = directory.listFiles((parent, name) -> name.endsWith(".json"));
                    if (queue == null || queue.length == 0) {
                        pullGallery(context, preferences, client);
                        return Result.success();
                    }
                    java.util.Map<File,Long> captureDates = new java.util.HashMap<>();
                    for (File file : queue) {
                        JSONObject queued = new JSONObject(new String(readAll(file), StandardCharsets.UTF_8));
                        captureDates.put(file, queued.optLong("capturedAt", queued.optLong("createdAt")));
                    }
                    Arrays.sort(queue, Comparator.comparingLong((File file) -> captureDates.get(file)).thenComparing(File::getName));
                    preferences.edit()
                        .putBoolean("uploadActive", true)
                        .putInt("uploadTotal", completed + queue.length)
                        .putInt("uploadCompleted", completed)
                        .putString("lastError", "")
                        .apply();
                    for (File queueFile : queue) {
                        if (isStopped() || !isAllowedMode(preferences.getString("mode", MODE_CAMERA), preferences)) return Result.success();
                        String queuedSnapshot = new String(readAll(queueFile), StandardCharsets.UTF_8);
                        JSONObject item = new JSONObject(queuedSnapshot);
                        if (!eligible(item) || item.optBoolean("processing", false)) {
                            queueFile.delete();
                            continue;
                        }
                        File receipt = new File(new File(context.getFilesDir(), RECEIPT_DIR), item.getString("id") + ".json");
                        String id = item.getString("id");
                        String tombstoneKey = cleanPrefix(preferences.getString("prefix", DEFAULT_PREFIX)) + "_deleted/" + id + ".json";
                        if (deletionMarker(context, id).exists() || client.exists(tombstoneKey)) {
                            writeAtomic(deletionMarker(context, id), new JSONObject()
                                .put("id", id)
                                .put("observedAt", System.currentTimeMillis())
                                .toString(2).getBytes(StandardCharsets.UTF_8));
                            if (!queueFile.delete()) throw new IOException("Unable to remove suppressed cloud queue item");
                            continue;
                        }
                        try {
                            uploadItem(context, preferences, client, currentGalleryItem(context, item));
                        } catch (AbandonedUploadException abandoned) {
                            synchronized (KonoCloudSyncManager.class) {
                                if (queueFile.exists() && queuedSnapshot.equals(new String(readAll(queueFile), StandardCharsets.UTF_8))) {
                                    if (!queueFile.delete()) throw new IOException("Unable to remove abandoned cloud queue item");
                                }
                            }
                            preferences.edit().putString("lastError", "Skipped " + id + ": " + abandoned.getMessage()).apply();
                            continue;
                        }
                        synchronized (KonoCloudSyncManager.class) {
                        // A newer edit may have replaced this queue record during the upload.
                        if (!queueFile.exists() || !queuedSnapshot.equals(new String(readAll(queueFile), StandardCharsets.UTF_8))) continue;
                        writeAtomic(receipt, new JSONObject()
                            .put("id", item.getString("id"))
                            .put("uploadedAt", System.currentTimeMillis())
                            .put("shared", true)
                            .toString(2).getBytes(StandardCharsets.UTF_8));
                        if (!queueFile.delete()) throw new IOException("Unable to remove completed cloud queue item");
                        }
                        completed += 1;
                        preferences.edit()
                            .putInt("uploadCompleted", completed)
                            .putLong("lastSuccessAt", System.currentTimeMillis())
                            .putString("lastError", "")
                            .apply();
                    }
                }
            } catch (UploadPausedException paused) {
                preferences.edit().putLong("lastSyncAttempt", 0).putString("lastError", "").apply();
                return Result.success();
            } catch (Exception error) {
                // Disconnecting an active HTTP request can throw SocketException rather than our pause exception.
                if (isStopped() || transferGeneration != S3Client.cancellationGeneration.get()
                    || !isAllowedMode(preferences.getString("mode", MODE_CAMERA), preferences)
                    || !preferences.getBoolean("enabled", false)) {
                    preferences.edit().putLong("lastSyncAttempt", 0).putString("lastError", "").apply();
                    return Result.success();
                }
                preferences.edit().putString("lastError", error.getClass().getSimpleName() + ": " + error.getMessage()).apply();
                return Result.retry();
            } finally {
                preferences.edit().putBoolean("uploadActive", false).putString("syncPhase", "").putString("updateProgress", "").apply();
            }
        }

        private static void uploadItem(Context context, SharedPreferences preferences, S3Client client, JSONObject item) throws Exception {
            String id = item.getString("id");
            File developed;
            try {
                developed = requireFile(item.getString("fileUrl"));
            } catch (Exception error) {
                throw new AbandonedUploadException("Developed image is missing");
            }
            File original = optionalFile(item.optString("originalFileUrl", ""), developed);
            File thumbnail = optionalFile(item.optString("thumbnailFileUrl", ""), developed);
            File transparent = item.optString("transparentFileUrl", "").isBlank() ? null : requireFile(item.getString("transparentFileUrl"));
            String originalHash = sha256Hex(original);
            String developedHash = sha256Hex(developed);
            String prefix = cleanPrefix(preferences.getString("prefix", DEFAULT_PREFIX));
            String revision = UUID.randomUUID().toString();
            String root = prefix + id + "/revisions/" + revision + "/";
            boolean pngOriginal=original.getName().toLowerCase(Locale.ROOT).endsWith(".png");
            String originalKey = root + (pngOriginal?"original.png":"original.jpg");
            String developedKey = root + "developed.jpg";
            String thumbnailKey = root + "thumbnail.jpg";
            String recipeKey = root + "recipe.json";
            String manifestKey = root + "manifest.json";
            String filterFilename = item.optString("filterFilename", "");
            JSONObject storedRecipe = item.optJSONObject("editRecipe");
            JSONObject recipe = storedRecipe == null
                ? defaultRecipe(filterFilename)
                : new JSONObject(storedRecipe.toString());
            byte[] recipeData = recipe.toString(2).getBytes(StandardCharsets.UTF_8);
            String createdAt = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(item.optLong("createdAt", System.currentTimeMillis())));
            String updatedAt = DateTimeFormatter.ISO_INSTANT.format(Instant.now());
            String deviceId = deviceId(context);
            JSONObject manifest = new JSONObject()
                .put("schemaVersion", 1)
                .put("favorite", item.optBoolean("favorite", false))
                .put("favoriteUpdatedAt", item.optLong("favoriteUpdatedAt", 0))
                .put("favoriteDeviceId", item.optString("favoriteDeviceId", ""))
                .put("id", id)
                .put("createdAt", createdAt)
                .put("capturedAt", item.optLong("capturedAt", item.optLong("createdAt")))
                .put("orderAt", item.optLong("orderAt", item.optLong("createdAt")))
                .put("syncUpdatedAt", item.optLong("syncUpdatedAt", item.optLong("createdAt")))
                .put("updatedAt", updatedAt)
                .put("deviceId", deviceId)
                .put("revision", revision)
                .put("orientation", item.optString("orientation", ""))
                .put("cameraName", item.optString("cameraName", "camera"))
                .put("filterFilename", filterFilename)
                .put("doubleExposure",item.optBoolean("doubleExposure",false))
                .put("firstExposureId",item.optString("firstExposureId",""))
                .put("secondExposureId",item.optString("secondExposureId",""))
                .put("width", item.optInt("width", 0))
                .put("height", item.optInt("height", 0))
                .put("mediaType", "photo")
                .put("originalKey", originalKey)
                .put("developedKey", developedKey)
                .put("thumbnailKey", thumbnailKey)
                .put("recipeKey", recipeKey)
                .put("originalSHA256", originalHash)
                .put("thumbnailSHA256", sha256Hex(thumbnail))
                .put("developedSHA256", developedHash);

            client.putFile(originalKey, original, pngOriginal?"image/png":"image/jpeg", originalHash);
            client.putFile(developedKey, developed, "image/jpeg", developedHash);
            client.putFile(thumbnailKey, thumbnail, "image/jpeg", sha256Hex(thumbnail));
            if (transparent != null) {
                String pngKey=root+"transparent.png",pngHash=sha256Hex(transparent);
                client.putFile(pngKey,transparent,"image/png",pngHash);
                manifest.put("transparentKey",pngKey).put("transparentSHA256",pngHash);
            }
            client.put(recipeKey, recipeData, "application/json");
            client.put(manifestKey, manifest.toString(2).getBytes(StandardCharsets.UTF_8), "application/json");
            // Publish only after all files exist; a reader never sees a partial revision.
            if (client.exists(prefix + "_deleted/" + id + ".json") || deletionMarker(context, id).exists()) return;
            client.put(prefix + id + "/manifest.json", manifest.toString(2).getBytes(StandardCharsets.UTF_8), "application/json");
            client.put(prefix + "_shared/photos/" + id + ".json", manifest.toString(2).getBytes(StandardCharsets.UTF_8), "application/json");
        }

        private static JSONObject defaultRecipe(String filterFilename) throws Exception {
            JSONObject adjustments = new JSONObject();
            for (String key : new String[] { "exposure", "contrast", "highlights", "shadows", "whites", "blacks", "saturation", "temperature", "tint", "clarity", "dehaze", "sharpen", "vignette", "enhance" }) {
                adjustments.put(key, 0);
            }
            return new JSONObject()
                .put("schemaVersion", 1)
                .put("filterFilename", filterFilename)
                .put("filterIntensity", 1)
                .put("rotationQuarterTurns", 0)
                .put("overlaySeed", filterFilename.hashCode())
                .put("includesCameraDefaults", false)
                .put("konoEffects", new JSONObject())
                .put("crop", JSONObject.NULL)
                .put("adjustments", adjustments);
        }

        private static void syncFavorites(Context context, SharedPreferences prefs, S3Client client) throws Exception {
            KonoGalleryStore store = KonoGalleryStore.forCloud(context);
            String prefix = cleanPrefix(prefs.getString("prefix", DEFAULT_PREFIX)) + "_favorites/devices/";
            JSONObject snapshot = store.favoriteSnapshot();
            byte[] bytes = new JSONObject().put("schema", 1).put("entries", snapshot).toString().getBytes(StandardCharsets.UTF_8);
            if (bytes.length > 1024 * 1024) throw new IOException("Favorite snapshot exceeds 1 MiB");
            String hash = sha256Hex(bytes);
            String receipt = "favoriteSnapshot:" + client.bucket + "/" + prefix;
            // Each phone owns its object; stale uploads cannot replace another phone's edits.
            if (!hash.equals(prefs.getString(receipt, ""))) {
                client.put(prefix + favoriteDeviceId(context) + ".json", bytes, "application/json");
                prefs.edit().putString(receipt, hash).apply();
            }
            JSONObject merged = new JSONObject();
            for (S3Client.Entry entry : client.list(prefix)) {
                String owner = entry.key.substring(prefix.length()).replaceFirst("\\.json$", "");
                if (!KonoPhotoFavoritePolicy.validId(owner)) continue;
                JSONObject remote;
                try { remote = new JSONObject(new String(client.get(entry.key, 1024 * 1024), StandardCharsets.UTF_8)); }
                catch (org.json.JSONException malformed) { continue; }
                if (remote.optInt("schema") != 1 || remote.optJSONObject("entries") == null) continue;
                java.util.Iterator<String> ids = remote.getJSONObject("entries").keys();
                while (ids.hasNext()) {
                    String id = ids.next();
                    KonoGalleryStore.mergeFavorite(merged, id, remote.getJSONObject("entries").optJSONObject(id));
                }
            }
            if (store.mergeFavorites(merged)) prefs.edit().putLong("galleryRevision", prefs.getLong("galleryRevision", 0) + 1).apply();
        }

        private static void syncDeletes(Context context, SharedPreferences prefs, S3Client client) throws Exception {
            String prefix = cleanPrefix(prefs.getString("prefix", DEFAULT_PREFIX));
            File[] pending = new File(context.getFilesDir(), DELETE_QUEUE_DIR).listFiles((dir, name) -> name.endsWith(".json"));
            if (pending == null) return;
            prefs.edit().putString("syncPhase", "Deleting shared photos").apply();
            for (File marker : pending) {
                client.ensureActive();
                JSONObject deleted = new JSONObject(new String(readAll(marker), StandardCharsets.UTF_8));
                String id = deleted.getString("id");
                if (!validId(id)) throw new IOException("Invalid photo ID in deletion queue");
                // Tombstone first: surviving/offline devices must never resurrect this ID.
                client.put(prefix + "_deleted/" + id + ".json", deleted.toString().getBytes(StandardCharsets.UTF_8), "application/json");
                client.delete(prefix + "_shared/photos/" + id + ".json");
                for (S3Client.Entry entry : client.list(prefix + id + "/")) client.delete(entry.key);
                if (!marker.delete()) throw new IOException("Unable to clear deletion queue");
            }
        }

        private static boolean validId(String id) {
            return id.matches("[A-Fa-f0-9]{8}-[A-Fa-f0-9]{4}-[A-Fa-f0-9]{4}-[A-Fa-f0-9]{4}-[A-Fa-f0-9]{12}");
        }

        private static void pullGallery(Context context, SharedPreferences prefs, S3Client client) throws Exception {
            client.ensureActive();
            prefs.edit().putString("syncPhase", "Syncing shared gallery").apply();
            String prefix = cleanPrefix(prefs.getString("prefix", DEFAULT_PREFIX));
            File gallery = new File(context.getFilesDir(), GALLERY_DIR);
            KonoGalleryStore store = KonoGalleryStore.forCloud(context);
            // Observe deletes even if the photo index was already removed.
            for (S3Client.Entry entry : client.list(prefix + "_deleted/")) {
                String id = entry.key.substring((prefix + "_deleted/").length()).replaceFirst("\\.json$", "");
                if (!validId(id)) continue;
                if(!deletionMarker(context,id).isFile()) {
                    writeAtomic(deletionMarker(context,id),new JSONObject().put("id",id).put("deletedAt",System.currentTimeMillis()).toString().getBytes(StandardCharsets.UTF_8));
                    store.syncMetadataChanged();
                }
                File metadata = new File(gallery, id + ".json");
                if (!metadata.isFile()) continue;
                JSONObject item = new JSONObject(new String(readAll(metadata), StandardCharsets.UTF_8));
                if (!eligible(item)) continue;
                store.delete(item.getString("fileUrl"));
                new File(new File(context.getFilesDir(), QUEUE_DIR), id + ".json").delete();
                prefs.edit().putLong("galleryRevision", prefs.getLong("galleryRevision", 0) + 1).apply();
            }
            String scope = client.bucket + "/" + prefix;
            ArrayList<S3Client.Entry> remotePhotos = client.list(prefix + "_shared/photos/");
            java.util.Map<String,JSONObject> manifests = new java.util.HashMap<>();
            java.util.Map<String,Long> captureDates = new java.util.HashMap<>();
            int datesChecked = 0;
            for (S3Client.Entry entry : remotePhotos) {
                client.ensureActive();
                String id = entry.key.substring((prefix + "_shared/photos/").length()).replaceFirst("\\.json$", "");
                if (!validId(id) || deletionMarker(context, id).exists()
                    || new File(new File(context.getFilesDir(), QUEUE_DIR), id + ".json").exists()) continue;
                File metadata = new File(gallery, id + ".json");
                JSONObject previous = metadata.isFile() ? new JSONObject(new String(readAll(metadata), StandardCharsets.UTF_8)) : null;
                if (previous != null && scope.equals(previous.optString("cloudScope"))
                    && entry.etag.equals(previous.optString("cloudETag")) && new File(Uri.parse(previous.optString("fileUrl")).getPath()).isFile()
                    && (previous.optString("transparentFileUrl","").isBlank() || new File(Uri.parse(previous.getString("transparentFileUrl")).getPath()).isFile())) {
                    captureDates.put(entry.key, previous.optLong("capturedAt", previous.optLong("createdAt")));
                } else {
                    File cachedFile = new File(context.getFilesDir(), "CloudPhotoManifests/" + id + ".json");
                    JSONObject manifest = null;
                    if (cachedFile.isFile()) try {
                        JSONObject cached = new JSONObject(new String(readAll(cachedFile), StandardCharsets.UTF_8));
                        if (scope.equals(cached.optString("scope")) && entry.etag.equals(cached.optString("etag"))) manifest = cached.optJSONObject("manifest");
                    } catch (Exception invalidCache) { android.util.Log.w("KonoCloudSync", "Rebuilding cached photo dates"); }
                    if (manifest == null) {
                        manifest = new JSONObject(new String(client.get(entry.key, 1024 * 1024), StandardCharsets.UTF_8));
                        writeAtomic(cachedFile, new JSONObject().put("scope", scope).put("etag", entry.etag).put("manifest", manifest).toString().getBytes(StandardCharsets.UTF_8));
                    }
                    manifests.put(entry.key, manifest);
                    captureDates.put(entry.key, manifest.optLong("capturedAt", Instant.parse(manifest.getString("createdAt")).toEpochMilli()));
                }
                prefs.edit().putString("syncPhase", KonoCloudProgress.format(++datesChecked, remotePhotos.size(), "Checking dates", 0, 0)).apply();
            }
            remotePhotos.sort(Comparator.comparingLong((S3Client.Entry entry) -> captureDates.getOrDefault(entry.key, Long.MAX_VALUE)).thenComparing(entry -> entry.key));
            int checked = 0;
            prefs.edit().putString("syncPhase", KonoCloudProgress.format(0, remotePhotos.size(), "Checking photos", 0, 0)).apply();
            for (S3Client.Entry entry : remotePhotos) {
                final int current = checked;
                String claimedId=null;
                try {
                client.ensureActive();
                String id = entry.key.substring((prefix + "_shared/photos/").length()).replaceFirst("\\.json$", "");
                if (!validId(id) || deletionMarker(context, id).exists()) continue;
                if(!KonoGalleryStore.claimSyncTransfer(id,client))continue;
                claimedId=id;
                File metadata = new File(gallery, id + ".json");
                File queue = new File(new File(context.getFilesDir(), QUEUE_DIR), id + ".json");
                if (queue.exists()) continue; // Never discard a pending local edit.
                JSONObject previous = metadata.isFile() ? new JSONObject(new String(readAll(metadata), StandardCharsets.UTF_8)) : null;
                if (previous != null && scope.equals(previous.optString("cloudScope"))
                    && entry.etag.equals(previous.optString("cloudETag")) && new File(Uri.parse(previous.optString("fileUrl")).getPath()).isFile()) {
                    if (previous.optBoolean("exportSyncedPhoto") || previous.optLong("createdAt") >= prefs.getLong("syncedPhotosExportSince", Long.MAX_VALUE)) {
                        exportSyncedPhoto(context, prefs, store, previous);
                    }
                    continue;
                }
                JSONObject manifest = manifests.get(entry.key);
                if (manifest == null) manifest = new JSONObject(new String(client.get(entry.key, 1024 * 1024), StandardCharsets.UTF_8));
                long createdAt = Instant.parse(manifest.getString("createdAt")).toEpochMilli();
                if (createdAt < SHARED_START_MS || !id.equals(manifest.getString("id"))) continue;
                String revision = manifest.getString("revision");
                if (!validId(revision)) throw new IOException("Invalid remote photo revision");
                String root = prefix + id + "/revisions/" + revision + "/";
                for (String field : new String[] {"originalKey", "developedKey", "thumbnailKey", "recipeKey"}) {
                    if (!manifest.getString(field).startsWith(root) || manifest.getString(field).contains("..")) throw new IOException("Remote photo path outside its revision");
                }
                String transparentKey=manifest.optString("transparentKey","");
                if (!validTransparentAsset(root,transparentKey,manifest.optString("transparentSHA256",""))) throw new IOException("Invalid transparent photo asset");
                // Unique staging names keep a failed refresh from deleting the current photo.
                String localRevision = UUID.randomUUID().toString();
                File developed = new File(gallery, id + "-cloud-" + localRevision + ".jpg");
                File original = new File(gallery, id + "-original-" + localRevision + (manifest.getString("originalKey").endsWith(".png")?".png":".jpg"));
                File thumb = new File(gallery, id + "-thumb-" + localRevision + ".jpg");
                File transparent=transparentKey.isBlank()?null:new File(gallery,id+"-transparent-"+localRevision+".png");
                boolean committed = false;
                try {
                    client.download(manifest.getString("developedKey"), developed, manifest.getString("developedSHA256"), 80L * 1024 * 1024,
                        (bytes, size) -> prefs.edit().putString("syncPhase", KonoCloudProgress.format(current, remotePhotos.size(), "Photo", bytes, size)).apply());
                    client.download(manifest.getString("originalKey"), original, manifest.getString("originalSHA256"), 80L * 1024 * 1024,
                        (bytes, size) -> prefs.edit().putString("syncPhase", KonoCloudProgress.format(current, remotePhotos.size(), "Original", bytes, size)).apply());
                    client.download(manifest.getString("thumbnailKey"), thumb, manifest.getString("thumbnailSHA256"), 8L * 1024 * 1024,
                        (bytes, size) -> prefs.edit().putString("syncPhase", KonoCloudProgress.format(current, remotePhotos.size(), "Thumbnail", bytes, size)).apply());
                    if (transparent != null) client.download(transparentKey,transparent,manifest.getString("transparentSHA256"),80L*1024*1024,
                        (bytes,size)->prefs.edit().putString("syncPhase",KonoCloudProgress.format(current,remotePhotos.size(),"PNG",bytes,size)).apply());
                    JSONObject recipe = new JSONObject(new String(client.get(manifest.getString("recipeKey"), 1024 * 1024), StandardCharsets.UTF_8));
                    if (client.exists(prefix + "_deleted/" + id + ".json")) continue;
                    JSObject item = new JSObject().put("id", id).put("filename", "kono-" + id + ".jpg")
                        .put("fileUrl", Uri.fromFile(developed).toString()).put("originalFileUrl", Uri.fromFile(original).toString())
                        .put("thumbnailFileUrl", Uri.fromFile(thumb).toString()).put("createdAt", createdAt)
                        .put("capturedAt", manifest.optLong("capturedAt", createdAt))
                        .put("orderAt", manifest.optLong("orderAt", createdAt))
                        .put("syncUpdatedAt", manifest.optLong("syncUpdatedAt", createdAt))
                        .put("width", manifest.getInt("width")).put("height", manifest.getInt("height"))
                        .put("cameraName", manifest.optString("cameraName", "camera"))
                        .put("favorite", manifest.optBoolean("favorite", false))
                        .put("favoriteUpdatedAt", manifest.optLong("favoriteUpdatedAt", 0))
                        .put("favoriteDeviceId", manifest.optString("favoriteDeviceId", manifest.optString("deviceId", "")))
                        .put("filterFilename", manifest.optString("filterFilename", ""))
                        .put("doubleExposure",manifest.optBoolean("doubleExposure",false))
                        .put("firstExposureId",manifest.optString("firstExposureId",""))
                        .put("secondExposureId",manifest.optString("secondExposureId",""))
                        .put("orientation", manifest.optString("orientation", ""))
                        .put("editRecipe", recipe).put("mediaType", "photo").put("source", "native-android")
                        .put("processing", false).put("fileBacked", true).put("thumbnailBacked", true)
                        .put("cloudETag", entry.etag).put("cloudScope", scope).put("cloudRevision", revision)
                        .put("cloudDeviceId", manifest.optString("deviceId", "")).put("exportSyncedPhoto", true);
                    if (transparent != null) item.put("transparentFileUrl",Uri.fromFile(transparent).toString());
                    committed = store.importCloudRecord(item);
                    if (committed) {
                        writeAtomic(new File(new File(context.getFilesDir(), RECEIPT_DIR), id + ".json"),
                            new JSONObject().put("id", id).put("shared", true).toString().getBytes(StandardCharsets.UTF_8));
                        prefs.edit().putLong("galleryRevision", prefs.getLong("galleryRevision", 0) + 1).apply();
                        exportSyncedPhoto(context, prefs, store, item);
                    }
                } finally {
                    if (!committed) { developed.delete(); original.delete(); thumb.delete(); if(transparent!=null)transparent.delete(); }
                }
                } finally {
                    if(claimedId!=null)KonoGalleryStore.releaseSyncTransfer(claimedId,client);
                    checked++;
                    prefs.edit().putString("syncPhase", KonoCloudProgress.format(checked, remotePhotos.size(), "Checking photos", 0, 0)).apply();
                }
            }
        }

        private static void exportSyncedPhoto(Context context, SharedPreferences prefs, KonoGalleryStore store, JSONObject item) throws Exception {
            String id = item.getString("id");
            String revision = item.getString("cloudRevision");
            String device = item.optString("cloudDeviceId", "");
            if (!device.isBlank() && device.equals(prefs.getString("deviceId", ""))) return;
            String receipt = "photoExport:" + id + ":" + revision;
            String dateReceipt = "photoExportDateV1:" + id + ":" + revision;
            boolean exported = prefs.getBoolean(receipt, false);
            if (deletionMarker(context, id).exists()) return;
            long capturedAt=item.optLong("capturedAt",item.getLong("createdAt"));
            if (!exported || !prefs.getBoolean(dateReceipt, false)) {
                File file = requireFile(item.getString("fileUrl"));
                store.exportSyncedFileToPhotos(file, "kono-sync-" + id + "-" + revision + ".jpg", capturedAt, !exported);
                prefs.edit().putBoolean(receipt, true).putBoolean(dateReceipt, true).apply();
            }
            String pngReceipt="photoExportPNG:"+id+":"+revision;
            if (!item.optString("transparentFileUrl","").isBlank() && !prefs.getBoolean(pngReceipt,false)) {
                store.exportSyncedFileToPhotos(requireFile(item.getString("transparentFileUrl")),"kono-sync-"+id+"-"+revision+".png",capturedAt,true);
                prefs.edit().putBoolean(pngReceipt,true).apply();
            }
        }

        private static void checkUpdate(Context context, SharedPreferences prefs, S3Client client) throws Exception {
            if (KonoGithubUpdates.enabled(prefs)) return;
            String key = cleanPrefix(prefs.getString("prefix", DEFAULT_PREFIX)) + "_updates/latest.json";
            try {
                if (!client.exists(key)) return;
                JSONObject release = new JSONObject(new String(client.get(key, 64 * 1024), StandardCharsets.UTF_8));
                long installed = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).getLongVersionCode();
                if (!context.getPackageName().equals(release.getString("packageName"))) throw new IOException("Wrong update package");
                long offered = KonoCloudUpdatePolicy.availableVersion(release.getLong("versionCode"), installed);
                if (offered > 0) {
                    File output = new File(context.getCacheDir(), "kono-latest.apk");
                    JSONObject prepared = new JSONObject(prefs.getString("preparedRelease", "{}"));
                    if (!output.isFile() || output.length() != release.getLong("size")
                        || !release.getString("sha256").equals(prepared.optString("sha256"))) {
                        prefs.edit().putLong("updateVersionCode", 0).putString("updateProgress", "Downloading app update").apply();
                        client.download(cleanPrefix(prefs.getString("prefix", DEFAULT_PREFIX)) + "_updates/latest.apk", output,
                            release.getString("sha256"), 200L * 1024 * 1024,
                            (bytes, size) -> prefs.edit().putString("updateProgress", size > 0 ? "Downloading app update " + (bytes * 100 / size) + "%" : "Downloading app update").apply());
                        verifyUpdate(context, output, release);
                        prefs.edit().putString("preparedRelease", release.toString()).apply();
                    }
                }
                prefs.edit().putLong("updateVersionCode", release.getLong("versionCode") > installed ? release.getLong("versionCode") : 0)
                    .putString("updateVersion", release.optString("versionName", "")).putString("updateError", "").putString("updateProgress", "").apply();
            } catch (UploadPausedException paused) { throw paused; }
            catch (Exception error) { prefs.edit().putLong("updateVersionCode", 0).putString("updateProgress", "").putString("updateError", error.getMessage()).apply(); }
        }

        private static File requireFile(String fileUrl) throws Exception {
            Uri uri = Uri.parse(fileUrl);
            if (!"file".equalsIgnoreCase(uri.getScheme())) throw new IOException("Cloud source is not a local file");
            File file = new File(uri.getPath());
            if (!file.isFile() || file.length() == 0) throw new IOException("Cloud source file is missing");
            return file;
        }

        private static File optionalFile(String fileUrl, File fallback) {
            try { return requireFile(fileUrl); } catch (Exception ignored) { return fallback; }
        }
    }

    // Explicit chooser work only: no WorkManager task, photo receipt, or gallery record.
    static JSObject syncCameraSample(Context context, String key, String sourceHash, File cacheRoot) throws Exception {
        key = KonoCameraSamples.requireHash(key);
        sourceHash = KonoCameraSamples.requireHash(sourceHash);
        validateSampleRoot(context, cacheRoot);
        KonoCameraSamples.ensureDirectories(cacheRoot);
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        S3Client client = sampleClient(prefs);
        String prefix = cleanPrefix(prefs.getString("prefix", DEFAULT_PREFIX)) + "_camera-samples/v1/";
        String remoteDescriptor = prefix + "samples/" + key + ".json";
        JSONObject local;
        byte[] pendingSnapshot;
        File pending = KonoCameraSamples.scoped(cacheRoot, "pending/" + key + ".json");
        synchronized (KonoCameraSamples.LOCK) {
            local = KonoCameraSamples.readDescriptor(cacheRoot, key);
            pendingSnapshot = pending.isFile() ? KonoCameraSamples.readBounded(pending, KonoCameraSamples.DESCRIPTOR_LIMIT) : null;
        }
        // Immutable cache keys: reuse a published render rather than racing to replace it.
        if (client.exists(remoteDescriptor)) {
            JSONObject remote = new JSONObject(new String(client.get(remoteDescriptor, KonoCameraSamples.DESCRIPTOR_LIMIT), StandardCharsets.UTF_8));
            KonoCameraSamples.validateDescriptor(remote, key, sourceHash);
            fetchSamplePart(client, prefix, cacheRoot, remote, "main");
            if (remote.has("frameSHA256")) fetchSamplePart(client, prefix, cacheRoot, remote, "frame");
            client.ensureActive();
            synchronized (KonoCameraSamples.LOCK) {
                KonoCameraSamples.commitDescriptor(cacheRoot, remote);
                clearSamplePending(pending, pendingSnapshot);
                return KonoCameraSamples.result(cacheRoot, remote).put("synced", true).put("downloaded", true);
            }
        }
        if (local == null) return KonoCameraSamples.missing().put("synced", true);
        KonoCameraSamples.validateDescriptor(local, key, sourceHash);
        String mainHash = local.getString("mainSHA256");
        uploadSampleFile(client, prefix + "blobs/" + mainHash + ".img", KonoCameraSamples.blobFile(cacheRoot, mainHash),
            mainHash, local.getString("mainType"));
        if (local.has("frameSHA256")) {
            String frameHash = local.getString("frameSHA256");
            uploadSampleFile(client, prefix + "blobs/" + frameHash + ".img", KonoCameraSamples.blobFile(cacheRoot, frameHash),
                frameHash, local.getString("frameType"));
        }
        File source = KonoCameraSamples.sourceFile(cacheRoot, sourceHash);
        if (KonoCameraSamples.verified(source, sourceHash, KonoCameraSamples.SOURCE_LIMIT, -1)) {
            uploadSampleFile(client, prefix + "sources/" + sourceHash + ".jpg", source, sourceHash, "image/jpeg");
            local.put("sourceAvailable", true);
            synchronized (KonoCameraSamples.LOCK) {
                File sourcePending = KonoCameraSamples.scoped(cacheRoot, "pending/source-" + sourceHash + ".json");
                if (sourcePending.exists() && !sourcePending.delete()) throw new IOException("Cannot clear sample source upload");
                KonoCameraSamples.syncDirectory(sourcePending.getParentFile());
            }
        }
        // S3 PUT commits the bounded JSON object atomically, after every referenced upload.
        client.put(remoteDescriptor, local.toString().getBytes(StandardCharsets.UTF_8), "application/json");
        synchronized (KonoCameraSamples.LOCK) {
            clearSamplePending(pending, pendingSnapshot);
            return KonoCameraSamples.result(cacheRoot, local).put("synced", true).put("uploaded", true);
        }
    }

    static JSObject syncCameraSampleSource(Context context, String hash, File cacheRoot) throws Exception {
        hash = KonoCameraSamples.requireHash(hash);
        validateSampleRoot(context, cacheRoot);
        KonoCameraSamples.ensureDirectories(cacheRoot);
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        S3Client client = sampleClient(prefs);
        String remote = cleanPrefix(prefs.getString("prefix", DEFAULT_PREFIX)) + "_camera-samples/v1/sources/" + hash + ".jpg";
        File local = KonoCameraSamples.sourceFile(cacheRoot, hash);
        if (KonoCameraSamples.verified(local, hash, KonoCameraSamples.SOURCE_LIMIT, -1)) {
            uploadSampleFile(client, remote, local, hash, "image/jpeg");
            synchronized (KonoCameraSamples.LOCK) {
                File pending = KonoCameraSamples.scoped(cacheRoot, "pending/source-" + hash + ".json");
                if (pending.exists() && !pending.delete()) throw new IOException("Cannot clear sample source upload");
                KonoCameraSamples.syncDirectory(pending.getParentFile());
            }
        } else {
            if (!client.exists(remote)) return new JSObject().put("missing", true).put("sourceHash", hash).put("synced", true);
            client.download(remote, local, hash, KonoCameraSamples.SOURCE_LIMIT);
            KonoCameraSamples.syncDirectory(local.getParentFile());
        }
        return new JSObject().put("missing", false).put("sourceHash", hash).put("synced", true)
            .put("fileUrl", Uri.fromFile(local).toString());
    }

    private static void validateSampleRoot(Context context, File root) throws IOException {
        File expected = new File(context.getApplicationContext().getFilesDir(), KonoCameraSamples.DIRECTORY);
        if (!root.getCanonicalPath().equals(expected.getCanonicalPath())
            || !root.getCanonicalPath().startsWith(context.getApplicationContext().getFilesDir().getCanonicalPath() + File.separator)) {
            throw new IOException("Invalid camera sample cache root");
        }
    }

    static void cancelCameraSampleTransfers() {
        S3Client.sampleCancellationGeneration.incrementAndGet();
        synchronized(S3Client.sampleConnections) {
            for(HttpURLConnection connection:S3Client.sampleConnections.keySet())connection.disconnect();
            S3Client.sampleConnections.clear();
        }
    }

    private static S3Client sampleClient(SharedPreferences prefs) throws Exception {
        if (MODE_BACKGROUND.equals(prefs.getString("mode", MODE_CAMERA))) throw new UploadPausedException();
        S3Client client = S3Client.from(prefs);
        client.sampleTraffic=true;
        client.ensureActive();
        return client;
    }

    private static void fetchSamplePart(S3Client client, String prefix, File root, JSONObject descriptor, String part) throws Exception {
        String hash = descriptor.getString(part + "SHA256");
        File file = KonoCameraSamples.blobFile(root, hash);
        long size = descriptor.getLong(part + "Size");
        if (!KonoCameraSamples.verified(file, hash, KonoCameraSamples.IMAGE_LIMIT, size)) {
            client.download(prefix + "blobs/" + hash + ".img", file, hash, size);
            if (!KonoCameraSamples.verified(file, hash, KonoCameraSamples.IMAGE_LIMIT, size)) throw new IOException("Sample size mismatch");
            KonoCameraSamples.syncDirectory(file.getParentFile());
        }
    }

    private static void uploadSampleFile(S3Client client, String key, File file, String hash, String type) throws Exception {
        client.ensureActive();
        if (!client.exists(key)) client.putFile(key, file, type, hash);
    }

    private static void clearSamplePending(File pending, byte[] snapshot) throws Exception {
        if (snapshot != null && pending.isFile()
            && Arrays.equals(snapshot, KonoCameraSamples.readBounded(pending, KonoCameraSamples.DESCRIPTOR_LIMIT))) {
            if (!pending.delete()) throw new IOException("Cannot clear sample upload");
            KonoCameraSamples.syncDirectory(pending.getParentFile());
        }
    }

    static JSONObject exchangeSettings(Context context, String deviceId, JSONObject snapshot) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean("enabled", false) || MODE_BACKGROUND.equals(prefs.getString("mode", MODE_CAMERA))) return null;
        S3Client client = S3Client.from(prefs);
        client.settingsTraffic = true;
        String prefix = cleanPrefix(prefs.getString("prefix", DEFAULT_PREFIX)) + "_settings/devices/";
        if (snapshot != null) {
            JSONObject safeEntries = new JSONObject();
            JSONObject entries = snapshot.optJSONObject("entries");
            if (entries != null) {
                java.util.Iterator<String> keys = entries.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    if (isSyncedSetting(key)) safeEntries.put(key, entries.opt(key));
                }
            }
            JSONObject safeSnapshot = new JSONObject().put("schema", 1).put("deviceId", deviceId).put("entries", safeEntries);
            client.put(prefix + deviceId + ".json", safeSnapshot.toString().getBytes(StandardCharsets.UTF_8), "application/json");
        }
        JSONObject merged = new JSONObject();
        for (S3Client.Entry file : client.list(prefix)) {
            if (!file.key.endsWith(".json")) continue;
            byte[] bytes = client.get(file.key, 262144);
            JSONObject remote;
            try { remote = new JSONObject(new String(bytes, StandardCharsets.UTF_8)); }
            catch (org.json.JSONException malformed) { continue; }
            if (remote.optInt("schema") != 1) continue;
            JSONObject entries = remote.optJSONObject("entries");
            if (entries == null) continue;
            java.util.Iterator<String> keys = entries.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (!isSyncedSetting(key)) continue;
                JSONObject candidate = entries.optJSONObject(key);
                if (candidate == null) continue;
                long revision = candidate.optLong("changedAt", -1);
                String owner = candidate.optString("deviceId", "");
                Object value = candidate.opt("value");
                if (revision < 0 || revision > 9007199254740991L || owner.isEmpty() || owner.length() >= 128
                    || !(value == JSONObject.NULL || value instanceof String && ((String) value).length() < 32768)) continue;
                JSONObject previous = merged.optJSONObject(key);
                if (previous == null || revision > previous.optLong("changedAt")
                    || revision == previous.optLong("changedAt") && owner.compareTo(previous.optString("deviceId")) > 0) {
                    merged.put(key, candidate);
                }
            }
        }
        JSONObject result = new JSONObject().put("schema", 1).put("entries", merged);
        if (client.clockOffsetMs != null) result.put("clockOffsetMs", client.clockOffsetMs);
        return result;
    }

    static boolean isSyncedSetting(String key) {
        return key != null && (SYNCED_SETTINGS.contains(key)
            || key.matches("kono-camera-effects:[a-zA-Z0-9_-]{1,80}")
            || key.matches("kono-camera-(rating|sample):[a-zA-Z0-9_-]{1,80}"));
    }

    private static final java.util.Set<String> SYNCED_SETTINGS = java.util.Set.of(
        "analoguecam-selected-camera", "analoguecam-favorite-cameras", "analoguecam-gallery-two-column",
        "analoguecam-gallery-display-limit", "analoguecam-theme", "analoguecam-accent-color",
        "analoguecam-half-size-save", "analoguecam-minimal-mode", "analoguecam-level-guide",
        "analoguecam-level-zone", "analoguecam-focal-label", "analoguecam-shutter-long-press-action",
        "analoguecam-gif-duration", "analoguecam-gif-boomerang", "analoguecam-focus-distance",
        "kono-single-use-lab-processing", "kono-monochrome-preview", "kono-highlight-priority",
        "kono-gallery-rotation", "kono-zoom-haptics", "kono-photo-overlay", "kono-favorite-frames", "kono-camera-effect-overrides",
        "kono-visual-level", "kono-visual-level-click", "kono-shell-battery",
        "kono-battery-appearance-v1", "kono-film-counter", "kono-focus-softness",
        "kono-exposure-priority", "kono-zoom-70", "kono-defocus-each-shot", "kono-dark-grain", "kono-high-quality-zoom", "kono-video-grain");

    private static final class S3Client {
        boolean settingsTraffic;
        boolean sampleTraffic;
        final long sampleGeneration=sampleCancellationGeneration.get();
        private static final java.util.concurrent.atomic.AtomicLong sampleCancellationGeneration=new java.util.concurrent.atomic.AtomicLong();
        private static final java.util.Map<HttpURLConnection,Boolean> sampleConnections=java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
        private void trackConnection(HttpURLConnection connection) {
            connections.add(connection);
            if(sampleTraffic)sampleConnections.put(connection,true);
        }
        Long clockOffsetMs;
        private static final java.util.Set<HttpURLConnection> connections = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private static final java.util.concurrent.atomic.AtomicLong cancellationGeneration = new java.util.concurrent.atomic.AtomicLong();
        static void cancelConnections() {
            cancellationGeneration.incrementAndGet();
            for (HttpURLConnection connection : connections) connection.disconnect();
        }
        private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.US).withZone(ZoneOffset.UTC);
        private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US).withZone(ZoneOffset.UTC);
        final String bucket;
        final String region;
        final SharedPreferences preferences;
        final String accessKey;
        final String secretKey;
        final String sessionToken;

        S3Client(String bucket, String region, SharedPreferences preferences, String accessKey, String secretKey, String sessionToken) {
            this.bucket = bucket;
            this.region = region;
            this.preferences = preferences;
            this.accessKey = accessKey;
            this.secretKey = secretKey;
            this.sessionToken = sessionToken;
        }

        static S3Client from(SharedPreferences preferences) throws Exception {
            String secret = decryptSecret(preferences.getString("secret", ""));
            return new S3Client(
                preferences.getString("bucket", DEFAULT_BUCKET), preferences.getString("region", DEFAULT_REGION),
                preferences, preferences.getString("accessKey", ""), secret,
                preferences.getString("sessionToken", "").isBlank() ? "" : decryptSecret(preferences.getString("sessionToken", ""))
            );
        }

        void put(String key, byte[] body, String contentType) throws Exception {
            putStream(key, new ByteArrayInputStream(body), body.length, contentType, sha256Hex(body));
        }

        void ensureActive() throws UploadPausedException {
            if(sampleTraffic && sampleGeneration!=sampleCancellationGeneration.get())throw new UploadPausedException();
            if (Thread.currentThread().isInterrupted() || !preferences.getBoolean("enabled", false)
                || (settingsTraffic ? MODE_BACKGROUND.equals(preferences.getString("mode", MODE_CAMERA))
                    : !isAllowedMode(preferences.getString("mode", MODE_CAMERA), preferences))) throw new UploadPausedException();
        }

        static final class Entry {
            final String key;
            final String etag;
            Entry(String key, String etag) { this.key = key; this.etag = etag; }
        }

        private HttpURLConnection open(String method, String key, TreeMap<String, String> query) throws Exception {
            ensureActive();
            String host = bucket + ".s3." + region + ".amazonaws.com";
            String path = "/" + encodePath(key);
            ArrayList<String> pairs = new ArrayList<>();
            for (java.util.Map.Entry<String, String> pair : query.entrySet()) {
                pairs.add(encodePath(pair.getKey()).replace("/", "%2F") + "=" + encodePath(pair.getValue()).replace("/", "%2F"));
            }
            String canonicalQuery = String.join("&", pairs);
            Instant now = Instant.now();
            String timestamp = TIMESTAMP.format(now), day = DAY.format(now), hash = sha256Hex(new byte[0]);
            ArrayList<String> names = new ArrayList<>(Arrays.asList("host", "x-amz-content-sha256", "x-amz-date"));
            if (!sessionToken.isBlank()) names.add("x-amz-security-token");
            names.sort(String::compareTo);
            StringBuilder headers = new StringBuilder();
            for (String name : names) headers.append(name).append(':').append(headerValue(name, host, "", hash, timestamp)).append('\n');
            String signedHeaders = String.join(";", names);
            String canonical = method + "\n" + path + "\n" + canonicalQuery + "\n" + headers + "\n" + signedHeaders + "\n" + hash;
            String scope = day + "/" + region + "/s3/aws4_request";
            String toSign = "AWS4-HMAC-SHA256\n" + timestamp + "\n" + scope + "\n" + sha256Hex(canonical.getBytes(StandardCharsets.UTF_8));
            byte[] signingKey = hmac(hmac(hmac(hmac(("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8), day), region), "s3"), "aws4_request");
            HttpURLConnection connection = (HttpURLConnection) new URL("https://" + host + path + (canonicalQuery.isBlank() ? "" : "?" + canonicalQuery)).openConnection();
            trackConnection(connection);
            connection.setRequestMethod(method);
            connection.setConnectTimeout(sampleTraffic?3000:12000);
            connection.setReadTimeout(sampleTraffic?5000:20000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("x-amz-date", timestamp);
            connection.setRequestProperty("x-amz-content-sha256", hash);
            if (!sessionToken.isBlank()) connection.setRequestProperty("x-amz-security-token", sessionToken);
            connection.setRequestProperty("Authorization", "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + scope + ", SignedHeaders=" + signedHeaders + ", Signature=" + hex(hmac(signingKey, toSign)));
            try {
                int status = connection.getResponseCode();
                if (status < 200 || status >= 300) throw new IOException("S3 " + method + " HTTP " + status);
                long serverDate = connection.getHeaderFieldDate("Date", 0);
                if (settingsTraffic && serverDate > 0) clockOffsetMs = serverDate - System.currentTimeMillis();
                return connection;
            } catch (Exception error) { connections.remove(connection); connection.disconnect(); throw error; }
        }

        byte[] get(String key, int limit) throws Exception {
            HttpURLConnection connection = open("GET", key, new TreeMap<>());
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16384]; int count;
                while ((count = input.read(buffer)) != -1) {
                    ensureActive();
                    if (output.size() + count > limit) throw new IOException("Cloud metadata exceeds size limit");
                    output.write(buffer, 0, count);
                }
                return output.toByteArray();
            } finally { connections.remove(connection); connection.disconnect(); }
        }

        void delete(String key) throws Exception {
            HttpURLConnection connection = open("DELETE", key, new TreeMap<>());
            connections.remove(connection);
            connection.disconnect();
        }

        ArrayList<Entry> list(String prefix) throws Exception {
            ArrayList<Entry> entries = new ArrayList<>(); String continuation = "";
            for (int page = 0; page < 10000; page++) {
                TreeMap<String, String> query = new TreeMap<>();
                query.put("list-type", "2"); query.put("prefix", prefix); query.put("max-keys", "1000");
                if (!continuation.isBlank()) query.put("continuation-token", continuation);
                HttpURLConnection connection = open("GET", "", query);
                String next = "", key = "", etag = "";
                try (InputStream input = connection.getInputStream()) {
                    XmlPullParser parser = Xml.newPullParser();
                    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
                    parser.setInput(input, "UTF-8");
                    for (int event = parser.getEventType(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                        ensureActive();
                        if (event == XmlPullParser.START_TAG) {
                            if ("Contents".equals(parser.getName())) { key = ""; etag = ""; }
                            else if ("Key".equals(parser.getName())) key = parser.nextText();
                            else if ("ETag".equals(parser.getName())) etag = parser.nextText();
                            else if ("NextContinuationToken".equals(parser.getName())) next = parser.nextText();
                        } else if (event == XmlPullParser.END_TAG && "Contents".equals(parser.getName()) && key.startsWith(prefix)) entries.add(new Entry(key, etag));
                    }
                } finally { connections.remove(connection); connection.disconnect(); }
                if (next.isBlank()) return entries;
                if (next.equals(continuation)) throw new IOException("Repeated S3 continuation token");
                continuation = next;
            }
            throw new IOException("Cloud list exceeds safety limit");
        }

        void download(String key, File output, String expectedHash, long limit) throws Exception {
            download(key, output, expectedHash, limit, (bytes, size) -> {});
        }

        interface DownloadProgress { void update(long bytes, long size); }

        void download(String key, File output, String expectedHash, long limit, DownloadProgress progress) throws Exception {
            if (!expectedHash.matches("[a-fA-F0-9]{64}")) throw new IOException("Invalid cloud checksum");
            File temporary = new File(output.getParentFile(), output.getName() + "." + UUID.randomUUID() + ".download");
            HttpURLConnection connection = open("GET", key, new TreeMap<>());
            try {
                long size = connection.getContentLengthLong();
                progress.update(0, size);
                if (size > limit) throw new IOException("Download exceeds size limit");
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                long total = 0;
                long lastProgressAt = android.os.SystemClock.elapsedRealtime();
                try (InputStream input = connection.getInputStream(); FileOutputStream stream = new FileOutputStream(temporary)) {
                    byte[] buffer = new byte[65536]; int count;
                    while ((count = input.read(buffer)) != -1) {
                        ensureActive(); total += count;
                        if (total > limit) throw new IOException("Download exceeds size limit");
                        digest.update(buffer, 0, count); stream.write(buffer, 0, count);
                        long now = android.os.SystemClock.elapsedRealtime();
                        if (now - lastProgressAt >= 500) {
                            progress.update(total, size);
                            lastProgressAt = now;
                        }
                    }
                    stream.getFD().sync();
                }
                if (total == 0 || !hex(digest.digest()).equalsIgnoreCase(expectedHash)) throw new IOException("Download checksum mismatch");
                progress.update(total, size);
                java.nio.file.Files.move(temporary.toPath(), output.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } finally { connections.remove(connection); connection.disconnect(); temporary.delete(); }
        }

        void putFile(String key, File file, String contentType, String payloadHash) throws Exception {
            try (InputStream input = new FileInputStream(file)) {
                putStream(key, input, file.length(), contentType, payloadHash);
            }
        }

        boolean exists(String key) throws Exception {
            ensureActive();
            String host = "us-east-1".equals(region) ? bucket + ".s3.amazonaws.com" : bucket + ".s3." + region + ".amazonaws.com";
            String path = "/" + encodePath(key);
            Instant now = Instant.now();
            String timestamp = TIMESTAMP.format(now);
            String day = DAY.format(now);
            String payloadHash = sha256Hex(new byte[0]);
            ArrayList<String> names = new ArrayList<>(Arrays.asList("host", "x-amz-content-sha256", "x-amz-date"));
            if (!sessionToken.isBlank()) names.add("x-amz-security-token");
            names.sort(String::compareTo);
            StringBuilder canonicalHeaders = new StringBuilder();
            for (String name : names) canonicalHeaders.append(name).append(':').append(headerValue(name, host, "", payloadHash, timestamp)).append('\n');
            String signedHeaders = String.join(";", names);
            String canonicalRequest = "HEAD\n" + path + "\n\n" + canonicalHeaders + "\n" + signedHeaders + "\n" + payloadHash;
            String scope = day + "/" + region + "/s3/aws4_request";
            String stringToSign = "AWS4-HMAC-SHA256\n" + timestamp + "\n" + scope + "\n" + sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8));
            byte[] dateKey = hmac(("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8), day);
            byte[] regionKey = hmac(dateKey, region);
            byte[] serviceKey = hmac(regionKey, "s3");
            byte[] signingKey = hmac(serviceKey, "aws4_request");
            String signature = hex(hmac(signingKey, stringToSign));

            HttpURLConnection connection = (HttpURLConnection)new URL("https://" + host + path).openConnection();
            connection.setRequestMethod("HEAD");
            trackConnection(connection);
            try {
            ensureActive();
            connection.setConnectTimeout(sampleTraffic?3000:12_000);
            connection.setReadTimeout(sampleTraffic?5000:20_000);
            connection.setRequestProperty("x-amz-content-sha256", payloadHash);
            connection.setRequestProperty("x-amz-date", timestamp);
            if (!sessionToken.isBlank()) connection.setRequestProperty("x-amz-security-token", sessionToken);
            connection.setRequestProperty("Authorization", "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + scope + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature);
            int status = connection.getResponseCode();
            if (status == 404) return false;
            if (status >= 200 && status < 300) return true;
            throw new IOException("S3 HEAD HTTP " + status);
            } finally { connections.remove(connection); connection.disconnect(); }
        }

        private void putStream(String key, InputStream input, long length, String contentType, String payloadHash) throws Exception {
            ensureActive();
            String host = "us-east-1".equals(region) ? bucket + ".s3.amazonaws.com" : bucket + ".s3." + region + ".amazonaws.com";
            String path = "/" + encodePath(key);
            Instant now = Instant.now();
            String timestamp = TIMESTAMP.format(now);
            String day = DAY.format(now);
            ArrayList<String> names = new ArrayList<>(Arrays.asList("content-type", "host", "x-amz-content-sha256", "x-amz-date"));
            if (!sessionToken.isBlank()) names.add("x-amz-security-token");
            names.sort(String::compareTo);
            StringBuilder canonicalHeaders = new StringBuilder();
            for (String name : names) canonicalHeaders.append(name).append(':').append(headerValue(name, host, contentType, payloadHash, timestamp)).append('\n');
            String signedHeaders = String.join(";", names);
            String canonicalRequest = "PUT\n" + path + "\n\n" + canonicalHeaders + "\n" + signedHeaders + "\n" + payloadHash;
            String scope = day + "/" + region + "/s3/aws4_request";
            String stringToSign = "AWS4-HMAC-SHA256\n" + timestamp + "\n" + scope + "\n" + sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8));
            byte[] dateKey = hmac(("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8), day);
            byte[] regionKey = hmac(dateKey, region);
            byte[] serviceKey = hmac(regionKey, "s3");
            byte[] signingKey = hmac(serviceKey, "aws4_request");
            String signature = hex(hmac(signingKey, stringToSign));

            HttpURLConnection connection = (HttpURLConnection)new URL("https://" + host + path).openConnection();
            connection.setRequestMethod("PUT");
            trackConnection(connection);
            try {
            ensureActive();
            connection.setConnectTimeout(sampleTraffic?3000:20_000);
            connection.setReadTimeout(sampleTraffic?5000:45_000);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(length);
            connection.setRequestProperty("Content-Type", contentType);
            connection.setRequestProperty("x-amz-content-sha256", payloadHash);
            connection.setRequestProperty("x-amz-date", timestamp);
            if (!sessionToken.isBlank()) connection.setRequestProperty("x-amz-security-token", sessionToken);
            connection.setRequestProperty("Authorization", "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + scope + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature);
            try (OutputStream output = connection.getOutputStream()) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) >= 0) {
                    if (Thread.currentThread().isInterrupted() || !preferences.getBoolean("enabled", false) || !isAllowedMode(preferences.getString("mode", MODE_CAMERA), preferences)) {
                        connection.disconnect();
                        throw new UploadPausedException();
                    }
                    output.write(buffer, 0, count);
                }
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                InputStream error = connection.getErrorStream();
                String message = error == null ? "" : new String(readAll(error), StandardCharsets.UTF_8);
                throw new IOException("S3 HTTP " + status + ": " + message);
            }
            } finally { connections.remove(connection); connection.disconnect(); }
        }

        private String headerValue(String name, String host, String contentType, String hash, String timestamp) {
            switch (name) {
                case "content-type": return contentType;
                case "host": return host;
                case "x-amz-content-sha256": return hash;
                case "x-amz-date": return timestamp;
                case "x-amz-security-token": return sessionToken;
                default: return "";
            }
        }
    }

    private static String encodePath(String value) {
        StringBuilder output = new StringBuilder();
        for (byte next : value.getBytes(StandardCharsets.UTF_8)) {
            int valueByte = next & 0xff;
            if ((valueByte >= 'A' && valueByte <= 'Z') || (valueByte >= 'a' && valueByte <= 'z') || (valueByte >= '0' && valueByte <= '9') || valueByte == '-' || valueByte == '_' || valueByte == '.' || valueByte == '~' || valueByte == '/') {
                output.append((char)valueByte);
            } else {
                output.append('%').append(String.format(Locale.US, "%02X", valueByte));
            }
        }
        return output.toString();
    }

    private static byte[] hmac(byte[] key, String value) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(byte[] data) throws Exception { return hex(MessageDigest.getInstance("SHA-256").digest(data)); }

    private static String sha256Hex(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) digest.update(buffer, 0, count);
        }
        return hex(digest.digest());
    }

    private static final class UploadPausedException extends IOException {
        UploadPausedException() { super("Cloud upload paused for camera mode"); }
    }

    private static final class AbandonedUploadException extends IOException {
        AbandonedUploadException(String message) { super(message); }
    }

    private static String hex(byte[] data) {
        StringBuilder output = new StringBuilder(data.length * 2);
        for (byte next : data) output.append(String.format(Locale.US, "%02x", next));
        return output.toString();
    }

    private static byte[] readAll(File file) throws Exception {
        try (InputStream input = new FileInputStream(file)) { return readAll(input); }
    }

    private static byte[] readAll(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[64 * 1024];
        int count;
        while ((count = input.read(buffer)) >= 0) output.write(buffer, 0, count);
        return output.toByteArray();
    }
}

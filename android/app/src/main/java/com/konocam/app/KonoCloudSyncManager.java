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
    static final String MODE_CAMERA = "camera";
    static final String MODE_GALLERY = "gallery";
    static final String MODE_BACKGROUND = "background";

    private static final String PREFS = "kono-cloud-sync";
    private static final String UNIQUE_WORK = "kono-cloud-photo-sync";
    private static final String KEY_ALIAS = "kono-cloud-s3-secret";
    private static final String QUEUE_DIR = "CloudUploadQueue";
    private static final String RECEIPT_DIR = "CloudUploadReceipts";
    private static final String DELETED_DIR = "CloudDeletedPhotos";
    private static final String GALLERY_DIR = "NativeGallery";
    private static final String DEFAULT_BUCKET = "konrad-photo-portfolio-082237395700-eu-west-3-an";
    private static final String DEFAULT_REGION = "eu-west-3";
    private static final String DEFAULT_PREFIX = "albums/KONO CAM Beta/";

    private final Context context;
    private final SharedPreferences preferences;
    private final File queueDirectory;
    private SharedPreferences.OnSharedPreferenceChangeListener stateListener;

    void setStateListener(Runnable callback) {
        if (stateListener != null) preferences.unregisterOnSharedPreferenceChangeListener(stateListener);
        stateListener = callback == null ? null : (prefs, key) -> callback.run();
        if (stateListener != null) preferences.registerOnSharedPreferenceChangeListener(stateListener);
    }

    boolean isUploadActive() {
        return preferences.getBoolean("enabled", false)
            && MODE_GALLERY.equals(currentMode())
            && preferences.getBoolean("uploadActive", false);
    }

    KonoCloudSyncManager(Context context) throws IOException {
        this.context = context.getApplicationContext();
        preferences = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        queueDirectory = new File(this.context.getFilesDir(), QUEUE_DIR);
        if (!queueDirectory.exists() && !queueDirectory.mkdirs()) throw new IOException("Unable to create cloud upload queue");
        preferences.edit().putString("mode", MODE_CAMERA).putBoolean("uploadActive", false).apply();
    }

    JSObject configure(JSObject payload) throws Exception {
        String bucket = clean(payload.optString("bucket", DEFAULT_BUCKET));
        String region = clean(payload.optString("region", DEFAULT_REGION));
        String prefix = cleanPrefix(payload.optString("prefix", DEFAULT_PREFIX));
        String accessKey = clean(payload.optString("accessKey", ""));
        String sessionToken = payload.optString("sessionToken", "");
        String secret = payload.optString("secretKey", "");
        boolean enabled = payload.optBoolean("enabled", false);
        SharedPreferences.Editor edit = preferences.edit()
            .putBoolean("enabled", enabled)
            .putString("bucket", bucket)
            .putString("region", region)
            .putString("prefix", prefix)
            .putString("accessKey", accessKey);
        if (!secret.isBlank()) edit.putString("secret", encryptSecret(secret));
        if (!sessionToken.isBlank()) edit.putString("sessionToken", encryptSecret(sessionToken));
        edit.apply();
        if (enabled && isAllowedMode(currentMode())) schedule();
        return status();
    }

    JSObject status() {
        String mode = currentMode();
        int queued = queueCount();
        boolean uploading = preferences.getBoolean("uploadActive", false) && isAllowedMode(mode) && queued > 0;
        return new JSObject()
            .put("enabled", preferences.getBoolean("enabled", false))
            .put("configured", configured())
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
        // Upload only while the user is visibly in the gallery. Background work can
        // monopolize storage, hashing, networking, and CPU on low-memory phones.
        String safeMode = MODE_GALLERY.equals(mode) ? mode : MODE_CAMERA;
        preferences.edit().putString("mode", safeMode).apply();
        if (isAllowedMode(safeMode) && preferences.getBoolean("enabled", false)) {
            schedule();
        } else {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK);
        }
    }

    void enqueue(JSObject item) {
        if (item == null || !"photo".equals(item.optString("mediaType", "photo"))) return;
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
            if (preferences.getBoolean("enabled", false) && isAllowedMode(currentMode())) schedule();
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

    private String currentMode() {
        return preferences.getString("mode", MODE_CAMERA);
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

    private static boolean isAllowedMode(String mode) {
        return MODE_GALLERY.equals(mode);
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
                String id = clean(item.optString("id", ""));
                if (id.isBlank()) continue;
                File queueFile = new File(queueDirectory, id + ".json");
                File receiptFile = new File(receiptDirectory, id + ".json");
                if (queueFile.exists() || receiptFile.exists() || deletionMarker(context, id).exists()) continue;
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
            if (!preferences.getBoolean("enabled", false) || !isAllowedMode(preferences.getString("mode", MODE_CAMERA))) {
                return Result.success();
            }
            File directory = new File(context.getFilesDir(), QUEUE_DIR);
            int completed = 0;
            try {
                S3Client client = S3Client.from(preferences);
                backfillExistingPhotos(context);
                while (true) {
                    File[] queue = directory.listFiles((parent, name) -> name.endsWith(".json"));
                    if (queue == null || queue.length == 0) return Result.success();
                    Arrays.sort(queue, Comparator.comparingLong(File::lastModified));
                    preferences.edit()
                        .putBoolean("uploadActive", true)
                        .putInt("uploadTotal", completed + queue.length)
                        .putInt("uploadCompleted", completed)
                        .putString("lastError", "")
                        .apply();
                    for (File queueFile : queue) {
                        if (isStopped() || !isAllowedMode(preferences.getString("mode", MODE_CAMERA))) return Result.success();
                        String queuedSnapshot = new String(readAll(queueFile), StandardCharsets.UTF_8);
                        JSONObject item = new JSONObject(queuedSnapshot);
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
                return Result.success();
            } catch (Exception error) {
                preferences.edit().putString("lastError", error.getClass().getSimpleName() + ": " + error.getMessage()).apply();
                return Result.retry();
            } finally {
                preferences.edit().putBoolean("uploadActive", false).apply();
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
            String originalHash = sha256Hex(original);
            String developedHash = sha256Hex(developed);
            String prefix = cleanPrefix(preferences.getString("prefix", DEFAULT_PREFIX));
            String root = prefix + id + "/";
            String originalKey = root + "original.jpg";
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
            String deviceId = preferences.getString("deviceId", "");
            if (deviceId.isBlank()) {
                deviceId = UUID.randomUUID().toString();
                preferences.edit().putString("deviceId", deviceId).apply();
            }
            JSONObject manifest = new JSONObject()
                .put("schemaVersion", 1)
                .put("id", id)
                .put("createdAt", createdAt)
                .put("updatedAt", updatedAt)
                .put("deviceId", deviceId)
                .put("cameraName", item.optString("cameraName", "camera"))
                .put("filterFilename", filterFilename)
                .put("width", item.optInt("width", 0))
                .put("height", item.optInt("height", 0))
                .put("mediaType", "photo")
                .put("originalKey", originalKey)
                .put("developedKey", developedKey)
                .put("thumbnailKey", thumbnailKey)
                .put("recipeKey", recipeKey)
                .put("originalSHA256", originalHash)
                .put("developedSHA256", developedHash);

            client.putFile(originalKey, original, "image/jpeg", originalHash);
            client.putFile(developedKey, developed, "image/jpeg", developedHash);
            client.putFile(thumbnailKey, thumbnail, "image/jpeg", sha256Hex(thumbnail));
            client.put(recipeKey, recipeData, "application/json");
            client.put(manifestKey, manifest.toString(2).getBytes(StandardCharsets.UTF_8), "application/json");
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

    private static final class S3Client {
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

        void putFile(String key, File file, String contentType, String payloadHash) throws Exception {
            try (InputStream input = new FileInputStream(file)) {
                putStream(key, input, file.length(), contentType, payloadHash);
            }
        }

        boolean exists(String key) throws Exception {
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
            connection.setConnectTimeout(12_000);
            connection.setReadTimeout(20_000);
            connection.setRequestProperty("x-amz-content-sha256", payloadHash);
            connection.setRequestProperty("x-amz-date", timestamp);
            if (!sessionToken.isBlank()) connection.setRequestProperty("x-amz-security-token", sessionToken);
            connection.setRequestProperty("Authorization", "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + scope + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature);
            int status = connection.getResponseCode();
            connection.disconnect();
            if (status == 404) return false;
            if (status >= 200 && status < 300) return true;
            throw new IOException("S3 HEAD HTTP " + status);
        }

        private void putStream(String key, InputStream input, long length, String contentType, String payloadHash) throws Exception {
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
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(45_000);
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
                    if (Thread.currentThread().isInterrupted() || !isAllowedMode(preferences.getString("mode", MODE_CAMERA))) {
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
            connection.disconnect();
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

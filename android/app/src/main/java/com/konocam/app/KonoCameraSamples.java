package com.konocam.app;

import android.content.Context;
import android.net.Uri;
import android.system.Os;
import android.system.OsConstants;

import com.getcapacitor.JSObject;

import org.json.JSONObject;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.UUID;

/** Durable, content-addressed chooser artwork; never writes to Gallery or Photos. */
final class KonoCameraSamples {
    static final String DIRECTORY = "CameraSamples/v1";
    static final long IMAGE_LIMIT = 8L * 1024 * 1024;
    static final long SOURCE_LIMIT = 80L * 1024 * 1024;
    static final int DESCRIPTOR_LIMIT = 16 * 1024;
    static final Object LOCK = new Object();
    private final Context context;
    private final File root;

    KonoCameraSamples(Context context) throws IOException {
        this.context = context.getApplicationContext();
        root = new File(this.context.getFilesDir(), DIRECTORY);
        if (!root.getCanonicalPath().startsWith(this.context.getFilesDir().getCanonicalPath() + File.separator)) {
            throw new IOException("Camera sample cache escapes app storage");
        }
        ensureDirectories(root);
    }

    JSObject get(String key) throws Exception {
        key = requireHash(key);
        synchronized (LOCK) {
            JSONObject descriptor = readDescriptor(root, key);
            return descriptor == null ? missing() : result(root, descriptor);
        }
    }

    JSObject put(String key, byte[] main, byte[] frame, String sourceHash) throws Exception {
        return put(key, main, frame, sourceHash, false);
    }

    JSObject put(String key, byte[] main, byte[] frame, String sourceHash, boolean localOnly) throws Exception {
        key = requireHash(key);
        sourceHash = requireHash(sourceHash);
        requireBytes(main, IMAGE_LIMIT);
        if (frame != null) requireBytes(frame, IMAGE_LIMIT);
        synchronized (LOCK) {
            JSONObject descriptor = new JSONObject().put("schema", 1).put("key", key)
                .put("sourceHash", sourceHash).put("mainSHA256", hash(main)).put("mainSize", main.length)
                .put("mainType", imageType(main));
            writeContent(blobFile(root, descriptor.getString("mainSHA256")), main);
            if (frame != null) {
                descriptor.put("frameSHA256", hash(frame)).put("frameSize", frame.length)
                    .put("frameType", imageType(frame));
                writeContent(blobFile(root, descriptor.getString("frameSHA256")), frame);
            }
            // Queue first: a crash between these commits still leaves the upload retryable.
            if (localOnly) descriptor.put("localOnly", true);
            else writeAtomic(scoped(root, "pending/" + key + ".json"), descriptor.toString().getBytes(StandardCharsets.UTF_8));
            commitDescriptor(root, descriptor);
            return result(root, descriptor);
        }
    }

    JSObject storeSource(byte[] data) throws Exception {
        requireBytes(data, SOURCE_LIMIT);
        String digest = hash(data);
        synchronized (LOCK) {
            writeContent(sourceFile(root, digest), data);
            writeAtomic(scoped(root, "pending/source-" + digest + ".json"),
                new JSONObject().put("sourceHash", digest).toString().getBytes(StandardCharsets.UTF_8));
        }
        return new JSObject().put("sourceHash", digest).put("fileUrl", Uri.fromFile(sourceFile(root, digest)).toString());
    }

    byte[] readSource(String hash) throws Exception {
        hash = requireHash(hash);
        synchronized (LOCK) {
            File file = sourceFile(root, hash);
            if (!verified(file, hash, SOURCE_LIMIT, -1)) throw new IOException("Camera sample source is missing or corrupt");
            return readBounded(file, SOURCE_LIMIT);
        }
    }

    JSObject cloudSyncSample(String key, String sourceHash) throws Exception {
        key = requireHash(key);
        sourceHash = requireHash(sourceHash);
        try { return KonoCloudSyncManager.syncCameraSample(context, key, sourceHash, root); }
        catch (Exception error) {
            // Connectivity is not a cache miss. Keep usable local artwork on screen.
            return get(key).put("synced", false).put("error", safeError(error));
        }
    }

    JSObject syncSource(String hash) throws Exception {
        hash = requireHash(hash);
        try { return KonoCloudSyncManager.syncCameraSampleSource(context, hash, root); }
        catch (Exception error) {
            File file = sourceFile(root, hash);
            boolean present = verified(file, hash, SOURCE_LIMIT, -1);
            return new JSObject().put("missing", !present).put("sourceHash", hash).put("synced", false)
                .put("fileUrl", present ? Uri.fromFile(file).toString() : "").put("error", safeError(error));
        }
    }

    private static String safeError(Exception error) {
        // Do not expose request details or credentials through the bridge.
        return error instanceof IOException ? "Camera sample sync unavailable" : "Camera sample sync failed";
    }

    static String requireHash(String value) throws IOException {
        if (value == null || !value.matches("[a-fA-F0-9]{64}")) throw new IOException("Invalid camera sample hash");
        return value.toLowerCase(Locale.US);
    }

    static void requireBytes(byte[] bytes, long limit) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > limit) throw new IOException("Invalid camera sample size");
    }

    static String hash(byte[] data) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    static String hash(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return hex(digest.digest());
    }

    private static String hex(byte[] data) {
        StringBuilder result = new StringBuilder(64);
        for (byte value : data) result.append(String.format(Locale.US, "%02x", value));
        return result.toString();
    }

    private static String imageType(byte[] data) {
        return data.length >= 8 && data[0] == (byte) 137 && data[1] == 80 && data[2] == 78 && data[3] == 71
            ? "image/png" : "image/jpeg";
    }

    static File scoped(File root, String relative) throws IOException {
        File file = new File(root, relative);
        if (!file.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) {
            throw new IOException("Camera sample path escapes cache");
        }
        return file;
    }

    /**
     * Drops chooser samples that are no longer shown: renders of photos outside keepSources, and anything made
     * before the first prune (the old full-size renders), with their queued uploads. Source photos are kept.
     * Returns the number of files deleted.
     */
    int prune(java.util.Set<String> keepSources, String version) throws Exception {
        synchronized (LOCK) {
            // Marker = "<sample version> <time>". A new version makes every older render unused.
            File marker = scoped(root, "tiny-since");
            String stored = marker.isFile() ? new String(readBounded(marker, 256), StandardCharsets.UTF_8).trim() : "";
            String wanted = version == null ? "" : version;
            if (!stored.startsWith(wanted + " ")) {
                stored = wanted + " " + System.currentTimeMillis();
                writeAtomic(marker, stored.getBytes(StandardCharsets.UTF_8));
            }
            long since = Long.parseLong(stored.substring(stored.lastIndexOf(' ') + 1));
            int deleted = 0;
            java.util.Set<String> liveBlobs = new java.util.HashSet<>();
            for (String dir : new String[] { "pending", "descriptors" }) {
                File[] files = scoped(root, dir).listFiles();
                if (files == null) continue;
                for (File file : files) {
                    if (!file.getName().endsWith(".json")) continue;
                    JSONObject descriptor;
                    try { descriptor = new JSONObject(new String(readBounded(file, DESCRIPTOR_LIMIT), StandardCharsets.UTF_8)); }
                    catch (Exception broken) { if (file.delete()) deleted++; continue; }
                    // An unused sample's queued upload is dropped too: there is no point syncing it.
                    boolean keep = file.lastModified() >= since && keepSources.contains(descriptor.optString("sourceHash"));
                    if (!keep) { if (file.delete()) deleted++; continue; }
                    liveBlobs.add(descriptor.optString("mainSHA256"));
                    if (descriptor.has("frameSHA256")) liveBlobs.add(descriptor.optString("frameSHA256"));
                }
            }
            File[] blobs = scoped(root, "blobs").listFiles();
            if (blobs != null) for (File blob : blobs) {
                String name = blob.getName();
                String hash = name.endsWith(".img") ? name.substring(0, name.length() - 4) : name;
                if (!liveBlobs.contains(hash) && blob.delete()) deleted++;
            }
            android.util.Log.i("KonoSamples", "prune root=" + root + " since=" + since + " liveBlobs=" + liveBlobs.size()
                + " blobsSeen=" + (blobs == null ? -1 : blobs.length) + " deleted=" + deleted);
            return deleted;
        }
    }

    static File blobFile(File root, String hash) throws IOException { return scoped(root, "blobs/" + requireHash(hash) + ".img"); }
    static File sourceFile(File root, String hash) throws IOException { return scoped(root, "sources/" + requireHash(hash) + ".jpg"); }

    static void ensureDirectories(File root) throws IOException {
        for (String path : new String[] { "blobs", "sources", "descriptors", "pending" }) {
            File dir = scoped(root, path);
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create camera sample cache");
        }
    }

    static JSONObject readDescriptor(File root, String key) throws Exception {
        key = requireHash(key);
        // Pending includes a full descriptor, so a crash immediately before its final
        // commit can reuse complete blobs without regenerating or losing the upload.
        for (String dir : new String[] { "descriptors", "pending" }) {
            File file = scoped(root, dir + "/" + key + ".json");
            if (!file.isFile()) continue;
            try {
                JSONObject descriptor = new JSONObject(new String(readBounded(file, DESCRIPTOR_LIMIT), StandardCharsets.UTF_8));
                validateDescriptor(descriptor, key, null);
                if (filesValid(root, descriptor)) return descriptor;
            } catch (Exception invalid) { /* Incomplete cache is a miss, not a UI failure. */ }
        }
        return null;
    }

    static void validateDescriptor(JSONObject descriptor, String key, String sourceHash) throws Exception {
        if (descriptor.getInt("schema") != 1 || !requireHash(key).equals(descriptor.getString("key"))) {
            throw new IOException("Invalid camera sample descriptor");
        }
        String source = requireHash(descriptor.getString("sourceHash"));
        if (sourceHash != null && !requireHash(sourceHash).equals(source)) throw new IOException("Camera sample source mismatch");
        validatePart(descriptor, "main");
        if (descriptor.has("frameSHA256")) validatePart(descriptor, "frame");
    }

    private static void validatePart(JSONObject descriptor, String part) throws Exception {
        requireHash(descriptor.getString(part + "SHA256"));
        long size = descriptor.getLong(part + "Size");
        String type = descriptor.getString(part + "Type");
        if (size <= 0 || size > IMAGE_LIMIT || !("image/png".equals(type) || "image/jpeg".equals(type))) {
            throw new IOException("Invalid camera sample image descriptor");
        }
    }

    static boolean filesValid(File root, JSONObject descriptor) throws Exception {
        String main = descriptor.getString("mainSHA256");
        if (!verified(blobFile(root, main), main, IMAGE_LIMIT, descriptor.getLong("mainSize"))) return false;
        if (!descriptor.has("frameSHA256")) return true;
        String frame = descriptor.getString("frameSHA256");
        return verified(blobFile(root, frame), frame, IMAGE_LIMIT, descriptor.getLong("frameSize"));
    }

    static boolean verified(File file, String hash, long limit, long expectedSize) throws Exception {
        return file.isFile() && file.length() > 0 && file.length() <= limit
            && (expectedSize < 0 || file.length() == expectedSize) && hash(file).equals(requireHash(hash));
    }

    static JSObject missing() { return new JSObject().put("missing", true); }

    static JSObject result(File root, JSONObject descriptor) throws Exception {
        JSObject result = new JSObject().put("missing", false).put("sourceHash", descriptor.getString("sourceHash"))
            .put("fileUrl", Uri.fromFile(blobFile(root, descriptor.getString("mainSHA256"))).toString());
        if (descriptor.has("frameSHA256")) {
            result.put("frameFileUrl", Uri.fromFile(blobFile(root, descriptor.getString("frameSHA256"))).toString());
        }
        return result;
    }

    static void commitDescriptor(File root, JSONObject descriptor) throws Exception {
        validateDescriptor(descriptor, descriptor.getString("key"), null);
        if (!filesValid(root, descriptor)) throw new IOException("Camera sample images incomplete");
        writeAtomic(scoped(root, "descriptors/" + requireHash(descriptor.getString("key")) + ".json"),
            descriptor.toString().getBytes(StandardCharsets.UTF_8));
    }

    static byte[] readBounded(File file, long limit) throws IOException {
        if (!file.isFile() || file.length() <= 0 || file.length() > limit) throw new IOException("Camera sample exceeds size limit");
        try (FileInputStream input = new FileInputStream(file); java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if ((long) output.size() + count > limit) throw new IOException("Camera sample exceeds size limit");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private static void writeContent(File target, byte[] bytes) throws Exception {
        if (verified(target, hash(bytes), bytes.length, bytes.length)) return;
        writeAtomic(target, bytes);
    }

    static void writeAtomic(File target, byte[] bytes) throws Exception {
        File dir = target.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create camera sample directory");
        File temp = new File(dir, target.getName() + "." + UUID.randomUUID() + ".tmp");
        try {
            try (FileOutputStream output = new FileOutputStream(temp)) { output.write(bytes); output.getFD().sync(); }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            syncDirectory(dir);
        } finally { temp.delete(); }
    }

    static void syncDirectory(File dir) throws Exception {
        if (!dir.isDirectory()) throw new IOException("Not a camera sample directory");
        FileDescriptor fd = Os.open(dir.getAbsolutePath(), OsConstants.O_RDONLY, 0);
        try { Os.fsync(fd); } finally { Os.close(fd); }
    }
}

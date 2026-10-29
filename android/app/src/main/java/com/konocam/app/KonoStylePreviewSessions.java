package com.konocam.app;

import android.content.Context;
import android.net.Uri;
import com.getcapacitor.JSObject;
import org.json.JSONObject;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.UUID;

/** Foreground-managed disposable previews; deliberately has no gallery or cloud dependencies. */
final class KonoStylePreviewSessions {
    static final long TTL_MS = 30L * 60 * 1000;
    static final long SOURCE_LIMIT = 80L * 1024 * 1024;
    static final long IMAGE_LIMIT = 8L * 1024 * 1024;
    private static final Object LOCK = new Object();
    private final File root;

    KonoStylePreviewSessions(Context context) throws IOException {
        root = new File(context.getApplicationContext().getCacheDir(), "KonoStylePreviews");
        if (Files.isSymbolicLink(root.toPath())) throw new IOException("Invalid preview root");
        Files.createDirectories(root.toPath());
    }

    JSObject create(byte[] original, String sourceKey) throws Exception {
        requireBytes(original, SOURCE_LIMIT);
        original = original.clone();
        if (sourceKey == null || sourceKey.length() > 4096) throw new IOException("Invalid source key");
        String hash = KonoCameraSamples.hash(original);
        String identity = KonoCameraSamples.hash(sourceKey.getBytes(StandardCharsets.UTF_8));
        synchronized (LOCK) {
            long now = System.currentTimeMillis();
            for (File directory : directories()) {
                try {
                    JSONObject meta = metadata(directory);
                    if (meta.getLong("expiresAt") > now && hash.equals(meta.getString("sourceHash"))
                        && identity.equals(meta.getString("sourceKeyHash"))) {
                        readSource(directory.getName());
                        return sessionResult(directory.getName(), meta);
                    }
                } catch (Exception ignored) { /* Incomplete sessions are not reusable. */ }
            }
            String id = UUID.randomUUID().toString();
            File directory = directory(id);
            Files.createDirectory(directory.toPath());
            JSONObject meta = new JSONObject().put("sourceHash", hash).put("sourceKeyHash", identity)
                .put("createdAt", now).put("expiresAt", now + TTL_MS);
            try {
                KonoCameraSamples.writeAtomic(scoped(directory, "source.bin"), original);
                KonoCameraSamples.writeAtomic(scoped(directory, "session.json"), meta.toString().getBytes(StandardCharsets.UTF_8));
            } catch (Exception error) { deleteTree(directory); throw error; }
            return sessionResult(id, meta);
        }
    }

    byte[] readSource(String sessionId) throws Exception {
        synchronized (LOCK) {
            File directory = active(sessionId);
            byte[] source = read(scoped(directory, "source.bin"), SOURCE_LIMIT);
            if (!KonoCameraSamples.hash(source).equals(metadata(directory).getString("sourceHash")))
                throw new IOException("Preview source is corrupt");
            return source;
        }
    }

    JSObject get(String sessionId, String key) throws Exception {
        key = KonoCameraSamples.requireHash(key);
        synchronized (LOCK) {
            File directory = active(sessionId);
            File descriptor = scoped(directory, key + ".json");
            if (!descriptor.isFile()) return new JSObject().put("missing", true);
            try {
                JSONObject meta = new JSONObject(new String(read(descriptor, 16384), StandardCharsets.UTF_8));
                String mainHash = KonoCameraSamples.requireHash(meta.getString("main"));
                File main = scoped(directory, mainHash + ".bin");
                if (!verified(main, mainHash)) return new JSObject().put("missing", true);
                JSObject result = new JSObject().put("missing", false).put("fileUrl", Uri.fromFile(main).toString());
                if (meta.has("frame")) {
                    String frameHash = KonoCameraSamples.requireHash(meta.getString("frame"));
                    File frame = scoped(directory, frameHash + ".bin");
                    if (!verified(frame, frameHash)) return new JSObject().put("missing", true);
                    result.put("frameFileUrl", Uri.fromFile(frame).toString());
                }
                return result;
            } catch (Exception error) { return new JSObject().put("missing", true); }
        }
    }

    JSObject put(String sessionId, String key, byte[] main, byte[] frame) throws Exception {
        key = KonoCameraSamples.requireHash(key);
        requireBytes(main, IMAGE_LIMIT);
        if (frame != null) requireBytes(frame, IMAGE_LIMIT);
        synchronized (LOCK) {
            File directory = active(sessionId);
            JSONObject meta = new JSONObject().put("main", store(directory, main));
            if (frame != null) meta.put("frame", store(directory, frame));
            // Commit the descriptor only after every referenced immutable blob is present.
            active(sessionId);
            KonoCameraSamples.writeAtomic(scoped(directory, key + ".json"), meta.toString().getBytes(StandardCharsets.UTF_8));
            return get(sessionId, key);
        }
    }

    void cleanupExpired(long now) throws Exception {
        synchronized (LOCK) {
            for (File directory : directories()) {
                boolean expired;
                try { expired = metadata(directory).getLong("expiresAt") <= now; }
                catch (Exception error) { expired = true; }
                if (expired) deleteTree(directory);
            }
        }
    }

    private File active(String id) throws Exception {
        File directory = directory(id);
        if (metadata(directory).getLong("expiresAt") <= System.currentTimeMillis())
            throw new IOException("Style preview session expired");
        return directory;
    }

    private File directory(String id) throws IOException {
        if (id == null || !id.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}"))
            throw new IOException("Invalid preview session ID");
        return scoped(root, id);
    }

    private File[] directories() throws IOException {
        if (Files.isSymbolicLink(root.toPath())) throw new IOException("Invalid preview root");
        File[] files = root.listFiles();
        if (files == null) throw new IOException("Cannot list preview sessions");
        return java.util.Arrays.stream(files).filter(file -> file.getName().matches(
            "[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
            && Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)).toArray(File[]::new);
    }

    private static File scoped(File directory, String name) throws IOException {
        File file = new File(directory, name);
        if (Files.isSymbolicLink(directory.toPath()) || Files.isSymbolicLink(file.toPath())
            || !file.getCanonicalFile().getParentFile().equals(directory.getCanonicalFile()))
            throw new IOException("Invalid preview path");
        return file;
    }

    private static JSONObject metadata(File directory) throws Exception {
        return new JSONObject(new String(read(scoped(directory, "session.json"), 16384), StandardCharsets.UTF_8));
    }

    private static byte[] read(File file, long limit) throws IOException {
        if (Files.isSymbolicLink(file.toPath()) || !file.isFile() || file.length() <= 0 || file.length() > limit)
            throw new IOException("Missing or oversized preview file");
        // Bounded read also rejects growth after the stat check.
        try (java.io.InputStream input = Files.newInputStream(file.toPath());
             java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if ((long) output.size() + count > limit) throw new IOException("Oversized preview file");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private static void requireBytes(byte[] data, long limit) throws IOException {
        if (data == null || data.length == 0 || data.length > limit) throw new IOException("Invalid preview bytes");
    }

    private static String store(File directory, byte[] data) throws Exception {
        String hash = KonoCameraSamples.hash(data);
        KonoCameraSamples.writeAtomic(scoped(directory, hash + ".bin"), data);
        return hash;
    }

    private static boolean verified(File file, String hash) throws Exception {
        return hash.equals(KonoCameraSamples.hash(read(file, IMAGE_LIMIT)));
    }

    private static JSObject sessionResult(String id, JSONObject meta) throws Exception {
        return new JSObject().put("sessionId", id).put("expiresAt", meta.getLong("expiresAt"));
    }

    private static void deleteTree(File file) throws IOException {
        // Never follow links, including malicious links planted inside an otherwise valid session.
        if (Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("Cannot clean preview session");
            for (File child : children) deleteTree(child);
        }
        Files.deleteIfExists(file.toPath());
    }
}

package com.konocam.app;

import android.content.Context;
import android.os.Build;

import com.getcapacitor.JSObject;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class KonoPendingCaptureStore {
    static final class PendingCapture {
        final String id;
        final File rawFile;
        final File metadataFile;
        final JSObject metadata;
        volatile long exposureAt;

        PendingCapture(String id, File rawFile, File metadataFile, JSObject metadata) {
            this.id = id;
            this.rawFile = rawFile;
            this.metadataFile = metadataFile;
            this.metadata = metadata;
        }

        JSObject payload() throws Exception {
            JSONObject payload = metadata.optJSONObject("payload");
            JSObject result = payload == null ? new JSObject() : JSObject.fromJSONObject(payload);
            return result.put("capturedAt", metadata.optLong("capturedAt", metadata.optLong("createdAt")));
        }
    }

    private final File directory;
    private final java.util.Set<String> recoveryFiles = new java.util.HashSet<>();

    KonoPendingCaptureStore(Context context) throws IOException {
        directory = new File(context.getFilesDir(), "PendingCaptures");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("Unable to create the pending capture journal");
        }
        removeTemporaryFiles();
        File[] existing = directory.listFiles((dir, name) -> name.endsWith(".json"));
        if (existing != null) for (File file : existing) recoveryFiles.add(file.getName());
    }

    synchronized PendingCapture create(JSObject payload) throws IOException {
        String id = UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
        File rawFile = new File(directory, id + "-raw.jpg");
        File metadataFile = new File(directory, id + ".json");
        JSObject metadata = new JSObject()
            .put("id", id)
            .put("createdAt", System.currentTimeMillis())
            .put("state", "capturing")
            .put("attempts", 0)
            .put("payload", payload == null ? new JSObject() : payload);
        writeMetadata(metadataFile, metadata);
        return new PendingCapture(id, rawFile, metadataFile, metadata);
    }

    synchronized void markCaptured(PendingCapture capture) throws IOException {
        if (capture == null || !capture.rawFile.isFile() || capture.rawFile.length() <= 0) {
            throw new IOException("Captured photo is empty");
        }
        long capturedAt = capture.exposureAt > 0 ? capture.exposureAt
            : KonoGalleryStore.photoDate(capture.rawFile, capture.metadata.optLong("createdAt"));
        try (FileOutputStream output = new FileOutputStream(capture.rawFile, true)) {
            output.getFD().sync();
        }
        capture.metadata.put("state", "captured");
        capture.metadata.put("capturedAt", capturedAt);
        capture.metadata.put("rawBytes", capture.rawFile.length());
        writeMetadata(capture.metadataFile, capture.metadata);
    }

    synchronized void markGalleryWritten(PendingCapture capture, JSObject item) throws IOException {
        capture.metadata.put("state", "gallery-written");
        capture.metadata.put("galleryItem", item == null ? new JSObject() : item);
        writeMetadata(capture.metadataFile, capture.metadata);
    }

    synchronized void markFailed(PendingCapture capture, Exception error) {
        if (capture == null) return;
        try {
            capture.metadata.put("state", "captured");
            capture.metadata.put("attempts", capture.metadata.optInt("attempts", 0) + 1);
            capture.metadata.put("lastError", error == null ? "Unknown processing failure" : String.valueOf(error.getMessage()));
            writeMetadata(capture.metadataFile, capture.metadata);
        } catch (Exception ignored) {
            // The raw JPEG remains durable even if updating diagnostics fails.
        }
    }

    synchronized List<PendingCapture> listRecoverable() {
        File[] files = directory.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".json"));
        List<PendingCapture> captures = new ArrayList<>();
        if (files == null) return captures;
        for (File metadataFile : files) {
            // Only recover journals inherited from a previous process, never a live capture.
            if (!recoveryFiles.contains(metadataFile.getName())) continue;
            try {
                JSObject metadata = new JSObject(new String(readAll(metadataFile), StandardCharsets.UTF_8));
                String id = metadata.optString("id", metadataFile.getName().replaceFirst("\\.json$", ""));
                File rawFile = new File(directory, id + "-raw.jpg");
                if (!rawFile.isFile() || rawFile.length() <= 0) {
                    metadataFile.delete();
                    rawFile.delete();
                    continue;
                }
                captures.add(new PendingCapture(id, rawFile, metadataFile, metadata));
            } catch (Exception ignored) {
                // Keep unreadable raw files for manual recovery instead of deleting user photos.
            }
        }
        captures.sort(Comparator.comparingLong(value -> value.metadata.optLong("createdAt", 0)));
        return captures;
    }

    synchronized void complete(PendingCapture capture) {
        if (capture == null) return;
        capture.metadataFile.delete();
        capture.rawFile.delete();
        KonoRawDeveloper.discard(capture.rawFile);
    }

    /** Journalled shots waiting for recovery (held speed-shooting shots, or ones left by an earlier run). */
    synchronized int recoverableCount() {
        int count = 0;
        for (String name : recoveryFiles) if (new File(directory, name).isFile()) count++;
        return count;
    }

    synchronized void queueRecovery(PendingCapture capture) {
        recoveryFiles.add(capture.metadataFile.getName());
    }

    synchronized void discard(PendingCapture capture) {
        complete(capture);
    }

    private void removeTemporaryFiles() {
        File[] files = directory.listFiles((dir, name) -> name.endsWith(".tmp"));
        if (files == null) return;
        for (File file : files) file.delete();
    }

    private static byte[] readAll(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) output.write(buffer, 0, read);
            return output.toByteArray();
        }
    }

    private static void writeMetadata(File destination, JSObject metadata) throws IOException {
        File temporary = new File(destination.getParentFile(), destination.getName() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(metadata.toString().getBytes(StandardCharsets.UTF_8));
            output.getFD().sync();
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } else if (!temporary.renameTo(destination)) {
            throw new IOException("Unable to commit pending capture metadata");
        }
    }
}

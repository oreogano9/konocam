package com.konocam.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Trace;
import android.provider.MediaStore;
import android.util.Size;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class KonoGalleryStore {
    interface ItemWriteListener {
        void onItemWritten(JSObject item);
    }

    static final String ALBUM_NAME = "KONO CAM Beta";
    private static final int THUMBNAIL_MAX_SIDE = 640;

    private final Context context;
    private final File directory;
    private List<JSObject> itemIndex;
    private long indexedDirectoryModified = Long.MIN_VALUE;
    private int indexRebuildCount;
    private ItemWriteListener itemWriteListener;

    KonoGalleryStore(Context context) throws IOException {
        this.context = context.getApplicationContext();
        this.directory = new File(context.getFilesDir(), "NativeGallery");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("Unable to create the app gallery");
        }
    }

    synchronized void setItemWriteListener(ItemWriteListener listener) {
        itemWriteListener = listener;
    }

    private void notifyItemWritten(JSObject item) {
        if (itemWriteListener != null && item != null) itemWriteListener.onItemWritten(item);
    }

    synchronized JSObject write(byte[] processed, byte[] original, String filename, String cameraName, JSObject extras) throws Exception {
        String id = UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
        String safeFilename = sanitizeFilename(filename, "kono-cam.jpg");
        String extension = extensionFor(safeFilename, processed);
        if (!safeFilename.toLowerCase(Locale.ROOT).endsWith(extension)) {
            safeFilename += extension;
        }
        long createdAt = System.currentTimeMillis();
        File processedFile = new File(directory, id + "-" + safeFilename);
        File originalFile = original == null ? processedFile : new File(directory, id + "-original-" + safeFilename);
        File thumbnailFile = new File(directory, id + "-thumb.jpg");
        File metadataFile = new File(directory, id + ".json");

        writeAtomic(processedFile, processed);
        if (original != null) {
            writeAtomic(originalFile, original);
        }

        String mediaType = inferMediaType(safeFilename, processed);
        byte[] thumbnail = makeThumbnail(processedFile, processed, mediaType);
        if (thumbnail != null) {
            writeAtomic(thumbnailFile, thumbnail);
        }
        int[] dimensions = mediaDimensions(processedFile, processed, mediaType);

        JSObject item = new JSObject()
            .put("id", id)
            .put("filename", safeFilename)
            .put("fileUrl", Uri.fromFile(processedFile).toString())
            .put("originalFileUrl", Uri.fromFile(originalFile).toString())
            .put("thumbnailFileUrl", Uri.fromFile(thumbnail == null ? processedFile : thumbnailFile).toString())
            .put("cameraName", cameraName == null || cameraName.isBlank() ? "camera" : cameraName)
            .put("createdAt", createdAt)
            .put("width", dimensions[0] > 0 ? dimensions[0] : JSONObject.NULL)
            .put("height", dimensions[1] > 0 ? dimensions[1] : JSONObject.NULL)
            .put("fileBacked", true)
            .put("thumbnailBacked", thumbnail != null)
            .put("processing", false)
            .put("source", "native-android")
            .put("mediaType", mediaType);
        copyExtras(extras, item);
        writeAtomic(metadataFile, item.toString(2).getBytes(StandardCharsets.UTF_8));
        metadataFile.setLastModified(createdAt);
        updateIndex(item);
        notifyItemWritten(item);
        return item;
    }

    synchronized JSObject writeFile(File source, String filename, String cameraName, JSObject extras) throws Exception {
        return writeFile(source, null, filename, cameraName, extras);
    }

    synchronized JSObject writeFile(File source, File originalSource, String filename, String cameraName, JSObject extras) throws Exception {
        if (source == null || !source.isFile() || source.length() <= 0) throw new IOException("Gallery media is empty");
        String id = UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
        String safeFilename = sanitizeFilename(filename, "kono-video.mp4");
        String extension = extensionFor(safeFilename, null);
        if (!safeFilename.toLowerCase(Locale.ROOT).endsWith(extension)) safeFilename += extension;
        long createdAt = System.currentTimeMillis();
        File processedFile = new File(directory, id + "-" + safeFilename);
        File originalFile = originalSource == null
            ? processedFile
            : new File(directory, id + "-original" + extensionFor(originalSource.getName(), null));
        File thumbnailFile = new File(directory, id + "-thumb.jpg");
        File metadataFile = new File(directory, id + ".json");
        writeAtomic(processedFile, source);
        if (originalSource != null) writeAtomic(originalFile, originalSource);

        String mediaType = inferMediaType(safeFilename, null);
        byte[] thumbnail = makeThumbnail(processedFile, null, mediaType);
        if (thumbnail != null) writeAtomic(thumbnailFile, thumbnail);
        int[] dimensions = mediaDimensions(processedFile, null, mediaType);
        JSObject item = new JSObject()
            .put("id", id)
            .put("filename", safeFilename)
            .put("fileUrl", Uri.fromFile(processedFile).toString())
            .put("originalFileUrl", Uri.fromFile(originalFile).toString())
            .put("thumbnailFileUrl", Uri.fromFile(thumbnail == null ? processedFile : thumbnailFile).toString())
            .put("cameraName", cameraName == null || cameraName.isBlank() ? "camera" : cameraName)
            .put("createdAt", createdAt)
            .put("width", dimensions[0] > 0 ? dimensions[0] : JSONObject.NULL)
            .put("height", dimensions[1] > 0 ? dimensions[1] : JSONObject.NULL)
            .put("fileBacked", true)
            .put("thumbnailBacked", thumbnail != null)
            .put("processing", false)
            .put("source", "native-android")
            .put("mediaType", mediaType);
        copyExtras(extras, item);
        writeAtomic(metadataFile, item.toString(2).getBytes(StandardCharsets.UTF_8));
        metadataFile.setLastModified(createdAt);
        updateIndex(item);
        notifyItemWritten(item);
        return item;
    }

    synchronized JSObject replace(String fileUrl, String originalFileUrl, byte[] processed, String filename, String cameraName, JSObject extras) throws Exception {
        File processedFile = requireGalleryFile(fileUrl);
        File originalFile = originalFileUrl == null ? processedFile : requireGalleryFile(originalFileUrl);
        String id = findId(processedFile);
        File metadataFile = new File(directory, id + ".json");
        JSObject previous = readMetadata(metadataFile);
        long createdAt = previous == null ? System.currentTimeMillis() : previous.optLong("createdAt", System.currentTimeMillis());
        String safeFilename = sanitizeFilename(filename, previous == null ? processedFile.getName() : previous.optString("filename", processedFile.getName()));
        File thumbnailFile = new File(directory, id + "-thumb.jpg");

        writeAtomic(processedFile, processed);
        byte[] thumbnail = makeThumbnail(processedFile, processed, "photo");
        if (thumbnail != null) {
            writeAtomic(thumbnailFile, thumbnail);
        }
        int[] dimensions = mediaDimensions(processedFile, processed, "photo");
        JSObject item = new JSObject()
            .put("id", id)
            .put("filename", safeFilename)
            .put("fileUrl", Uri.fromFile(processedFile).toString())
            .put("originalFileUrl", Uri.fromFile(originalFile).toString())
            .put("thumbnailFileUrl", Uri.fromFile(thumbnail == null ? processedFile : thumbnailFile).toString())
            .put("cameraName", cameraName == null || cameraName.isBlank() ? previous == null ? "camera" : previous.optString("cameraName", "camera") : cameraName)
            .put("createdAt", createdAt)
            .put("width", dimensions[0] > 0 ? dimensions[0] : JSONObject.NULL)
            .put("height", dimensions[1] > 0 ? dimensions[1] : JSONObject.NULL)
            .put("fileBacked", true)
            .put("thumbnailBacked", thumbnail != null)
            .put("processing", false)
            .put("source", "native-android")
            .put("mediaType", "photo");
        if (previous != null) {
            copyExtras(previous, item);
        }
        copyExtras(extras, item);
        writeAtomic(metadataFile, item.toString(2).getBytes(StandardCharsets.UTF_8));
        metadataFile.setLastModified(createdAt);
        updateIndex(item);
        notifyItemWritten(item);
        return item;
    }

    synchronized JSObject replaceFile(String fileUrl, String originalFileUrl, File source, JSObject extras) throws Exception {
        if (source == null || !source.isFile()) throw new IOException("Replacement media is missing");
        File processedFile = requireGalleryFile(fileUrl);
        File originalFile = originalFileUrl == null ? processedFile : requireGalleryFile(originalFileUrl);
        String id = findId(processedFile);
        File metadataFile = new File(directory, id + ".json");
        JSObject previous = readMetadata(metadataFile);
        if (previous == null) throw new IOException("Gallery metadata is missing");
        File thumbnailFile = new File(directory, id + "-thumb.jpg");
        writeAtomic(processedFile, source);
        String mediaType = inferMediaType(previous.optString("filename", processedFile.getName()), null);
        byte[] thumbnail = makeThumbnail(processedFile, null, mediaType);
        if (thumbnail != null) writeAtomic(thumbnailFile, thumbnail);
        int[] dimensions = mediaDimensions(processedFile, null, mediaType);
        JSObject item = new JSObject()
            .put("id", id)
            .put("filename", previous.optString("filename", processedFile.getName()))
            .put("fileUrl", Uri.fromFile(processedFile).toString())
            .put("originalFileUrl", Uri.fromFile(originalFile).toString())
            .put("thumbnailFileUrl", Uri.fromFile(thumbnail == null ? processedFile : thumbnailFile).toString())
            .put("cameraName", previous.optString("cameraName", "camera"))
            .put("createdAt", previous.optLong("createdAt", System.currentTimeMillis()))
            .put("width", dimensions[0] > 0 ? dimensions[0] : JSONObject.NULL)
            .put("height", dimensions[1] > 0 ? dimensions[1] : JSONObject.NULL)
            .put("fileBacked", true)
            .put("thumbnailBacked", thumbnail != null)
            .put("processing", false)
            .put("source", "native-android")
            .put("mediaType", mediaType);
        copyExtras(previous, item);
        copyExtras(extras, item);
        writeAtomic(metadataFile, item.toString(2).getBytes(StandardCharsets.UTF_8));
        metadataFile.setLastModified(item.optLong("createdAt", System.currentTimeMillis()));
        updateIndex(item);
        notifyItemWritten(item);
        return item;
    }

    synchronized JSObject attachGifVariants(JSObject item, byte[] boomerangData) throws Exception {
        if (item == null || !"gif".equals(item.optString("mediaType", ""))) throw new IOException("GIF gallery item is missing");
        File processedFile = requireGalleryFile(item.optString("fileUrl"));
        String id = findId(processedFile);
        File boomerangFile = new File(directory, id + "-boomerang.gif");
        writeAtomic(boomerangFile, boomerangData);
        item.put("gifNormalFileUrl", item.optString("originalFileUrl"));
        item.put("gifBoomerangFileUrl", Uri.fromFile(boomerangFile).toString());
        File metadataFile = new File(directory, id + ".json");
        writeAtomic(metadataFile, item.toString(2).getBytes(StandardCharsets.UTF_8));
        metadataFile.setLastModified(item.optLong("createdAt", System.currentTimeMillis()));
        updateIndex(item);
        notifyItemWritten(item);
        return item;
    }

    synchronized JSObject setGifBoomerang(String fileUrl, boolean enabled) throws Exception {
        File processedFile = requireGalleryFile(fileUrl);
        String id = findId(processedFile);
        File metadataFile = new File(directory, id + ".json");
        JSObject item = readMetadata(metadataFile);
        if (item == null || !"gif".equals(item.optString("mediaType", ""))) throw new IOException("GIF gallery metadata is missing");
        String variantUrl = enabled ? item.optString("gifBoomerangFileUrl", "") : item.optString("gifNormalFileUrl", item.optString("originalFileUrl", ""));
        File variant = requireGalleryFile(variantUrl);
        if (!variant.isFile()) throw new IOException("GIF loop variant is missing");
        int outputFrameCount = enabled
            ? item.optInt("gifBoomerangFrameCount", item.optInt("gifOutputFrameCount", 0))
            : item.optInt("gifFrameCount", 0);
        return replaceFile(
            item.optString("fileUrl"), item.optString("originalFileUrl"), variant,
            new JSObject().put("gifBoomerang", enabled).put("gifOutputFrameCount", outputFrameCount)
        );
    }

    synchronized JSObject list(int offset, int limit) throws Exception {
        Trace.beginSection("KonoGalleryPage");
        try {
            ensureIndex();
            List<JSObject> galleryItems = itemIndex;

            int safeOffset = Math.max(0, offset);
            int safeLimit = Math.max(1, Math.min(120, limit));
            int end = Math.min(galleryItems.size(), safeOffset + safeLimit);
            JSArray items = new JSArray();
            for (int index = safeOffset; index < end; index++) {
                JSObject item = galleryItems.get(index);
                item.put("galleryOffset", index);
                items.put(item);
            }
            return new JSObject()
                .put("items", items)
                .put("total", galleryItems.size())
                .put("hasMore", end < galleryItems.size())
                .put("nextOffset", end);
        } finally {
            Trace.endSection();
        }
    }

    synchronized JSObject findByCaptureId(String captureId) {
        if (captureId == null || captureId.isBlank()) return null;
        ensureIndex();
        for (JSObject item : itemIndex) if (captureId.equals(item.optString("captureId", ""))) return item;
        return null;
    }

    synchronized boolean delete(String fileUrl) throws Exception {
        File requested = requireGalleryFile(fileUrl);
        String id = findId(requested);
        boolean found = false;
        File[] related = directory.listFiles((dir, name) -> name.equals(id + ".json") || name.startsWith(id + "-"));
        if (related != null) {
            for (File file : related) {
                found = true;
                if (file.exists() && !file.delete()) {
                    throw new IOException("Unable to delete " + file.getName());
                }
            }
        }
        if (found && itemIndex != null) {
            itemIndex.removeIf(item -> id.equals(item.optString("id", "")));
            indexedDirectoryModified = directory.lastModified();
        }
        return found;
    }

    boolean exportToPhotos(byte[] data, String filename) throws Exception {
        String safeFilename = sanitizeFilename(filename, "kono-cam-" + System.currentTimeMillis() + extensionFor(filename, data));
        String mime = mimeFor(safeFilename, data);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return exportModern(data, safeFilename, mime);
        }
        File pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        File album = new File(pictures, ALBUM_NAME);
        if (!album.exists() && !album.mkdirs()) {
            throw new IOException("Unable to create KONO CAM album");
        }
        File output = uniqueFile(album, safeFilename);
        writeAtomic(output, data);
        MediaScannerConnection.scanFile(context, new String[] { output.getAbsolutePath() }, new String[] { mime }, null);
        return true;
    }

    boolean exportFileToPhotos(String fileUrl) throws Exception {
        File file = requireGalleryFile(fileUrl);
        return exportFileToPhotos(file, file.getName().replaceFirst("^[A-Fa-f0-9-]{36}-", ""));
    }

    boolean exportFileToPhotos(File source, String filename) throws Exception {
        if (source == null || !source.isFile()) throw new IOException("Missing media file");
        String safeFilename = sanitizeFilename(filename, "kono-video-" + System.currentTimeMillis() + ".mp4");
        String mime = mimeFor(safeFilename, null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return exportModern(source, safeFilename, mime);
        File pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        File album = new File(pictures, ALBUM_NAME);
        if (!album.exists() && !album.mkdirs()) throw new IOException("Unable to create KONO CAM album");
        File output = uniqueFile(album, safeFilename);
        writeAtomic(output, source);
        MediaScannerConnection.scanFile(context, new String[] { output.getAbsolutePath() }, new String[] { mime }, null);
        return true;
    }

    byte[] readGalleryFile(String fileUrl) throws Exception {
        return readAll(requireGalleryFile(fileUrl));
    }

    File requireGalleryFile(String fileUrl) throws Exception {
        if (fileUrl == null || fileUrl.isBlank()) throw new IOException("Missing gallery file URL");
        Uri uri = Uri.parse(fileUrl);
        if (!"file".equalsIgnoreCase(uri.getScheme())) throw new IOException("Unsupported gallery URL");
        File file = new File(uri.getPath()).getCanonicalFile();
        String root = directory.getCanonicalPath() + File.separator;
        if (!file.getPath().startsWith(root)) throw new IOException("Gallery path escaped app storage");
        return file;
    }

    private boolean exportModern(byte[] data, String filename, String mime) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        boolean video = mime.startsWith("video/");
        Uri collection = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + File.separator + ALBUM_NAME);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("MediaStore refused the photo");
        try {
            try (OutputStream stream = resolver.openOutputStream(uri, "w")) {
                if (stream == null) throw new IOException("Unable to open MediaStore output");
                stream.write(data);
            }
            ContentValues complete = new ContentValues();
            complete.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, complete, null, null);
            return true;
        } catch (Exception error) {
            resolver.delete(uri, null, null);
            throw error;
        }
    }

    private boolean exportModern(File source, String filename, String mime) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        Uri collection = mime.startsWith("video/") ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + File.separator + ALBUM_NAME);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("MediaStore refused the media file");
        try {
            try (FileInputStream input = new FileInputStream(source); OutputStream output = resolver.openOutputStream(uri, "w")) {
                if (output == null) throw new IOException("Unable to open MediaStore output");
                copy(input, output);
            }
            ContentValues complete = new ContentValues();
            complete.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, complete, null, null);
            return true;
        } catch (Exception error) {
            resolver.delete(uri, null, null);
            throw error;
        }
    }

    private byte[] makeThumbnail(File file, byte[] data, String mediaType) {
        Bitmap bitmap = null;
        try {
            if ("video".equals(mediaType)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    bitmap = android.media.ThumbnailUtils.createVideoThumbnail(file, new Size(THUMBNAIL_MAX_SIDE, THUMBNAIL_MAX_SIDE), null);
                } else {
                    MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                    try {
                        retriever.setDataSource(file.getAbsolutePath());
                        bitmap = retriever.getFrameAtTime(0);
                    } finally {
                        retriever.release();
                    }
                }
            } else {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                if (data == null) BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
                else BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, THUMBNAIL_MAX_SIDE);
                options.inPreferredConfig = Bitmap.Config.RGB_565;
                bitmap = data == null
                    ? BitmapFactory.decodeFile(file.getAbsolutePath(), options)
                    : BitmapFactory.decodeByteArray(data, 0, data.length, options);
            }
            if (bitmap == null) return null;
            Bitmap scaled = scaleInside(bitmap, THUMBNAIL_MAX_SIDE);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, output);
            if (scaled != bitmap) scaled.recycle();
            return output.toByteArray();
        } catch (Exception ignored) {
            return null;
        } finally {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
    }

    private int[] mediaDimensions(File file, byte[] data, String mediaType) {
        if ("video".equals(mediaType)) {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(file.getAbsolutePath());
                int width = parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                int height = parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                int rotation = parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
                return rotation == 90 || rotation == 270 ? new int[] { height, width } : new int[] { width, height };
            } catch (Exception ignored) {
                return new int[] { 0, 0 };
            } finally {
                try { retriever.release(); } catch (Exception ignored) {}
            }
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        if (data == null) BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        else BitmapFactory.decodeByteArray(data, 0, data.length, options);
        return new int[] { options.outWidth, options.outHeight };
    }

    private static Bitmap scaleInside(Bitmap source, int maxSide) {
        int width = source.getWidth();
        int height = source.getHeight();
        if (Math.max(width, height) <= maxSide) return source;
        float scale = maxSide / (float)Math.max(width, height);
        return Bitmap.createScaledBitmap(source, Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)), true);
    }

    private static int sampleSize(int width, int height, int maxSide) {
        int sample = 1;
        while (Math.max(width / sample, height / sample) > maxSide * 2) sample *= 2;
        return sample;
    }

    private static void copyExtras(JSObject source, JSObject target) {
        if (source == null) return;
        source.keys().forEachRemaining(key -> {
            if (!target.has(key) || key.startsWith("gif") || key.equals("orientation") || key.equals("filterFilename") || key.equals("editRecipe")) {
                target.put(key, source.opt(key));
            }
        });
    }

    private void ensureIndex() {
        long directoryModified = directory.lastModified();
        if (itemIndex != null && indexedDirectoryModified == directoryModified) return;
        indexRebuildCount += 1;
        File[] files = directory.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".json"));
        List<JSObject> nextIndex = new ArrayList<>();
        if (files != null) {
            for (File metadataFile : files) {
                JSObject item = readMetadata(metadataFile);
                if (item == null) continue;
                String mediaType = item.optString("mediaType", "photo");
                if (!"photo".equals(mediaType) && !"gif".equals(mediaType) && !"video".equals(mediaType)) continue;
                try {
                    if (!requireGalleryFile(item.optString("fileUrl", "")).isFile()) continue;
                } catch (Exception ignored) {
                    continue;
                }
                nextIndex.add(item);
            }
        }
        nextIndex.sort(Comparator.comparingLong((JSObject item) -> item.optLong("createdAt", 0)).reversed());
        itemIndex = nextIndex;
        indexedDirectoryModified = directoryModified;
    }

    synchronized int indexRebuildCountForTests() {
        return indexRebuildCount;
    }

    private void updateIndex(JSObject item) {
        if (itemIndex == null || item == null) return;
        String id = item.optString("id", "");
        itemIndex.removeIf(existing -> id.equals(existing.optString("id", "")));
        itemIndex.add(item);
        itemIndex.sort(Comparator.comparingLong((JSObject value) -> value.optLong("createdAt", 0)).reversed());
        indexedDirectoryModified = directory.lastModified();
    }

    private JSObject readMetadata(File file) {
        try {
            return new JSObject(new String(readAll(file), StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return null;
        }
    }

    private String findId(File file) {
        String name = file.getName();
        if (name.length() >= 36) {
            String candidate = name.substring(0, 36);
            try {
                UUID.fromString(candidate);
                return candidate.toUpperCase(Locale.ROOT);
            } catch (IllegalArgumentException ignored) {}
        }
        return name.replaceFirst("\\.[^.]+$", "");
    }

    private static String sanitizeFilename(String filename, String fallback) {
        String candidate = filename == null ? "" : new File(filename).getName();
        candidate = candidate.replaceAll("[^A-Za-z0-9._-]", "-");
        return candidate.isBlank() ? fallback : candidate;
    }

    private static String inferMediaType(String filename, byte[] data) {
        String lower = filename.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".m4v")) return "video";
        if (lower.endsWith(".gif") || startsWith(data, "GIF8")) return "gif";
        return "photo";
    }

    private static String extensionFor(String filename, byte[] data) {
        String lower = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".m4v")) return ".mp4";
        if (lower.endsWith(".gif") || startsWith(data, "GIF8")) return ".gif";
        return ".jpg";
    }

    private static String mimeFor(String filename, byte[] data) {
        return switch (extensionFor(filename, data)) {
            case ".mp4" -> "video/mp4";
            case ".gif" -> "image/gif";
            default -> "image/jpeg";
        };
    }

    private static boolean startsWith(byte[] data, String text) {
        if (data == null || data.length < text.length()) return false;
        byte[] prefix = text.getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i < prefix.length; i++) if (data[i] != prefix[i]) return false;
        return true;
    }

    private static int parseInt(String value) {
        try { return Integer.parseInt(value); } catch (Exception ignored) { return 0; }
    }

    private static File uniqueFile(File directory, String name) {
        File candidate = new File(directory, name);
        if (!candidate.exists()) return candidate;
        String stem = name.replaceFirst("\\.[^.]+$", "");
        String ext = name.substring(stem.length());
        return new File(directory, stem + "-" + System.currentTimeMillis() + ext);
    }

    private static byte[] readAll(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) output.write(buffer, 0, read);
            return output.toByteArray();
        }
    }

    private static void writeAtomic(File destination, byte[] data) throws IOException {
        File temporary = new File(destination.getParentFile(), destination.getName() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(data);
            output.getFD().sync();
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } else if (!temporary.renameTo(destination)) {
            throw new IOException("Unable to commit " + destination.getName());
        }
    }

    private static void writeAtomic(File destination, File source) throws IOException {
        File temporary = new File(destination.getParentFile(), destination.getName() + ".tmp");
        try (FileInputStream input = new FileInputStream(source); FileOutputStream output = new FileOutputStream(temporary)) {
            copy(input, output);
            output.getFD().sync();
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } else if (!temporary.renameTo(destination)) {
            throw new IOException("Unable to commit " + destination.getName());
        }
    }

    private static void copy(FileInputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[128 * 1024];
        int read;
        while ((read = input.read(buffer)) >= 0) output.write(buffer, 0, read);
    }
}

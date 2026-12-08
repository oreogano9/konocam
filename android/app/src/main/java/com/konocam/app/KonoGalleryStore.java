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
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Size;
import androidx.exifinterface.media.ExifInterface;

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
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

// getDateTimeOriginal is library-restricted but stable in the pinned exifinterface 1.4.2; recheck on upgrade.
@android.annotation.SuppressLint("RestrictedApi")
final class KonoGalleryStore {
    private static volatile KonoGalleryStore liveStore;
    private static final java.util.concurrent.ConcurrentHashMap<String,Object> syncTransfers=new java.util.concurrent.ConcurrentHashMap<>();
    static boolean claimSyncTransfer(String id,Object owner){if(owner==null)return false;Object existing=syncTransfers.putIfAbsent(id,owner);return existing==null || existing==owner;}
    static void releaseSyncTransfer(String id,Object owner){if(owner!=null)syncTransfers.remove(id,owner);}
    static void releaseSyncTransfers(Object owner){if(owner!=null)syncTransfers.entrySet().removeIf(entry->entry.getValue()==owner);}

    static KonoGalleryStore forCloud(Context context) throws IOException {
        KonoGalleryStore store = liveStore;
        return store == null ? new KonoGalleryStore(context) : store;
    }
    interface ItemWriteListener {
        void onItemWritten(JSObject item);
    }

    static final String ALBUM_NAME = "KONO CAM";
    private static final int THUMBNAIL_MAX_SIDE = 640;

    private final Context context;
    private final File directory;
    private List<JSObject> itemIndex;
    private long indexedDirectoryModified = Long.MIN_VALUE;
    private int indexRebuildCount;
    private ItemWriteListener itemWriteListener;
    private Runnable changeListener;
    synchronized void setChangeListener(Runnable listener){changeListener=listener;}
    synchronized void syncMetadataChanged(){changed();}
    private void changed(){if(changeListener!=null)changeListener.run();}

    KonoGalleryStore(Context context) throws IOException {
        this.context = context.getApplicationContext();
        this.directory = new File(context.getFilesDir(), "NativeGallery");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("Unable to create the app gallery");
        }
        liveStore = this;
    }

    synchronized JSObject setFavorite(String fileUrl, boolean favorite) throws Exception {
        File photo = requireGalleryFile(fileUrl);
        File metadata = new File(directory, findId(photo) + ".json");
        JSObject item = readMetadata(metadata);
        if (item == null) throw new IOException("Photo metadata is unavailable");
        JSONObject entries = favoriteSnapshot();
        JSONObject previous = entries.optJSONObject(item.getString("id"));
        long revision = KonoPhotoFavoritePolicy.nextRevision(System.currentTimeMillis(),
            Math.max(item.optLong("favoriteUpdatedAt", 0), previous == null ? 0 : previous.optLong("favoriteUpdatedAt")));
        item.put("favorite", favorite).put("favoriteUpdatedAt", revision)
            .put("favoriteDeviceId", KonoCloudSyncManager.favoriteDeviceId(context));
        if (KonoCloudSyncManager.eligible(item)) {
            entries.put(item.getString("id"), favoriteRecord(item));
            writeFavorites(entries);
        }
        writeAtomic(metadata, item.toString(2).getBytes(StandardCharsets.UTF_8));
        updateIndex(item);
        return item;
    }

    synchronized JSONObject favoriteSnapshot() throws Exception {
        return favoriteSnapshot(false);
    }

    synchronized JSONObject favoriteSnapshot(boolean includeAll) throws Exception {
        JSONObject entries = readFavoriteJournal();
        ensureIndex();
        boolean changed = false;
        for (JSObject item : itemIndex) {
            if (includeAll || KonoCloudSyncManager.eligible(item)) changed |= mergeFavorite(entries, item.getString("id"), favoriteRecord(item));
        }
        if (changed) writeFavorites(entries);
        return entries;
    }

    private JSONObject readFavoriteJournal() throws Exception {
        File journal = new File(context.getFilesDir(), "PhotoFavorites.json");
        return journal.isFile() ? new JSONObject(new String(readAll(journal), StandardCharsets.UTF_8)) : new JSONObject();
    }

    synchronized boolean mergeFavorites(JSONObject incoming) throws Exception {
        return mergeFavorites(incoming, false);
    }

    synchronized boolean mergeFavorites(JSONObject incoming, boolean includeAll) throws Exception {
        JSONObject entries = favoriteSnapshot(includeAll);
        boolean changed = false;
        java.util.Iterator<String> keys = incoming.keys();
        while (keys.hasNext()) {
            String id = keys.next();
            changed |= mergeFavorite(entries, id, incoming.optJSONObject(id));
        }
        if (changed) writeFavorites(entries);
        boolean visibleChanged = false;
        keys = entries.keys();
        while (keys.hasNext()) {
            String id = keys.next();
            if (!KonoPhotoFavoritePolicy.validId(id)) continue;
            JSObject item = readMetadata(new File(directory, id + ".json"));
            JSONObject favorite = entries.optJSONObject(id);
            if (item == null || (!includeAll && !KonoCloudSyncManager.eligible(item)) || !validFavorite(favorite)) continue;
            if (favoriteNewer(favorite, item)) {
                visibleChanged |= item.optBoolean("favorite", false) != favorite.getBoolean("favorite");
                copyFavorite(favorite, item);
                writeAtomic(new File(directory, id + ".json"), item.toString(2).getBytes(StandardCharsets.UTF_8));
                updateIndex(item);
            }
        }
        return visibleChanged;
    }

    static boolean mergeFavorite(JSONObject entries, String id, JSONObject candidate) throws Exception {
        if (!KonoPhotoFavoritePolicy.validId(id) || !validFavorite(candidate)) return false;
        JSONObject previous = entries.optJSONObject(id);
        if (previous != null && validFavorite(previous) && !favoriteNewer(candidate, previous)) return false;
        entries.put(id, new JSONObject(candidate.toString()));
        return true;
    }

    private JSONObject favoriteRecord(JSONObject item) throws Exception {
        String owner = item.optString("favoriteDeviceId", "");
        if (!KonoPhotoFavoritePolicy.validId(owner)) owner = item.optString("cloudDeviceId", "");
        if (!KonoPhotoFavoritePolicy.validId(owner)) owner = KonoCloudSyncManager.favoriteDeviceId(context);
        return new JSONObject().put("favorite", item.optBoolean("favorite", false))
            .put("favoriteUpdatedAt", item.optLong("favoriteUpdatedAt", 0)).put("favoriteDeviceId", owner);
    }

    private static boolean validFavorite(JSONObject record) {
        if (record == null || !(record.opt("favorite") instanceof Boolean)
            || !(record.opt("favoriteUpdatedAt") instanceof Number)) return false;
        Number revision = (Number) record.opt("favoriteUpdatedAt");
        return revision.doubleValue() == revision.longValue()
            && KonoPhotoFavoritePolicy.validRevision(revision.longValue(), record.optString("favoriteDeviceId", ""));
    }

    private static boolean favoriteNewer(JSONObject candidate, JSONObject previous) {
        return KonoPhotoFavoritePolicy.newer(candidate.optLong("favoriteUpdatedAt"), candidate.optString("favoriteDeviceId", ""),
            previous.optLong("favoriteUpdatedAt", 0), previous.optString("favoriteDeviceId", ""));
    }

    private static void copyFavorite(JSONObject from, JSObject to) throws Exception {
        to.put("favorite", from.getBoolean("favorite")).put("favoriteUpdatedAt", from.getLong("favoriteUpdatedAt"))
            .put("favoriteDeviceId", from.getString("favoriteDeviceId"));
    }

    private void writeFavorites(JSONObject entries) throws Exception {
        writeAtomic(new File(context.getFilesDir(), "PhotoFavorites.json"), entries.toString().getBytes(StandardCharsets.UTF_8));
    }

    synchronized boolean importCloudRecord(JSObject item) throws Exception {
        return importSyncedRecord(item, false);
    }

    synchronized boolean importNearbyRecord(JSObject item) throws Exception {
        return importSyncedRecord(item, true);
    }

    private boolean importSyncedRecord(JSObject item, boolean nearby) throws Exception {
        String id = item.getString("id");
        if ((!nearby && new File(new File(context.getFilesDir(), "CloudUploadQueue"), id + ".json").exists())
            || new File(new File(context.getFilesDir(), "CloudDeletedPhotos"), id + ".json").exists()) return false;
        JSObject previous = readMetadata(new File(directory, id + ".json"));
        if (nearby && previous != null) {
            if(previous.optBoolean("processing"))return false;
            boolean stale=previous.optInt("syncHashVersion",0)>=2 ? !KonoNearbySync.newer(item, previous)
                : previous.optLong("syncUpdatedAt",previous.optLong("createdAt"))>item.optLong("syncUpdatedAt",item.optLong("createdAt"));
            if(stale)return false;
        }
        if (!nearby && previous != null && previous.optLong("syncUpdatedAt",previous.optLong("createdAt")) > item.optLong("syncUpdatedAt",item.optLong("createdAt"))) return false;
        JSONObject favorites = favoriteSnapshot();
        if (mergeFavorite(favorites, id, favoriteRecord(item))) writeFavorites(favorites);
        JSONObject favorite = favorites.optJSONObject(id);
        if (validFavorite(favorite)) copyFavorite(favorite, item);
        writeAtomic(new File(directory, id + ".json"), item.toString(2).getBytes(StandardCharsets.UTF_8));
        updateIndex(item);
        if (nearby && itemWriteListener != null) itemWriteListener.onItemWritten(item);
        if (previous != null) {
            for (String key : new String[] {"fileUrl", "originalFileUrl", "thumbnailFileUrl", "transparentFileUrl"}) {
                String old = previous.optString(key, "");
                if (old.isBlank() || old.equals(item.optString("fileUrl")) || old.equals(item.optString("originalFileUrl")) || old.equals(item.optString("thumbnailFileUrl")) || old.equals(item.optString("transparentFileUrl"))) continue;
                try { requireGalleryFile(old).delete(); } catch (Exception ignored) {}
            }
        }
        return true;
    }

    synchronized void setItemWriteListener(ItemWriteListener listener) {
        itemWriteListener = listener;
    }

    private void notifyItemWritten(JSObject item) {
        if (item != null) {
            item.put("orderAt", item.optLong("orderAt", item.optLong("createdAt")));
            item.put("syncUpdatedAt", System.currentTimeMillis());
            try { writeAtomic(new File(directory, item.getString("id") + ".json"), item.toString(2).getBytes(StandardCharsets.UTF_8)); }
            catch (Exception error) { throw new IllegalStateException("Unable to preserve sync revision", error); }
        }
        if (itemWriteListener != null && item != null) itemWriteListener.onItemWritten(item);
    }

    synchronized JSObject write(byte[] processed, byte[] original, String filename, String cameraName, JSObject extras) throws Exception {
        return write(processed, original, filename, cameraName, extras, null);
    }

    synchronized JSObject write(byte[] processed, byte[] original, String filename, String cameraName, JSObject extras, byte[] transparent) throws Exception {
        String id = UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
        String safeFilename = sanitizeFilename(filename, "kono-cam.jpg");
        String extension = extensionFor(safeFilename, processed);
        if (!safeFilename.toLowerCase(Locale.ROOT).endsWith(extension)) {
            safeFilename += extension;
        }
        long createdAt = extras != null && extras.optLong("capturedAt") > 0 ? extras.optLong("capturedAt")
            : photoDate(original == null ? processed : original, System.currentTimeMillis());
        File processedFile = new File(directory, id + "-" + safeFilename);
        String originalFilename = original != null && extensionFor(null,original).equals(".png")
            ? safeFilename.replaceFirst("\\.[^.]+$", "")+".png" : safeFilename;
        File originalFile = original == null ? processedFile : new File(directory, id + "-original-" + originalFilename);
        File thumbnailFile = new File(directory, id + "-thumb.jpg");
        File metadataFile = new File(directory, id + ".json");

        writeAtomic(processedFile, processed);
        if (original != null) {
            writeAtomic(originalFile, original);
        }

        String mediaType = inferMediaType(safeFilename, processed);
        if ("photo".equals(mediaType)) {
            writePhotoDate(processedFile, createdAt);
            if (!originalFile.equals(processedFile)) writePhotoDate(originalFile, createdAt);
        }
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
            .put("capturedAt", createdAt)
            .put("orderAt", createdAt)
            .put("width", dimensions[0] > 0 ? dimensions[0] : JSONObject.NULL)
            .put("height", dimensions[1] > 0 ? dimensions[1] : JSONObject.NULL)
            .put("fileBacked", true)
            .put("thumbnailBacked", thumbnail != null)
            .put("processing", extras!=null && extras.optBoolean("processing",false))
            .put("source", "native-android")
            .put("mediaType", mediaType);
        copyExtras(extras, item);
        if (transparent != null) {
            File png = new File(directory, id + "-transparent.png");
            writeAtomic(png, transparent);
            writePhotoDate(png, createdAt);
            item.put("transparentFileUrl", Uri.fromFile(png).toString());
        }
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
        long createdAt = extras != null && extras.optLong("capturedAt") > 0 ? extras.optLong("capturedAt")
            : photoDate(originalSource == null ? source : originalSource, System.currentTimeMillis());
        File processedFile = new File(directory, id + "-" + safeFilename);
        File originalFile = originalSource == null
            ? processedFile
            : new File(directory, id + "-original" + extensionFor(originalSource.getName(), null));
        File thumbnailFile = new File(directory, id + "-thumb.jpg");
        File metadataFile = new File(directory, id + ".json");
        writeAtomic(processedFile, source);
        if (originalSource != null) writeAtomic(originalFile, originalSource);

        String mediaType = inferMediaType(safeFilename, null);
        if ("photo".equals(mediaType)) {
            writePhotoDate(processedFile, createdAt);
            if (!originalFile.equals(processedFile)) writePhotoDate(originalFile, createdAt);
        }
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
        item.put("capturedAt", createdAt).put("orderAt", createdAt);
        copyExtras(extras, item);
        writeAtomic(metadataFile, item.toString(2).getBytes(StandardCharsets.UTF_8));
        metadataFile.setLastModified(createdAt);
        updateIndex(item);
        notifyItemWritten(item);
        return item;
    }

    synchronized JSObject replace(String fileUrl, String originalFileUrl, byte[] processed, String filename, String cameraName, JSObject extras) throws Exception {
        return replace(fileUrl, originalFileUrl, processed, filename, cameraName, extras, null);
    }

    synchronized JSObject replace(String fileUrl, String originalFileUrl, byte[] processed, String filename, String cameraName, JSObject extras, byte[] transparent) throws Exception {
        File processedFile = requireGalleryFile(fileUrl);
        File originalFile = originalFileUrl == null ? processedFile : requireGalleryFile(originalFileUrl);
        String id = findId(processedFile);
        File metadataFile = new File(directory, id + ".json");
        JSObject previous = readMetadata(metadataFile);
        long createdAt = previous == null ? System.currentTimeMillis() : previous.optLong("createdAt", System.currentTimeMillis());
        String safeFilename = sanitizeFilename(filename, previous == null ? processedFile.getName() : previous.optString("filename", processedFile.getName()));
        File thumbnailFile = new File(directory, id + "-thumb.jpg");

        writeAtomic(processedFile, processed);
        writePhotoDate(processedFile, previous == null ? createdAt : previous.optLong("capturedAt", createdAt));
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
        File png = new File(directory, id + "-transparent.png");
        item.remove("transparentFileUrl");
        if (transparent != null) {
            writeAtomic(png, transparent);
            writePhotoDate(png, previous == null ? createdAt : previous.optLong("capturedAt", createdAt));
            item.put("transparentFileUrl", Uri.fromFile(png).toString());
        } else if (png.exists() && !png.delete()) {
            throw new IOException("Unable to remove old transparent companion");
        }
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

    /** First gallery item whose metadata field equals the value (e.g. an SD draft id), or null. */
    synchronized JSObject findByField(String field, String value) {
        if (value == null || value.isBlank()) return null;
        ensureIndex();
        for (JSObject item : itemIndex) if (value.equals(item.optString(field, ""))) return item;
        return null;
    }

    /** Saved versions of one SD card source: "sd-<hash>" and "sd-<hash>-v<N>". Newest revision first. */
    synchronized List<JSObject> sdVersions(String hash) {
        ensureIndex();
        List<JSObject> versions = new ArrayList<>();
        String base = "sd-" + hash;
        for (JSObject item : itemIndex) {
            String id = item.optString("captureId", "");
            if (id.equals(base) || id.startsWith(base + "-v")) versions.add(item);
        }
        versions.sort((a, b) -> Integer.compare(b.optInt("sdRevision", 0), a.optInt("sdRevision", 0)));
        return versions;
    }

    synchronized JSObject findByCaptureId(String captureId) {
        if (captureId == null || captureId.isBlank()) return null;
        ensureIndex();
        for (JSObject item : itemIndex) if (captureId.equals(item.optString("captureId", ""))) return item;
        return null;
    }

    synchronized JSObject metadataFor(String fileUrl) throws Exception {
        return readMetadata(new File(directory, findId(requireGalleryFile(fileUrl)) + ".json"));
    }

    synchronized java.util.List<JSObject> allItems() {
        ensureIndex();
        return new java.util.ArrayList<>(itemIndex);
    }

    synchronized boolean delete(String fileUrl) throws Exception {
        File requested = requireGalleryFile(fileUrl);
        String id = findId(requested);
        JSObject existing = readMetadata(new File(directory, id + ".json"));
        if (existing != null) {
            JSONObject marker = new JSONObject().put("id", id).put("createdAt", existing.optLong("createdAt"))
                .put("deletedAt", System.currentTimeMillis());
            File deletedDirectory = new File(context.getFilesDir(), "CloudDeletedPhotos");
            if (!deletedDirectory.isDirectory() && !deletedDirectory.mkdirs()) throw new IOException("Unable to save photo deletion");
            writeAtomic(new File(deletedDirectory, id + ".json"), marker.toString().getBytes(StandardCharsets.UTF_8));
        }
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
        if(found)changed();
        return found;
    }

    synchronized String transparentCompanionUrl(String fileUrl) throws Exception {
        File developed = requireGalleryFile(fileUrl);
        JSObject item = readMetadata(new File(directory, findId(developed) + ".json"));
        return item == null ? "" : item.optString("transparentFileUrl", "");
    }

    boolean exportToPhotos(byte[] data, String filename) throws Exception {
        return exportToPhotos(data, filename, photoDate(data, System.currentTimeMillis()));
    }

    boolean exportToPhotos(byte[] data, String filename, long capturedAt) throws Exception {
        String safeFilename = sanitizeFilename(filename, "kono-cam-" + System.currentTimeMillis() + extensionFor(filename, data));
        String mime = mimeFor(safeFilename, data);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return exportModern(data, safeFilename, mime, capturedAt);
        }
        File pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        File album = new File(pictures, ALBUM_NAME);
        if (!album.exists() && !album.mkdirs()) {
            throw new IOException("Unable to create KONO CAM album");
        }
        File output = uniqueFile(album, safeFilename);
        writeAtomic(output, data);
        if (mime.equals("image/jpeg") || mime.equals("image/png")) writePhotoDate(output, capturedAt);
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

    /** Replaces the bytes of this photo's existing KONO CAM album copy in Photos (adds one if it is missing). */
    boolean overwriteInPhotos(String fileUrl) throws Exception {
        File source = requireGalleryFile(fileUrl);
        String filename = sanitizeFilename(source.getName().replaceFirst("^[A-Fa-f0-9-]{36}-", ""), "kono-cam.jpg");
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return exportFileToPhotos(fileUrl);
        String relativePath = Environment.DIRECTORY_PICTURES + File.separator + ALBUM_NAME + File.separator;
        ContentResolver resolver = context.getContentResolver();
        try (android.database.Cursor cursor = resolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[] { MediaStore.Images.Media._ID },
                MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " + MediaStore.MediaColumns.IS_PENDING + "=0",
                new String[] { filename, relativePath }, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                Uri uri = android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0));
                try (java.io.OutputStream out = resolver.openOutputStream(uri, "wt"); FileInputStream in = new FileInputStream(source)) {
                    if (out == null) throw new IOException("Photos copy is not writable");
                    byte[] buffer = new byte[1 << 16];
                    for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
                }
                return true;
            }
        }
        return exportFileToPhotos(fileUrl);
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

    private boolean exportModern(byte[] data, String filename, String mime, long capturedAt) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        boolean video = mime.startsWith("video/");
        Uri collection = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + File.separator + ALBUM_NAME);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        boolean photo = mime.equals("image/jpeg") || mime.equals("image/png");
        if (photo) values.put(MediaStore.Images.ImageColumns.DATE_TAKEN, capturedAt);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("MediaStore refused the photo");
        try {
            try (OutputStream stream = resolver.openOutputStream(uri, "w")) {
                if (stream == null) throw new IOException("Unable to open MediaStore output");
                stream.write(data);
            }
            if (photo) writePhotoDate(uri, capturedAt);
            ContentValues complete = new ContentValues();
            if (photo) complete.put(MediaStore.Images.ImageColumns.DATE_TAKEN, capturedAt);
            complete.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, complete, null, null);
            return true;
        } catch (Exception error) {
            resolver.delete(uri, null, null);
            throw error;
        }
    }

    synchronized void exportSyncedFileToPhotos(File source, String filename, long createdAt, boolean createIfMissing) throws Exception {
        if (createdAt <= 0) throw new IOException("Missing synced photo date");
        String mime=mimeFor(filename,null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            String relativePath = Environment.DIRECTORY_PICTURES + File.separator + ALBUM_NAME + File.separator;
            try (android.database.Cursor cursor = context.getContentResolver().query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    new String[] { MediaStore.Images.Media._ID },
                    MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " + MediaStore.MediaColumns.IS_PENDING + "=0",
                    new String[] { filename, relativePath }, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    Uri uri = android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0));
                    writePhotoDate(uri, createdAt);
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Images.ImageColumns.DATE_TAKEN, createdAt);
                    context.getContentResolver().update(uri, values, null, null);
                    return;
                }
            }
            if (createIfMissing) exportModern(source, filename, mime, createdAt);
            return;
        }
        File album = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), ALBUM_NAME);
        if (!album.exists() && !createIfMissing) return;
        if (!album.exists() && !album.mkdirs()) throw new IOException("Unable to create KONO CAM album");
        File output = new File(album, sanitizeFilename(filename, "kono-sync.jpg"));
        if (!output.isFile()) {
            if (!createIfMissing) return;
            writeAtomic(output, source);
        }
        ExifInterface exif = new ExifInterface(output);
        writePhotoDate(exif, createdAt);
        output.setLastModified(createdAt);
        MediaScannerConnection.scanFile(context, new String[] {output.getAbsolutePath()}, new String[] {mime}, null);
    }

    private boolean exportModern(File source, String filename, String mime) throws Exception {
        return exportModern(source, filename, mime, photoDate(source, 0));
    }

    static long photoDate(byte[] data, long fallback) {
        if (data == null) return fallback;
        try (java.io.ByteArrayInputStream input = new java.io.ByteArrayInputStream(data)) {
            Long date = new ExifInterface(input).getDateTimeOriginal();
            return date != null && date > 0 ? date : fallback;
        } catch (Exception unavailable) { return fallback; }
    }

    static long photoDate(File file, long fallback) {
        try {
            Long date = new ExifInterface(file).getDateTimeOriginal();
            return date != null && date > 0 ? date : fallback;
        } catch (Exception unavailable) { return fallback; }
    }

    static void writePhotoDate(File file, long capturedAt) throws IOException {
        // RAW files retain their camera metadata; EXIF rewriting supports JPEG and PNG.
        byte[] header = new byte[8];
        try (FileInputStream input = new FileInputStream(file)) {
            int count = input.read(header);
            boolean jpeg = count >= 2 && (header[0] & 255) == 255 && (header[1] & 255) == 216;
            boolean png = count == 8 && header[0] == (byte)137 && header[1] == 80 && header[2] == 78 && header[3] == 71;
            if (!jpeg && !png) return;
        }
        writePhotoDate(new ExifInterface(file), capturedAt);
    }

    private void writePhotoDate(Uri uri, long createdAt) throws Exception {
        try (ParcelFileDescriptor descriptor = context.getContentResolver().openFileDescriptor(uri, "rw")) {
            if (descriptor == null) throw new IOException("Unable to update photo date");
            writePhotoDate(new ExifInterface(descriptor.getFileDescriptor()), createdAt);
        }
    }

    private static void writePhotoDate(ExifInterface exif, long createdAt) throws IOException {
        String date = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.US)
            .format(Instant.ofEpochMilli(createdAt).atOffset(ZoneOffset.UTC));
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, date);
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, date);
        exif.setAttribute(ExifInterface.TAG_DATETIME, date);
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+00:00");
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, "+00:00");
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME, "+00:00");
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, String.format(Locale.US, "%03d", createdAt % 1000));
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME_DIGITIZED, String.format(Locale.US, "%03d", createdAt % 1000));
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, String.format(Locale.US, "%03d", createdAt % 1000));
        exif.saveAttributes();
    }

    private boolean exportModern(File source, String filename, String mime, long createdAt) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        Uri collection = mime.startsWith("video/") ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + File.separator + ALBUM_NAME);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        if (createdAt > 0) values.put(MediaStore.Images.ImageColumns.DATE_TAKEN, createdAt);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("MediaStore refused the media file");
        try {
            try (FileInputStream input = new FileInputStream(source); OutputStream output = resolver.openOutputStream(uri, "w")) {
                if (output == null) throw new IOException("Unable to open MediaStore output");
                copy(input, output);
            }
            if (createdAt > 0) writePhotoDate(uri, createdAt);
            ContentValues complete = new ContentValues();
            if (createdAt > 0) complete.put(MediaStore.Images.ImageColumns.DATE_TAKEN, createdAt);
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

    private static String fileUrl(String url) {
        if (url == null || !url.startsWith("file:")) return null;
        String path = Uri.parse(url).getPath();
        return path == null || path.isBlank() ? null : path;
    }

    /** Builds the index ahead of the first gallery open (app start), so that open does not wait for it. */
    synchronized void warmIndex() { ensureIndex(); }

    JSArray favoriteCameraSampleSources(JSArray visibleFavoriteIds) {
        java.util.Set<String> visible = new java.util.HashSet<>();
        if (visibleFavoriteIds != null) {
            for (int i = 0; i < visibleFavoriteIds.length(); i++) {
                String id = visibleFavoriteIds.optString(i);
                if (KonoPhotoFavoritePolicy.validId(id)) visible.add(id);
            }
        }
        List<JSObject> favorites = new ArrayList<>();
        synchronized (this) {
            ensureIndex();
            JSONObject journal;
            try { journal = readFavoriteJournal(); }
            catch (Exception unreadable) { journal = new JSONObject(); }
            for (JSObject item : itemIndex) {
                if (item.optBoolean("processing") || !"photo".equals(item.optString("mediaType", "photo"))) continue;
                String id = item.optString("id");
                JSONObject entry = journal.optJSONObject(id);
                boolean favorite = validFavorite(entry) && favoriteNewer(entry, item)
                    ? entry.optBoolean("favorite") : item.optBoolean("favorite");
                if (favorite || visible.contains(id)) favorites.add(item);
            }
        }
        JSArray sources = new JSArray();
        for (JSObject item : favorites) {
            try {
                String originalUrl = item.optString("originalFileUrl");
                File original = originalUrl.isBlank() ? null : requireGalleryFile(originalUrl);
                File source = original != null && original.isFile() ? original : requireGalleryFile(item.optString("fileUrl"));
                long length = source.length();
                if (length <= 0 || length > KonoCameraSamples.SOURCE_LIMIT) continue;
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(source.getPath(), bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) continue;
                int width = bounds.outWidth, height = bounds.outHeight;
                boolean raw = false;
                try {
                    ExifInterface exif = new ExifInterface(source);
                    raw = "KONO CAM RAW".equals(exif.getAttribute(ExifInterface.TAG_SOFTWARE));
                    int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
                    if (orientation >= 5 && orientation <= 8) { int swap = width; width = height; height = swap; }
                } catch (IOException ignored) { /* Valid image without readable EXIF. */ }
                sources.put(new JSObject().put("id", item.getString("id"))
                    .put("fileUrl", Uri.fromFile(source).toString())
                    .put("stamp", source.lastModified() + ":" + length).put("raw", raw)
                    .put("capturedAt", item.optLong("capturedAt", item.optLong("createdAt")))
                    .put("width", width).put("height", height));
            } catch (Exception ignored) { /* A missing or unreadable image is not a sample candidate. */ }
        }
        android.util.Log.i("KonoSamples", "Gallery favorites visible=" + visible.size()
            + " eligible=" + favorites.size() + " usable=" + sources.length());
        return sources;
    }

    /** Parsed metadata per file name, with the file's timestamp when it was read (null item = not listable). */
    private static final class CachedMetadata {
        final long modified; final long length; final JSObject item;
        CachedMetadata(long modified, long length, JSObject item) { this.modified = modified; this.length = length; this.item = item; }
    }
    private java.util.HashMap<String, CachedMetadata> metadataCache = new java.util.HashMap<>();
    private long metadataCacheTakenAt;

    private JSObject readListableMetadata(File metadataFile) {
        JSObject item = readMetadata(metadataFile);
        if (item == null) return null;
        String mediaType = item.optString("mediaType", "photo");
        if (!"photo".equals(mediaType) && !"gif".equals(mediaType) && !"video".equals(mediaType)) return null;
        // Cheap existence check: canonicalising every path (requireGalleryFile) for 5k+ photos made the
        // first gallery open wait. Listing only needs "is it there"; anything that opens a file still goes
        // through requireGalleryFile's full containment check.
        String path = fileUrl(item.optString("fileUrl", ""));
        if (path == null || path.contains("/../") || !new File(path).isFile()) return null;
        return item;
    }

    private void ensureIndex() {
        long directoryModified = directory.lastModified();
        if (itemIndex != null && indexedDirectoryModified == directoryModified) return;
        indexRebuildCount += 1;
        long indexStartedAt = android.os.SystemClock.elapsedRealtime();
        File[] files = directory.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".json"));
        List<JSObject> nextIndex = new ArrayList<>();
        // Cloud sync touches a few metadata files every second or two, and each touch used to re-read all
        // of them (~1 s at 5.6k photos) before the gallery could answer. Re-read only files whose timestamp
        // changed; reuse the parsed rest.
        java.util.HashMap<String, CachedMetadata> nextCache = new java.util.HashMap<>(files == null ? 16 : files.length * 2);
        int reread = 0;
        // Timestamps can be coarse: a file rewritten within ~2 s of the last pass may keep its old stamp.
        long uncertainSince = metadataCacheTakenAt - 2000;
        metadataCacheTakenAt = System.currentTimeMillis();
        if (files != null) {
            for (File metadataFile : files) {
                String name = metadataFile.getName();
                long modified = metadataFile.lastModified();
                long length = metadataFile.length();
                CachedMetadata cached = metadataCache.get(name);
                if (cached == null || cached.modified != modified || cached.length != length
                        || modified == 0 || modified >= uncertainSince) {
                    cached = new CachedMetadata(modified, length, readListableMetadata(metadataFile));
                    reread += 1;
                }
                nextCache.put(name, cached);
                if (cached.item != null) nextIndex.add(cached.item);
            }
        }
        metadataCache = nextCache;
        nextIndex.sort(galleryOrder());
        itemIndex = nextIndex;
        indexedDirectoryModified = directoryModified;
        android.util.Log.i("KonoGalleryIndex", "rebuilt items=" + nextIndex.size() + " reread=" + reread + " ms=" + (android.os.SystemClock.elapsedRealtime() - indexStartedAt));
    }

    private boolean hasOwnThumbnail(JSObject item) {
        String thumbnail = item.optString("thumbnailFileUrl", "");
        if (thumbnail.isBlank() || thumbnail.equals(item.optString("fileUrl", ""))) return false;
        try { return requireGalleryFile(thumbnail).isFile(); } catch (Exception ignored) { return false; }
    }

    /** Photos whose grid tile is the full-size file (saved before thumbnails existed, or a failed one). Newest first. */
    synchronized List<String> idsMissingThumbnails() {
        ensureIndex();
        List<String> ids = new ArrayList<>();
        for (JSObject item : itemIndex) {
            if (!"photo".equals(item.optString("mediaType", "photo")) || hasOwnThumbnail(item)) continue;
            String id = item.optString("id", "");
            if (!id.isBlank()) ids.add(id);
        }
        return ids;
    }

    /**
     * Makes the missing 640 px grid thumbnail for one photo and points its metadata at it, so the grid
     * stops decoding the full-size file. The decode runs outside the store lock. Returns the updated item, or null.
     */
    JSObject backfillThumbnail(String id) {
        File source;
        synchronized (this) {
            JSObject item = readMetadata(new File(directory, id + ".json"));
            if (item == null || hasOwnThumbnail(item)) return null;
            try { source = requireGalleryFile(item.optString("fileUrl", "")); } catch (Exception ignored) { return null; }
        }
        if (!source.isFile()) return null;
        byte[] thumbnail = makeThumbnail(source, null, "photo");
        if (thumbnail == null) return null;
        synchronized (this) {
            File metadataFile = new File(directory, id + ".json");
            JSObject latest = readMetadata(metadataFile);
            if (latest == null || hasOwnThumbnail(latest)) return null;
            try {
                File thumbnailFile = new File(directory, id + "-thumb.jpg");
                writeAtomic(thumbnailFile, thumbnail);
                latest.put("thumbnailFileUrl", Uri.fromFile(thumbnailFile).toString()).put("thumbnailBacked", true);
                writeAtomic(metadataFile, latest.toString(2).getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {
                return null;
            }
            if (itemIndex != null) {
                for (int index = 0; index < itemIndex.size(); index++) {
                    if (id.equals(itemIndex.get(index).optString("id", ""))) { itemIndex.set(index, latest); break; }
                }
                // Our own write: keep the index instead of re-reading every metadata file.
                indexedDirectoryModified = directory.lastModified();
            }
            return latest;
        }
    }

    synchronized int indexRebuildCountForTests() {
        return indexRebuildCount;
    }

    private void updateIndex(JSObject item) {
        changed();
        if (itemIndex == null || item == null) return;
        String id = item.optString("id", "");
        itemIndex.removeIf(existing -> id.equals(existing.optString("id", "")));
        itemIndex.add(item);
        itemIndex.sort(galleryOrder());
        indexedDirectoryModified = directory.lastModified();
    }

    private JSObject readMetadata(File file) {
        try {
            return new JSObject(new String(readAll(file), StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Comparator<JSObject> galleryOrder() {
        return Comparator.comparingLong((JSObject item) -> item.optLong("capturedAt", item.optLong("orderAt", item.optLong("createdAt", 0)))).reversed()
            .thenComparing(item -> item.optString("id", ""));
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
        if(lower.endsWith(".png") || (data!=null && data.length>=8 && (data[0]&255)==137 && data[1]==80 && data[2]==78 && data[3]==71))return ".png";
        if (lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".m4v")) return ".mp4";
        if (lower.endsWith(".gif") || startsWith(data, "GIF8")) return ".gif";
        return ".jpg";
    }

    private static String mimeFor(String filename, byte[] data) {
        return switch (extensionFor(filename, data)) {
            case ".mp4" -> "video/mp4";
            case ".gif" -> "image/gif";
            case ".png" -> "image/png";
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

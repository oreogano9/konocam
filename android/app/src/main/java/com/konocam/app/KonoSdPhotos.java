package com.konocam.app;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import androidx.exifinterface.media.ExifInterface;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Locale;
import java.util.Map;

/** Read-only SAF access. Only documents returned by the selected tree may be read. */
final class KonoSdPhotos {
    private final Context context;
    private final Map<String,JSObject> issued=new ConcurrentHashMap<>();
    private final Map<String,String> readHashes=new ConcurrentHashMap<>();
    private String treeString;
    KonoSdPhotos(Context context) {this.context=context;}

    static boolean raw(String name) {
        return name.toLowerCase(Locale.ROOT).matches(".*\\.(arw|sr2|srf|dng|cr2|cr3|nef|nrw|raf|orf|rw2|pef|srw|x3f|raw|rwl|iiq|mos|3fr|erf|kdc|mrw)$");
    }
    static boolean jpeg(String name) {return name.toLowerCase(Locale.ROOT).matches(".*\\.jpe?g$");}
    static boolean supported(String name) {return raw(name)||jpeg(name)||name.toLowerCase(Locale.ROOT).endsWith(".png");}
    static boolean matchesKind(String name,String kind) {
        return supported(name) && ("all".equals(kind) || ("raw".equals(kind)?raw(name):"jpeg".equals(kind) && !raw(name)));
    }
    static int compareCardDate(long leftDate,String leftKey,long rightDate,String rightKey) {
        int date=Long.compare(Math.max(0,rightDate),Math.max(0,leftDate));
        return date!=0?date:leftKey.compareTo(rightKey);
    }
    static String contentHash(byte[] bytes) throws Exception {
        StringBuilder hash=new StringBuilder();
        for(byte value:MessageDigest.getInstance("SHA-256").digest(bytes))hash.append(String.format(Locale.ROOT,"%02x",value&255));
        return hash.toString();
    }

    JSObject status() throws Exception {
        String saved=context.getSharedPreferences("kono-sd-card",Context.MODE_PRIVATE).getString("tree",null);
        java.util.Set<String> volumes=new java.util.TreeSet<>();
        StorageManager manager=context.getSystemService(StorageManager.class);
        for(StorageVolume volume:manager.getStorageVolumes()) {
            if(volume.isRemovable() && (Environment.MEDIA_MOUNTED.equals(volume.getState()) || Environment.MEDIA_MOUNTED_READ_ONLY.equals(volume.getState())))
                volumes.add(String.valueOf(volume.getUuid()));
        }
        boolean available=false;
        if(saved!=null)try {
            Uri tree=Uri.parse(saved);
            Uri document=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
            try(Cursor cursor=context.getContentResolver().query(document,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID},null,null,null)) {
                available=cursor!=null && cursor.moveToFirst();
            }
        } catch(Exception unavailable) { /* Permission revoked or card disconnected. */ }
        return new JSObject().put("configured",saved!=null).put("available",available)
            .put("connection",available?saved+"|"+String.join(";",volumes):String.join(";",volumes));
    }

    boolean imported(String hash) {return context.getSharedPreferences("kono-sd-imports",Context.MODE_PRIVATE).contains(hash);}
    boolean exported(String hash) {return context.getSharedPreferences("kono-sd-imports",Context.MODE_PRIVATE).getBoolean(hash+"-photos",false);}
    void remember(String hash,boolean photos) throws IOException {
        if(!context.getSharedPreferences("kono-sd-imports",Context.MODE_PRIVATE).edit().putBoolean(hash,true).putBoolean(hash+"-photos",photos).commit())
            throw new IOException("Cannot persist SD import history. Retry before disconnecting.");
    }
    void requireReadHash(String hash) throws IOException {
        if(hash==null || !hash.matches("[a-f0-9]{64}") || !readHashes.containsValue(hash))
            throw new IOException("Reopen the card photo before importing it.");
    }

    private synchronized Uri tree() throws IOException {
        String saved=context.getSharedPreferences("kono-sd-card",Context.MODE_PRIVATE).getString("tree",null);
        if(saved==null)throw new IOException("Choose an SD card folder first.");
        if(!saved.equals(treeString)){issued.clear();readHashes.clear();treeString=saved;}
        return Uri.parse(saved);
    }

    JSObject list(String folder, int offset,String kind) throws Exception {
        if(!"jpeg".equals(kind) && !"raw".equals(kind) && !"all".equals(kind))throw new IOException("Choose JPEG, RAW or Both.");
        Uri root=tree();
        String parent;
        if(folder==null || folder.isEmpty())parent=DocumentsContract.getTreeDocumentId(root);
        else {
            JSObject entry=issued.get(folder);
            if(entry==null || !entry.optBoolean("directory"))throw new IOException("Folder is outside the selected card.");
            parent=DocumentsContract.getDocumentId(Uri.parse(folder));
        }
        JSArray items=new JSArray();
        java.util.List<JSObject> entries=new java.util.ArrayList<>();
        String[] columns={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE,DocumentsContract.Document.COLUMN_LAST_MODIFIED};
        try(Cursor cursor=context.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(root,parent),columns,null,null,null)) {
            if(cursor==null)throw new IOException("Card is unavailable. Reconnect it and choose its folder again.");
            while(cursor.moveToNext()) {
                String id=cursor.getString(0),name=cursor.getString(1),mime=cursor.getString(2);
                if(id==null || name==null)continue;
                boolean dir=DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                if(!dir && !matchesKind(name,kind))continue;
                String uri=DocumentsContract.buildDocumentUriUsingTree(root,id).toString();
                JSObject entry=new JSObject().put("id",uri).put("name",name).put("directory",dir)
                    .put("raw",raw(name)).put("size",cursor.getLong(3)).put("modified",cursor.getLong(4));
                entries.add(entry);
            }
        }
        // Read directory metadata only; never decode every photo just to order the strip.
        entries.sort((left,right)->{
            int directory=Boolean.compare(right.optBoolean("directory"),left.optBoolean("directory"));
            if(directory!=0)return directory;
            String leftKey=left.optString("name")+"\0"+left.optString("id");
            String rightKey=right.optString("name")+"\0"+right.optString("id");
            return left.optBoolean("directory")?leftKey.compareTo(rightKey):compareCardDate(left.optLong("modified"),leftKey,right.optLong("modified"),rightKey);
        });
        int end=(int)Math.min(entries.size(),(long)offset+100);
        for(int i=offset;i<end;i++){JSObject entry=entries.get(i);issued.put(entry.optString("id"),entry);items.put(entry);}
        boolean more=end<entries.size();
        return new JSObject().put("items",items).put("more",more).put("nextOffset",offset+items.length());
    }

    private JSObject entry(String id) throws IOException {
        tree();JSObject entry=issued.get(id);
        if(entry==null || entry.optBoolean("directory"))throw new IOException("Photo is outside the selected card. Reopen its folder.");
        return entry;
    }

    static final class Source {
        final byte[] bytes;final long capturedAt;final String hash;
        Source(byte[] bytes,long capturedAt,String hash){this.bytes=bytes;this.capturedAt=capturedAt;this.hash=hash;}
    }

    Source read(String id) throws Exception {
        JSObject entry=entry(id);
        if(entry.optLong("size")>64L*1024*1024)throw new IOException("This photo exceeds the 64 MB editing limit.");
        byte[] bytes;
        try(InputStream input=context.getContentResolver().openInputStream(Uri.parse(id));ByteArrayOutputStream output=new ByteArrayOutputStream()) {
            if(input==null)throw new IOException("Card photo is unavailable.");
            byte[] buffer=new byte[65536];int count;
            while((count=input.read(buffer))!=-1) {
                if(output.size()+(long)count>64L*1024*1024)throw new IOException("This photo exceeds the 64 MB editing limit.");
                output.write(buffer,0,count);
            }
            bytes=output.toByteArray();
        }
        long capturedAt=KonoGalleryStore.photoDate(bytes,entry.optLong("modified")>0?entry.optLong("modified"):System.currentTimeMillis());
        String hash=contentHash(bytes);
        readHashes.put(id,hash);
        return new Source(entry.optBoolean("raw")?KonoRawDecoder.decode(context,bytes):bytes,capturedAt,hash);
    }

    File cacheSource(Source source) throws IOException {
        File directory=new File(context.getCacheDir(),"sd-sources");
        if(!directory.isDirectory() && !directory.mkdirs())throw new IOException("Cannot prepare card photo.");
        File[] previous=directory.listFiles();
        if(previous!=null)for(File file:previous)if(file.lastModified()<System.currentTimeMillis()-30*60_000L)file.delete();
        boolean png=source.bytes.length>8 && source.bytes[0]==(byte)0x89 && source.bytes[1]==0x50;
        File output=File.createTempFile("source-",png?".png":".jpg",directory);
        try(FileOutputStream stream=new FileOutputStream(output)){stream.write(source.bytes);}
        catch(IOException error){output.delete();throw error;}
        return output;
    }

    /** Long side of strip previews: sharp at phone width, never upscaled from Sony's 1616 px previews. */
    static final int STRIP_LONG_SIDE=1280;

    /** Largest power-of-two reduction that keeps the long side at or above the strip size. */
    static int stripSampleSize(int width,int height) {
        int sample=1;
        while(Math.max(width,height)/(sample*2)>=STRIP_LONG_SIDE)sample*=2;
        return sample;
    }

    private static Bitmap decodeForStrip(byte[] data,int minimumLongSide) {
        if(data==null)return null;
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,options);
        if(options.outWidth<=0 || Math.max(options.outWidth,options.outHeight)<minimumLongSide)return null;
        options.inJustDecodeBounds=false;options.inSampleSize=stripSampleSize(options.outWidth,options.outHeight);
        return BitmapFactory.decodeByteArray(data,0,data.length,options);
    }

    private byte[] readHead(String id,int limit) throws IOException {
        try(InputStream input=context.getContentResolver().openInputStream(Uri.parse(id))) {
            if(input==null)throw new IOException("Card photo is unavailable.");
            return input.readNBytes(limit);
        }
    }

    /** Reads one embedded preview by offset; SD file streams skip by seeking, so nothing else is read. */
    private byte[] readRange(String id,long[] range) {
        if(range==null)return null;
        try(InputStream input=context.getContentResolver().openInputStream(Uri.parse(id))) {
            if(input==null)return null;
            long skipped=0;
            while(skipped<range[0]){long step=input.skip(range[0]-skipped);if(step<=0)break;skipped+=step;}
            byte[] data=new byte[(int)range[1]];
            if(skipped!=range[0] || input.readNBytes(data,0,data.length)!=data.length)return null;
            return KonoRawPreview.isJpeg(data)?data:null;
        } catch(Exception | OutOfMemoryError unavailable) {return null;}
    }

    JSObject thumbnail(String id) throws Exception {
        JSObject entry=entry(id);
        // v4: ~1280 px strip previews from embedded camera previews where available.
        String key="strip-v4:"+id+":"+entry.optLong("modified")+":"+entry.optLong("size");
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder hash=new StringBuilder();for(byte value:digest)hash.append(String.format(Locale.ROOT,"%02x",value&255));
        File directory=new File(context.getCacheDir(),"sd-thumbnails");
        if(!directory.isDirectory() && !directory.mkdirs())throw new IOException("Cannot create card preview cache.");
        File target=new File(directory,hash+".jpg");
        if(!target.isFile()) {
            Bitmap bitmap=null;int orientation=ExifInterface.ORIENTATION_NORMAL;
            long size=entry.optLong("size");
            if(entry.optBoolean("raw")) {
                // RAW: one small header read gives orientation and the camera's large preview (Sony 1616 px).
                // Android's EXIF reader is skipped: on RAW streams it can read far into the 25+ MB file.
                byte[] head=readHead(id,512*1024);
                orientation=KonoRawPreview.orientation(head);
                bitmap=decodeForStrip(readRange(id,KonoRawPreview.largestJpeg(head,size)),640);
                if(bitmap==null) {
                    try(InputStream input=context.getContentResolver().openInputStream(Uri.parse(id))) {
                        if(input!=null)bitmap=decodeForStrip(new ExifInterface(input).getThumbnailBytes(),1);
                    } catch(IOException ignored) {}
                }
            } else {
                byte[] head=readHead(id,256*1024);
                try {orientation=new ExifInterface(new java.io.ByteArrayInputStream(head)).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);}
                catch(Exception ignored) {}
                // Camera JPEGs (Sony and others) often embed a ~1616 px MPF preview: no full 24+ MP decode needed.
                bitmap=decodeForStrip(readRange(id,KonoRawPreview.mpfPreview(head,size)),1000);
                if(bitmap==null) {
                    BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
                    BitmapFactory.decodeByteArray(head,0,head.length,options);
                    if(options.outWidth<=0)try(InputStream input=context.getContentResolver().openInputStream(Uri.parse(id))){BitmapFactory.decodeStream(input,null,options);}
                    options.inJustDecodeBounds=false;options.inSampleSize=stripSampleSize(options.outWidth,options.outHeight);
                    try(InputStream input=context.getContentResolver().openInputStream(Uri.parse(id))){bitmap=BitmapFactory.decodeStream(input,null,options);}
                }
            }
            if(bitmap==null)return new JSObject().put("missing",true);
            android.graphics.Matrix transform=KonoImageNormalizer.orientationMatrix(orientation,false);
            int longSide=Math.max(bitmap.getWidth(),bitmap.getHeight());
            if(longSide>STRIP_LONG_SIDE*3/2){float scale=STRIP_LONG_SIDE/(float)longSide;transform.postScale(scale,scale);}
            Bitmap upright=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),transform,true);
            if(upright!=bitmap){bitmap.recycle();bitmap=upright;}
            try(FileOutputStream output=new FileOutputStream(target)) {
                if(!bitmap.compress(Bitmap.CompressFormat.JPEG,88,output))throw new IOException("Cannot encode card preview.");
            } finally {bitmap.recycle();}
            // These are disposable thumbnails, never gallery records or source images.
            File[] files=directory.listFiles();
            // Kept a few days so reopening the same card is instant; keys change when a file changes.
            if(files!=null)for(File file:files)if(file.lastModified()<System.currentTimeMillis()-3L*24*60*60_000L)file.delete();
        }
        return new JSObject().put("fileUrl",Uri.fromFile(target).toString());
    }
}

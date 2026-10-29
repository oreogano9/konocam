package com.konocam.app;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.util.Size;
import androidx.exifinterface.media.ExifInterface;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Read-only SAF access. Only documents returned by the selected tree may be read. */
final class KonoSdPhotos {
    private final Context context;
    private final Map<String,JSObject> issued=new HashMap<>();
    private String treeString;
    KonoSdPhotos(Context context) {this.context=context;}

    static boolean raw(String name) {
        return name.toLowerCase(Locale.ROOT).matches(".*\\.(arw|sr2|srf|dng|cr2|cr3|nef|nrw|raf|orf|rw2|pef|srw|x3f|raw|rwl|iiq|mos|3fr|erf|kdc|mrw)$");
    }
    static boolean jpeg(String name) {return name.toLowerCase(Locale.ROOT).matches(".*\\.jpe?g$");}

    private Uri tree() throws IOException {
        String saved=context.getSharedPreferences("kono-sd-card",Context.MODE_PRIVATE).getString("tree",null);
        if(saved==null)throw new IOException("Choose an SD card folder first.");
        if(!saved.equals(treeString)){issued.clear();treeString=saved;}
        return Uri.parse(saved);
    }

    JSObject list(String folder, int offset) throws Exception {
        Uri root=tree();
        String parent;
        if(folder==null || folder.isEmpty())parent=DocumentsContract.getTreeDocumentId(root);
        else {
            JSObject entry=issued.get(folder);
            if(entry==null || !entry.optBoolean("directory"))throw new IOException("Folder is outside the selected card.");
            parent=DocumentsContract.getDocumentId(Uri.parse(folder));
        }
        JSArray items=new JSArray();int skipped=0;boolean more=false;
        String[] columns={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE,DocumentsContract.Document.COLUMN_LAST_MODIFIED};
        try(Cursor cursor=context.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(root,parent),columns,null,null,null)) {
            if(cursor==null)throw new IOException("Card is unavailable. Reconnect it and choose its folder again.");
            while(cursor.moveToNext()) {
                String id=cursor.getString(0),name=cursor.getString(1),mime=cursor.getString(2);
                if(id==null || name==null)continue;
                boolean dir=DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                if(!dir && !raw(name) && !jpeg(name))continue;
                if(skipped++<offset)continue;
                if(items.length()>=100){more=true;break;}
                String uri=DocumentsContract.buildDocumentUriUsingTree(root,id).toString();
                JSObject entry=new JSObject().put("id",uri).put("name",name).put("directory",dir)
                    .put("raw",raw(name)).put("size",cursor.getLong(3)).put("modified",cursor.getLong(4));
                issued.put(uri,entry);items.put(entry);
            }
        }
        return new JSObject().put("items",items).put("more",more).put("nextOffset",offset+items.length());
    }

    private JSObject entry(String id) throws IOException {
        tree();JSObject entry=issued.get(id);
        if(entry==null || entry.optBoolean("directory"))throw new IOException("Photo is outside the selected card. Reopen its folder.");
        return entry;
    }

    static final class Source {
        final byte[] bytes;final long capturedAt;
        Source(byte[] bytes,long capturedAt){this.bytes=bytes;this.capturedAt=capturedAt;}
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
        return new Source(entry.optBoolean("raw")?KonoRawDecoder.decode(context,bytes):bytes,capturedAt);
    }

    JSObject thumbnail(String id) throws Exception {
        JSObject entry=entry(id);
        String key=id+":"+entry.optLong("modified")+":"+entry.optLong("size");
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder hash=new StringBuilder();for(byte value:digest)hash.append(String.format(Locale.ROOT,"%02x",value&255));
        File directory=new File(context.getCacheDir(),"sd-thumbnails");
        if(!directory.isDirectory() && !directory.mkdirs())throw new IOException("Cannot create card preview cache.");
        File target=new File(directory,hash+".jpg");
        if(!target.isFile()) {
            Bitmap bitmap=null;int orientation=ExifInterface.ORIENTATION_NORMAL;
            if(android.os.Build.VERSION.SDK_INT>=android.os.Build.VERSION_CODES.Q)try {bitmap=context.getContentResolver().loadThumbnail(Uri.parse(id),new Size(320,320),null);}catch(Exception ignored) {}
            if(bitmap==null) {
                try(InputStream input=context.getContentResolver().openInputStream(Uri.parse(id))) {
                    if(input!=null) {
                        ExifInterface exif=new ExifInterface(input);
                        orientation=exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);
                        byte[] embedded=exif.getThumbnailBytes();
                        if(embedded!=null) {
                            BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
                            BitmapFactory.decodeByteArray(embedded,0,embedded.length,options);
                            options.inJustDecodeBounds=false;options.inSampleSize=1;
                            while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>640)options.inSampleSize*=2;
                            bitmap=BitmapFactory.decodeByteArray(embedded,0,embedded.length,options);
                        }
                    }
                } catch(IOException ignored) {}
            }
            if(bitmap==null && !entry.optBoolean("raw")) {
                BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
                try(InputStream input=context.getContentResolver().openInputStream(Uri.parse(id))){BitmapFactory.decodeStream(input,null,options);}
                options.inJustDecodeBounds=false;options.inSampleSize=1;
                while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>640)options.inSampleSize*=2;
                try(InputStream input=context.getContentResolver().openInputStream(Uri.parse(id))){bitmap=BitmapFactory.decodeStream(input,null,options);}
            }
            if(bitmap==null)return new JSObject().put("missing",true);
            android.graphics.Matrix transform=KonoImageNormalizer.orientationMatrix(orientation,false);
            Bitmap upright=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),transform,true);
            if(upright!=bitmap){bitmap.recycle();bitmap=upright;}
            try(FileOutputStream output=new FileOutputStream(target)) {
                if(!bitmap.compress(Bitmap.CompressFormat.JPEG,88,output))throw new IOException("Cannot encode card preview.");
            } finally {bitmap.recycle();}
            // These are disposable thumbnails, never gallery records or source images.
            File[] files=directory.listFiles();
            if(files!=null)for(File file:files)if(file.lastModified()<System.currentTimeMillis()-30*60_000L)file.delete();
        }
        return new JSObject().put("fileUrl",Uri.fromFile(target).toString());
    }
}

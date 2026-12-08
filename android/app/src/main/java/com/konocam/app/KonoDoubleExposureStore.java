package com.konocam.app;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.AtomicFile;
import com.getcapacitor.JSObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Private lossless pair buffer; gallery originals never depend on these files. */
final class KonoDoubleExposureStore {
    private final File directory;
    private final AtomicFile journal;

    KonoDoubleExposureStore(Context context) {
        directory = new File(context.getFilesDir(), "DoubleExposure");
        journal = new AtomicFile(new File(directory, "pair.json"));
    }

    JSObject read() throws Exception {
        return journal.getBaseFile().isFile()
            ? new JSObject(new String(journal.readFully(), StandardCharsets.UTF_8)) : null;
    }

    JSObject state() throws Exception {
        JSObject pair = read();
        if (pair == null) return new JSObject().put("pending", false);
        return new JSObject().put("pending", true).put("camera", pair.optString("camera")).put("firstId",pair.optString("firstId"))
            .put("revision",pair.optString("firstId")+"-"+pair.optInt("guideVersion",1))
            .put("fileUrl", Uri.fromFile(new File(directory,pair.optInt("guideVersion",1)>=4?"guide.jpg":"guide.png")).toString())
            .put("angle",pair.getJSObject("payload",new JSObject()).optInt("doubleExposureAngle"))
            .put("width", pair.optInt("width")).put("height", pair.optInt("height"));
    }

    void first(JSObject item, JSObject payload, byte[] guide) throws Exception {
        write("guide.jpg",guide);
        BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(guide,0,guide.length,bounds);
        int w=bounds.outWidth,h=bounds.outHeight;
        if(w<1 || h<1)throw new java.io.IOException("Unable to create exposure guide");
        JSObject pair = new JSObject().put("camera",payload.optString("doubleExposureCamera"))
            .put("firstId",item.optString("captureId")).put("firstItemId",item.optString("id"))
            .put("width",w).put("height",h).put("payload",payload).put("guideVersion",4);
        write("pair.json",pair.toString().getBytes(StandardCharsets.UTF_8));
        new File(directory,"first.raw.jpg").delete();
    }

    byte[] firstOriginal(JSObject item) throws Exception {
        File file=new File(directory,"first.raw.jpg");
        if(file.isFile())return Files.readAllBytes(file.toPath());
        // Beta 74 kept a developed layer; migrate using its independently saved original.
        return Files.readAllBytes(new File(Uri.parse(item.getString("originalFileUrl")).getPath()).toPath());
    }

    void updateGuide(JSObject pair, byte[] guide) throws Exception {
        write("guide.jpg",guide);pair.put("guideVersion",4);
        write("pair.json",pair.toString().getBytes(StandardCharsets.UTF_8));
    }

    void clear() {
        journal.delete();
        for(String name:new String[]{"first.png","first.raw.jpg","guide.png","guide.jpg"})new File(directory,name).delete();
    }

    private void write(String name, byte[] bytes) throws Exception {
        if(!directory.isDirectory() && !directory.mkdirs())throw new java.io.IOException("Unable to create exposure storage");
        AtomicFile file = new AtomicFile(new File(directory,name));
        FileOutputStream stream = file.startWrite();
        try {stream.write(bytes);file.finishWrite(stream);}
        catch(Exception error){file.failWrite(stream);throw error;}
    }
}

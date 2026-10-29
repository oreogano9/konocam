package com.konocam.app;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.SystemClock;
import androidx.exifinterface.media.ExifInterface;
import com.getcapacitor.JSObject;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;

/** Shell-only, file-based processing. No camera, gallery, account or network component. */
public final class CompanionInstrumentation extends Instrumentation {
    private Bundle arguments;
    @Override public void onCreate(Bundle arguments) {super.onCreate(arguments);this.arguments=arguments;start();}

    @Override public void onStart() {
        Bundle result=new Bundle();File directory=null;
        try {
            Context context=getTargetContext();
            JSONObject recipes;
            try(InputStream input=context.getAssets().open("companion/recipes.json")) {
                recipes=new JSONObject(new String(input.readAllBytes(),StandardCharsets.UTF_8));
            }
            if("1".equals(arguments.getString("selftest"))) {
                selfTest(context);result.putString("stream","Renderer geometry and isolation checks passed.\n");finish(-1,result);return;
            }
            String id=arguments.getString("job","");
            if(!id.matches("[a-f0-9]{32}"))throw new IOException("Invalid rendering job ID");
            File root=new File(context.getFilesDir(),"jobs");
            directory=contained(root,id);
            File inputFile=contained(directory,"input.bin"),requestFile=contained(directory,"request.json");
            if(!requestFile.isFile() || requestFile.length()>1024*1024)throw new IOException("Invalid rendering request");
            JSONObject request=new JSONObject(new String(Files.readAllBytes(requestFile.toPath()),StandardCharsets.UTF_8));
            if(!recipes.getString("engineHash").equals(request.getString("engineHash")))throw new IOException("Renderer version does not match the Mac app");
            if(!inputFile.isFile() || inputFile.length()<=0 || inputFile.length()>64L*1024*1024)throw new IOException("Photo must be between 1 byte and 64 MB");
            long started=SystemClock.elapsedRealtime();
            byte[] input=Files.readAllBytes(inputFile.toPath());
            ExifInterface sourceExif=null;
            try{sourceExif=new ExifInterface(new ByteArrayInputStream(input));}catch(IOException ignored){}
            boolean raw=request.optBoolean("raw",false);
            if(raw)input=KonoRawDecoder.decode(context,input);
            else if(!isJpegOrPng(input))throw new IOException("Choose a JPEG, PNG or supported camera RAW photo");
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(input,0,input.length,bounds);
            if(bounds.outWidth<=0 || bounds.outHeight<=0 || (long)bounds.outWidth*bounds.outHeight>32_000_000)throw new IOException("Editing supports photos up to 32 megapixels");
            JSONObject camera=null;JSONArray cameras=recipes.getJSONArray("cameras");
            for(int i=0;i<cameras.length();i++)if(cameras.getJSONObject(i).getString("filename").equals(request.getString("camera")))camera=cameras.getJSONObject(i);
            if(camera==null)throw new IOException("Unknown KONO camera");
            JSObject payload=new JSObject(camera.getJSONObject("payload").toString());
            JSONObject filter=camera.getJSONObject("choices").optJSONObject(request.optString("frame","stock"));
            if(filter==null)throw new IOException("Unknown KONO frame");
            JSObject selectedFilter=new JSObject(filter.toString());
            if(request.optBoolean("softness",false))selectedFilter.put("focusSoftness",true).put("focusSoftnessPercent",.03);
            if(request.optBoolean("darkGrain",false))selectedFilter.put("darkGrain",true);
            payload.put("filter",selectedFilter);
            int seed=request.optInt("seed",0)&0xfffffff;
            payload.put("overlaySelections",new JSObject().put("grain",seed).put("dust",seed).put("lightLeak",seed).put("vignette",seed).put("stackTransform",seed));
            int w=bounds.outWidth,h=bounds.outHeight;
            int orientation=sourceExif==null?1:sourceExif.getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
            if(!raw && orientation>=5 && orientation<=8){int swap=w;w=h;h=swap;}
            int maximum=request.optBoolean("fullSize",false)?Math.max(w,h):4032;
            double scale=Math.min(1,maximum/(double)Math.max(w,h));
            int width=Math.max(1,(int)Math.round(w*scale)),height=Math.max(1,(int)Math.round(h*scale));
            if(camera.getString("filename").equals("camera-25")) {
                if(width>height)height=Math.max(1,(int)Math.round(width*.41841003));else width=Math.max(1,(int)Math.round(height*.41841003));
            }
            if(camera.getString("filename").equals("camera-46"))width=height=Math.max(width,height);
            payload.put("width",width).put("height",height);
            JSObject secondary=payload.getJSObject("doubleExposureRecipe");
            if(secondary!=null)secondary.put("width",width).put("height",height).put("overlaySelections",payload.getJSObject("overlaySelections"));
            CompanionPipeline pipeline=new CompanionPipeline(context);
            try {
                payload=pipeline.imageProcessor.framePreviewPayload(payload,selectedFilter,Math.max(width,height));
                KonoImageProcessor.Result photo=pipeline.run(payload,input);
                File jpg=contained(directory,"result.jpg");Files.write(jpg.toPath(),photo.data);copyDate(sourceExif,jpg);
                if(photo.transparentData!=null){File png=contained(directory,"transparent.png");Files.write(png.toPath(),photo.transparentData);copyDate(sourceExif,png);}
                Bitmap preview=BitmapFactory.decodeByteArray(photo.data,0,photo.data.length);
                if(preview==null)throw new IOException("Cannot decode developed preview");
                double previewScale=Math.min(1,1300.0/Math.max(preview.getWidth(),preview.getHeight()));
                Bitmap small=Bitmap.createScaledBitmap(preview,Math.max(1,(int)Math.round(preview.getWidth()*previewScale)),Math.max(1,(int)Math.round(preview.getHeight()*previewScale)),true);
                try(FileOutputStream stream=new FileOutputStream(contained(directory,"preview.jpg"))) {if(!small.compress(Bitmap.CompressFormat.JPEG,96,stream))throw new IOException("Cannot encode preview");}
                finally {if(small!=preview)small.recycle();preview.recycle();}
                JSONObject report=new JSONObject().put("engineHash",recipes.getString("engineHash"))
                    .put("camera",camera.getString("filename")).put("name",camera.getString("name"))
                    .put("width",photo.width).put("height",photo.height).put("backend",photo.backend)
                    .put("durationMs",SystemClock.elapsedRealtime()-started).put("transparent",photo.transparentData!=null)
                    .put("sha256",sha(Files.readAllBytes(jpg.toPath()))).put("sourceWasRaw",raw).put("seed",seed);
                if(request.optBoolean("verifyRepeat",false)) {
                    KonoImageProcessor.Result repeated=pipeline.run(payload,input);
                    report.put("repeatIdentical",MessageDigest.isEqual(photo.data,repeated.data));
                }
                Files.write(contained(directory,"result.json").toPath(),report.toString().getBytes(StandardCharsets.UTF_8));
                result.putString("stream",report.toString()+"\n");
            } finally {pipeline.imageProcessor.release();inputFile.delete();}
            finish(-1,result);
        } catch(Exception|OutOfMemoryError error) {
            String message=error instanceof OutOfMemoryError?"Not enough emulator memory; try the paired JPEG or a smaller photo":String.valueOf(error.getMessage());
            if(directory!=null)try{Files.write(contained(directory,"result.json").toPath(),new JSONObject().put("error",message).toString().getBytes(StandardCharsets.UTF_8));contained(directory,"input.bin").delete();}catch(Exception ignored){}
            result.putString("stream","Renderer error: "+message+"\n");finish(1,result);
        }
    }

    static File contained(File parent,String name) throws IOException {
        File target=new File(parent,name);
        if(!target.getCanonicalPath().equals(new File(parent.getCanonicalFile(),name).getAbsolutePath()) || name.contains("/") || name.contains(".."))throw new IOException("Invalid job path");
        return target;
    }
    private static boolean isJpegOrPng(byte[] bytes) {
        return bytes.length>8 && ((bytes[0]==(byte)0xff && bytes[1]==(byte)0xd8) || (bytes[0]==(byte)0x89 && bytes[1]==0x50 && bytes[2]==0x4e && bytes[3]==0x47));
    }
    private static String sha(byte[] bytes) throws Exception {
        StringBuilder result=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))result.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return result.toString();
    }
    private static void copyDate(ExifInterface source,File file) throws IOException {
        ExifInterface output=new ExifInterface(file);
        for(String tag:new String[]{ExifInterface.TAG_DATETIME_ORIGINAL,ExifInterface.TAG_DATETIME_DIGITIZED,ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,ExifInterface.TAG_SUBSEC_TIME,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL,ExifInterface.TAG_OFFSET_TIME_DIGITIZED,ExifInterface.TAG_OFFSET_TIME}) {
            String value=source==null?null:source.getAttribute(tag);if(value!=null)output.setAttribute(tag,value);
        }
        output.setAttribute(ExifInterface.TAG_ORIENTATION,"1");output.saveAttributes();
    }
    private static void selfTest(Context context) throws Exception {
        KonoImageProcessor processor=new KonoImageProcessor(context);
        try {
            JSObject frame=new JSObject().put("filters",new JSONArray().put(new JSONObject().put("type","frame").put("params",new JSONObject().put("region","900|20|20|600|20|20"))))
                .put("overlayAssets",new JSObject().put("frame",new JSONArray().put("assets/46/res/Skin46/Common/exterior-coverage.png")));
            JSObject original=new JSObject().put("width",1800).put("height",1200);
            JSObject result=processor.framePreviewPayload(original,frame,1024);
            if(result.optInt("height")!=1024 || result.optInt("width")>=result.optInt("height"))throw new IOException("Portrait artwork geometry failed");
            if(original.has("filter") || original.optInt("width")!=1800)throw new IOException("Recipe isolation failed");
            boolean rejected=false;
            try {contained(context.getCacheDir(),"../outside");}catch(IOException expected){rejected=true;}
            if(!rejected)throw new IOException("Traversal accepted");
        } finally {processor.release();}
    }
}

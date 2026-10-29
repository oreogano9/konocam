package com.konocam.app;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.GlEffect;
import androidx.media3.effect.DefaultVideoFrameProcessor;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.VideoEncoderSettings;
import com.getcapacitor.JSObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** A durable foreground queue: a killed export is retried on the next launch. */
@UnstableApi
final class KonoVideoDeveloper {
    interface Exporter { boolean export(JSObject item) throws Exception; }
    private final Context context;
    private final File root;
    private final KonoGalleryStore gallery;
    private final Exporter exporter;
    private final Consumer<JSObject> events;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Set<String> failed=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private Transformer transformer;
    private KonoImageProcessor assetOwner;
    private List<KonoGpuProcessor.OverlayLayer> layers=List.of();
    private int generation;
    private boolean busy, closed, recording, foreground=true;

    KonoVideoDeveloper(Context context,KonoGalleryStore gallery,Exporter exporter,Consumer<JSObject> events) {
        this.context=context.getApplicationContext();this.gallery=gallery;this.exporter=exporter;this.events=events;
        root=new File(context.getFilesDir(),"pending-videos");root.mkdirs();
        io.execute(()->{
            for(File job:jobs())try {
                JSObject data=read(job);
                if("recording".equals(data.optString("stage")) && duration(new File(job,"original.mp4"))>0) {
                    data.put("stage","ready");write(job,data);
                }
            }catch(Exception ignored) { /* Preserve incomplete originals for recovery. */ }
            main.post(this::drain);
        });
    }

    synchronized File prepare(JSObject recipe) throws Exception {
        if(root.getUsableSpace()<128L*1024*1024)throw new java.io.IOException("Not enough storage to safely record video");
        File job=new File(root,UUID.randomUUID().toString());
        if(!job.mkdirs())throw new java.io.IOException("Cannot create video storage");
        recipe=new JSObject(recipe.toString());
        recipe.put("capturedAt",System.currentTimeMillis()).put("stage","recording");
        write(job,recipe);
        return new File(job,"original.mp4");
    }
    void ready(File raw) throws Exception {
        File job=raw.getParentFile();JSObject recipe=read(job);
        if(duration(raw)<=0)throw new java.io.IOException("Recording is empty; original retained for recovery");
        recipe.put("stage","ready");write(job,recipe);main.post(this::drain);
    }
    void recording(boolean value) {main.post(()->{
        recording=value;
        if(value && transformer!=null) {
            generation++;transformer.cancel();transformer=null;busy=false;releaseAssets();
        }
        if(!value)drain();
    });}
    void foreground(boolean value) {main.post(()->{
        foreground=value;
        if(!value && transformer!=null) {
            generation++;transformer.cancel();transformer=null;busy=false;releaseAssets();
        }
        if(value){failed.clear();drain();}
    });}

    private void drain() {
        if(closed || busy || recording || !foreground)return;
        busy=true;
        io.execute(()->{
            File next=null;JSObject recipe=null;
            for(File job:jobs())try {
                JSObject data=read(job);
                if("ready".equals(data.optString("stage")) && !failed.contains(job.getName())) {next=job;recipe=data;break;}
            }catch(Exception ignored){}
            File job=next;JSObject data=recipe;
            if(job==null){main.post(()->busy=false);return;}
            try {
                KonoImageProcessor owner=new KonoImageProcessor(context);
                int width,height;
                try(MediaMetadataRetriever metadata=new MediaMetadataRetriever()) {
                    metadata.setDataSource(new File(job,"original.mp4").getAbsolutePath());
                    width=Integer.parseInt(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                    height=Integer.parseInt(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                    String rotation=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                    if("90".equals(rotation)||"270".equals(rotation)){int swap=width;width=height;height=swap;}
                }
                List<KonoGpuProcessor.OverlayLayer> overlays=owner.videoLayers(width,height,data.getJSObject("filter",new JSObject()),
                    data.getJSObject("effects",new JSObject()),data.getJSObject("overlaySelections",new JSObject()));
                main.post(()->{
                    if(closed || recording || !foreground) {
                        for(KonoGpuProcessor.OverlayLayer layer:overlays)layer.recycle();owner.release();busy=false;return;
                    }
                    assetOwner=owner;layers=overlays;start(job,data);
                });
            }catch(Exception error){main.post(()->fail(job,error));}
        });
    }

    private void start(File job,JSObject data) {
        if(closed){busy=false;return;}
        File output=new File(job,"developed.mp4");output.delete();
        try {
            int token=++generation;
            GlEffect color=(context,useHdr)->new KonoVideoShader(data,false);
            GlEffect darkroom=(context,useHdr)->new KonoVideoShader(data,true);
            java.util.ArrayList<androidx.media3.common.Effect> effects=new java.util.ArrayList<>(List.of(color,darkroom));
            if(data.getJSObject("filter",new JSObject()).optBoolean("focusSoftness")) {
                effects.add(0,(GlEffect)(context,useHdr)->new KonoVideoShader(data,false,null,2));
                effects.add(0,(GlEffect)(context,useHdr)->new KonoVideoShader(data,false,null,1));
            }
            for(KonoGpuProcessor.OverlayLayer layer:layers)if(layer.alpha>0)
                effects.add((GlEffect)(context,useHdr)->new KonoVideoShader(data,false,layer));
            EditedMediaItem item=new EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(new File(job,"original.mp4"))))
                .setEffects(new Effects(List.of(),effects)).build();
            transformer=new Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264)
                .setEncoderFactory(new DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(new VideoEncoderSettings.Builder().setBitrate(16_000_000).build()).build())
                .setVideoFrameProcessorFactory(new DefaultVideoFrameProcessor.Factory.Builder()
                    .setSdrWorkingColorSpace(DefaultVideoFrameProcessor.WORKING_COLOR_SPACE_ORIGINAL).build())
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(new Transformer.Listener(){
                    @Override public void onCompleted(Composition composition,ExportResult result) {if(token==generation){transformer=null;releaseAssets();save(job,data,output);}}
                    @Override public void onError(Composition composition,ExportResult result,ExportException error) {if(token==generation)fail(job,error);}
                }).build();
            events.accept(new JSObject().put("state","developing"));
            transformer.start(item,output.getAbsolutePath());
        }catch(Exception error){fail(job,error);}
    }

    private void save(File job,JSObject data,File output) {
        io.execute(()->{
            try {
                JSObject item=gallery.findByCaptureId("video-"+job.getName());
                if(item==null)item=gallery.writeFile(output,data.optString("filename","kono-video.mp4"),data.optString("cameraName","camera"),
                    new JSObject().put("captureId","video-"+job.getName()).put("capturedAt",data.optLong("capturedAt"))
                        .put("mediaType","video").put("videoFiltered",true).put("videoNativeRecording",true)
                        .put("videoDurationMs",duration(output)).put("videoAnimatedGrain",data.optBoolean("videoGrain")));
                // The gallery copy is durable before any original or partial export is removed.
                boolean saved=false;
                try {saved=exporter.export(item);}catch(Exception ignored){}
                events.accept(new JSObject().put("state","saved").put("item",item).put("saved",saved));
                for(File file:job.listFiles())file.delete();job.delete();
                main.post(()->{busy=false;transformer=null;drain();});
            }catch(Exception error){main.post(()->fail(job,error));}
        });
    }
    private void fail(File job,Exception error) {
        releaseAssets();
        failed.add(job.getName());busy=false;transformer=null;
        events.accept(new JSObject().put("state","error").put("originalRetained",true)
            .put("message",error.getMessage()==null?"Video development failed":error.getMessage()));
        drain();
    }
    private void releaseAssets() {
        for(KonoGpuProcessor.OverlayLayer layer:layers)layer.recycle();layers=List.of();
        if(assetOwner!=null){assetOwner.release();assetOwner=null;}
    }
    void close() {main.post(()->{closed=true;generation++;if(transformer!=null)transformer.cancel();releaseAssets();io.shutdown();});}

    private File[] jobs() {
        File[] list=root.listFiles(File::isDirectory);
        if(list==null)return new File[0];
        Arrays.sort(list,Comparator.comparingLong(File::lastModified));return list;
    }
    private static JSObject read(File job) throws Exception {
        return new JSObject(new String(new AtomicFile(new File(job,"recipe.json")).readFully(),StandardCharsets.UTF_8));
    }
    private static void write(File job,JSObject data) throws Exception {
        AtomicFile file=new AtomicFile(new File(job,"recipe.json"));FileOutputStream stream=file.startWrite();
        try {stream.write(data.toString().getBytes(StandardCharsets.UTF_8));file.finishWrite(stream);}
        catch(Exception error){file.failWrite(stream);throw error;}
    }
    private static long duration(File file) {
        try(MediaMetadataRetriever metadata=new MediaMetadataRetriever()) {
            metadata.setDataSource(file.getAbsolutePath());
            return Long.parseLong(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        }catch(Exception error){return 0;}
    }
}

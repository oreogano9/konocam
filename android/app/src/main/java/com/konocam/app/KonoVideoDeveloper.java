package com.konocam.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.util.AtomicFile;
import android.util.Base64;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.GlEffect;
import androidx.media3.effect.DefaultVideoFrameProcessor;
import androidx.media3.effect.Presentation;
import androidx.media3.effect.MatrixTransformation;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.VideoEncoderSettings;
import com.getcapacitor.JSObject;
import java.io.ByteArrayOutputStream;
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
    private final HandlerThread worker=new HandlerThread("KonoVideoExport",Process.THREAD_PRIORITY_BACKGROUND);
    private final Handler work;
    private final ExecutorService io=Executors.newSingleThreadExecutor(task->new Thread(()->{
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        task.run();
    },"KonoVideoIO"));
    private final Set<String> failed=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Runnable drainWhenIdle=this::drain;
    private Transformer transformer;
    private File exporting;
    private volatile MotionCache motionCache;
    private record MotionCache(File job, KonoVideoStabilizer.Corrections effects) {}
    private KonoImageProcessor assetOwner;
    private List<KonoGpuProcessor.OverlayLayer> layers=List.of();
    private int generation;
    private boolean busy;
    private volatile boolean closed, recording, cameraVisible, playbackVisible, foreground=true;

    KonoVideoDeveloper(Context context,KonoGalleryStore gallery,Exporter exporter,Consumer<JSObject> events) {
        this.context=context.getApplicationContext();this.gallery=gallery;this.exporter=exporter;
        Handler ui=new Handler(Looper.getMainLooper());
        this.events=event->ui.post(()->events.accept(event));
        worker.start();
        work=new Handler(worker.getLooper());
        root=new File(context.getFilesDir(),"pending-videos");root.mkdirs();
        io.execute(()->{
            for(File job:jobs())try {
                JSObject data=read(job);
                if("recording".equals(data.optString("stage")) && duration(new File(job,"original.mp4"))>0) {
                    data.put("stage","ready");write(job,data);
                }
                if("ready".equals(data.optString("stage"))) {
                    events.accept(pendingEvent(job,data,"queued"));
                    publishPreview(job,data);
                }
            }catch(Exception ignored) { /* Preserve incomplete originals for recovery. */ }
            work.post(this::scheduleDrain);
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
        recipe.put("stage","ready");write(job,recipe);
        events.accept(pendingEvent(job,recipe,"queued"));
        io.execute(()->{
            publishPreview(job,recipe);
            work.post(this::scheduleDrain);
        });
    }

    private static JSObject pendingEvent(File job,JSObject data,String state) {
        return new JSObject().put("state",state).put("captureId","video-"+job.getName())
            .put("capturedAt",data.optLong("capturedAt"));
    }

    private void publishPreview(File job,JSObject data) {
        Bitmap frame=null;
        try (MediaMetadataRetriever metadata=new MediaMetadataRetriever()) {
            metadata.setDataSource(new File(job,"original.mp4").getAbsolutePath());
            FrameSize original=videoSize(metadata);
            int width=original.width(),height=original.height();
            FrameSize crop=cropSize(width,height,data.optDouble("aspect",0));
            JSObject preview=pendingEvent(job,data,"preview").put("width",crop.width()).put("height",crop.height());
            float scale=Math.min(1f,192f/Math.max(width,height));
            frame=metadata.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                Math.max(1,Math.round(width*scale)),Math.max(1,Math.round(height*scale)));
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            if(frame!=null && frame.compress(Bitmap.CompressFormat.JPEG,72,bytes)) {
                preview.put("previewDataUrl","data:image/jpeg;base64,"+Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP));
            }
            events.accept(preview);
        } catch (Exception ignored) {
            // The progress tile can still appear if the first frame cannot be decoded.
        } finally {
            if(frame!=null)frame.recycle();
        }
    }

    private void progress(File job,int percent) {
        events.accept(new JSObject().put("state","progress").put("captureId","video-"+job.getName()).put("percent",percent));
    }
    void recording(boolean value) {recording=value;work.post(this::scheduleDrain);}
    void cameraVisible(boolean value) {cameraVisible=value;work.post(this::scheduleDrain);}
    void playbackVisible(boolean value) {playbackVisible=value;work.post(this::scheduleDrain);}
    void foreground(boolean value) {
        foreground=value;
        work.post(()->{if(value)failed.clear();scheduleDrain();});
    }

    private boolean blocked() {return closed || recording || cameraVisible || playbackVisible || !foreground;}

    private void scheduleDrain() {
        work.removeCallbacks(drainWhenIdle);
        if(blocked()) {
            if(transformer!=null) {
                File job=exporting;
                cancelExport();
                busy=false;
                paused(job);
            }
        } else if(!busy) work.postDelayed(drainWhenIdle,350);
    }

    private void paused(File job) {
        events.accept(new JSObject().put("state","paused").put("captureId","video-"+job.getName()));
    }

    private void cancelExport() {
        generation++;
        try {if(transformer!=null)transformer.cancel();}
        catch(RuntimeException error){android.util.Log.w("KonoVideo","Video export cancellation failed",error);}
        finally {transformer=null;exporting=null;releaseAssets();}
    }

    private void drain() {
        if(blocked() || busy)return;
        busy=true;
        io.execute(()->{
            File next=null;JSObject recipe=null;
            for(File job:jobs())try {
                JSObject data=read(job);
                if("ready".equals(data.optString("stage")) && !failed.contains(job.getName())) {next=job;recipe=data;break;}
            }catch(Exception ignored){}
            File job=next;JSObject data=recipe;
            if(job==null){work.post(()->busy=false);return;}
            try {
                FrameSize original;
                long durationUs;
                try(MediaMetadataRetriever metadata=new MediaMetadataRetriever()) {
                    metadata.setDataSource(new File(job,"original.mp4").getAbsolutePath());
                    original=videoSize(metadata);
                    durationUs=Long.parseLong(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION))*1000;
                }
                int width=original.width(),height=original.height();
                progress(job,0);
                FrameSize size = cropSize(width, height, data.optDouble("aspect", 0));
                FrameSize crop = size.width() == width && size.height() == height ? null : size;
                MatrixTransformation correction = null;
                KonoRollingShutter.Plan rollingPlan = null;
                // On by default: 300% stabilization plus rolling-shutter correction, from one shared decode.
                int analysisWeight=data.optBoolean("videoStabilization", true)?25:0;
                if (analysisWeight>0) {
                    try {
                        int[] reported={0};
                        MotionCache cache=motionCache;
                        if(cache==null || !cache.job.equals(job)) {
                            var found=KonoVideoStabilizer.analyze(new File(job, "original.mp4"),
                                size.width() / (double) width, size.height() / (double) height,
                                this::blocked, timeUs -> {
                                    int percent=(int)Math.min(analysisWeight,analysisWeight*timeUs/Math.max(1,durationUs));
                                    if(percent>=reported[0]+3){reported[0]=percent;progress(job,percent);}
                                });
                            cache=motionCache=new MotionCache(job,found);
                        }
                        KonoVideoStabilizer.Corrections found=cache.effects;
                        correction = found.stabilization();
                        rollingPlan = found.rolling();
                    } catch (java.util.concurrent.CancellationException error) {
                        work.post(() -> {busy=false;paused(job);scheduleDrain();});
                        return;
                    } catch (Exception error) {
                        android.util.Log.w("KonoVideo", "Developing without stabilization", error);
                    }
                }
                MatrixTransformation stabilization = correction;
                KonoRollingShutter.Plan rolling = rollingPlan;
                android.util.Log.i("KonoVideo", "Video dimensions " + width + "x" + height + " -> " + size.width() + "x" + size.height());
                KonoImageProcessor owner=new KonoImageProcessor(context);
                List<KonoGpuProcessor.OverlayLayer> overlays;
                try {
                    overlays=owner.videoLayers(size.width(),size.height(),data.getJSObject("filter",new JSObject()),
                        data.getJSObject("effects",new JSObject()),data.getJSObject("overlaySelections",new JSObject()));
                }catch(Exception | OutOfMemoryError error){owner.release();throw error;}
                if(!work.post(()->{
                    if(blocked()) {
                        for(KonoGpuProcessor.OverlayLayer layer:overlays)layer.recycle();
                        owner.release();busy=false;paused(job);scheduleDrain();return;
                    }
                    assetOwner=owner;layers=overlays;start(job,data,crop,stabilization,rolling,analysisWeight);
                })) {
                    for(KonoGpuProcessor.OverlayLayer layer:overlays)layer.recycle();
                    owner.release();
                }
            }catch(Exception | OutOfMemoryError error){work.post(()->fail(job,error));}
        });
    }

    record FrameSize(int width, int height) {}

    private static FrameSize videoSize(MediaMetadataRetriever metadata) {
        int width=Integer.parseInt(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
        int height=Integer.parseInt(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
        String rotation=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
        return "90".equals(rotation)||"270".equals(rotation) ? new FrameSize(height,width) : new FrameSize(width,height);
    }

    static FrameSize cropSize(int width, int height, double aspect) {
        if (!Double.isFinite(aspect) || aspect < 1 || aspect > 3) return new FrameSize(width, height);
        double ratio = width >= height ? aspect : 1 / aspect;
        int w = evenSize(Math.min(width, height * ratio), width);
        int h = evenSize(Math.min(height, width / ratio), height);
        return new FrameSize(w, h);
    }

    private static int evenSize(double requested, int available) {
        return Math.max(2, Math.min(available & ~1, (int) Math.round(requested / 2) * 2));
    }

    private void start(File job,JSObject data,FrameSize crop,MatrixTransformation stabilization,
            KonoRollingShutter.Plan rolling,int analysisWeight) {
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
            if (crop != null) effects.add(0, Presentation.createForWidthAndHeight(
                crop.width(), crop.height(), Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP));
            if (stabilization != null) effects.add(0, stabilization);
            // Un-skew each row first, on the uncropped frame the motion was measured on.
            if (rolling != null) effects.add(0, (GlEffect)(context,useHdr)->new KonoRollingShutterEffect(rolling,useHdr));
            EditedMediaItem item=new EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(new File(job,"original.mp4"))))
                .setEffects(new Effects(List.of(),effects)).build();
            transformer=new Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264)
                .setLooper(work.getLooper())
                .experimentalSetMaxFramesInEncoder(2)
                .setEncoderFactory(new DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(new VideoEncoderSettings.Builder().setBitrate(16_000_000).build()).build())
                .setVideoFrameProcessorFactory(new DefaultVideoFrameProcessor.Factory.Builder()
                    .setSdrWorkingColorSpace(DefaultVideoFrameProcessor.WORKING_COLOR_SPACE_ORIGINAL).build())
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(new Transformer.Listener(){
                    @Override public void onCompleted(Composition composition,ExportResult result) {if(token==generation){transformer=null;exporting=null;releaseAssets();save(job,data,output);}}
                    @Override public void onError(Composition composition,ExportResult result,ExportException error) {
                        if(token!=generation)return;
                        if(rolling!=null && error.errorCode==ExportException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED) {
                            android.util.Log.w("KonoVideo","Retrying with stabilization only",error);
                            motionCache=new MotionCache(job,new KonoVideoStabilizer.Corrections(stabilization,null));
                            transformer=null;exporting=null;
                            if(blocked()){releaseAssets();busy=false;paused(job);scheduleDrain();}
                            else start(job,data,crop,stabilization,null,analysisWeight);
                        } else fail(job,error);
                    }
                }).build();
            exporting=job;
            transformer.start(item,output.getAbsolutePath());
            progress(job,analysisWeight);
            pollExportProgress(job,token,analysisWeight);
        }catch(Exception | OutOfMemoryError error){fail(job,error);}
    }

    private void pollExportProgress(File job,int token,int analysisWeight) {
        ProgressHolder progressHolder=new ProgressHolder();
        work.postDelayed(new Runnable() {
            private int reported=analysisWeight;
            @Override public void run() {
                if(token!=generation || transformer==null)return;
                if(transformer.getProgress(progressHolder)==Transformer.PROGRESS_STATE_AVAILABLE) {
                    int percent=analysisWeight+(98-analysisWeight)*progressHolder.progress/100;
                    if(percent>reported){reported=percent;progress(job,percent);}
                }
                work.postDelayed(this,400);
            }
        },400);
    }

    private void save(File job,JSObject data,File output) {
        progress(job,99);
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
                android.util.Log.i("KonoVideo", "Developed video " + item.optInt("width") + "x" + item.optInt("height")
                    + " duration=" + item.optLong("videoDurationMs") + "ms");
                events.accept(new JSObject().put("state","saved").put("item",item).put("saved",saved));
                for(File file:job.listFiles())file.delete();job.delete();
                work.post(()->{motionCache=null;busy=false;scheduleDrain();});
            }catch(Exception | OutOfMemoryError error){work.post(()->fail(job,error));}
        });
    }
    private void fail(File job,Throwable error) {
        cancelExport();
        motionCache=null;
        failed.add(job.getName());busy=false;
        events.accept(new JSObject().put("state","error").put("captureId","video-"+job.getName()).put("originalRetained",true)
            .put("message",error.getMessage()==null?"Video development failed":error.getMessage()));
        scheduleDrain();
    }
    private void releaseAssets() {
        for(KonoGpuProcessor.OverlayLayer layer:layers)layer.recycle();layers=List.of();
        if(assetOwner!=null){assetOwner.release();assetOwner=null;}
    }
    void close() {
        closed=true;
        work.post(()->{
            cancelExport();
            io.shutdown();
            worker.quitSafely();
        });
    }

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

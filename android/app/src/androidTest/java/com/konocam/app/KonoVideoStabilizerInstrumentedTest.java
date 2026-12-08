package com.konocam.app;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.net.Uri;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Effect;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.MatrixTransformation;
import androidx.media3.effect.GlEffect;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.Transformer;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

/** Optional local comparison with a supplied clip, isolated from the real app and gallery. */
@UnstableApi
public class KonoVideoStabilizerInstrumentedTest {
    @Test public void exportSuppliedComparison() throws Exception {
        Instrumentation test = InstrumentationRegistry.getInstrumentation();
        var context = test.getTargetContext();
        File input = new File(context.getCacheDir(), "stabilization-before.mp4");
        assumeTrue(input.isFile());
        if (InstrumentationRegistry.getArguments().getBoolean("productionMotion",false)
            || "true".equals(InstrumentationRegistry.getArguments().getString("productionMotion"))) {
            long started=android.os.SystemClock.elapsedRealtime();
            var effects=KonoVideoStabilizer.analyze(input,1,1,()->false,timeUs->{});
            var graph=new java.util.ArrayList<Effect>();
            var plan=effects.rolling();
            android.util.Log.i("KonoVideo","Default analysis took "+(android.os.SystemClock.elapsedRealtime()-started)
                +" ms; rolling correction="+(plan!=null));
            if(plan!=null)graph.add((GlEffect)(unused,useHdr)->new KonoRollingShutterEffect(plan,useHdr));
            else {
                var motion=new KonoRollingShutter.Motion(5,1,0,0);
                var synthetic=new KonoRollingShutter.Plan(1,.6f,288,216,new long[]{0},new KonoRollingShutter.Motion[]{motion});
                graph.add((GlEffect)(unused,useHdr)->new KonoRollingShutterEffect(synthetic,useHdr));
            }
            if(effects.stabilization()!=null)graph.add(effects.stabilization());
            export(test,input,new File(context.getCacheDir(),"stabilization-default-test.mp4"),graph);
            return;
        }
        var path = KonoVideoStabilizer.readPath(input, () -> false, timeUs -> {});
        String strengths = InstrumentationRegistry.getArguments().getString("strengths", "100");
        for (String value : strengths.split(",")) {
            int percent = Integer.parseInt(value);
            assertTrue("Comparison strength out of range", percent >= 100 && percent <= 300);
            File output = new File(context.getCacheDir(), "stabilization-" + percent + ".mp4");
            MatrixTransformation correction=KonoVideoStabilizer.correction(path, 1, 1, percent / 100f);
            export(test, input, output, correction==null?List.of():List.of(correction));
        }
    }

    private void export(Instrumentation test, File input, File output, List<Effect> effects) throws Exception {
        if (effects.isEmpty()) {
            android.util.Log.i("KonoVideo", "Comparison clip did not need a confident correction");
            Files.copy(input.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return;
        }
        output.delete();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> error = new AtomicReference<>();
        test.runOnMainSync(() -> {
            EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(input)))
                .setEffects(new Effects(List.of(), effects)).build();
            new Transformer.Builder(test.getTargetContext()).setVideoMimeType(MimeTypes.VIDEO_H264)
                .addListener(new Transformer.Listener() {
                    @Override public void onCompleted(Composition composition, ExportResult result) { done.countDown(); }
                    @Override public void onError(Composition composition, ExportResult result, ExportException cause) {
                        error.set(cause);
                        done.countDown();
                    }
                }).build().start(item, output.getAbsolutePath());
        });
        assertTrue("Stabilized export timed out", done.await(90, TimeUnit.SECONDS));
        if (error.get() != null) throw new AssertionError("Stabilized export failed", error.get());
        assertTrue(output.length() > 0);
    }
}

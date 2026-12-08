package com.konocam.app;

import android.content.Context;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.getcapacitor.JSObject;
import org.json.JSONObject;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Dev tool: develops real originals pushed to files/bench/ (N.jpg + N.json recipe + lut.rgb) at full
 * resolution with each photo's own native stack, and writes N-after.jpg. Skipped when nothing is pushed.
 */
@RunWith(AndroidJUnit4.class)
public class KonoFullResolutionExamplesInstrumentedTest {
    @Test public void developPushedOriginalsAtFullResolution() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File bench = context.getExternalFilesDir("bench");
        File lutFile = bench == null ? null : new File(bench, "lut.rgb");
        Assume.assumeTrue("no bench photos pushed", lutFile != null && lutFile.isFile());
        byte[] lut = Files.readAllBytes(lutFile.toPath());
        KonoImageProcessor processor = new KonoImageProcessor(context);
        try {
            for (int i = 1; i <= 9; i++) {
                File photo = new File(bench, i + ".jpg"), recipeFile = new File(bench, i + ".json");
                if (!photo.isFile() || !recipeFile.isFile()) continue;
                JSONObject recipe = new JSONObject(new String(Files.readAllBytes(recipeFile.toPath()), StandardCharsets.UTF_8));
                JSONObject stack = recipe.getJSONObject("nativeStack");
                JSObject filter = new JSObject(stack.getJSONObject("filter").toString()).put("highestQuality", true);
                JSObject effects = new JSObject(stack.optJSONObject("effects") == null ? "{}" : stack.getJSONObject("effects").toString());
                JSObject selections = new JSObject(stack.optJSONObject("overlaySelections") == null ? "{}" : stack.getJSONObject("overlaySelections").toString());
                long started = System.nanoTime();
                KonoImageProcessor.Result result = processor.process(Files.readAllBytes(photo.toPath()), lut,
                    stack.optDouble("intensity", 1), 5461, 8192, 1, false, effects, filter, selections);
                long ms = (System.nanoTime() - started) / 1_000_000;
                try (FileOutputStream out = new FileOutputStream(new File(bench, i + "-after.jpg"))) { out.write(result.data); }
                Log.i("KonoBench", "photo " + i + ": " + result.width + "x" + result.height + " in " + ms + " ms, " + result.data.length / 1024 + " KB, " + result.backend);
            }
        } finally { processor.release(); }
    }
}

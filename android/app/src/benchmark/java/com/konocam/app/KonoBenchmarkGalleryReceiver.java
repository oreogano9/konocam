package com.konocam.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;

import com.getcapacitor.JSObject;

import java.io.ByteArrayOutputStream;

/** Benchmark-only fixture. This class is not packaged in debug or release builds. */
public final class KonoBenchmarkGalleryReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        int requestedCount = Math.max(1, Math.min(120, intent.getIntExtra("count", 90)));
        new Thread(() -> {
            try {
                KonoGalleryStore store = new KonoGalleryStore(context);
                int existing = store.list(0, 1).optInt("total", 0);
                byte[] jpeg = benchmarkJpeg();
                for (int index = existing; index < requestedCount; index++) {
                    store.write(
                        jpeg,
                        null,
                        "benchmark-gallery-" + index + ".jpg",
                        "Benchmark Camera",
                        new JSObject().put("filterFilename", "camera-0")
                    );
                }
                pending.setResultCode(0);
            } catch (Exception error) {
                pending.setResultCode(1);
                pending.setResultData(error.getMessage());
            } finally {
                pending.finish();
            }
        }, "kono-benchmark-gallery-seed").start();
    }

    private static byte[] benchmarkJpeg() {
        Bitmap bitmap = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.rgb(118, 92, 61));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output);
        bitmap.recycle();
        return output.toByteArray();
    }
}

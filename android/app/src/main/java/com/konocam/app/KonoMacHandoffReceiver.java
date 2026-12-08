package com.konocam.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

/**
 * Lets KONO Mac Mods take over the cloud upload queue over USB.
 * Only adb shell can send this (the receiver requires android.permission.DUMP).
 * op=export: copy a batch to Android/data/.../files/MacHandoff; op=commit: clear what the Mac uploaded.
 * op=inventory: list the cloud photos already here; op=import: take in photos the Mac pushed to MacHandoff/incoming.
 * op=sourcesInventory / sourcesExport (ids) / sourcesClear: clean originals + edit recipes to MacSources, gallery untouched.
 * Each result is written to MacHandoff/status-<nonce>.json; the broadcast itself returns at once.
 */
public final class KonoMacHandoffReceiver extends BroadcastReceiver {
    static final String ACTION = "com.konocam.app.MAC_HANDOFF";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION.equals(intent.getAction())) return;
        final Context app = context.getApplicationContext();
        final String op = String.valueOf(intent.getStringExtra("op"));
        final String nonce = String.valueOf(intent.getStringExtra("nonce"));
        final int max = Math.max(1, Math.min(intent.getIntExtra("max", 12), 100));
        final long maxBytes = Math.max(1, Math.min(intent.getIntExtra("maxMb", 200), 2048)) * 1024L * 1024L;
        final String uploaded = intent.getStringExtra("uploaded");
        final String deleted = intent.getStringExtra("deleted");
        final String ids = intent.getStringExtra("ids");
        // Answer the broadcast at once and work on our own thread: holding it open (goAsync) for a whole
        // batch went past Android's broadcast limit on slower phones and the app was shown as not responding.
        // The Mac reads the result from status-<nonce>.json, never from the broadcast.
        WORKER.execute(() -> {
            JSONObject status;
            try {
                if ("export".equals(op)) status = KonoCloudSyncManager.handoffExport(app, max, maxBytes);
                else if ("commit".equals(op)) status = KonoCloudSyncManager.handoffCommit(app, split(uploaded), split(deleted));
                else if ("inventory".equals(op)) status = KonoCloudSyncManager.handoffInventory(app);
                else if ("import".equals(op)) status = KonoCloudSyncManager.handoffImport(app);
                else if ("sourcesInventory".equals(op)) status = KonoCloudSyncManager.handoffSourcesInventory(app);
                else if ("sourcesExport".equals(op)) status = KonoCloudSyncManager.handoffSourcesExport(app, split(ids));
                else if ("sourcesClear".equals(op)) status = KonoCloudSyncManager.handoffSourcesClear(app);
                else throw new IllegalArgumentException("Unknown op " + op);
                status.put("state", "done");
            } catch (Exception error) {
                status = new JSONObject();
                try { status.put("state", "error").put("error", error.getClass().getSimpleName() + ": " + error.getMessage()); }
                catch (Exception ignored) {}
            }
            try {
                status.put("op", op).put("nonce", nonce).put("at", System.currentTimeMillis());
                KonoCloudSyncManager.writeHandoffStatus(app, status);
            } catch (Exception ignored) {
            }
        });
    }

    private static final java.util.concurrent.ExecutorService WORKER = java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "kono-mac-handoff");
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });

    private static String[] split(String value) {
        return value == null || value.isBlank() ? new String[0] : value.split(",");
    }
}

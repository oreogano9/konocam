package com.konocam.app;

import android.util.AtomicFile;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;

/** Foreground cloud/USB preference exchange; never gallery or credentials. */
@CapacitorPlugin(name = "KonoSettingsSync")
public class KonoSettingsSyncPlugin extends Plugin {
    private final java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
    private long lastCloudPoll;
    private String lastUploaded = "";
    private JSONObject cloudIncoming;

    @Override protected void handleOnDestroy() {
        executor.shutdownNow();
        super.handleOnDestroy();
    }
    private File folder() throws Exception {
        File root = getContext().getExternalFilesDir(null);
        if (root == null) throw new Exception("External app storage unavailable");
        File dir = new File(root, "KonoSettingsSync");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("Cannot create settings exchange folder");
        return dir;
    }

    @PluginMethod
    public void exchange(PluginCall call) {
        executor.execute(() -> exchangeOnWorker(call));
    }

    private void exchangeOnWorker(PluginCall call) {
        try {
            var prefs = getContext().getSharedPreferences("kono-settings-sync", 0);
            String deviceId = prefs.getString("deviceId", null);
            if (deviceId == null) {
                deviceId = UUID.randomUUID().toString();
                if (!prefs.edit().putString("deviceId", deviceId).commit()) throw new Exception("Cannot save device identity");
            }
            File dir = folder();
            JSObject snapshot = call.getObject("snapshot");
            if (snapshot != null) {
                if (snapshot.toString().length() > 262144) throw new Exception("Settings snapshot too large");
                snapshot.put("deviceId", deviceId);
                AtomicFile output = new AtomicFile(new File(dir, "outgoing.json"));
                FileOutputStream stream = output.startWrite();
                try {
                    stream.write(snapshot.toString().getBytes(StandardCharsets.UTF_8));
                    output.finishWrite(stream);
                } catch (Exception error) {
                    output.failWrite(stream);
                    throw error;
                }
            }
            JSObject result = new JSObject();
            result.put("deviceId", deviceId);
            File input = new File(dir, "incoming.json");
            if (input.exists()) {
                if (input.length() > 262144) throw new Exception("Incoming settings too large");
                try (FileInputStream stream = new FileInputStream(input);
                     ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[4096];
                    int count;
                    while ((count = stream.read(buffer)) != -1) {
                        if (bytes.size() + count > 262144) throw new Exception("Incoming settings too large");
                        bytes.write(buffer, 0, count);
                    }
                    result.put("incoming", new JSONObject(bytes.toString("UTF-8")));
                }
            }
            String serialized = snapshot == null ? "" : snapshot.toString();
            long now = android.os.SystemClock.elapsedRealtime();
            // Return device identity immediately so JS can journal changes before any network wait.
            if (snapshot != null && (lastCloudPoll == 0 || now - lastCloudPoll >= 30000 || !serialized.equals(lastUploaded))) {
                try {
                    JSONObject incoming = KonoCloudSyncManager.exchangeSettings(getContext(), deviceId, snapshot);
                    if (incoming != null) {
                        cloudIncoming = incoming;
                        if (snapshot != null) lastUploaded = serialized;
                    }
                } catch (Exception offline) {
                    // Keep local changes queued; the next foreground exchange retries.
                }
                lastCloudPoll = now;
            }
            if (cloudIncoming != null) result.put("incoming", cloudIncoming);
            call.resolve(result);
        } catch (Exception error) {
            call.reject("Settings exchange failed", error);
        }
    }
}

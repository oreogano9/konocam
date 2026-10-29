package com.konocam.app;

import android.content.Context;
import android.content.SharedPreferences;
import com.getcapacitor.JSObject;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class KonoGithubUpdates {
    static final String RELEASES = "https://github.com/oreogano9/kono-updates/releases/download/";
    private final Context context;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy = new AtomicBoolean();
    private volatile boolean foreground = true;
    private volatile HttpURLConnection connection;
    private volatile long lastCheck;
    private volatile int generation;
    private final java.util.function.BooleanSupplier capturePending;

    KonoGithubUpdates(Context context, java.util.function.BooleanSupplier capturePending) {
        this.context = context.getApplicationContext();
        this.capturePending = capturePending;
        prefs = context.getSharedPreferences(KonoCloudSyncManager.PREFS, Context.MODE_PRIVATE);
        prefs.edit().remove("githubToken").apply();
    }

    static boolean enabled(SharedPreferences prefs) { return !"aws".equals(prefs.getString("updateProvider", "github")); }
    static String channel(String value) {
        if (!"stable".equals(value) && !"beta".equals(value)) throw new IllegalArgumentException("Choose Stable or Beta");
        return value;
    }
    static boolean allowedUrl(URL url) {
        return "https".equals(url.getProtocol()) && (url.getPort() == -1 || url.getPort() == 443)
            && url.getUserInfo() == null && ("github.com".equals(url.getHost())
            || "release-assets.githubusercontent.com".equals(url.getHost()) || "objects.githubusercontent.com".equals(url.getHost()));
    }

    JSObject status() {
        return new JSObject().put("provider", enabled(prefs) ? "github" : "aws")
            .put("channel", prefs.getString("githubChannel", "stable"))
            .put("checking", busy.get()).put("error", prefs.getString("updateError", ""));
    }

    JSObject configure(JSObject input) throws Exception {
        String selected = channel(input.optString("channel", "stable"));
        SharedPreferences.Editor edit = prefs.edit().putString("updateProvider", "github").putString("githubChannel", selected);
        edit.remove("githubToken");
        generation++;
        if (connection != null) connection.disconnect();
        edit.remove("preparedRelease").putLong("updateVersionCode", 0).putString("updateProgress", "").putString("updateError", "").commit();
        lastCheck = 0;
        check(true);
        return status();
    }

    void foreground(boolean active) {
        foreground = active;
        if (!active && connection != null) connection.disconnect();
        if (active) { lastCheck = 0; check(false); }
    }
    void close() { foreground(false); executor.shutdownNow(); }

    void check(boolean force) {
        if (!foreground || capturePending.getAsBoolean() || !enabled(prefs) || executor.isShutdown()) return;
        if (!force && System.currentTimeMillis() - lastCheck < 300_000) return;
        if (!busy.compareAndSet(false, true)) return;
        lastCheck = System.currentTimeMillis();
        int requestGeneration = generation;
        executor.execute(() -> {
            File partial = new File(context.getCacheDir(), "kono-github.part");
            try {
                String selected = channel(prefs.getString("githubChannel", "stable"));
                String base = RELEASES + selected + "/";
                String apkUrl = base + "KONO.apk";
                JSONObject manifest = json(base + "latest.json", true, requestGeneration);
                if (!context.getPackageName().equals(manifest.optString("packageName")) || !selected.equals(manifest.optString("channel"))
                    || !manifest.optString("sha256").matches("[a-fA-F0-9]{64}") || manifest.optLong("size") < 1
                    || manifest.optLong("size") > 200L * 1024 * 1024) throw new IOException("Invalid GitHub update manifest");
                long installed = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).getLongVersionCode();
                ensureActive(requestGeneration);
                if (manifest.getLong("versionCode") <= installed) {
                    prefs.edit().putLong("updateVersionCode", 0).putString("updateProgress", "").putString("updateError", "").apply();
                    return;
                }
                File output = new File(context.getCacheDir(), "kono-latest.apk");
                JSONObject prepared = new JSONObject(prefs.getString("preparedRelease", "{}"));
                if (!output.isFile() || output.length() != manifest.getLong("size")
                    || !manifest.getString("sha256").equals(prepared.optString("sha256"))) {
                    prefs.edit().putLong("updateVersionCode", 0).putString("updateProgress", "Downloading app update").apply();
                    HttpURLConnection http = open(apkUrl, true, requestGeneration);
                    try (InputStream in = http.getInputStream(); FileOutputStream out = new FileOutputStream(partial)) {
                        byte[] buffer = new byte[65536]; int count; long total = 0; long lastProgress = 0;
                        while ((count = in.read(buffer)) != -1) {
                            ensureActive(requestGeneration);
                            total += count;
                            if (total > manifest.getLong("size")) throw new IOException("Update exceeds expected size");
                            out.write(buffer, 0, count);
                            if (System.currentTimeMillis() - lastProgress > 500) {
                                lastProgress = System.currentTimeMillis();
                                prefs.edit().putString("updateProgress", "Downloading app update " + (100 * total / manifest.getLong("size")) + "%").apply();
                            }
                        }
                        if (total != manifest.getLong("size")) throw new IOException("Incomplete GitHub download");
                        out.getFD().sync();
                    } finally { http.disconnect(); connection = null; }
                    KonoCloudSyncManager.verifyUpdate(context, partial, manifest);
                    ensureActive(requestGeneration);
                    if (!partial.renameTo(output)) throw new IOException("Cannot prepare verified update");
                } else KonoCloudSyncManager.verifyUpdate(context, output, manifest);
                ensureActive(requestGeneration);
                prefs.edit().putString("preparedRelease", manifest.toString()).putLong("updateVersionCode", manifest.getLong("versionCode"))
                    .putString("updateVersion", manifest.getString("versionName")).putString("updateProgress", "").putString("updateError", "").apply();
            } catch (Exception error) {
                if (requestGeneration == generation) prefs.edit().putLong("updateVersionCode", 0).putString("updateProgress", "")
                    .putString("updateError", foreground && !capturePending.getAsBoolean() ? safeError(error) : "").apply();
                if (!foreground || capturePending.getAsBoolean()) lastCheck = 0;
            } finally { partial.delete(); busy.set(false); }
        });
    }

    private static String safeError(Exception error) {
        String message = error.getMessage();
        return message != null && !message.contains("http") ? message : "GitHub update failed; check connection and repository access";
    }
    private void ensureActive(int expected) throws IOException {
        if (!foreground || capturePending.getAsBoolean() || expected != generation || Thread.currentThread().isInterrupted()) throw new IOException("Update paused");
    }
    private JSONObject json(String url, boolean binary, int expected) throws Exception {
        HttpURLConnection http = open(url, binary, expected);
        try (InputStream in = http.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = in.read(buffer)) != -1) {
                ensureActive(expected);
                if (out.size() + count > 131072) throw new IOException("GitHub response too large");
                out.write(buffer, 0, count);
            }
            return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } finally { http.disconnect(); connection = null; }
    }
    private HttpURLConnection open(String address, boolean binary, int expected) throws Exception {
        URL url = new URL(address);
        for (int redirects = 0; redirects <= 3; redirects++) {
            ensureActive(expected);
            if (!allowedUrl(url)) throw new IOException("Untrusted GitHub download host");
            HttpURLConnection http = (HttpURLConnection)url.openConnection();
            connection = http;
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setConnectTimeout(15000); http.setReadTimeout(30000);
            http.setRequestProperty("User-Agent", "KONO-CAM-Updater");
            http.setRequestProperty("Accept", binary ? "application/octet-stream" : "application/vnd.github+json");
            int status = http.getResponseCode();
            if (status >= 300 && status < 400) {
                String location = http.getHeaderField("Location"); http.disconnect();
                if (location == null) throw new IOException("Missing GitHub redirect");
                url = new URL(url, location); continue;
            }
            if (status != 200) {
                http.disconnect();
                throw new IOException(status == 401 || status == 403 || status == 404
                    ? "Update channel unavailable; try again after publication finishes"
                    : "GitHub update HTTP " + status);
            }
            return http;
        }
        throw new IOException("Too many GitHub redirects");
    }
}

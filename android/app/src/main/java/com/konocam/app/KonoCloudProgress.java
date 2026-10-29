package com.konocam.app;

import java.util.Locale;

final class KonoCloudProgress {
    static String format(int completed, int total, String stage, long bytes, long size) {
        String progress = "Syncing shared gallery " + Math.max(0, completed) + "/" + Math.max(0, total);
        if (size > 0) {
            long percent = Math.min(100, Math.max(0, bytes * 100 / size));
            return progress + " - " + stage + " " + percent + "%";
        }
        if (bytes > 0) return progress + " - " + stage + " " + String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return progress + " - " + stage;
    }
}

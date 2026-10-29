package com.konocam.app;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class KonoPhotoFavoritePolicy {
    static final long MAX_REVISION = 9007199254740991L;

    private KonoPhotoFavoritePolicy() {}

    static String deviceId(String packageName, String androidId) {
        return UUID.nameUUIDFromBytes((packageName + ":" + androidId).getBytes(StandardCharsets.UTF_8)).toString();
    }

    static boolean validId(String id) {
        return id != null && id.matches("[A-Fa-f0-9]{8}-[A-Fa-f0-9]{4}-[A-Fa-f0-9]{4}-[A-Fa-f0-9]{4}-[A-Fa-f0-9]{12}");
    }

    static boolean validRevision(long revision, String device) {
        return revision > 0 && revision <= MAX_REVISION && validId(device);
    }

    static boolean newer(long candidate, String owner, long previous, String previousOwner) {
        return candidate > previous || candidate == previous && owner.compareTo(previousOwner) > 0;
    }

    static long nextRevision(long now, long previous) {
        if (previous < 0 || previous >= MAX_REVISION || now < 0 || now > MAX_REVISION) {
            throw new IllegalArgumentException("Invalid favorite revision");
        }
        return Math.max(now, previous + 1);
    }
}

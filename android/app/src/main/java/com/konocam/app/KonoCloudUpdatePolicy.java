package com.konocam.app;

final class KonoCloudUpdatePolicy {
    static boolean allowTransfers(String mode, boolean allowCameraSync) {
        return "gallery".equals(mode) || ("camera".equals(mode) && allowCameraSync);
    }
    static long availableVersion(long advertised, long installed) {
        return advertised > installed ? advertised : 0;
    }
}

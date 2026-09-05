package com.konocam.app;

final class KonoLaunchIntentPolicy {
    private KonoLaunchIntentPolicy() {}

    static boolean shouldCapture(
        boolean quickShotAlias,
        boolean jellyProgrammableButton,
        boolean cameraReady
    ) {
        // Quick Shot is always explicit. A generic Tasker/Jelly launch only becomes
        // a shutter action when CameraX and the JS shutter listener are already ready.
        return quickShotAlias || (jellyProgrammableButton && cameraReady);
    }
}

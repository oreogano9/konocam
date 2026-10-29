package com.konocam.app;

final class KonoLaunchIntentPolicy {
    private KonoLaunchIntentPolicy() {}

    static boolean isProgrammableButton(
        String action, boolean targetsMainActivity, boolean hasProgrammableFlags,
        boolean jellyDevice, boolean launcherCategory, boolean hasSourceBounds
    ) {
        if (!targetsMainActivity || !hasProgrammableFlags) return false;
        if (action == null || action.isBlank()) return true;
        // Jelly Android 16 uses MAIN/LAUNCHER plus NEW_TASK|CLEAR_TOP for its shortcut.
        return jellyDevice && "android.intent.action.MAIN".equals(action)
            && launcherCategory && !hasSourceBounds;
    }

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

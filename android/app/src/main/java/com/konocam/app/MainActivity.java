package com.konocam.app;

import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;

import androidx.activity.OnBackPressedCallback;
import androidx.core.splashscreen.SplashScreen;

import com.getcapacitor.BridgeActivity;
import com.getcapacitor.PluginHandle;

public class MainActivity extends BridgeActivity {
    private boolean volumeUpZoomActive;
    private boolean programmableShutterActive;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        setTheme(R.style.AppTheme_NoActionBar);
        registerPlugin(KonoNativeBridgePlugin.class);
        super.onCreate(savedInstanceState);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                dispatchInAppBack();
            }
        });
        deliverQuickShotIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        deliverQuickShotIntent(intent);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode();
        boolean recognizedShutterKey = keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
                || keyCode == KeyEvent.KEYCODE_CAMERA
                || keyCode == KeyEvent.KEYCODE_PROG_RED;
        boolean recognizedZoomKey = keyCode == KeyEvent.KEYCODE_VOLUME_UP;
        PluginHandle handle = bridge == null ? null : bridge.getPlugin("KonoNativeBridge");
        KonoNativeBridgePlugin plugin = handle != null && handle.getInstance() instanceof KonoNativeBridgePlugin instance
            ? instance
            : null;
        boolean programmableShutterKey = keyCode == KeyEvent.KEYCODE_CAMERA || keyCode == KeyEvent.KEYCODE_PROG_RED;
        boolean shutterRequested = false;
        if (plugin != null && programmableShutterKey && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            shutterRequested = plugin.requestHardwareShutterGesture("programmableKey", "down");
            programmableShutterActive = shutterRequested;
        } else if (plugin != null && programmableShutterKey && event.getAction() == KeyEvent.ACTION_UP && programmableShutterActive) {
            shutterRequested = plugin.requestHardwareShutterGesture("programmableKey", event.isCanceled() ? "cancel" : "up");
            programmableShutterActive = false;
        } else if (plugin != null
            && keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
            && event.getAction() == KeyEvent.ACTION_DOWN
            && event.getRepeatCount() == 0) {
            shutterRequested = plugin.requestHardwareShutter("volumeKeys");
        }
        boolean zoomRequested = recognizedZoomKey
            && event.getAction() == KeyEvent.ACTION_DOWN
            && event.getRepeatCount() == 0
            && plugin != null
            && plugin.requestHardwareZoom("volumeUp");
        if (zoomRequested) volumeUpZoomActive = true;
        boolean consumeZoomEvent = zoomRequested || (recognizedZoomKey && volumeUpZoomActive);
        if (plugin != null && event.getRepeatCount() == 0) {
            plugin.recordHardwareKeyEvent(event, recognizedShutterKey, shutterRequested, recognizedZoomKey, zoomRequested);
        }
        if (recognizedZoomKey && event.getAction() == KeyEvent.ACTION_UP) volumeUpZoomActive = false;
        // Consume the complete shutter gesture. Letting key-up or repeat events reach
        // Android can also invoke the Jelly programmable-button app shortcut.
        if (recognizedShutterKey || consumeZoomEvent) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void dispatchInAppBack() {
        if (bridge == null || bridge.getWebView() == null) return;
        bridge.getWebView().post(() -> bridge.getWebView().evaluateJavascript(
            "window.dispatchEvent(new CustomEvent('konoAndroidBack'))",
            null
        ));
    }

    private void deliverQuickShotIntent(Intent intent) {
        if (intent == null) return;
        boolean quickShotAlias = intent.getComponent() != null && intent.getComponent().getClassName().endsWith(".QuickShot");
        boolean jellyProgrammableButton = isJellyProgrammableButtonIntent(intent);
        String trigger = quickShotAlias ? "quickShotLauncher" : jellyProgrammableButton ? "jellyProgrammableButtonIntent" : "normalLaunch";
        // A Tasker/Jelly shortcut opens the app without shooting from cold/background.
        // If the camera is already foregrounded, the same shortcut is a shutter press.
        deliverLaunchIntentWhenReady(intent, quickShotAlias, jellyProgrammableButton, trigger, 0);
    }

    private boolean isJellyProgrammableButtonIntent(Intent intent) {
        String action = intent.getAction();
        int requiredFlags = Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP;
        boolean hasProgrammableFlags = (intent.getFlags() & requiredFlags) == requiredFlags;
        boolean targetsMainActivity = intent.getComponent() != null
            && intent.getComponent().getClassName().endsWith(".MainActivity");
        return targetsMainActivity && hasProgrammableFlags && (action == null || action.isBlank());
    }

    private void deliverLaunchIntentWhenReady(
        Intent intent,
        boolean quickShotAlias,
        boolean jellyProgrammableButton,
        String trigger,
        int attempt
    ) {
        getWindow().getDecorView().postDelayed(() -> {
            PluginHandle handle = bridge == null ? null : bridge.getPlugin("KonoNativeBridge");
            if (handle != null && handle.getInstance() instanceof KonoNativeBridgePlugin plugin) {
                boolean cameraReady = plugin.isHardwareShutterReady();
                boolean shouldCapture = KonoLaunchIntentPolicy.shouldCapture(
                    quickShotAlias,
                    jellyProgrammableButton,
                    cameraReady
                );
                plugin.recordLaunchIntent(intent, quickShotAlias, cameraReady, shouldCapture, trigger);
                if (shouldCapture) plugin.requestHardwareShutter(trigger);
            } else if (attempt < 4) {
                deliverLaunchIntentWhenReady(
                    intent,
                    quickShotAlias,
                    jellyProgrammableButton,
                    trigger,
                    attempt + 1
                );
            }
        }, attempt == 0 ? 0 : 250L * attempt);
    }
}

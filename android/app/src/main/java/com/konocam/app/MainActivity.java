package com.konocam.app;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Build;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.util.Log;

import androidx.activity.OnBackPressedCallback;
import androidx.core.splashscreen.SplashScreen;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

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
        registerPlugin(KonoSettingsSyncPlugin.class);
        super.onCreate(savedInstanceState);
        // The app covers the resize and animates the page reveal itself. Avoid
        // a second framework animation of the old window snapshot.
        WindowManager.LayoutParams attributes = getWindow().getAttributes();
        attributes.rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_JUMPCUT;
        getWindow().setAttributes(attributes);
        hideStatusBar();
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                dispatchInAppBack();
            }
        });
        deliverQuickShotIntent(getIntent());
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        hideStatusBar();
        Log.i("KonoOrientation", "layout=" + configuration.orientation
            + " dp=" + configuration.screenWidthDp + "x" + configuration.screenHeightDp);
    }

    @Override
    public void onResume() {
        super.onResume();
        hideStatusBar();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideStatusBar();
    }

    private void hideStatusBar() {
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(
            getWindow(), getWindow().getDecorView());
        controller.setSystemBarsBehavior(
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        controller.hide(WindowInsetsCompat.Type.statusBars());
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
                || keyCode == KeyEvent.KEYCODE_PROG_RED
                || (isJellyDevice() && keyCode == 401);
        boolean recognizedZoomKey = keyCode == KeyEvent.KEYCODE_VOLUME_UP;
        PluginHandle handle = bridge == null ? null : bridge.getPlugin("KonoNativeBridge");
        KonoNativeBridgePlugin plugin = handle != null && handle.getInstance() instanceof KonoNativeBridgePlugin instance
            ? instance
            : null;
        boolean programmableShutterKey = keyCode == KeyEvent.KEYCODE_CAMERA
            || keyCode == KeyEvent.KEYCODE_PROG_RED || (isJellyDevice() && keyCode == 401);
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
        return KonoLaunchIntentPolicy.isProgrammableButton(
            action, targetsMainActivity, hasProgrammableFlags, isJellyDevice(),
            intent.hasCategory(Intent.CATEGORY_LAUNCHER), intent.getSourceBounds() != null);
    }

    private static boolean isJellyDevice() {
        return Build.MODEL != null && Build.MODEL.toLowerCase(java.util.Locale.ROOT).contains("jelly");
    }

    private void deliverLaunchIntentWhenReady(
        Intent intent,
        boolean quickShotAlias,
        boolean jellyProgrammableButton,
        String trigger,
        int attempt
    ) {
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
            else if (jellyProgrammableButton) plugin.requestHardwareCameraReturn(trigger);
        } else if (attempt < 4) {
            getWindow().getDecorView().postDelayed(() -> deliverLaunchIntentWhenReady(
                intent,
                quickShotAlias,
                jellyProgrammableButton,
                trigger,
                attempt + 1
            ), 250L * (attempt + 1));
        }
    }
}

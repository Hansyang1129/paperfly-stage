package cn.paperfly.workbench;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.database.ContentObserver;
import android.graphics.Rect;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.OrientationEventListener;
import android.view.Surface;

/**
 * Applies {@link RotationHysteresisPolicy} to {@link StageActivity} on compact phones (&lt; 600 dp)
 * so slight tilts do not trigger expensive full-stage rotations, while leaving large-screen tablets
 * on {@code SCREEN_ORIENTATION_UNSPECIFIED} to avoid {@code ignoreOrientationRequest} letterboxing.
 */
final class StageRotationController {
    private static final String TAG = "WorkbenchRotation";

    private final Activity activity;
    private final RotationHysteresisPolicy policy = new RotationHysteresisPolicy();
    private final RotationHysteresisPolicy.SyncGuard syncGuard = new RotationHysteresisPolicy.SyncGuard();
    private final OrientationEventListener sensorListener;
    private final ContentObserver autoRotateObserver;

    private boolean active;
    private boolean observerRegistered;
    private boolean lockedByController;
    private boolean autoRotateEnabled;
    private boolean inMultiWindow;
    private AppOrientationPolicy.Request appRequest = AppOrientationPolicy.Request.NONE;
    private int lastAppWindowId = -1;
    private boolean appLandscapeOverrideActive;
    private int preOverrideRotation = -1;
    private int lastSensorRotation = -1;

    StageRotationController(Activity activity) {
        this.activity = activity;
        this.sensorListener = new OrientationEventListener(activity, SensorManager.SENSOR_DELAY_NORMAL) {
            @Override
            public void onOrientationChanged(int orientation) {
                handleSensorSample(orientation);
            }
        };
        this.autoRotateObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                if (active) syncState();
            }
        };
    }

    void onResume() {
        active = true;
        if (!observerRegistered) {
            try {
                activity.getContentResolver().registerContentObserver(
                        Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION),
                        false,
                        autoRotateObserver);
                observerRegistered = true;
            } catch (Exception ignored) {
            }
        }
        syncState();
    }

    void onPause() {
        active = false;
        syncGuard.clearInFlight();
        sensorListener.disable();
        policy.reset();
        if (observerRegistered) {
            try {
                activity.getContentResolver().unregisterContentObserver(autoRotateObserver);
            } catch (Exception ignored) {
            }
            observerRegistered = false;
        }
    }

    void onStop(boolean changingConfigurations) {
        if (!changingConfigurations) {
            appLandscapeOverrideActive = false;
            lastAppWindowId = -1;
            preOverrideRotation = -1;
            lastSensorRotation = -1;
            releaseOrientationLock();
        }
    }

    void setAppRequestedOrientation(int windowId, int screenOrientation) {
        boolean sameWindow = windowId >= 0 && windowId == lastAppWindowId;
        lastAppWindowId = windowId;
        AppOrientationPolicy.Request incoming = AppOrientationPolicy.classify(screenOrientation);
        AppOrientationPolicy.Request next = AppOrientationPolicy.resolveRequestTransition(
                appRequest, sameWindow, incoming, syncGuard.naturalLandscape, currentSurfaceRotation());
        if (next == appRequest) return;
        appRequest = next;
        if (active) syncState();
    }

    void onConfigurationChanged() {
        if (!active) return;
        syncState();
    }

    void onDestroy() {
        onPause();
        releaseOrientationLock();
    }

    private void syncState() {
        refreshControlState();
        Rect maxBounds = activity.getWindowManager().getMaximumWindowMetrics().getBounds();
        Rect curBounds = activity.getWindowManager().getCurrentWindowMetrics().getBounds();
        float currentDensity = Math.max(1f, activity.getResources().getDisplayMetrics().density);
        float stableDensity = DisplayMetrics.DENSITY_DEVICE_STABLE / (float) DisplayMetrics.DENSITY_DEFAULT;
        boolean wasLetterboxed = syncGuard.letterboxDetected;
        long now = SystemClock.uptimeMillis();
        int currentRotation = currentSurfaceRotation();
        boolean preserveInFlight = appLandscapeOverrideActive
                || AppOrientationPolicy.isLandscapeRequest(appRequest);
        int effectiveRotation = syncGuard.sync(
                currentRotation,
                now,
                maxBounds.width(),
                maxBounds.height(),
                curBounds.width(),
                curBounds.height(),
                currentDensity,
                stableDensity,
                autoRotateEnabled,
                inMultiWindow,
                sensorListener.canDetectOrientation(),
                lockedByController,
                preserveInFlight);
        if (!wasLetterboxed && syncGuard.letterboxDetected) {
            Log.w(TAG, "LETTERBOX_DETECTED cur=" + curBounds + " max=" + maxBounds + " -> unlocking");
        }
        boolean overrideNow = AppOrientationPolicy.shouldApplyAppLandscapeOverride(
                syncGuard.compactPhone, inMultiWindow, syncGuard.letterboxDetected, appRequest);
        if (overrideNow) {
            if (!appLandscapeOverrideActive) {
                appLandscapeOverrideActive = true;
                preOverrideRotation = currentRotation;
            }
            int target = AppOrientationPolicy.targetLandscapeRotation(
                    syncGuard.naturalLandscape, appRequest, currentRotation);
            if (target >= 0) {
                if (currentRotation != target) {
                    syncGuard.markInFlight(target, now);
                    Log.i(TAG, "APP_LANDSCAPE_OVERRIDE req=" + appRequest
                            + " target=" + target + " cur=" + currentRotation
                            + " autoRotate=" + autoRotateEnabled);
                }
                policy.syncCurrentRotation(target);
                applySurfaceRotation(target);
                if (autoRotateEnabled && sensorListener.canDetectOrientation()) {
                    sensorListener.enable();
                } else {
                    sensorListener.disable();
                }
                return;
            }
        }
        if (appLandscapeOverrideActive) {
            appLandscapeOverrideActive = false;
            int restoreFrom = preOverrideRotation;
            preOverrideRotation = -1;
            if (!shouldControlRotationCached()) {
                Log.i(TAG, "APP_LANDSCAPE_CLEAR releaseLock req=" + appRequest);
                sensorListener.disable();
                policy.reset();
                releaseOrientationLock();
                return;
            }
            int restoreTarget = AppOrientationPolicy.rotationAfterOverrideCleared(
                    syncGuard.naturalLandscape, appRequest, restoreFrom, currentRotation, lastSensorRotation);
            Log.i(TAG, "APP_LANDSCAPE_CLEAR restore=" + restoreTarget
                    + " cur=" + currentRotation + " pre=" + restoreFrom
                    + " sensor=" + lastSensorRotation + " req=" + appRequest);
            if (restoreTarget != currentRotation) {
                syncGuard.markInFlight(restoreTarget, now);
            }
            policy.syncCurrentRotation(restoreTarget);
            applySurfaceRotation(restoreTarget);
            sensorListener.enable();
            return;
        }
        if (effectiveRotation < 0 || !shouldControlRotationCached()) {
            sensorListener.disable();
            policy.reset();
            releaseOrientationLock();
            return;
        }
        policy.syncCurrentRotation(effectiveRotation);
        applySurfaceRotation(effectiveRotation);
        sensorListener.enable();
    }

    private void handleSensorSample(int orientation) {
        if (!active) return;
        int mapped = RotationHysteresisPolicy.sensorToSurfaceRotation(orientation, syncGuard.compactPhone);
        if (mapped >= 0) {
            lastSensorRotation = mapped;
        }
        if (appLandscapeOverrideActive) {
            if (!autoRotateEnabled
                    || !syncGuard.compactPhone
                    || inMultiWindow
                    || syncGuard.letterboxDetected) {
                sensorListener.disable();
                return;
            }
            if (appRequest != AppOrientationPolicy.Request.SENSOR_LANDSCAPE) {
                // Keep sampling lastSensorRotation while fixed landscape is active so exiting
                // to UNSPECIFIED honors the user's current physical hold without double-rotating.
                return;
            }
            long now = SystemClock.uptimeMillis();
            int next = policy.onSensorOrientation(orientation, now, true, syncGuard.compactPhone);
            if (next >= 0 && AppOrientationPolicy.allowsSensorTarget(syncGuard.naturalLandscape, appRequest, next)) {
                Log.i(TAG, "APP_LANDSCAPE_FLIP rotation=" + next + " deg=" + orientation);
                syncGuard.markInFlight(next, now);
                applySurfaceRotation(next);
            }
            return;
        }
        if (!shouldControlRotationCached()) {
            syncGuard.clearInFlight();
            sensorListener.disable();
            policy.reset();
            releaseOrientationLock();
            return;
        }
        long now = SystemClock.uptimeMillis();
        int next = policy.onSensorOrientation(orientation, now, true, syncGuard.compactPhone);
        if (next >= 0) {
            Log.i(TAG, "SWITCH rotation=" + next + " deg=" + orientation
                    + " phone=" + syncGuard.compactPhone + " naturalLandscape=" + syncGuard.naturalLandscape);
            syncGuard.markInFlight(next, now);
            applySurfaceRotation(next);
        }
    }

    private void refreshControlState() {
        autoRotateEnabled = isAutoRotateEnabled();
        inMultiWindow = activity.isInMultiWindowMode();
    }

    private boolean shouldControlRotationCached() {
        return RotationHysteresisPolicy.shouldLockOrientation(
                autoRotateEnabled,
                inMultiWindow,
                sensorListener.canDetectOrientation(),
                syncGuard.compactPhone,
                syncGuard.letterboxDetected);
    }

    private boolean isAutoRotateEnabled() {
        try {
            return Settings.System.getInt(
                    activity.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) == 1;
        } catch (Exception ignored) {
            return false;
        }
    }

    private int currentSurfaceRotation() {
        Display display = activity.getDisplay();
        if (display == null) return RotationHysteresisPolicy.ROTATION_0;
        switch (display.getRotation()) {
            case Surface.ROTATION_90:
                return RotationHysteresisPolicy.ROTATION_90;
            case Surface.ROTATION_180:
                return RotationHysteresisPolicy.ROTATION_180;
            case Surface.ROTATION_270:
                return RotationHysteresisPolicy.ROTATION_270;
            case Surface.ROTATION_0:
            default:
                return RotationHysteresisPolicy.ROTATION_0;
        }
    }

    private void applySurfaceRotation(int surfaceRotation) {
        int requested = screenOrientationFor(syncGuard.naturalLandscape, surfaceRotation);
        lockedByController = true;
        if (activity.getRequestedOrientation() != requested) {
            activity.setRequestedOrientation(requested);
        }
    }

    private void releaseOrientationLock() {
        syncGuard.clearInFlight();
        if (!lockedByController) return;
        lockedByController = false;
        if (activity.getRequestedOrientation() != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
            activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
    }

    static int screenOrientationFor(boolean naturalLandscape, int surfaceRotation) {
        if (naturalLandscape) {
            switch (surfaceRotation) {
                case RotationHysteresisPolicy.ROTATION_90:
                    return ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT;
                case RotationHysteresisPolicy.ROTATION_180:
                    return ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
                case RotationHysteresisPolicy.ROTATION_270:
                    return ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
                case RotationHysteresisPolicy.ROTATION_0:
                default:
                    return ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
            }
        }
        switch (surfaceRotation) {
            case RotationHysteresisPolicy.ROTATION_90:
                return ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
            case RotationHysteresisPolicy.ROTATION_180:
                return ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT;
            case RotationHysteresisPolicy.ROTATION_270:
                return ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
            case RotationHysteresisPolicy.ROTATION_0:
            default:
                return ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        }
    }
}

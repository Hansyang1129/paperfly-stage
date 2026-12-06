package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AppOrientationPolicyTest {

    @Test
    public void classifiesStandardScreenOrientationConstants() {
        assertEquals(AppOrientationPolicy.Request.LANDSCAPE,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE));
        assertEquals(AppOrientationPolicy.Request.REVERSE_LANDSCAPE,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_REVERSE_LANDSCAPE));
        assertEquals(AppOrientationPolicy.Request.SENSOR_LANDSCAPE,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_SENSOR_LANDSCAPE));
        assertEquals(AppOrientationPolicy.Request.SENSOR_LANDSCAPE,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_USER_LANDSCAPE));
        assertEquals(AppOrientationPolicy.Request.PORTRAIT,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT));
        assertEquals(AppOrientationPolicy.Request.PORTRAIT,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_SENSOR_PORTRAIT));
        assertEquals(AppOrientationPolicy.Request.PORTRAIT,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_USER_PORTRAIT));
        assertEquals(AppOrientationPolicy.Request.LOCKED,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_LOCKED));
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_UNSPECIFIED));
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.classify(4)); // SCREEN_ORIENTATION_SENSOR
    }

    @Test
    public void lockedOrientationPreservesActiveLandscapeSideAndIgnoresCrossWindowOrPortraitLock() {
        // Same window: Landscape -> LOCKED at ROTATION_90 locks to fixed LANDSCAPE.
        assertEquals(AppOrientationPolicy.Request.LANDSCAPE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.SENSOR_LANDSCAPE,
                        true,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_90));
        // Same window: Landscape -> LOCKED at ROTATION_270 locks to fixed REVERSE_LANDSCAPE.
        assertEquals(AppOrientationPolicy.Request.REVERSE_LANDSCAPE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.SENSOR_LANDSCAPE,
                        true,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_270));
        // Same window: sensor-driven landscape (previous=NONE, current=ROTATION_270) -> LOCKED locks REVERSE_LANDSCAPE.
        assertEquals(AppOrientationPolicy.Request.REVERSE_LANDSCAPE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.NONE,
                        true,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_270));
        // Different card switching from landscape A to card B with cached LOCKED must NOT inherit A's landscape.
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.LANDSCAPE,
                        false,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_90));
        // Same window in portrait -> LOCKED stays NONE (does not enter landscape).
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.NONE,
                        true,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_0));
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.PORTRAIT,
                        true,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_0));
    }

    @Test
    public void appliesLandscapeOverrideOnlyOnCompactNonLetterboxedSingleWindowPhone() {
        assertTrue(AppOrientationPolicy.shouldApplyAppLandscapeOverride(
                true, false, false, AppOrientationPolicy.Request.LANDSCAPE));
        assertTrue(AppOrientationPolicy.shouldApplyAppLandscapeOverride(
                true, false, false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE));
        assertTrue(AppOrientationPolicy.shouldApplyAppLandscapeOverride(
                true, false, false, AppOrientationPolicy.Request.REVERSE_LANDSCAPE));

        // Non-landscape requests never trigger override.
        assertFalse(AppOrientationPolicy.shouldApplyAppLandscapeOverride(
                true, false, false, AppOrientationPolicy.Request.NONE));
        assertFalse(AppOrientationPolicy.shouldApplyAppLandscapeOverride(
                true, false, false, AppOrientationPolicy.Request.PORTRAIT));

        // Tablets, multi-window, and orientation-letterboxed hosts must never lock orientation.
        assertFalse(AppOrientationPolicy.shouldApplyAppLandscapeOverride(
                false, false, false, AppOrientationPolicy.Request.LANDSCAPE));
        assertFalse(AppOrientationPolicy.shouldApplyAppLandscapeOverride(
                true, true, false, AppOrientationPolicy.Request.LANDSCAPE));
        assertFalse(AppOrientationPolicy.shouldApplyAppLandscapeOverride(
                true, false, true, AppOrientationPolicy.Request.LANDSCAPE));
    }

    @Test
    public void resolvesTargetLandscapeRotationForNaturalPortraitPhone() {
        assertEquals(RotationHysteresisPolicy.ROTATION_90,
                AppOrientationPolicy.targetLandscapeRotation(
                        false, AppOrientationPolicy.Request.LANDSCAPE, RotationHysteresisPolicy.ROTATION_0));
        assertEquals(RotationHysteresisPolicy.ROTATION_270,
                AppOrientationPolicy.targetLandscapeRotation(
                        false, AppOrientationPolicy.Request.REVERSE_LANDSCAPE, RotationHysteresisPolicy.ROTATION_0));
        // SENSOR_LANDSCAPE preserves ROTATION_270 when already rotated clockwise.
        assertEquals(RotationHysteresisPolicy.ROTATION_270,
                AppOrientationPolicy.targetLandscapeRotation(
                        false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE, RotationHysteresisPolicy.ROTATION_270));
        assertEquals(RotationHysteresisPolicy.ROTATION_90,
                AppOrientationPolicy.targetLandscapeRotation(
                        false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE, RotationHysteresisPolicy.ROTATION_0));
    }

    @Test
    public void sensorTargetFilterBlocksPortraitBounceDuringLandscapeOverride() {
        // Fixed landscape rejects all sensor switches.
        assertFalse(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.LANDSCAPE, RotationHysteresisPolicy.ROTATION_0));
        assertFalse(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.LANDSCAPE, RotationHysteresisPolicy.ROTATION_270));

        // Sensor landscape blocks portrait (0/180) but allows flipping between 90 and 270.
        assertFalse(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE, RotationHysteresisPolicy.ROTATION_0));
        assertTrue(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE, RotationHysteresisPolicy.ROTATION_90));
        assertTrue(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE, RotationHysteresisPolicy.ROTATION_270));

        // No override allows all targets.
        assertTrue(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.NONE, RotationHysteresisPolicy.ROTATION_0));
    }

    @Test
    public void clearsOverrideBackToPortraitOrHonorsPhysicalLandscapeHold() {
        // Explicit PORTRAIT request always returns to portrait even if phone was tilted.
        assertEquals(RotationHysteresisPolicy.ROTATION_0,
                AppOrientationPolicy.rotationAfterOverrideCleared(
                        false, AppOrientationPolicy.Request.PORTRAIT,
                        RotationHysteresisPolicy.ROTATION_0,
                        RotationHysteresisPolicy.ROTATION_90,
                        RotationHysteresisPolicy.ROTATION_90));

        // UNSPECIFIED while phone is still held upright restores pre-override portrait.
        assertEquals(RotationHysteresisPolicy.ROTATION_0,
                AppOrientationPolicy.rotationAfterOverrideCleared(
                        false, AppOrientationPolicy.Request.NONE,
                        RotationHysteresisPolicy.ROTATION_0,
                        RotationHysteresisPolicy.ROTATION_90,
                        RotationHysteresisPolicy.ROTATION_0));

        // UNSPECIFIED when user physically rotated phone to landscape keeps landscape.
        assertEquals(RotationHysteresisPolicy.ROTATION_270,
                AppOrientationPolicy.rotationAfterOverrideCleared(
                        false, AppOrientationPolicy.Request.NONE,
                        RotationHysteresisPolicy.ROTATION_0,
                        RotationHysteresisPolicy.ROTATION_270,
                        RotationHysteresisPolicy.ROTATION_270));
    }

    @Test
    public void taskTrackerHandlesCrossPackageReturnAndTransitions() {
        // 1. Cross-package overlay (share/payment/auth) temporarily clears landscape,
        //    and returning to the player restores its dynamic landscape without a new callback.
        AppOrientationPolicy.TaskTracker crossPkg = new AppOrientationPolicy.TaskTracker();
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                crossPkg.observe("tv.danmaku.bili/.VideoActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        false, AppOrientationPolicy.SCREEN_ORIENTATION_UNSPECIFIED, 0L, false));
        // Player enters fullscreen landscape.
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                crossPkg.observe("tv.danmaku.bili/.VideoActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 2L, false));
        // Foreign share sheet opens on top (sameTopPackage=false).
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                crossPkg.observe("com.android.intentresolver/.ChooserActivity", false,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 2L, false));
        // Share sheet closes and returns to VideoActivity (no new orientation callback).
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                crossPkg.observe("tv.danmaku.bili/.VideoActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 2L, false));
        // VideoActivity finishes back to in-package MainActivity -> clears dynamic landscape.
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                crossPkg.observe("tv.danmaku.bili/.MainActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 2L, false));

        // 2. Outgoing MainActivity requested PORTRAIT right before launching a
        //    manifest-landscape PlayerActivity -> honors manifest landscape.
        AppOrientationPolicy.TaskTracker oldPortraitRace = new AppOrientationPolicy.TaskTracker();
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                oldPortraitRace.observe("com.example/.MainActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        false, AppOrientationPolicy.SCREEN_ORIENTATION_UNSPECIFIED, 0L, false));
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                oldPortraitRace.observe("com.example/.LandscapePlayerActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT, 2L, false));

        // 3. New manifest-portrait Activity immediately calls setRequestedOrientation(LANDSCAPE)
        //    in onCreate() -> always adopts LANDSCAPE regardless of system stack-change timing.
        AppOrientationPolicy.TaskTracker onCreateLandscape = new AppOrientationPolicy.TaskTracker();
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                onCreateLandscape.observe("com.example/.MainActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        false, AppOrientationPolicy.SCREEN_ORIENTATION_UNSPECIFIED, 0L, false));
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                onCreateLandscape.observe("com.example/.PortraitManifestPlayerActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 3L, false));

        // 4. Task-level callback (fromTaskLevel=true) is honored when updated.
        AppOrientationPolicy.TaskTracker taskLevel = new AppOrientationPolicy.TaskTracker();
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                taskLevel.observe("com.example/.MainActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        false, AppOrientationPolicy.SCREEN_ORIENTATION_UNSPECIFIED, 0L, false));
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                taskLevel.observe("com.example/.VideoActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 2L, true));
    }

    @Test
    public void syncGuardPreservesInFlightSwitchDuringAppOverrideWhenAutoRotateOff() {
        RotationHysteresisPolicy.SyncGuard guard = new RotationHysteresisPolicy.SyncGuard();
        // Compact phone 1116x2484 @ 3.0 density (372 dp), auto-rotate OFF.
        assertEquals(-1, guard.sync(
                RotationHysteresisPolicy.ROTATION_0, 1000L,
                1116, 2484, 1116, 2484, 3.0f, 3.0f,
                false, false, true, false, false));
        assertTrue(guard.compactPhone);
        assertFalse(guard.naturalLandscape);

        // App requests landscape -> mark in-flight to ROTATION_90.
        guard.markInFlight(RotationHysteresisPolicy.ROTATION_90, 1100L);
        // Mid-rotation callback with mismatched bounds must not corrupt naturalLandscape or clear in-flight.
        int effective = guard.sync(
                RotationHysteresisPolicy.ROTATION_0, 1200L,
                2484, 1116, 1116, 2484, 3.0f, 3.0f,
                false, false, true, true, true);
        assertEquals(RotationHysteresisPolicy.ROTATION_90, effective);
        assertFalse(guard.naturalLandscape);
        assertFalse(guard.letterboxDetected);

        // Rotation settles at ROTATION_90.
        assertEquals(RotationHysteresisPolicy.ROTATION_90, guard.sync(
                RotationHysteresisPolicy.ROTATION_90, 1300L,
                2484, 1116, 2484, 1116, 3.0f, 3.0f,
                false, false, true, true, true));
        assertFalse(guard.naturalLandscape);
    }
}

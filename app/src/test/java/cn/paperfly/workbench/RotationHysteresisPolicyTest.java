package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RotationHysteresisPolicyTest {

    @Test
    public void phoneIgnoresSlightTiltsAndDeadZone() {
        RotationHysteresisPolicy policy = new RotationHysteresisPolicy();
        policy.syncCurrentRotation(RotationHysteresisPolicy.ROTATION_0);

        int[] slightTilts = {15, 30, 45, 55, 65, 69, 291, 300, 315, 330};
        long t = 1000L;
        for (int deg : slightTilts) {
            assertEquals(-1, policy.onSensorOrientation(deg, t, true, true));
            t += 1000L;
            assertEquals(-1, policy.onSensorOrientation(deg, t, true, true));
            t += 1000L;
        }
        assertEquals(RotationHysteresisPolicy.ROTATION_0, policy.currentRotation());
    }

    @Test
    public void phoneRequiresFullTiltAndSustainedHoldBeforeRotating() {
        RotationHysteresisPolicy policy = new RotationHysteresisPolicy();
        policy.syncCurrentRotation(RotationHysteresisPolicy.ROTATION_0);

        // Tilted counter-clockwise to landscape (270 deg -> ROTATION_90).
        assertEquals(-1, policy.onSensorOrientation(270, 1000L, true, true));
        assertEquals(-1, policy.onSensorOrientation(260, 1500L, true, true));
        assertEquals(-1, policy.onSensorOrientation(285, 1699L, true, true));
        assertEquals(RotationHysteresisPolicy.ROTATION_90,
                policy.onSensorOrientation(275, 1700L, true, true));
        assertEquals(RotationHysteresisPolicy.ROTATION_90, policy.currentRotation());
    }

    @Test
    public void flatOrDeadZoneResetsPendingHoldTimer() {
        RotationHysteresisPolicy policy = new RotationHysteresisPolicy();
        policy.syncCurrentRotation(RotationHysteresisPolicy.ROTATION_0);

        assertEquals(-1, policy.onSensorOrientation(90, 1000L, true, true));
        assertEquals(-1, policy.onSensorOrientation(85, 1500L, true, true));
        // Device goes flat -> resets pending candidate.
        assertEquals(-1, policy.onSensorOrientation(RotationHysteresisPolicy.ORIENTATION_UNKNOWN, 1600L, true, true));
        assertEquals(-1, policy.pendingRotation());

        // Returning to 90 deg must hold a fresh 700 ms.
        assertEquals(-1, policy.onSensorOrientation(90, 1700L, true, true));
        assertEquals(-1, policy.onSensorOrientation(90, 2300L, true, true));
        assertEquals(RotationHysteresisPolicy.ROTATION_270,
                policy.onSensorOrientation(90, 2400L, true, true));
    }

    @Test
    public void cooldownPreventsImmediateBounceBackAfterSwitch() {
        RotationHysteresisPolicy policy = new RotationHysteresisPolicy();
        policy.syncCurrentRotation(RotationHysteresisPolicy.ROTATION_0);

        assertEquals(-1, policy.onSensorOrientation(270, 1000L, true, true));
        assertEquals(RotationHysteresisPolicy.ROTATION_90,
                policy.onSensorOrientation(270, 1700L, true, true));

        // Immediately tilting back to 0 deg during 500 ms cooldown does not start hold timer.
        assertEquals(-1, policy.onSensorOrientation(0, 1800L, true, true));
        assertEquals(-1, policy.onSensorOrientation(0, 2199L, true, true));
        assertEquals(-1, policy.pendingRotation());

        // After cooldown expires at 2200 ms, returning to portrait uses 500 ms hold and +-28 deg window.
        assertEquals(-1, policy.onSensorOrientation(25, 2200L, true, true));
        assertEquals(-1, policy.onSensorOrientation(335, 2699L, true, true));
        assertEquals(RotationHysteresisPolicy.ROTATION_0,
                policy.onSensorOrientation(5, 2700L, true, true));
    }

    @Test
    public void phoneBlocksUpsideDown180WhileTabletAllowsIt() {
        RotationHysteresisPolicy phone = new RotationHysteresisPolicy();
        phone.syncCurrentRotation(RotationHysteresisPolicy.ROTATION_0);
        assertEquals(-1, phone.onSensorOrientation(180, 1000L, true, true));
        assertEquals(-1, phone.onSensorOrientation(180, 3000L, true, true));
        assertEquals(RotationHysteresisPolicy.ROTATION_0, phone.currentRotation());

        RotationHysteresisPolicy tablet = new RotationHysteresisPolicy();
        tablet.syncCurrentRotation(RotationHysteresisPolicy.ROTATION_0);
        assertEquals(-1, tablet.onSensorOrientation(180, 1000L, true, false));
        assertEquals(-1, tablet.onSensorOrientation(205, 1449L, true, false));
        assertEquals(RotationHysteresisPolicy.ROTATION_180,
                tablet.onSensorOrientation(160, 1450L, true, false));
    }

    @Test
    public void disabledSystemAutoRotateNeverTriggers() {
        RotationHysteresisPolicy policy = new RotationHysteresisPolicy();
        policy.syncCurrentRotation(RotationHysteresisPolicy.ROTATION_0);

        assertEquals(-1, policy.onSensorOrientation(270, 1000L, false, true));
        assertEquals(-1, policy.onSensorOrientation(270, 5000L, false, true));
        assertEquals(RotationHysteresisPolicy.ROTATION_0, policy.currentRotation());
    }

    @Test
    public void naturalOrientationDetectionWorksForPhonesAndTablets() {
        // Phone: natural portrait (width < height at ROTATION_0)
        assertFalse(RotationHysteresisPolicy.isNaturalLandscape(RotationHysteresisPolicy.ROTATION_0, 1280, 2772));
        assertFalse(RotationHysteresisPolicy.isNaturalLandscape(RotationHysteresisPolicy.ROTATION_90, 2772, 1280));
        assertFalse(RotationHysteresisPolicy.isNaturalLandscape(RotationHysteresisPolicy.ROTATION_180, 1280, 2772));
        assertFalse(RotationHysteresisPolicy.isNaturalLandscape(RotationHysteresisPolicy.ROTATION_270, 2772, 1280));

        // Landscape tablet: natural landscape (width > height at ROTATION_0)
        assertTrue(RotationHysteresisPolicy.isNaturalLandscape(RotationHysteresisPolicy.ROTATION_0, 2560, 1600));
        assertTrue(RotationHysteresisPolicy.isNaturalLandscape(RotationHysteresisPolicy.ROTATION_90, 1600, 2560));
        assertTrue(RotationHysteresisPolicy.isNaturalLandscape(RotationHysteresisPolicy.ROTATION_180, 2560, 1600));
        assertTrue(RotationHysteresisPolicy.isNaturalLandscape(RotationHysteresisPolicy.ROTATION_270, 1600, 2560));
    }

    @Test
    public void largeScreenTabletsNeverLockOrientation() {
        assertFalse(RotationHysteresisPolicy.shouldLockOrientation(true, false, true, false));
        assertFalse(RotationHysteresisPolicy.shouldLockOrientation(false, false, true, false));
        assertTrue(RotationHysteresisPolicy.shouldLockOrientation(true, false, true, true));
        assertFalse(RotationHysteresisPolicy.shouldLockOrientation(true, false, true, true, true));
        assertFalse(RotationHysteresisPolicy.shouldLockOrientation(false, false, true, true));
        assertFalse(RotationHysteresisPolicy.shouldLockOrientation(true, true, true, true));
        assertFalse(RotationHysteresisPolicy.shouldLockOrientation(true, false, false, true));
    }

    @Test
    public void zoomedMiniTabletsAndUnfoldedFoldablesStayNonPhoneWhilePhonesStayCompact() {
        // Y700 Gen 4 (1904x3040, stable 440 dpi = 2.75x): default and zoomed to 540 dpi (3.375x -> 564 dp)
        assertFalse(RotationHysteresisPolicy.isCompactPhoneDisplay(3040, 1904, 2.75f, 2.75f));
        assertFalse(RotationHysteresisPolicy.isCompactPhoneDisplay(3040, 1904, 3.375f, 2.75f));

        // Unfolded foldable (2176x2480, stable 420 dpi = 2.625x) zoomed to 3.7x
        assertFalse(RotationHysteresisPolicy.isCompactPhoneDisplay(2176, 2480, 3.7f, 2.625f));
        // Folded outer screen (1080x2520)
        assertTrue(RotationHysteresisPolicy.isCompactPhoneDisplay(1080, 2520, 2.625f, 2.625f));

        // Ordinary phone (1280x2772 @ 520 dpi = 3.25x) and phone at Smallest display size (1080x2400 @ 380 dpi = 2.375x -> 454 dp)
        assertTrue(RotationHysteresisPolicy.isCompactPhoneDisplay(1280, 2772, 3.25f, 3.25f));
        assertTrue(RotationHysteresisPolicy.isCompactPhoneDisplay(1080, 2400, 2.375f, 2.75f));
        // Phone explicitly forced into tablet sw >= 600 dp (280 dpi -> 617 dp) defers to system rotation
        assertFalse(RotationHysteresisPolicy.isCompactPhoneDisplay(1080, 2400, 1.75f, 2.75f));
    }

    @Test
    public void syncGuardProtectsInFlightPhoneRotationAgainstTransientMetricsSkew() {
        RotationHysteresisPolicy.SyncGuard guard = new RotationHysteresisPolicy.SyncGuard();

        // Initial portrait sync on a natural-portrait phone (1080x2400 @ 2.75x)
        int initial = guard.sync(
                RotationHysteresisPolicy.ROTATION_0, 1000L,
                1080, 2400, 1080, 2400, 2.75f, 2.75f,
                true, false, true, false);
        assertEquals(RotationHysteresisPolicy.ROTATION_0, initial);
        assertTrue(guard.compactPhone);
        assertFalse(guard.naturalLandscape);
        assertFalse(guard.letterboxDetected);

        // Sensor switches to ROTATION_90 (landscape)
        guard.markInFlight(RotationHysteresisPolicy.ROTATION_90, 2000L);

        // Transient callback 50 ms later: maxBounds already landscape (2400x1080), but display.rotation
        // is still stale ROTATION_0 and curBounds is still stale portrait (1080x2400).
        int mid = guard.sync(
                RotationHysteresisPolicy.ROTATION_0, 2050L,
                2400, 1080, 1080, 2400, 2.75f, 2.75f,
                true, false, true, true);
        assertEquals(RotationHysteresisPolicy.ROTATION_90, mid);
        assertFalse(guard.naturalLandscape);
        assertFalse(guard.letterboxDetected);

        // Final callback once display.rotation lands on ROTATION_90
        int landed = guard.sync(
                RotationHysteresisPolicy.ROTATION_90, 2120L,
                2400, 1080, 2400, 1080, 2.75f, 2.75f,
                true, false, true, true);
        assertEquals(RotationHysteresisPolicy.ROTATION_90, landed);
        assertFalse(guard.naturalLandscape);
        assertFalse(guard.letterboxDetected);
        assertEquals(-1, guard.inFlightTargetRotation);
    }

    @Test
    public void syncGuardUnlocksAfterTimeoutLetterboxAndOnFoldableUnfoldMidTransition() {
        RotationHysteresisPolicy.SyncGuard guard = new RotationHysteresisPolicy.SyncGuard();
        assertEquals(RotationHysteresisPolicy.ROTATION_0, guard.sync(
                RotationHysteresisPolicy.ROTATION_0, 1000L,
                1080, 2400, 1080, 2400, 2.75f, 2.75f,
                true, false, true, false));

        // If an exotic <600dp display ignores orientation requests and letterboxes after timeout, unlock.
        guard.markInFlight(RotationHysteresisPolicy.ROTATION_90, 2000L);
        int afterTimeout = guard.sync(
                RotationHysteresisPolicy.ROTATION_0, 2650L,
                2400, 1080, 1080, 2400, 2.75f, 2.75f,
                true, false, true, true);
        assertEquals(-1, afterTimeout);
        assertTrue(guard.letterboxDetected);

        // Unfolding foldable mid-transition resets display state and immediately unlocks.
        RotationHysteresisPolicy.SyncGuard foldable = new RotationHysteresisPolicy.SyncGuard();
        assertEquals(RotationHysteresisPolicy.ROTATION_0, foldable.sync(
                RotationHysteresisPolicy.ROTATION_0, 1000L,
                1080, 2520, 1080, 2520, 2.625f, 2.625f,
                true, false, true, false));
        foldable.markInFlight(RotationHysteresisPolicy.ROTATION_90, 2000L);
        assertEquals(-1, foldable.sync(
                RotationHysteresisPolicy.ROTATION_0, 2050L,
                2176, 2480, 2176, 2480, 2.625f, 2.625f,
                true, false, true, true));
        assertFalse(foldable.compactPhone);
        assertEquals(-1, foldable.inFlightTargetRotation);
    }

    @Test
    public void orientationLetterboxGuardCatchesPillarboxWithoutFalseNotchTrigger() {
        // Y700 Gen 4 portrait pillarbox (1519x1904) inside 3040x1904 landscape display
        assertTrue(RotationHysteresisPolicy.isOrientationLetterboxed(1519, 1904, 3040, 1904));
        // 4:3 pillarbox inside 16:9 landscape
        assertTrue(RotationHysteresisPolicy.isOrientationLetterboxed(1440, 1080, 2400, 1080));
        // Fullscreen match
        assertFalse(RotationHysteresisPolicy.isOrientationLetterboxed(3040, 1904, 3040, 1904));
        // Phone with hidden top cutout band (1080x2290 inside 1080x2400, >95% height, same orientation)
        assertFalse(RotationHysteresisPolicy.isOrientationLetterboxed(1080, 2290, 1080, 2400));
    }

    @Test
    public void coverCropEliminatesStretchForMismatchedOrientationSideCards() {
        // Portrait canvas (1228x2138) inside landscape rail slot (320x180):
        // top-aligned vertical crop, final X and Y scales equal.
        StageLayout.CoverCrop portraitInLandscape = StageLayout.coverCrop(320f, 180f, 1228, 2138);
        assertFalse(portraitInLandscape.isIdentity());
        assertEquals(1f, portraitInLandscape.scaleX, 1e-4f);
        assertTrue(portraitInLandscape.scaleY > 1f);
        assertEquals(0f, portraitInLandscape.translateX, 1e-4f);
        assertEquals(0f, portraitInLandscape.translateY, 1e-4f);
        float finalSx = (320f / 1228f) * portraitInLandscape.scaleX;
        float finalSy = (180f / 2138f) * portraitInLandscape.scaleY;
        assertEquals(finalSx, finalSy, 1e-4f);

        // Landscape canvas (2070x808) inside portrait top-rail slot (180x320):
        // horizontal crop capped at 1.6x, vertically centered over card surface, final scales equal.
        StageLayout.CoverCrop landscapeInPortrait = StageLayout.coverCrop(180f, 320f, 2070, 808);
        assertFalse(landscapeInPortrait.isIdentity());
        assertEquals(StageLayout.MAX_HORIZONTAL_COVER_CROP, landscapeInPortrait.scaleX, 1e-4f);
        assertTrue(landscapeInPortrait.scaleY < 1f);
        assertTrue(landscapeInPortrait.translateX < 0f);
        assertTrue(landscapeInPortrait.translateY > 0f);
        assertFalse(landscapeInPortrait.opaque);
        assertEquals((180f / 2070f) * landscapeInPortrait.scaleX,
                (320f / 808f) * landscapeInPortrait.scaleY, 1e-4f);

        // Matching aspect ratio stays identity.
        assertTrue(StageLayout.coverCrop(180f, 313f, 1228, 2138).isIdentity());
    }
}

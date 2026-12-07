package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public final class StageRefreshRatePolicyTest {
    @Test public void relaxesToAutoWhenIdleAndBoostsImmediatelyOnTouch() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        assertEquals(0f, policy.targetRefreshRate(1000L, false), 0f);
        assertEquals(-1L, policy.nextRelaxDelayMs(1000L, false));

        policy.onInteraction(1000L);
        assertEquals(120f, policy.targetRefreshRate(1000L, false), 0f);
        assertEquals(StageRefreshRatePolicy.TOUCH_BOOST_MS, policy.nextRelaxDelayMs(1000L, false));
        assertEquals(120f, policy.targetRefreshRate(2799L, false), 0f);
        assertEquals(1L, policy.nextRelaxDelayMs(2799L, false));

        assertEquals(0f, policy.targetRefreshRate(2800L, false), 0f);
        assertEquals(-1L, policy.nextRelaxDelayMs(2800L, false));
    }

    @Test public void activeMotionHoldsHighRefreshUntilSettled() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(144f);
        assertEquals(144f, policy.targetRefreshRate(5000L, true), 0f);
        assertEquals(-1L, policy.nextRelaxDelayMs(5000L, true));
        assertEquals(0f, policy.targetRefreshRate(5000L, false), 0f);
    }

    @Test public void standardVideoRelaxesWhileHighFpsContentKeepsHighRefresh() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);

        // 60 fps video over 500 ms -> 30 frames (<= 66 fps) stays in auto/LTPO mode.
        assertFalse(policy.observeFrames(1000L, 100L));
        assertFalse(policy.observeFrames(1500L, 130L));
        assertEquals(0f, policy.targetRefreshRate(1500L, false), 0f);

        // 90 fps game / fling over 500 ms -> 45 frames (> 66 fps) engages high refresh.
        assertTrue(policy.observeFrames(2000L, 175L));
        assertEquals(120f, policy.targetRefreshRate(2000L, false), 0f);
        assertEquals(StageRefreshRatePolicy.HIGH_FPS_HOLD_MS, policy.nextRelaxDelayMs(2000L, false));
        assertEquals(120f, policy.targetRefreshRate(3199L, false), 0f);
        assertEquals(0f, policy.targetRefreshRate(3200L, false), 0f);
    }

    @Test public void sixtyHzDisplayAlwaysUsesSystemAuto() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(60f);
        policy.onInteraction(1000L);
        assertEquals(0f, policy.targetRefreshRate(1000L, true), 0f);
        assertEquals(-1L, policy.nextRelaxDelayMs(1000L, false));
    }

    @Test public void resetClearsTransientBoostsImmediately() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        policy.onInteraction(1000L);
        assertEquals(120f, policy.targetRefreshRate(1100L, false), 0f);
        policy.reset();
        assertEquals(0f, policy.targetRefreshRate(1100L, false), 0f);
    }
}

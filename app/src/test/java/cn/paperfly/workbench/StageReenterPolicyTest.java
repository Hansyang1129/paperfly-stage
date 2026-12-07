package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StageReenterPolicyTest {
    @Test
    public void sceneReadinessAndChromeReadinessWaitForDraftBoundsInsetsAndMarginLayout() {
        assertFalse(StageReenterPolicy.isSceneReadyForConnect(0, 1557, false, true, false));
        assertFalse(StageReenterPolicy.isSceneReadyForConnect(2520, 0, true, true, false));
        assertFalse(StageReenterPolicy.isSceneReadyForConnect(2520, 1557, false, false, false));
        assertFalse(StageReenterPolicy.isSceneReadyForConnect(2520, 1557, true, true, true));
        assertFalse(StageReenterPolicy.isSceneReadyForConnect(2520, 1557, false, true, true));

        assertTrue(StageReenterPolicy.isSceneReadyForConnect(2520, 1557, false, true, false));
        assertTrue(StageReenterPolicy.isSceneReadyForConnect(2520, 1680, true, false, false));
        assertTrue(StageReenterPolicy.isSceneReadyForConnect(2520, 1680, true, true, false));

        // Chrome remains hidden until draft is loaded and initial scene bounds settle.
        assertFalse(StageReenterPolicy.isChromeReady(false, false, true));
        assertFalse(StageReenterPolicy.isChromeReady(true, false, false));
        assertTrue(StageReenterPolicy.isChromeReady(true, false, true));
        assertTrue(StageReenterPolicy.isChromeReady(true, true, false));
    }

    @Test
    public void acceptsFrameRejectsPreOpenZeroTimestampAndPreShowBuffers() {
        long showAt = 10_000_000_000L;
        // Pre-open dummy TextureView callback before LoadRequest.start().
        assertFalse(StageReenterPolicy.acceptsFrame(false, -1, showAt + 5_000_000L, 0L));
        // Zero-timestamp TextureView callback before openInstance returns a display ID.
        assertTrue(StageReenterPolicy.isDeferredZeroTimestampFrame(true, -1, 0L, showAt));
        assertFalse(StageReenterPolicy.acceptsFrame(true, -1, 0L, showAt));
        // Once opened (display >= 0), zero-timestamp frames are not deferred-rejected.
        assertFalse(StageReenterPolicy.isDeferredZeroTimestampFrame(true, 206, 0L, showAt));
        assertTrue(StageReenterPolicy.acceptsFrame(true, 206, 0L, showAt));
        // Empty VirtualDisplay frame composited before task show().
        assertFalse(StageReenterPolicy.acceptsFrame(true, 206, showAt - 1_000_000L, showAt));
        // Real app frame at or after show().
        assertTrue(StageReenterPolicy.acceptsFrame(true, 206, showAt, showAt));
        assertTrue(StageReenterPolicy.acceptsFrame(true, 206, showAt + 16_000_000L, showAt));
        // Already-opened display with no timestamp gate accepts frames normally.
        assertTrue(StageReenterPolicy.acceptsFrame(true, 206, showAt - 1_000_000L, 0L));
    }

    @Test
    public void acceptsFrameFallsBackWhenClockEpochsDifferOrTimestampIsZeroAfterOpen() {
        long showAt = 500_000_000_000L;
        assertTrue(StageReenterPolicy.acceptsFrame(true, 206, 0L, showAt));
        assertTrue(StageReenterPolicy.acceptsFrame(true, 206, 1_000_000L, showAt));
    }

    @Test
    public void rebindBlocksCoverRevealUntilRequestOpens() {
        // START -> early FRAME before OPENED: loadInFlight is true, so cover MUST NOT reveal.
        assertFalse(StageReenterPolicy.canRevealCover(true, true, true, 1, false, false, false));
        assertFalse(StageReenterPolicy.canRevealCover(true, false, true, 1, false, false, false));
        // After OPENED succeeds with valid frame, cover may reveal.
        assertTrue(StageReenterPolicy.canRevealCover(true, true, false, 1, false, false, false));
        // Still blocked if resizing, pending canvas commit, or surface failed.
        assertFalse(StageReenterPolicy.canRevealCover(true, true, false, 1, true, false, false));
        assertFalse(StageReenterPolicy.canRevealCover(true, true, false, 1, false, true, false));
        assertFalse(StageReenterPolicy.canRevealCover(true, true, false, 1, false, false, true));
        assertFalse(StageReenterPolicy.canRevealCover(true, true, false, 0, false, false, false));
    }

    @Test
    public void postReclaimProtectionOnlyClearsEarlyOnVerifiedPostThresholdFrame() {
        long windowRevealAt = 20_000_000_000L;
        // Unverifiable frames (zero timestamp, missing helper threshold, or mismatched epoch)
        // must NOT cancel the 350 ms fallback timer early.
        assertFalse(StageReenterPolicy.shouldClearPostReclaimOnFrame(true, 0L, windowRevealAt));
        assertFalse(StageReenterPolicy.shouldClearPostReclaimOnFrame(true, windowRevealAt + 5_000_000L, 0L));
        assertFalse(StageReenterPolicy.shouldClearPostReclaimOnFrame(true, 1_000_000L, 500_000_000_000L));
        // Frame before this window's own show() must NOT clear protection.
        assertFalse(StageReenterPolicy.shouldClearPostReclaimOnFrame(true, windowRevealAt - 1_000_000L, windowRevealAt));
        // Verified frame at/after this window's show() clears protection immediately.
        assertTrue(StageReenterPolicy.shouldClearPostReclaimOnFrame(true, windowRevealAt, windowRevealAt));
        assertTrue(StageReenterPolicy.shouldClearPostReclaimOnFrame(true, windowRevealAt + 8_000_000L, windowRevealAt));
        assertFalse(StageReenterPolicy.shouldClearPostReclaimOnFrame(false, windowRevealAt + 8_000_000L, windowRevealAt));
    }

    @Test
    public void reconcileFailureWithoutExplicitDisplaysMarksAllDisplaysFailed() {
        // IPC exception returning empty Bundle (success=false, failedDisplays=[], hostPending=false).
        assertTrue(StageReenterPolicy.reconcileMarksAllFailed(false, 0, false));
        // Exhausted hostPending retries (even when another display failed explicitly) must fail all.
        assertTrue(StageReenterPolicy.reconcileMarksAllFailed(false, 0, true));
        assertTrue(StageReenterPolicy.reconcileMarksAllFailed(false, 1, true));
        // Partial failure with explicit failed display list (no hostPending) only fails listed displays.
        assertFalse(StageReenterPolicy.reconcileMarksAllFailed(false, 1, false));
        // Clean success.
        assertFalse(StageReenterPolicy.reconcileMarksAllFailed(true, 0, false));
    }

    @Test
    public void opaqueTextureIsEnabledInSteadyStateAndDisabledDuringTransitions() {
        assertTrue(StageReenterPolicy.shouldUseOpaqueTexture(true, true, 1, false, false, false, false));
        assertFalse(StageReenterPolicy.shouldUseOpaqueTexture(false, true, 5, false, false, false, false));
        assertFalse(StageReenterPolicy.shouldUseOpaqueTexture(true, false, 1, false, false, false, false));
        assertFalse(StageReenterPolicy.shouldUseOpaqueTexture(true, true, 0, false, false, false, false));
        assertFalse(StageReenterPolicy.shouldUseOpaqueTexture(true, true, 1, true, false, false, false));
        assertFalse(StageReenterPolicy.shouldUseOpaqueTexture(true, true, 5, false, true, false, false));
        assertFalse(StageReenterPolicy.shouldUseOpaqueTexture(true, true, 5, false, false, true, false));
        assertFalse(StageReenterPolicy.shouldUseOpaqueTexture(true, true, 5, false, false, false, true));
    }

    @Test
    public void reclaimRetryScheduleCoversTransitionWindowAndTerminates() {
        assertEquals(-1L, StageReenterPolicy.reclaimRetryDelayMs(-1));
        assertEquals(50L, StageReenterPolicy.reclaimRetryDelayMs(0));
        assertEquals(50L, StageReenterPolicy.reclaimRetryDelayMs(3));
        assertEquals(80L, StageReenterPolicy.reclaimRetryDelayMs(4));
        assertEquals(80L, StageReenterPolicy.reclaimRetryDelayMs(9));
        assertEquals(120L, StageReenterPolicy.reclaimRetryDelayMs(10));
        assertEquals(120L, StageReenterPolicy.reclaimRetryDelayMs(StageReenterPolicy.MAX_RECLAIM_HOST_PENDING_ATTEMPTS - 1));
        assertEquals(-1L, StageReenterPolicy.reclaimRetryDelayMs(StageReenterPolicy.MAX_RECLAIM_HOST_PENDING_ATTEMPTS));
    }
}

package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class StageReclaimPolicyTest {
    @Test
    public void hostPendingRetriesWithStagedBackoffAndKeepsPending() {
        int[] open = {11, 12};
        StageReclaimPolicy.Decision first = StageReclaimPolicy.decide(false, true, 0, new int[0], open);
        assertTrue(first.retry);
        assertTrue(first.keepPending);
        assertEquals(StageReclaimPolicy.FAST_RETRY_DELAY_MS, first.retryDelayMs);
        assertArrayEquals(new int[0], first.failureDisplays);

        StageReclaimPolicy.Decision mid = StageReclaimPolicy.decide(false, true, 4, new int[0], open);
        assertTrue(mid.retry);
        assertTrue(mid.keepPending);
        assertEquals(StageReclaimPolicy.MEDIUM_RETRY_DELAY_MS, mid.retryDelayMs);

        StageReclaimPolicy.Decision late = StageReclaimPolicy.decide(false, true, 8, new int[0], open);
        assertTrue(late.retry);
        assertTrue(late.keepPending);
        assertEquals(StageReclaimPolicy.SLOW_RETRY_DELAY_MS, late.retryDelayMs);
    }

    @Test
    public void hostPendingTimeoutRetainsPendingForFocusResumeAndMarksOpenDisplaysFailed() {
        int[] open = {21, 22, 23};
        StageReclaimPolicy.Decision exhausted = StageReclaimPolicy.decide(
                false, true, StageReclaimPolicy.MAX_HOST_PENDING_ATTEMPTS, new int[0], open);
        assertFalse(exhausted.retry);
        assertEquals(0L, exhausted.retryDelayMs);
        assertTrue(exhausted.keepPending);
        assertArrayEquals(open, exhausted.failureDisplays);
    }

    @Test
    public void ipcFailureWithoutExplicitDisplaysFallsBackToAllOpenDisplays() {
        int[] open = {31, 32};
        StageReclaimPolicy.Decision decision = StageReclaimPolicy.decide(false, false, 0, null, open);
        assertFalse(decision.retry);
        assertFalse(decision.keepPending);
        assertArrayEquals(open, decision.failureDisplays);
    }

    @Test
    public void partialFailureMarksOnlyReportedDisplays() {
        int[] open = {41, 42, 43};
        int[] failed = {42};
        StageReclaimPolicy.Decision decision = StageReclaimPolicy.decide(false, false, 0, failed, open);
        assertFalse(decision.retry);
        assertFalse(decision.keepPending);
        assertArrayEquals(failed, decision.failureDisplays);
    }

    @Test
    public void successClearsPendingAndFailures() {
        int[] open = {51, 52};
        StageReclaimPolicy.Decision decision = StageReclaimPolicy.decide(true, false, 2, new int[0], open);
        assertFalse(decision.retry);
        assertFalse(decision.keepPending);
        assertArrayEquals(new int[0], decision.failureDisplays);
    }

    @Test
    public void windowFocusOnlyResumesWhenFocusedForegroundPendingAndIdle() {
        assertTrue(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, false, false, true, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(false, false, false, false, true, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, true, false, false, true, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, true, false, true, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, false, true, true, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, false, false, false, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, false, false, true, false, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, false, false, true, true, true));
    }

    @Test
    public void wakeReconciledDisplayTargetsOnlyActiveAttachedReadyWindows() {
        assertTrue(StageReclaimPolicy.shouldWakeReconciledDisplay(true, true, false));
        assertFalse(StageReclaimPolicy.shouldWakeReconciledDisplay(false, true, false));
        assertFalse(StageReclaimPolicy.shouldWakeReconciledDisplay(true, false, false));
        assertFalse(StageReclaimPolicy.shouldWakeReconciledDisplay(true, true, true));
    }
}

package cn.paperfly.workbench;

import java.util.Arrays;

/**
 * Pure policy for deciding retry backoff, pending retention, and failure display fallback when
 * reclaiming workspace tasks after stop/screen-off.
 */
final class StageReclaimPolicy {
    static final int MAX_HOST_PENDING_ATTEMPTS = 12;
    static final long FAST_RETRY_DELAY_MS = 120L;
    static final long MEDIUM_RETRY_DELAY_MS = 200L;
    static final long SLOW_RETRY_DELAY_MS = 300L;

    static final class Decision {
        final boolean retry;
        final long retryDelayMs;
        final boolean keepPending;
        final int[] failureDisplays;

        Decision(boolean retry, long retryDelayMs, boolean keepPending, int[] failureDisplays) {
            this.retry = retry;
            this.retryDelayMs = retryDelayMs;
            this.keepPending = keepPending;
            this.failureDisplays = failureDisplays;
        }
    }

    private StageReclaimPolicy() {}

    static long retryDelayMs(int attempt) {
        if (attempt < 4) return FAST_RETRY_DELAY_MS;
        if (attempt < 8) return MEDIUM_RETRY_DELAY_MS;
        return SLOW_RETRY_DELAY_MS;
    }

    static Decision decide(boolean success, boolean hostPending, int attempt,
                           int[] failedDisplays, int[] openDisplays) {
        if (hostPending && attempt < MAX_HOST_PENDING_ATTEMPTS) {
            return new Decision(true, retryDelayMs(attempt), true, new int[0]);
        }
        int[] failures;
        if (failedDisplays != null && failedDisplays.length > 0) {
            failures = Arrays.copyOf(failedDisplays, failedDisplays.length);
        } else if (!success || hostPending) {
            failures = openDisplays == null ? new int[0] : Arrays.copyOf(openDisplays, openDisplays.length);
        } else {
            failures = new int[0];
        }
        return new Decision(false, 0L, hostPending, failures);
    }

    static boolean shouldResumeOnWindowFocus(boolean hasFocus, boolean ending, boolean stopped,
                                             boolean paused, boolean serviceReady,
                                             boolean pending, boolean running) {
        return hasFocus && !ending && !stopped && !paused && serviceReady && pending && !running;
    }

    static boolean shouldWakeReconciledDisplay(boolean active, boolean surfaceAttached, boolean restorePending) {
        return active && surfaceAttached && !restorePending;
    }
}

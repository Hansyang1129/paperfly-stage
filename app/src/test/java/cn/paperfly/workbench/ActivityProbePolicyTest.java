package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public final class ActivityProbePolicyTest {
    @Test public void activeWarmAndIdleBackoffIntervals() {
        ActivityProbePolicy policy = new ActivityProbePolicy();
        assertEquals(ActivityProbePolicy.ACTIVE_INTERVAL_MS, policy.nextDelayMs(0L, false));

        policy.markActive(1000L);
        assertEquals(ActivityProbePolicy.ACTIVE_INTERVAL_MS, policy.nextDelayMs(1000L, false));
        assertEquals(ActivityProbePolicy.ACTIVE_INTERVAL_MS, policy.nextDelayMs(5999L, false));
        assertEquals(ActivityProbePolicy.WARM_INTERVAL_MS, policy.nextDelayMs(6000L, false));
        assertEquals(ActivityProbePolicy.WARM_INTERVAL_MS, policy.nextDelayMs(20999L, false));
        assertEquals(ActivityProbePolicy.IDLE_INTERVAL_MS, policy.nextDelayMs(21000L, false));
        assertEquals(ActivityProbePolicy.IDLE_INTERVAL_MS, policy.nextDelayMs(120000L, false));
    }

    @Test public void visibleImeKeepsActiveIntervalAndInteractionResetsBackoff() {
        ActivityProbePolicy policy = new ActivityProbePolicy();
        policy.markActive(1000L);
        assertEquals(ActivityProbePolicy.IDLE_INTERVAL_MS, policy.nextDelayMs(50000L, false));
        assertEquals(ActivityProbePolicy.ACTIVE_INTERVAL_MS, policy.nextDelayMs(50000L, true));

        policy.markActive(50500L);
        assertEquals(ActivityProbePolicy.ACTIVE_INTERVAL_MS, policy.nextDelayMs(52000L, false));
    }
}
